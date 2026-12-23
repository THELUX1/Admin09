package com.example.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.NebulaApplication
import com.example.data.local.JobStatus
import com.example.data.local.WatcherLogEntity
import com.example.data.model.ChapterNumberParser
import com.example.data.remote.TelegramPermanentException
import org.json.JSONArray
import java.io.File
import java.util.zip.ZipFile

/**
 * Sube capítulos en cola desde Room a Telegram y Firestore respetando:
 * - Límite de 20 mensajes/minuto por chat (TelegramRateLimiter)
 * - Lectura O(1) con un único ZipFile por capítulo
 * - No reintento infinito ante errores permanentes (4xx / archivos inválidos)
 * - Reanudación página a página y limpieza automática de copias temporales locales
 */
class ChapterUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as NebulaApplication
        val db = app.database
        val config = app.settingsStore.getConfig()

        if (!config.isFirebaseConfigured) {
            log(db, "ERROR", "Upload", "Firebase no está configurado. Revisa Ajustes.")
            return Result.failure()
        }
        if (!config.isTelegramConfigured) {
            log(db, "ERROR", "Upload", "Telegram Bot Token o Chat ID no configurados. Revisa Ajustes.")
            return Result.failure()
        }

        var processedCount = 0
        var shouldRetry = false

        while (!isStopped) {
            val job = db.uploadJobDao().getNextRunnableJob() ?: break
            val sourceUri = Uri.parse(job.sourceUri)
            val chLabel = ChapterNumberParser.formatNumber(job.chapterNumber)
            val displayTitle = "${job.workTitle.ifBlank { "Obra" }} · Cap. $chLabel"

            var tempZipFile: File? = null
            var openedZipFile: ZipFile? = null

            try {
                // 0. Verificación de seguridad: omitir si el capítulo ya tiene páginas subidas en Firestore
                //    (solo cuando no es una subida explícita sobre un chapterId concreto desde el editor)
                val existingChapter = if (job.chapterId.isBlank()) {
                    app.firestoreRepo.findChapterByNumber(config, job.workId, job.chapterNumber)
                } else null

                if (existingChapter != null && existingChapter.pages.isNotEmpty() && job.uploadedPages == 0) {
                    db.uploadJobDao().update(
                        job.copy(
                            chapterId = existingChapter.id,
                            status = JobStatus.DONE,
                            uploadedPages = existingChapter.pages.size,
                            totalPages = existingChapter.pages.size,
                            errorMessage = "Omitido: ya existe en Nébula (${existingChapter.pages.size} págs)",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    db.processedFileDao().updateStatus(job.sourceKey, "SKIPPED_EXISTS", job.id)
                    ZipAndFolderExtractor.deleteLocalQueueFile(job.sourceUri)
                    log(
                        db,
                        "INFO",
                        "Upload",
                        "Omitido: $displayTitle ya existe en Nébula (${existingChapter.pages.size} páginas)."
                    )
                    continue
                }

                // 1. Preparar ZipFile único (si es archivo) y enumerar páginas en orden natural
                val pages = if (job.isFolderSource) {
                    ZipAndFolderExtractor.listPagesFromFolder(applicationContext, sourceUri)
                } else {
                    val localFile = if (sourceUri.scheme == "file" && sourceUri.path != null) {
                        File(sourceUri.path!!)
                    } else {
                        ZipAndFolderExtractor.copyArchiveToTempFile(applicationContext, sourceUri).also {
                            tempZipFile = it
                        }
                    }
                    openedZipFile = ZipFile(localFile)
                    ZipAndFolderExtractor.listPagesFromZipFile(openedZipFile)
                }

                if (pages.isEmpty()) {
                    db.uploadJobDao().update(
                        job.copy(
                            status = JobStatus.ERROR,
                            errorMessage = "No se encontraron imágenes válidas en el archivo/carpeta.",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    log(db, "ERROR", "Upload", "$displayTitle: sin imágenes válidas.")
                    continue
                }

                // 2. Asegurar documento de capítulo en Firestore
                val chapterId = job.chapterId.ifBlank {
                    existingChapter?.id ?: app.firestoreRepo.ensureChapterExists(config, job.workId, job.chapterNumber)
                }

                // 3. Reanudar desde páginas ya subidas (si hubo interrupción previa)
                val uploadedFileIds = jsonToStringList(job.uploadedFileIdsJson).toMutableList()
                val uploadedMsgIds = jsonToLongList(job.uploadedMessageIdsJson).toMutableList()

                var activeJob = job.copy(
                    chapterId = chapterId,
                    totalPages = pages.size,
                    uploadedPages = uploadedFileIds.size,
                    status = JobStatus.UPLOADING,
                    errorMessage = "",
                    updatedAt = System.currentTimeMillis()
                )
                db.uploadJobDao().update(activeJob)

                updateForeground(
                    title = "Subiendo $displayTitle",
                    subtitle = "${uploadedFileIds.size}/${pages.size} páginas",
                    current = uploadedFileIds.size,
                    total = pages.size
                )

                val forceAsDoc = config.forceDocumentsUnder30Pages && pages.size < 30
                var failedThisRun = 0
                var permanentFailure = false

                // 4. Subir página por página respetando el rate limit
                for (index in uploadedFileIds.size until pages.size) {
                    if (isStopped) {
                        shouldRetry = true
                        break
                    }

                    val page = pages[index]
                    try {
                        val bytes = if (job.isFolderSource && page.documentUri != null) {
                            ZipAndFolderExtractor.readUriBytes(applicationContext, page.documentUri)
                        } else {
                            ZipAndFolderExtractor.readZipFileEntryBytes(
                                openedZipFile!!,
                                page.zipEntryName.orEmpty()
                            )
                        }

                        val result = app.telegramClient.uploadImage(
                            botToken = config.telegramBotToken,
                            chatId = config.telegramChatId,
                            bytes = bytes,
                            fileName = page.displayName,
                            mimeType = page.mimeType,
                            forceAsDocument = forceAsDoc,
                            maxRetries = 3,
                            onRateLimitWait = { waitSec, reason ->
                                activeJob = activeJob.copy(
                                    status = JobStatus.RATE_LIMITED,
                                    errorMessage = "$reason (${waitSec}s)",
                                    updatedAt = System.currentTimeMillis()
                                )
                                db.uploadJobDao().update(activeJob)
                                updateForeground(
                                    title = "Esperando límite · $displayTitle",
                                    subtitle = "$reason — reanudando en ${waitSec}s",
                                    current = uploadedFileIds.size,
                                    total = pages.size
                                )
                            }
                        )

                        uploadedFileIds.add(result.fileId)
                        uploadedMsgIds.add(result.messageId)

                        activeJob = activeJob.copy(
                            status = JobStatus.UPLOADING,
                            uploadedPages = uploadedFileIds.size,
                            errorMessage = "",
                            uploadedFileIdsJson = stringListToJson(uploadedFileIds),
                            uploadedMessageIdsJson = longListToJson(uploadedMsgIds),
                            updatedAt = System.currentTimeMillis()
                        )
                        db.uploadJobDao().update(activeJob)

                        updateForeground(
                            title = "Subiendo $displayTitle",
                            subtitle = "${uploadedFileIds.size}/${pages.size} páginas",
                            current = uploadedFileIds.size,
                            total = pages.size
                        )
                    } catch (permErr: TelegramPermanentException) {
                        failedThisRun++
                        permanentFailure = true
                        log(
                            db,
                            "ERROR",
                            "Upload",
                            "$displayTitle pág. ${index + 1} rechazada por Telegram: ${permErr.message}"
                        )
                        activeJob = activeJob.copy(
                            failedPages = activeJob.failedPages + 1,
                            errorMessage = "Telegram rechazó pág. ${index + 1}: ${permErr.message}",
                            updatedAt = System.currentTimeMillis()
                        )
                        db.uploadJobDao().update(activeJob)
                        break
                    } catch (pageErr: Exception) {
                        failedThisRun++
                        log(
                            db,
                            "ERROR",
                            "Upload",
                            "$displayTitle pág. ${index + 1} falló: ${pageErr.message}"
                        )
                        activeJob = activeJob.copy(
                            failedPages = activeJob.failedPages + 1,
                            errorMessage = "Error en pág. ${index + 1}: ${pageErr.message}",
                            retryCount = activeJob.retryCount + 1,
                            updatedAt = System.currentTimeMillis()
                        )
                        db.uploadJobDao().update(activeJob)
                        break
                    }
                }

                if (isStopped) break

                if (failedThisRun > 0) {
                    val finalStatus = if (!permanentFailure && activeJob.retryCount < 4) JobStatus.QUEUED else JobStatus.ERROR
                    db.uploadJobDao().update(
                        activeJob.copy(status = finalStatus, updatedAt = System.currentTimeMillis())
                    )
                    if (finalStatus == JobStatus.QUEUED) {
                        shouldRetry = true
                        break
                    }
                    NotificationHelper.notifyUploadComplete(
                        applicationContext,
                        "Error subiendo $displayTitle",
                        "Se subieron ${uploadedFileIds.size}/${pages.size} páginas. Reintenta desde Vigilancia.",
                        NotificationHelper.NOTIF_WATCHER_ALERT_ID + (job.id.toInt() % 500)
                    )
                    continue
                }

                // 5. Guardar páginas en Firestore + invalidar caché web
                app.firestoreRepo.saveChapterPages(
                    config = config,
                    workId = job.workId,
                    chapterId = chapterId,
                    pages = uploadedFileIds,
                    pageMessageIds = uploadedMsgIds
                )

                db.uploadJobDao().update(
                    activeJob.copy(
                        status = JobStatus.DONE,
                        uploadedPages = uploadedFileIds.size,
                        errorMessage = "",
                        updatedAt = System.currentTimeMillis()
                    )
                )
                db.processedFileDao().updateStatus(job.sourceKey, JobStatus.DONE, job.id)
                ZipAndFolderExtractor.deleteLocalQueueFile(job.sourceUri)
                processedCount++

                log(
                    db,
                    "SUCCESS",
                    "Upload",
                    "$displayTitle publicado (${uploadedFileIds.size} páginas)."
                )
                NotificationHelper.notifyUploadComplete(
                    applicationContext,
                    "Capítulo publicado",
                    "$displayTitle (${uploadedFileIds.size} páginas) ya está disponible en Nébula.",
                    NotificationHelper.NOTIF_WATCHER_ALERT_ID + (job.id.toInt() % 500)
                )
            } catch (e: Exception) {
                val isPermanent = e is TelegramPermanentException || e is java.util.zip.ZipException
                val nextRetry = job.retryCount + 1
                val status = if (!isPermanent && nextRetry < 4) JobStatus.QUEUED else JobStatus.ERROR
                db.uploadJobDao().update(
                    job.copy(
                        status = status,
                        retryCount = nextRetry,
                        errorMessage = e.message ?: "Error desconocido",
                        updatedAt = System.currentTimeMillis()
                    )
                )
                log(db, "ERROR", "Upload", "$displayTitle error: ${e.message}")
                if (status == JobStatus.QUEUED) {
                    shouldRetry = true
                    break
                }
            } finally {
                try { openedZipFile?.close() } catch (_: Exception) {}
                try { tempZipFile?.delete() } catch (_: Exception) {}
            }
        }

        db.watcherLogDao().trimOldLogs()
        return if (shouldRetry) Result.retry() else Result.success()
    }

    private suspend fun updateForeground(title: String, subtitle: String, current: Int, total: Int) {
        val notification = NotificationHelper.buildUploadProgressNotification(
            applicationContext,
            title,
            subtitle,
            current,
            total
        )
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NotificationHelper.NOTIF_UPLOAD_PROGRESS_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NotificationHelper.NOTIF_UPLOAD_PROGRESS_ID, notification)
        }
        try {
            setForeground(info)
        } catch (_: Exception) {
            // En Android 12+ si el sistema restringe iniciar foreground desde background, continúa normalmente
        }
    }

    private suspend fun log(
        db: com.example.data.local.NebulaDatabase,
        level: String,
        tag: String,
        message: String
    ) {
        db.watcherLogDao().insert(WatcherLogEntity(level = level, tag = tag, message = message))
    }

    private fun jsonToStringList(raw: String): List<String> = try {
        val arr = JSONArray(raw)
        List(arr.length()) { arr.getString(it) }
    } catch (_: Exception) {
        emptyList()
    }

    private fun stringListToJson(list: List<String>): String = JSONArray(list).toString()

    private fun jsonToLongList(raw: String): List<Long> = try {
        val arr = JSONArray(raw)
        List(arr.length()) { arr.getLong(it) }
    } catch (_: Exception) {
        emptyList()
    }

    private fun longListToJson(list: List<Long>): String = JSONArray(list).toString()
}
