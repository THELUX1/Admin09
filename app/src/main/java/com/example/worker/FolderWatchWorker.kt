package com.example.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.NebulaApplication
import com.example.data.local.JobStatus
import com.example.data.local.ProcessedFileEntity
import com.example.data.local.UploadJobEntity
import com.example.data.local.WatcherLogEntity
import com.example.data.model.ChapterNumberParser
import com.example.data.model.TitleMatcher

/**
 * Worker de WorkManager que escanea la carpeta SAF configurada (persistente entre reinicios)
 * y encola automáticamente capítulos nuevos en Room.
 *
 * Estructuras soportadas dentro de la carpeta raíz vigilada:
 * 1) <Raíz>/<Nombre de la Obra>/Capitulo 1.cbz (o .zip)
 * 2) <Raíz>/<Nombre de la Obra>/Capitulo 1/001.jpg, 002.jpg...
 * 3) <Raíz>/<Nombre de la Obra> - Cap 1.cbz (o .zip)
 */
class FolderWatchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as NebulaApplication
        val settings = app.settingsStore
        val db = app.database
        val config = settings.getConfig()

        val isManual = inputData.getBoolean(KEY_MANUAL_SCAN, false)
        if (!config.watcherEnabled && !isManual) {
            return Result.success()
        }

        if (config.watchedFolderUri.isBlank()) {
            log(db, "WARN", "Watcher", "No hay carpeta vigilada configurada.")
            return Result.success()
        }

        val treeUri = Uri.parse(config.watchedFolderUri)
        val hasPersistedPermission = applicationContext.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
        if (!hasPersistedPermission) {
            log(db, "ERROR", "Watcher", "Permiso de carpeta revocado. Vuelve a seleccionarla en Vigilancia.")
            NotificationHelper.notifyWatcher(
                applicationContext,
                "Permiso de carpeta perdido",
                "Abre Nébula Admin → Vigilancia y vuelve a seleccionar la carpeta."
            )
            return Result.failure()
        }

        val rootDir = DocumentFile.fromTreeUri(applicationContext, treeUri)
        if (rootDir == null || !rootDir.exists() || !rootDir.canRead()) {
            log(db, "ERROR", "Watcher", "No se pudo leer la carpeta vigilada.")
            return Result.failure()
        }

        val works = try {
            if (config.isFirebaseConfigured) app.firestoreRepo.fetchWorks(config) else emptyList()
        } catch (e: Exception) {
            log(db, "WARN", "Watcher", "No se pudieron obtener obras de Firestore (${e.message}). Los archivos quedarán pendientes.")
            emptyList()
        }

        var newlyQueued = 0
        var newlyUnmatched = 0

        val topItems = rootDir.listFiles()
        for (item in topItems) {
            val itemName = item.name ?: continue
            if (itemName.startsWith(".") || itemName.startsWith("__")) continue

            if (item.isDirectory) {
                val matchedWork = TitleMatcher.findBestWorkMatch(itemName, works)
                val children = item.listFiles()

                // Caso A: Subcarpeta de obra que contiene archivos .zip/.cbz o subcarpetas de capítulos
                for (child in children) {
                    val childName = child.name ?: continue
                    if (childName.startsWith(".") || childName.startsWith("__")) continue

                    if (child.isFile && ZipAndFolderExtractor.isArchiveFile(childName)) {
                        val result = handleCandidate(
                            db = db,
                            uri = child.uri,
                            fileName = childName,
                            fileSize = child.length(),
                            lastModified = child.lastModified(),
                            workFolderName = itemName,
                            isFolderSource = false,
                            matchedWorkId = matchedWork?.id.orEmpty(),
                            matchedWorkTitle = matchedWork?.title.orEmpty(),
                            chapterNumber = ChapterNumberParser.extract(childName)
                        )
                        if (result == CandidateOutcome.QUEUED) newlyQueued++
                        if (result == CandidateOutcome.UNMATCHED) newlyUnmatched++
                    } else if (child.isDirectory) {
                        val images = child.listFiles().filter { it.isFile && ZipAndFolderExtractor.isImageFile(it.name) }
                        if (images.isNotEmpty()) {
                            val result = handleCandidate(
                                db = db,
                                uri = child.uri,
                                fileName = childName,
                                fileSize = images.size.toLong(),
                                lastModified = child.lastModified(),
                                workFolderName = itemName,
                                isFolderSource = true,
                                matchedWorkId = matchedWork?.id.orEmpty(),
                                matchedWorkTitle = matchedWork?.title.orEmpty(),
                                chapterNumber = ChapterNumberParser.extract(childName),
                                knownPageCount = images.size
                            )
                            if (result == CandidateOutcome.QUEUED) newlyQueued++
                            if (result == CandidateOutcome.UNMATCHED) newlyUnmatched++
                        }
                    }
                }
            } else if (item.isFile && ZipAndFolderExtractor.isArchiveFile(itemName)) {
                // Caso B: Archivo suelto en raíz: "Solo Leveling - Cap 12.cbz"
                val matchedWork = TitleMatcher.findBestWorkMatch(itemName, works)
                val chapterNum = extractChapterAfterWork(itemName, matchedWork?.title)
                val result = handleCandidate(
                    db = db,
                    uri = item.uri,
                    fileName = itemName,
                    fileSize = item.length(),
                    lastModified = item.lastModified(),
                    workFolderName = "",
                    isFolderSource = false,
                    matchedWorkId = matchedWork?.id.orEmpty(),
                    matchedWorkTitle = matchedWork?.title.orEmpty(),
                    chapterNumber = chapterNum
                )
                if (result == CandidateOutcome.QUEUED) newlyQueued++
                if (result == CandidateOutcome.UNMATCHED) newlyUnmatched++
            }
        }

        settings.setLastScanTimestamp(System.currentTimeMillis())

        when {
            newlyQueued > 0 -> {
                log(db, "SUCCESS", "Watcher", "Escaneo completado: $newlyQueued capítulo(s) en cola, $newlyUnmatched sin asignar.")
                NotificationHelper.notifyWatcher(
                    applicationContext,
                    "Nuevos capítulos detectados",
                    "Se encolaron $newlyQueued capítulo(s) para subir a Nébula." +
                        if (newlyUnmatched > 0) " ($newlyUnmatched requieren asignar obra)" else ""
                )
                WorkScheduler.enqueueUploadNow(applicationContext, config.wifiOnlyUploads)
            }
            newlyUnmatched > 0 -> {
                log(db, "WARN", "Watcher", "$newlyUnmatched archivo(s) detectados sin obra coincidente.")
                NotificationHelper.notifyWatcher(
                    applicationContext,
                    "Capítulos sin obra asignada",
                    "Hay $newlyUnmatched archivo(s) nuevos en tu carpeta que requieren asignar obra."
                )
            }
            isManual -> {
                log(db, "INFO", "Watcher", "Escaneo manual completado: sin archivos nuevos.")
            }
        }

        db.watcherLogDao().trimOldLogs()
        return Result.success()
    }

    private fun extractChapterAfterWork(fileName: String, workTitle: String?): Double? {
        if (!workTitle.isNullOrBlank()) {
            val idx = fileName.lowercase().indexOf(workTitle.lowercase())
            if (idx >= 0) {
                val remainder = fileName.substring(idx + workTitle.length)
                ChapterNumberParser.extract(remainder)?.let { return it }
            }
        }
        return ChapterNumberParser.extract(fileName)
    }

    private suspend fun handleCandidate(
        db: com.example.data.local.NebulaDatabase,
        uri: Uri,
        fileName: String,
        fileSize: Long,
        lastModified: Long,
        workFolderName: String,
        isFolderSource: Boolean,
        matchedWorkId: String,
        matchedWorkTitle: String,
        chapterNumber: Double?,
        knownPageCount: Int = 0
    ): CandidateOutcome {
        val sourceKey = "$uri|$fileSize|$lastModified"
        if (db.processedFileDao().existsByKey(sourceKey)) {
            return CandidateOutcome.SKIPPED
        }

        val canAutoQueue = matchedWorkId.isNotBlank() && chapterNumber != null
        val initialStatus = if (canAutoQueue) JobStatus.QUEUED else JobStatus.UNMATCHED
        val errorMsg = when {
            matchedWorkId.isBlank() -> "Obra no reconocida. Asígnala manualmente."
            chapterNumber == null -> "No se detectó el número de capítulo."
            else -> ""
        }

        val jobId = db.uploadJobDao().insert(
            UploadJobEntity(
                sourceKey = sourceKey,
                sourceUri = uri.toString(),
                sourceName = fileName,
                workFolderName = workFolderName,
                isFolderSource = isFolderSource,
                workId = matchedWorkId,
                workTitle = matchedWorkTitle,
                chapterNumber = chapterNumber ?: 0.0,
                status = initialStatus,
                totalPages = knownPageCount,
                errorMessage = errorMsg
            )
        )

        db.processedFileDao().insert(
            ProcessedFileEntity(
                sourceKey = sourceKey,
                sourceUri = uri.toString(),
                fileName = fileName,
                fileSize = fileSize,
                lastModified = lastModified,
                jobId = jobId,
                status = initialStatus
            )
        )

        return if (canAutoQueue) {
            log(
                db,
                "INFO",
                "Watcher",
                "Encolado: $matchedWorkTitle — Cap. ${ChapterNumberParser.formatNumber(chapterNumber)} ($fileName)"
            )
            CandidateOutcome.QUEUED
        } else {
            log(db, "WARN", "Watcher", "Sin asignar: $fileName ($errorMsg)")
            CandidateOutcome.UNMATCHED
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

    private enum class CandidateOutcome { SKIPPED, QUEUED, UNMATCHED }

    companion object {
        const val KEY_MANUAL_SCAN = "manual_scan"
    }
}
