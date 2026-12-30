package com.example.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.NebulaApplication
import com.example.data.local.JobStatus
import com.example.data.local.WatcherLogEntity
import com.example.data.model.ChapterNumberParser
import com.example.data.remote.FirebaseProvider
import com.example.data.remote.NebulaNotificationError
import com.example.data.remote.NotificationResult
import com.example.data.remote.TelegramPermanentException
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipFile

/**
 * Sube capítulos en cola desde Room a Telegram y Firestore respetando:
 * - Límite de 20 mensajes/minuto por chat (TelegramRateLimiter)
 * - División automática de imágenes > 15 MB en segmentos verticales de ~2000 px (WebP alta calidad)
 * - Espera de 2 segundos tras completar cada segmento antes del siguiente
 * - Checkpoints atómicos para evitar subir dos veces el mismo segmento ante reintentos
 * - Compatibilidad total con el formato anterior para imágenes <= 15 MB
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
                // Cargar checkpoint si existe (para reanudar páginas/segmentos sin duplicar subidas)
                var checkpoint = UploadCheckpointStore.load(applicationContext, job.id)

                // 0. Consultar el estado inicial del capítulo en Firestore TANTO si el ID es automático
                //    como si es explícito, para saber con certeza si estaba vacío antes de subir páginas.
                val hasExplicitChapterId = job.chapterId.isNotBlank()
                val existingChapter = if (hasExplicitChapterId) {
                    app.firestoreRepo.fetchChapterById(config, job.workId, job.chapterId)
                } else {
                    app.firestoreRepo.findChapterByNumber(config, job.workId, job.chapterNumber)
                }

                val hasPartialProgress = job.uploadedPages > 0 ||
                    (checkpoint != null && (checkpoint.completedPages.isNotEmpty() || checkpoint.inProgressPage != null))

                // La omisión automática solo aplica cuando no es una subida explícita sobre un chapterId concreto desde el editor.
                if (!hasExplicitChapterId && existingChapter != null && existingChapter.pages.isNotEmpty() && !hasPartialProgress) {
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
                    UploadCheckpointStore.delete(applicationContext, job.id)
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

                // 2. Asegurar documento de capítulo en Firestore y registrar si es la primera publicación de páginas
                val isFirstPublication = shouldNotifyAfterUpload(existingChapter?.pages?.size)
                val chapterId = job.chapterId.ifBlank {
                    existingChapter?.id ?: app.firestoreRepo.ensureChapterExists(config, job.workId, job.chapterNumber)
                }

                // 3. Reanudar desde checkpoint (o migrar progreso previo de Room si no había checkpoint)
                if (checkpoint == null) {
                    val legacyFileIds = jsonToStringList(job.uploadedFileIdsJson)
                    val legacyMsgIds = jsonToLongList(job.uploadedMessageIdsJson)
                    val seededPages = legacyFileIds.mapIndexed { idx, fileId ->
                        val pageDesc = pages.getOrNull(idx)
                        PageUploadMeta(
                            index = idx,
                            originalImageId = ImageSegmenter.buildOriginalImageId(idx, pageDesc?.displayName ?: "page_$idx"),
                            type = PageUploadMeta.TYPE_NORMAL,
                            format = pageDesc?.let { ImageSegmenter.formatExtensionFromMime(it.mimeType, it.displayName) } ?: "jpg",
                            fileId = fileId,
                            messageId = legacyMsgIds.getOrElse(idx) { 0L }
                        )
                    }
                    checkpoint = JobUploadCheckpoint(completedPages = seededPages)
                }

                val completedPages = checkpoint.completedPages.sortedBy { it.index }.toMutableList()
                var currentInProgress = checkpoint.inProgressPage

                var activeJob = job.copy(
                    chapterId = chapterId,
                    totalPages = pages.size,
                    uploadedPages = completedPages.size,
                    status = JobStatus.UPLOADING,
                    errorMessage = "",
                    updatedAt = System.currentTimeMillis()
                )
                db.uploadJobDao().update(activeJob)

                updateForeground(
                    title = "Subiendo $displayTitle",
                    subtitle = "${completedPages.size}/${pages.size} páginas",
                    current = completedPages.size,
                    total = pages.size
                )

                val forceAsDoc = config.forceDocumentsUnder30Pages && pages.size < 30
                var failedThisRun = 0
                var permanentFailure = false

                // 4. Subir página por página (normal si <= 15 MB, segmentada automáticamente si > 15 MB)
                for (index in completedPages.size until pages.size) {
                    if (isStopped) {
                        shouldRetry = true
                        break
                    }

                    val page = pages[index]
                    val originalImageId = ImageSegmenter.buildOriginalImageId(index, page.displayName)
                    var tempImageFile: File? = null
                    var regionDecoder: BitmapRegionDecoder? = null
                    var fallbackBitmap: Bitmap? = null

                    try {
                        val knownSize = if (job.isFolderSource && page.documentUri != null) {
                            ZipAndFolderExtractor.getUriFileSize(applicationContext, page.documentUri)
                        } else {
                            ZipAndFolderExtractor.getZipEntrySize(openedZipFile!!, page.zipEntryName.orEmpty())
                        }

                        var normalBytes: ByteArray? = null
                        var useSegmented = false

                        if (knownSize in 0L..ImageSegmenter.SEGMENT_THRESHOLD_BYTES) {
                            // Flujo normal exacto sin cambios para imágenes <= 15 MB
                            normalBytes = if (job.isFolderSource && page.documentUri != null) {
                                ZipAndFolderExtractor.readUriBytes(applicationContext, page.documentUri)
                            } else {
                                ZipAndFolderExtractor.readZipFileEntryBytes(openedZipFile!!, page.zipEntryName.orEmpty())
                            }
                        } else {
                            // Transmitir a disco para no saturar RAM con imágenes grandes o de tamaño desconocido
                            val extracted = File(
                                applicationContext.cacheDir,
                                "page_${job.id}_${index}_${UUID.randomUUID()}.img"
                            )
                            tempImageFile = extracted
                            val actualSize = if (job.isFolderSource && page.documentUri != null) {
                                ZipAndFolderExtractor.copyUriToFile(applicationContext, page.documentUri, extracted)
                            } else {
                                ZipAndFolderExtractor.extractZipEntryToFile(
                                    openedZipFile!!,
                                    page.zipEntryName.orEmpty(),
                                    extracted
                                )
                            }
                            if (ImageSegmenter.needsSegmentation(actualSize)) {
                                useSegmented = true
                            } else {
                                normalBytes = extracted.readBytes()
                            }
                        }

                        if (!useSegmented) {
                            val bytes = normalBytes ?: throw IOException("No se pudo leer la imagen ${index + 1}.")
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
                                        current = completedPages.size,
                                        total = pages.size
                                    )
                                }
                            )

                            val pageMeta = PageUploadMeta(
                                index = index,
                                originalImageId = originalImageId,
                                type = PageUploadMeta.TYPE_NORMAL,
                                format = ImageSegmenter.formatExtensionFromMime(page.mimeType, page.displayName),
                                fileId = result.fileId,
                                messageId = result.messageId
                            )
                            completedPages.add(pageMeta)
                            currentInProgress = null
                            checkpoint = JobUploadCheckpoint(completedPages = completedPages, inProgressPage = null)
                            UploadCheckpointStore.save(applicationContext, job.id, checkpoint)

                            activeJob = activeJob.copy(
                                status = JobStatus.UPLOADING,
                                uploadedPages = completedPages.size,
                                errorMessage = "",
                                uploadedFileIdsJson = stringListToJson(checkpoint.toFlatFileIds()),
                                uploadedMessageIdsJson = longListToJson(checkpoint.toFlatMessageIds()),
                                updatedAt = System.currentTimeMillis()
                            )
                            db.uploadJobDao().update(activeJob)

                            updateForeground(
                                title = "Subiendo $displayTitle",
                                subtitle = "${completedPages.size}/${pages.size} páginas",
                                current = completedPages.size,
                                total = pages.size
                            )
                        } else {
                            // ===== PROCESAMIENTO AUTOMÁTICO POR SEGMENTOS (> 15 MB) =====
                            val imageFile = tempImageFile
                                ?: throw IOException("Archivo temporal ausente para segmentar página ${index + 1}.")
                            val plan = ImageSegmenter.planSegments(imageFile, originalImageId)

                            val savedSegmentsByIndex = mutableMapOf<Int, SegmentUploadMeta>()
                            val existingPartial = currentInProgress
                            if (existingPartial != null &&
                                existingPartial.pageIndex == index &&
                                existingPartial.originalImageId == plan.originalImageId &&
                                existingPartial.segmentCount == plan.segmentCount &&
                                existingPartial.originalWidth == plan.originalWidth &&
                                existingPartial.originalHeight == plan.originalHeight
                            ) {
                                existingPartial.uploadedSegments.forEach { seg ->
                                    if (seg.fileId.isNotBlank() && seg.index in 0 until plan.segmentCount) {
                                        savedSegmentsByIndex[seg.index] = seg
                                    }
                                }
                            } else {
                                currentInProgress = InProgressSegmentedPage(
                                    pageIndex = index,
                                    originalImageId = plan.originalImageId,
                                    originalWidth = plan.originalWidth,
                                    originalHeight = plan.originalHeight,
                                    segmentCount = plan.segmentCount,
                                    format = plan.targetFormat,
                                    uploadedSegments = emptyList()
                                )
                                checkpoint = JobUploadCheckpoint(completedPages = completedPages, inProgressPage = currentInProgress)
                                UploadCheckpointStore.save(applicationContext, job.id, checkpoint)
                            }

                            if (savedSegmentsByIndex.isEmpty()) {
                                log(
                                    db,
                                    "INFO",
                                    "Upload",
                                    "$displayTitle pág. ${index + 1} >15 MB (${plan.originalWidth}x${plan.originalHeight}): dividiendo en ${plan.segmentCount} segmentos WebP."
                                )
                            } else {
                                log(
                                    db,
                                    "INFO",
                                    "Upload",
                                    "$displayTitle pág. ${index + 1}: reanudando desde segmento ${savedSegmentsByIndex.size + 1}/${plan.segmentCount}."
                                )
                            }

                            regionDecoder = ImageSegmenter.openRegionDecoderOrNull(imageFile)
                            val fallbackProvider: () -> Bitmap = {
                                fallbackBitmap ?: ImageSegmenter.decodeFullOrientedBitmap(
                                    imageFile,
                                    plan.exifOrientation
                                ).also { fallbackBitmap = it }
                            }

                            var pageInterrupted = false
                            for (slice in plan.slices) {
                                if (savedSegmentsByIndex.containsKey(slice.index)) {
                                    // Segmento ya subido en un intento previo: no volver a subir
                                    continue
                                }
                                if (isStopped) {
                                    shouldRetry = true
                                    pageInterrupted = true
                                    break
                                }

                                val segProgressText = "Pág. ${index + 1}/${pages.size} · seg. ${slice.index + 1}/${plan.segmentCount}"
                                activeJob = activeJob.copy(
                                    status = JobStatus.UPLOADING,
                                    errorMessage = "Dividiendo y subiendo $segProgressText",
                                    updatedAt = System.currentTimeMillis()
                                )
                                db.uploadJobDao().update(activeJob)
                                updateForeground(
                                    title = "Subiendo $displayTitle",
                                    subtitle = segProgressText,
                                    current = completedPages.size,
                                    total = pages.size
                                )

                                val webpBytes = ImageSegmenter.encodeSegmentToWebp(
                                    imageFile = imageFile,
                                    plan = plan,
                                    slice = slice,
                                    regionDecoder = regionDecoder,
                                    fallbackFullBitmap = fallbackProvider
                                )
                                val segFileName = "${plan.originalImageId}_seg_${slice.index.toString().padStart(3, '0')}.webp"

                                val segUpload = app.telegramClient.uploadImage(
                                    botToken = config.telegramBotToken,
                                    chatId = config.telegramChatId,
                                    bytes = webpBytes,
                                    fileName = segFileName,
                                    mimeType = ImageSegmenter.OUTPUT_MIME_TYPE,
                                    forceAsDocument = forceAsDoc,
                                    maxRetries = 3,
                                    onRateLimitWait = { waitSec, reason ->
                                        activeJob = activeJob.copy(
                                            status = JobStatus.RATE_LIMITED,
                                            errorMessage = "$segProgressText · $reason (${waitSec}s)",
                                            updatedAt = System.currentTimeMillis()
                                        )
                                        db.uploadJobDao().update(activeJob)
                                        updateForeground(
                                            title = "Esperando límite · $displayTitle",
                                            subtitle = "$segProgressText — $reason (${waitSec}s)",
                                            current = completedPages.size,
                                            total = pages.size
                                        )
                                    }
                                )

                                val segMeta = SegmentUploadMeta(
                                    index = slice.index,
                                    fileId = segUpload.fileId,
                                    messageId = segUpload.messageId,
                                    yStart = slice.yStart,
                                    yEnd = slice.yEnd,
                                    height = slice.height,
                                    width = plan.originalWidth,
                                    format = plan.targetFormat,
                                    originalImageId = plan.originalImageId
                                )
                                savedSegmentsByIndex[slice.index] = segMeta

                                // Guardar inmediatamente el segmento en disco para impedir subidas duplicadas
                                currentInProgress = InProgressSegmentedPage(
                                    pageIndex = index,
                                    originalImageId = plan.originalImageId,
                                    originalWidth = plan.originalWidth,
                                    originalHeight = plan.originalHeight,
                                    segmentCount = plan.segmentCount,
                                    format = plan.targetFormat,
                                    uploadedSegments = savedSegmentsByIndex.values.sortedBy { it.index }
                                )
                                checkpoint = JobUploadCheckpoint(
                                    completedPages = completedPages,
                                    inProgressPage = currentInProgress
                                )
                                UploadCheckpointStore.save(applicationContext, job.id, checkpoint)

                                // Esperar 2 segundos después de completar cada subida antes de iniciar la siguiente
                                val hasMoreUploads = slice.index < plan.segmentCount - 1 || index < pages.size - 1
                                if (hasMoreUploads && !isStopped) {
                                    delay(SEGMENT_POST_UPLOAD_WAIT_MS)
                                }
                            }

                            if (pageInterrupted || savedSegmentsByIndex.size != plan.segmentCount) {
                                break
                            }

                            // Marcar imagen como completada SOLO cuando TODOS los segmentos estén subidos
                            val orderedSegments = savedSegmentsByIndex.values.sortedBy { it.index }
                            val segmentedPageMeta = PageUploadMeta(
                                index = index,
                                originalImageId = plan.originalImageId,
                                type = PageUploadMeta.TYPE_SEGMENTED,
                                format = plan.targetFormat,
                                originalWidth = plan.originalWidth,
                                originalHeight = plan.originalHeight,
                                segmentCount = plan.segmentCount,
                                segments = orderedSegments
                            )
                            completedPages.add(segmentedPageMeta)
                            currentInProgress = null
                            checkpoint = JobUploadCheckpoint(completedPages = completedPages, inProgressPage = null)
                            UploadCheckpointStore.save(applicationContext, job.id, checkpoint)

                            activeJob = activeJob.copy(
                                status = JobStatus.UPLOADING,
                                uploadedPages = completedPages.size,
                                errorMessage = "",
                                uploadedFileIdsJson = stringListToJson(checkpoint.toFlatFileIds()),
                                uploadedMessageIdsJson = longListToJson(checkpoint.toFlatMessageIds()),
                                updatedAt = System.currentTimeMillis()
                            )
                            db.uploadJobDao().update(activeJob)

                            updateForeground(
                                title = "Subiendo $displayTitle",
                                subtitle = "${completedPages.size}/${pages.size} páginas",
                                current = completedPages.size,
                                total = pages.size
                            )
                        }
                    } catch (permErr: TelegramPermanentException) {
                        failedThisRun++
                        permanentFailure = true
                        val segInfo = currentInProgress?.takeIf { it.pageIndex == index }?.let {
                            " (seg. ${it.uploadedSegments.size + 1}/${it.segmentCount})"
                        }.orEmpty()
                        log(
                            db,
                            "ERROR",
                            "Upload",
                            "$displayTitle pág. ${index + 1}$segInfo rechazada por Telegram: ${permErr.message}"
                        )
                        activeJob = activeJob.copy(
                            failedPages = activeJob.failedPages + 1,
                            errorMessage = "Telegram rechazó pág. ${index + 1}$segInfo: ${permErr.message}",
                            updatedAt = System.currentTimeMillis()
                        )
                        db.uploadJobDao().update(activeJob)
                        break
                    } catch (pageErr: Exception) {
                        failedThisRun++
                        val segInfo = currentInProgress?.takeIf { it.pageIndex == index }?.let {
                            " (seg. ${it.uploadedSegments.size + 1}/${it.segmentCount})"
                        }.orEmpty()
                        log(
                            db,
                            "ERROR",
                            "Upload",
                            "$displayTitle pág. ${index + 1}$segInfo falló: ${pageErr.message}"
                        )
                        activeJob = activeJob.copy(
                            failedPages = activeJob.failedPages + 1,
                            errorMessage = "Error en pág. ${index + 1}$segInfo: ${pageErr.message}",
                            retryCount = activeJob.retryCount + 1,
                            updatedAt = System.currentTimeMillis()
                        )
                        db.uploadJobDao().update(activeJob)
                        break
                    } finally {
                        try { regionDecoder?.recycle() } catch (_: Exception) {}
                        try { fallbackBitmap?.let { if (!it.isRecycled) it.recycle() } } catch (_: Exception) {}
                        try { tempImageFile?.delete() } catch (_: Exception) {}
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
                        "Se completaron ${completedPages.size}/${pages.size} páginas. Reintenta desde Vigilancia para reanudar sin duplicados.",
                        NotificationHelper.NOTIF_WATCHER_ALERT_ID + (job.id.toInt() % 500)
                    )
                    continue
                }

                // 5. Validar integridad completa antes de guardar en Firestore
                val finalCheckpoint = JobUploadCheckpoint(completedPages = completedPages, inProgressPage = null)
                val validationError = finalCheckpoint.validateForFirestore(pages.size)
                if (validationError != null) {
                    db.uploadJobDao().update(
                        activeJob.copy(
                            status = JobStatus.ERROR,
                            errorMessage = validationError,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    log(db, "ERROR", "Upload", "$displayTitle verificación fallida: $validationError")
                    continue
                }

                val flatFileIds = finalCheckpoint.toFlatFileIds()
                val flatMsgIds = finalCheckpoint.toFlatMessageIds()
                val pageMetadata = if (finalCheckpoint.hasAnySegmentedPage()) {
                    finalCheckpoint.completedPages.sortedBy { it.index }.map { it.toFirestoreMap() }
                } else {
                    null
                }

                // 6. Guardar en Firestore (sin campo extra si todas las imágenes fueron <= 15 MB)
                app.firestoreRepo.saveChapterPages(
                    config = config,
                    workId = job.workId,
                    chapterId = chapterId,
                    pages = flatFileIds,
                    pageMessageIds = flatMsgIds,
                    pageMetadata = pageMetadata
                )

                db.uploadJobDao().update(
                    activeJob.copy(
                        status = JobStatus.DONE,
                        uploadedPages = completedPages.size,
                        errorMessage = "",
                        uploadedFileIdsJson = stringListToJson(flatFileIds),
                        uploadedMessageIdsJson = longListToJson(flatMsgIds),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                db.processedFileDao().updateStatus(job.sourceKey, JobStatus.DONE, job.id)
                UploadCheckpointStore.delete(applicationContext, job.id)
                ZipAndFolderExtractor.deleteLocalQueueFile(job.sourceUri)
                processedCount++

                val segCount = finalCheckpoint.completedPages.count { it.isSegmented }
                val segSuffix = if (segCount > 0) ", $segCount segmentada(s)" else ""
                log(
                    db,
                    "SUCCESS",
                    "Upload",
                    "$displayTitle publicado (${completedPages.size} páginas$segSuffix)."
                )

                // 7. Notificación push FCM (solo en la primera publicación real de páginas, con ID automático o explícito; jamás revierte la publicación)
                var pushWarning: String? = null
                var pushNotifTitle: String? = null
                if (isFirstPublication) {
                    if (config.notificationsWorkerUrl.isBlank()) {
                        log(
                            db,
                            "INFO",
                            "Push",
                            "$displayTitle publicado. URL del Worker de notificaciones no configurada; se omitió el envío push."
                        )
                    } else {
                        try {
                            val auth = FirebaseProvider.getAuth(applicationContext, config)
                            val pushRes = app.notificationsClient.notifyNewChapter(
                                workerUrl = config.notificationsWorkerUrl,
                                auth = auth,
                                workId = job.workId,
                                chapterId = chapterId
                            )
                            val outcome = classifyNotificationOutcome(pushRes, displayTitle)
                            log(db, outcome.logLevel, "Push", outcome.logMessage)
                            pushWarning = outcome.warningMessage
                            pushNotifTitle = outcome.notificationTitle
                        } catch (e: NebulaNotificationError) {
                            pushWarning = "No se pudo enviar la notificación push: ${e.message}"
                            pushNotifTitle = "Capítulo publicado (sin aviso push)"
                            log(
                                db,
                                "WARN",
                                "Push",
                                "$displayTitle publicado, pero no se pudo enviar la notificación push: ${e.message}"
                            )
                        } catch (e: Exception) {
                            pushWarning = "No se pudo enviar la notificación push: ${e.message ?: "error inesperado"}"
                            pushNotifTitle = "Capítulo publicado (sin aviso push)"
                            log(
                                db,
                                "WARN",
                                "Push",
                                "$displayTitle publicado, pero no se pudo enviar la notificación push: ${e.message}"
                            )
                        }
                    }
                }

                val notifTitle = pushNotifTitle ?: "Capítulo publicado"
                val notifBody = if (pushWarning != null) {
                    "$displayTitle ya está en Nébula. $pushWarning"
                } else {
                    "$displayTitle (${completedPages.size} páginas) ya está disponible en Nébula."
                }
                NotificationHelper.notifyUploadComplete(
                    applicationContext,
                    notifTitle,
                    notifBody,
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

    data class NotificationOutcome(
        val logLevel: String,
        val logMessage: String,
        val warningMessage: String? = null,
        val notificationTitle: String? = null
    )

    companion object {
        private const val SEGMENT_POST_UPLOAD_WAIT_MS = 2_000L

        /**
         * Solo se notifica cuando el capítulo no existía aún (null) o estaba vacío (0 páginas)
         * antes de iniciar la subida, sin importar si el chapterId fue automático o explícito.
         */
        internal fun shouldNotifyAfterUpload(initialPageCount: Int?): Boolean {
            return initialPageCount == null || initialPageCount == 0
        }

        /**
         * Clasifica la respuesta del Worker asegurando que estados incompletos ("partial",
         * "max_batches_reached" o done == false) nunca se presenten como envío exitoso.
         */
        internal fun classifyNotificationOutcome(
            result: NotificationResult,
            displayTitle: String
        ): NotificationOutcome {
            if (result.status == "max_batches_reached") {
                val tokenNote = if (!result.batchToken.isNullOrBlank()) " (pendiente de reanudar)" else ""
                val msg = "Notificación push incompleta: límite de lotes alcanzado (${result.sentCount} enviados, ${result.failureCount} fallidos)$tokenNote."
                return NotificationOutcome(
                    logLevel = "WARN",
                    logMessage = "$displayTitle: $msg",
                    warningMessage = msg,
                    notificationTitle = "Capítulo publicado (aviso push incompleto)"
                )
            }

            if (result.status == "partial" || !result.done) {
                val tokenNote = if (!result.batchToken.isNullOrBlank()) " (pendiente de reanudar)" else ""
                val msg = "Notificación push parcial/incompleta (${result.sentCount} enviados, ${result.failureCount} fallidos)$tokenNote."
                return NotificationOutcome(
                    logLevel = "WARN",
                    logMessage = "$displayTitle: $msg",
                    warningMessage = msg,
                    notificationTitle = "Capítulo publicado (aviso push incompleto)"
                )
            }

            if (!result.ok) {
                val msg = "Notificación push no confirmada (estado '${result.status}', ${result.sentCount} enviados, ${result.failureCount} fallidos)."
                return NotificationOutcome(
                    logLevel = "WARN",
                    logMessage = "$displayTitle: $msg",
                    warningMessage = msg,
                    notificationTitle = "Capítulo publicado (sin aviso push)"
                )
            }

            return when (result.status) {
                "sent" -> NotificationOutcome(
                    logLevel = "SUCCESS",
                    logMessage = "$displayTitle: notificación push enviada (${result.sentCount} enviados, ${result.failureCount} fallidos)."
                )
                "skipped_no_tokens" -> NotificationOutcome(
                    logLevel = "INFO",
                    logMessage = "$displayTitle: sin dispositivos suscritos para notificar."
                )
                "skipped_duplicate" -> NotificationOutcome(
                    logLevel = "INFO",
                    logMessage = "$displayTitle: notificación omitida (ya fue enviada anteriormente)."
                )
                else -> NotificationOutcome(
                    logLevel = "INFO",
                    logMessage = "$displayTitle: estado de notificación '${result.status}'."
                )
            }
        }
    }
}
