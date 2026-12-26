package com.example.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.NebulaApplication
import com.example.data.local.JobStatus
import com.example.data.local.NebulaDatabase
import com.example.data.local.ProcessedFileEntity
import com.example.data.local.UploadJobEntity
import com.example.data.local.WatcherLogEntity
import com.example.data.model.ChapterNumberParser
import com.example.data.model.TitleMatcher
import com.example.data.model.Work

/**
 * Worker de WorkManager que escanea recursivamente la carpeta SAF configurada
 * (persistente entre reinicios) y encola automáticamente capítulos nuevos en Room.
 *
 * Estructuras soportadas dentro de la carpeta raíz vigilada:
 * 1) <Raíz>/<Fuente>/<Nombre de la Obra>/capitulo1.cbz (o .zip)
 *    Ej: Downloads/tmo/El Último Jugador del Apocalipsis/cap1.cbz
 * 2) <Raíz>/<Fuente>/<Nombre de la Obra>/Cap 1/001.jpg, 002.jpg...
 * 3) <Raíz>/<Nombre de la Obra>/Cap 1.cbz (sin subcarpeta de fuente)
 * 4) <Raíz>/<Fuente>/<Nombre de la Obra> - Cap 1.cbz (archivo con nombre de obra)
 */
class FolderWatchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private var newlyQueued = 0
    private var newlyUnmatched = 0
    private var newlySkippedExisting = 0
    private val uploadedChaptersCache = mutableMapOf<String, Set<Double>>()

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

        newlyQueued = 0
        newlyUnmatched = 0
        newlySkippedExisting = 0
        uploadedChaptersCache.clear()

        scanDirectory(
            db = db,
            app = app,
            config = config,
            dir = rootDir,
            ancestors = emptyList(),
            works = works,
            depth = 0
        )

        settings.setLastScanTimestamp(System.currentTimeMillis())

        when {
            newlyQueued > 0 -> {
                val skippedSuffix = if (newlySkippedExisting > 0) ", $newlySkippedExisting ya existentes omitidos" else ""
                log(db, "SUCCESS", "Watcher", "Escaneo completado: $newlyQueued capítulo(s) en cola, $newlyUnmatched sin asignar$skippedSuffix.")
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
            newlySkippedExisting > 0 -> {
                log(db, "INFO", "Watcher", "Escaneo completado: $newlySkippedExisting capítulo(s) omitidos porque ya existen en Nébula.")
            }
            isManual -> {
                log(db, "INFO", "Watcher", "Escaneo manual completado: sin archivos nuevos.")
            }
        }

        db.watcherLogDao().trimOldLogs()
        return Result.success()
    }

    /**
     * Recorre recursivamente hasta MAX_DEPTH niveles para soportar:
     * Downloads / <fuente> / <obra> / capitulo1.cbz
     * Downloads / <fuente> / <obra> / Cap 1 / 001.jpg ...
     * Downloads / <obra> / capitulo1.cbz
     */
    private suspend fun scanDirectory(
        db: NebulaDatabase,
        app: NebulaApplication,
        config: com.example.data.model.NebulaConfig,
        dir: DocumentFile,
        ancestors: List<String>,
        works: List<Work>,
        depth: Int
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        val children = try {
            dir.listFiles().sortedWith { a, b ->
                val nameA = a.name.orEmpty()
                val nameB = b.name.orEmpty()
                val numA = ChapterNumberParser.extract(nameA)
                val numB = ChapterNumberParser.extract(nameB)
                when {
                    numA != null && numB != null && numA != numB -> numA.compareTo(numB)
                    numA != null && numB == null -> -1
                    numA == null && numB != null -> 1
                    else -> ChapterNumberParser.naturalCompare(nameA, nameB)
                }
            }
        } catch (_: Exception) {
            return
        }

        for (child in children) {
            val childName = child.name ?: continue
            if (childName.startsWith(".") || childName.startsWith("__")) continue

            if (child.isFile && ZipAndFolderExtractor.isArchiveFile(childName)) {
                val (matchedWork, matchedFolder) = resolveWorkFromAncestorsOrFile(ancestors, childName, works)
                val chapterNum = if (matchedFolder == null && matchedWork != null) {
                    extractChapterAfterWork(childName, matchedWork.title)
                } else {
                    ChapterNumberParser.extract(childName)
                }
                val displayFolder = ancestors.joinToString(" / ")
                val result = handleCandidate(
                    db = db,
                    app = app,
                    config = config,
                    uri = child.uri,
                    fileName = childName,
                    fileSize = child.length(),
                    lastModified = child.lastModified(),
                    workFolderName = displayFolder,
                    isFolderSource = false,
                    matchedWorkId = matchedWork?.id.orEmpty(),
                    matchedWorkTitle = matchedWork?.title.orEmpty(),
                    chapterNumber = chapterNum
                )
                if (result == CandidateOutcome.QUEUED) newlyQueued++
                if (result == CandidateOutcome.UNMATCHED) newlyUnmatched++
                if (result == CandidateOutcome.SKIPPED_EXISTING) newlySkippedExisting++
            } else if (child.isDirectory) {
                val subItems = try {
                    child.listFiles()
                } catch (_: Exception) {
                    emptyArray()
                }
                val imageCount = subItems.count { it.isFile && ZipAndFolderExtractor.isImageFile(it.name) }
                val hasSubDirs = subItems.any { it.isDirectory && !(it.name.orEmpty().startsWith(".") || it.name.orEmpty().startsWith("__")) }
                val hasArchives = subItems.any { it.isFile && ZipAndFolderExtractor.isArchiveFile(it.name) }

                // Si esta carpeta contiene imágenes directamente y no es una carpeta de fuente/obra con subcarpetas de capítulos
                if (imageCount > 0 && !hasArchives && !hasSubDirs) {
                    val (matchedWork, _) = resolveWorkFromAncestorsOrFile(ancestors, childName, works)
                    val displayFolder = ancestors.joinToString(" / ")
                    val result = handleCandidate(
                        db = db,
                        app = app,
                        config = config,
                        uri = child.uri,
                        fileName = childName,
                        fileSize = imageCount.toLong(),
                        lastModified = child.lastModified(),
                        workFolderName = displayFolder,
                        isFolderSource = true,
                        matchedWorkId = matchedWork?.id.orEmpty(),
                        matchedWorkTitle = matchedWork?.title.orEmpty(),
                        chapterNumber = ChapterNumberParser.extract(childName),
                        knownPageCount = imageCount
                    )
                    if (result == CandidateOutcome.QUEUED) newlyQueued++
                    if (result == CandidateOutcome.UNMATCHED) newlyUnmatched++
                    if (result == CandidateOutcome.SKIPPED_EXISTING) newlySkippedExisting++
                } else {
                    // Seguir bajando: puede ser carpeta de fuente (tmo, etc.) o carpeta de obra
                    scanDirectory(
                        db = db,
                        app = app,
                        config = config,
                        dir = child,
                        ancestors = ancestors + childName,
                        works = works,
                        depth = depth + 1
                    )
                }
            }
        }
    }

    /**
     * Busca la obra coincidente empezando por la carpeta padre más cercana al archivo
     * (ej: primero "El Último Jugador del Apocalipsis", luego "tmo"), y finalmente
     * en el propio nombre del archivo.
     */
    private fun resolveWorkFromAncestorsOrFile(
        ancestors: List<String>,
        fileName: String,
        works: List<Work>
    ): Pair<Work?, String?> {
        for (folderName in ancestors.asReversed()) {
            val match = TitleMatcher.findBestWorkMatch(folderName, works)
            if (match != null) {
                return match to folderName
            }
        }
        val fileMatch = TitleMatcher.findBestWorkMatch(fileName, works)
        return fileMatch to null
    }

    private fun extractChapterAfterWork(fileName: String, workTitle: String?): Double? {
        if (!workTitle.isNullOrBlank()) {
            val normFile = TitleMatcher.normalize(fileName)
            val normWork = TitleMatcher.normalize(workTitle)
            val idx = normFile.indexOf(normWork)
            if (idx >= 0) {
                val remainder = normFile.substring(idx + normWork.length).trim()
                ChapterNumberParser.extract(remainder)?.let { return it }
            }
        }
        return ChapterNumberParser.extract(fileName)
    }

    private suspend fun handleCandidate(
        db: NebulaDatabase,
        app: NebulaApplication,
        config: com.example.data.model.NebulaConfig,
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

        // Si el capítulo ya existe en Firestore con páginas subidas, omitirlo para no duplicar
        if (matchedWorkId.isNotBlank() && chapterNumber != null && config.isFirebaseConfigured) {
            val existingUploaded = uploadedChaptersCache.getOrPut(matchedWorkId) {
                try {
                    app.firestoreRepo.fetchUploadedChapterNumbers(config, matchedWorkId)
                } catch (_: Exception) {
                    emptySet()
                }
            }
            if (existingUploaded.any { kotlin.math.abs(it - chapterNumber) < 0.0001 }) {
                db.processedFileDao().insert(
                    ProcessedFileEntity(
                        sourceKey = sourceKey,
                        sourceUri = uri.toString(),
                        fileName = fileName,
                        fileSize = fileSize,
                        lastModified = lastModified,
                        jobId = 0,
                        status = "SKIPPED_EXISTS"
                    )
                )
                log(
                    db,
                    "INFO",
                    "Watcher",
                    "Omitido: $matchedWorkTitle — Cap. ${ChapterNumberParser.formatNumber(chapterNumber)} ya existe en Nébula."
                )
                return CandidateOutcome.SKIPPED_EXISTING
            }
        }

        val canAutoQueue = matchedWorkId.isNotBlank() && chapterNumber != null
        val initialStatus = if (canAutoQueue) JobStatus.QUEUED else JobStatus.UNMATCHED
        val errorMsg = when {
            matchedWorkId.isBlank() -> if (workFolderName.isNotBlank()) {
                "Carpeta \"$workFolderName\" no coincide con ninguna obra."
            } else {
                "Obra no reconocida. Asígnala manualmente."
            }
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

        val locationPrefix = if (workFolderName.isNotBlank()) "[$workFolderName] " else ""
        return if (canAutoQueue) {
            log(
                db,
                "INFO",
                "Watcher",
                "Encolado: $matchedWorkTitle — Cap. ${ChapterNumberParser.formatNumber(chapterNumber)} ($locationPrefix$fileName)"
            )
            CandidateOutcome.QUEUED
        } else {
            log(db, "WARN", "Watcher", "Sin asignar: $locationPrefix$fileName ($errorMsg)")
            CandidateOutcome.UNMATCHED
        }
    }

    private suspend fun log(
        db: NebulaDatabase,
        level: String,
        tag: String,
        message: String
    ) {
        db.watcherLogDao().insert(WatcherLogEntity(level = level, tag = tag, message = message))
    }

    private enum class CandidateOutcome { SKIPPED, SKIPPED_EXISTING, QUEUED, UNMATCHED }

    companion object {
        const val KEY_MANUAL_SCAN = "manual_scan"
        private const val MAX_SCAN_DEPTH = 4
    }
}
