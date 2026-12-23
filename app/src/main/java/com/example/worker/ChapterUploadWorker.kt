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
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/**
 * Sube capítulos en cola desde Room a Telegram y Firestore respetando:
 * - Acceso O(1) a cada página usando un único ZipFile abierto por capítulo (sin O(N²) ni ANR).
 * - Límite de 20 mensajes/minuto por chat (TelegramRateLimiter).
 * - Distinción entre errores permanentes (no reintenta en bucle) y transitorios (reintenta).
 * - Reanudación página a página si la app se cierra o cae la red.
 * - Limpieza automática de copias locales en filesDir/nebula_queue/ al finalizar.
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

        var shouldRetry = false

        while (!isStopped) {
            val job = db.uploadJobDao().getNextRunnableJob() ?: break
            val sourceUri = Uri.parse(job.sourceUri)
            val chLabel = ChapterNumberParser.formatNumber(job.chapterNumber)
            val displayTitle = "${job.workTitle.ifBlank { "Obra" }} · Cap. $chLabel"

            var tempArchiveFile: File? = null
            var zipFile: ZipFile? = null

            try {
                // 1. Preparar acceso rápido al archivo / carpeta
                val pages: List<PageDescriptor> = if (job.isFolderSource) {
                    ZipAndFolderExtractor.listPagesFromFolder(applicationContext, sourceUri)
                } else {
                    val archiveFile = if (sourceUri.scheme == "file" && sourceUri.path != null) {
                        val f = File(sourceUri.path!!)
                        if (!f.exists()) {
                            throw FileNotFoundException("El archivo importado ya no existe en el almacenamiento.")
                        }
                        f
                    } else {
                        // Archivo proveniente del watcher SAF: se copia UNA sola vez a temp para lectura O(1).
                        ZipAndFolderExtractor.copyUriToTempArchive(applicationContext, sourceUri).also {
                            tempArchiveFile = it
                        }
                    }
                    zipFile = ZipFile(archiveFile)
                    ZipAndFolderExtractor.listPagesFromZipFile(zipFile)
                }

                if (pages.isEmpty()) {
                    db.uploadJobDao().update(
                        job.copy(
                            status = JobStatus.ERROR,
                            errorMessage = "No se encontraron imágenes válidas en el archivo/carpeta.",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    ZipAndFolderExtractor.deleteLocalQueueFile(job.sourceUri)
                    log(db, "ERROR", "Upload", "$displayTitle: sin imágenes válidas.")
                    continue
                }

                // 2. Asegurar documento de capítulo en Firestore
                val chapterId = job.chapterId.ifBlank {
                    app.firestoreRepo.ensureChapterExists(config, job.workId, job.chapterNumber)
                }

                // 3. Reanudar desde páginas ya subidas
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
                var permanentFailure = false
                var transientFailure = false

                // 4. Subir página por página con acceso O(1)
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
                            ZipAndFolderExtractor.readEntryBytes(
                                zipFile ?: throw IllegalStateException("Archivo ZIP cerrado inesperadamente."),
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
                    } catch (perm: Exception) {
                        val isPerm = perm is TelegramPermanentException ||
                            perm is SecurityException ||
                            perm is FileNotFoundException ||
                            perm is InvalidArchiveException ||
                            perm is IllegalArgumentException

                        log(
                            db,
                            "ERROR",
                            "Upload",
                            "$displayTitle pág. ${index + 1} falló: ${perm.message}"
                        )
                        activeJob = activeJob.copy(
                            failedPages = activeJob.failedPages + 1,
                            errorMessage = "Pág. ${index + 1}: ${perm.message ?: "Error"}",
                            retryCount = activeJob.retryCount + 1,
                            updatedAt = System.currentTimeMillis()
                        )
                        if (isPerm) {
                            permanentFailure = true
                        } else {
                            transientFailure = true
                        }
                        break
                    }
                }

                if (isStopped) break

                if (permanentFailure) {
                    db.uploadJobDao().update(
                        activeJob.copy(status = JobStatus.ERROR, updatedAt = System.currentTimeMillis())
                    )
                    NotificationHelper.notifyUploadComplete(
                        applicationContext,
                        "Error en $displayTitle",
                        activeJob.errorMessage,
                        NotificationHelper.NOTIF_WATCHER_ALERT_ID + (job.id.toInt() % 500)
                    )
                    continue
                }

                if (transientFailure) {
                    val finalStatus = if (activeJob.retryCount < 4) JobStatus.QUEUED else JobStatus.ERROR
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
                val isPermanent = e is InvalidArchiveException ||
                    e is SecurityException ||
                    e is FileNotFoundException ||
                    e is TelegramPermanentException ||
                    e is IllegalArgumentException

                val nextRetry = job.retryCount + 1
                val status = if (!isPermanent && nextRetry < 3) JobStatus.QUEUED else JobStatus.ERROR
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
                try { zipFile?.close() } catch (_: Exception) {}
                try { tempArchiveFile?.delete() } catch (_: Exception) {}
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
