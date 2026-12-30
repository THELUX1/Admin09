package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NebulaApplication
import com.example.data.local.JobStatus
import com.example.data.local.ProcessedFileEntity
import com.example.data.local.UploadJobEntity
import com.example.data.local.WatcherLogEntity
import com.example.data.model.ChapterNumberParser
import com.example.data.model.NebulaConfig
import com.example.data.model.Work
import com.example.data.remote.FirebaseProvider
import com.example.worker.WorkScheduler
import com.example.worker.ZipAndFolderExtractor
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.zip.ZipFile

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NebulaApplication
    private val settings = app.settingsStore
    private val db = app.database
    private val firestoreRepo = app.firestoreRepo
    private val telegramClient = app.telegramClient
    private val groqClient = app.groqClient

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    val uploadJobs: StateFlow<List<UploadJobEntity>> = db.uploadJobDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watcherLogs: StateFlow<List<WatcherLogEntity>> = db.watcherLogDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    private var attachedAuth: FirebaseAuth? = null

    init {
        viewModelScope.launch {
            settings.configFlow.collect { config ->
                _uiState.update { it.copy(config = config) }
                attachAuthListener(config)
                if (!config.isFirebaseConfigured) {
                    _uiState.update {
                        it.copy(isAuthChecking = false, isAuthenticated = false)
                    }
                }
            }
        }
        viewModelScope.launch {
            settings.lastScanTimestampFlow.collect { ts ->
                _uiState.update { it.copy(lastScanTimestamp = ts) }
            }
        }
    }

    private fun attachAuthListener(config: NebulaConfig) {
        val auth = FirebaseProvider.getAuth(app, config) ?: return
        if (attachedAuth === auth) return

        authStateListener?.let { listener -> attachedAuth?.removeAuthStateListener(listener) }
        attachedAuth = auth

        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            if (user != null) {
                val allowedUid = _uiState.value.config.adminUid.trim()
                if (allowedUid.isNotBlank() && user.uid != allowedUid) {
                    firebaseAuth.signOut()
                    _uiState.update {
                        it.copy(
                            isAuthenticated = false,
                            isAuthChecking = false,
                            authError = "No tienes permisos de administrador (UID no autorizado)."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isAuthenticated = true,
                            isAuthChecking = false,
                            adminEmail = user.email.orEmpty(),
                            authError = ""
                        )
                    }
                    refreshWorks()
                    refreshShopItems()
                }
            } else {
                _uiState.update {
                    it.copy(isAuthenticated = false, isAuthChecking = false, adminEmail = "")
                }
            }
        }
        authStateListener = listener
        auth.addAuthStateListener(listener)
    }

    fun signIn(email: String, password: String) {
        val config = _uiState.value.config
        if (!config.isFirebaseConfigured) {
            _uiState.update {
                it.copy(authError = "Configura la API Key de Firebase primero.", showFirebaseSetupOnLogin = true)
            }
            return
        }
        if (email.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(authError = "Introduce correo y contraseña.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSigningIn = true, authError = "") }
            try {
                val auth = FirebaseProvider.getAuth(app, config)
                    ?: throw IllegalStateException("Firebase no inicializado.")
                val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
                val uid = result.user?.uid.orEmpty()
                if (config.adminUid.isNotBlank() && uid != config.adminUid.trim()) {
                    auth.signOut()
                    _uiState.update {
                        it.copy(isSigningIn = false, authError = "No tienes permisos de administrador.")
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isSigningIn = false,
                        isAuthenticated = true,
                        adminEmail = result.user?.email.orEmpty(),
                        authError = ""
                    )
                }
                refreshWorks()
                refreshShopItems()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSigningIn = false,
                        authError = "Error: ${e.localizedMessage ?: "Credenciales incorrectas"}"
                    )
                }
            }
        }
    }

    fun signOut() {
        attachedAuth?.signOut()
        _uiState.update {
            it.copy(
                isAuthenticated = false,
                adminEmail = "",
                isEditingWork = false,
                activeTab = AdminTab.DASHBOARD
            )
        }
    }

    fun toggleFirebaseSetupOnLogin(show: Boolean) {
        _uiState.update { it.copy(showFirebaseSetupOnLogin = show) }
    }

    fun selectTab(tab: AdminTab) {
        _uiState.update { it.copy(activeTab = tab, isEditingWork = false) }
        if (tab == AdminTab.WORKS || tab == AdminTab.DASHBOARD) refreshWorks()
        if (tab == AdminTab.SHOP) refreshShopItems()
    }

    fun clearToast() = _uiState.update { it.copy(toast = null) }

    fun showToast(text: String, tone: MessageTone = MessageTone.INFO) {
        _uiState.update { it.copy(toast = ToastMessage(text = text, tone = tone)) }
    }

    // ==================== WORKS ====================

    fun updateSearchQuery(query: String) = _uiState.update { it.copy(searchQuery = query) }
    fun selectWorkFilter(filter: String) = _uiState.update { it.copy(selectedWorkFilter = filter) }

    fun refreshWorks() {
        val config = _uiState.value.config
        if (!config.isFirebaseConfigured) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingWorks = true) }
            try {
                val list = firestoreRepo.fetchWorks(config)
                _uiState.update { it.copy(works = list, isLoadingWorks = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoadingWorks = false) }
                showToast("Error cargando obras: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun openNewWorkEditor() {
        _uiState.update {
            it.copy(isEditingWork = true, workEditor = WorkEditorState())
        }
    }

    fun openWorkEditor(work: Work) {
        _uiState.update {
            it.copy(
                isEditingWork = true,
                workEditor = WorkEditorState(
                    workId = work.id,
                    title = work.title,
                    type = work.type,
                    status = work.status,
                    author = work.author,
                    artist = work.artist,
                    synopsis = work.synopsis,
                    genres = work.genres.joinToString(", "),
                    altTitles = work.altTitles.joinToString(", "),
                    year = work.year?.toString().orEmpty(),
                    demographic = work.demographic,
                    tags = work.tags.joinToString(", "),
                    rating = if (work.rating > 0.0) work.rating.toString() else "",
                    featured = work.featured,
                    maintenanceNotice = work.maintenanceNotice,
                    cover = work.cover,
                    banner = work.banner
                )
            )
        }
        loadChapters(work.id)
    }

    fun closeWorkEditor() {
        _uiState.update { it.copy(isEditingWork = false) }
        refreshWorks()
    }

    fun updateWorkEditor(transform: (WorkEditorState) -> WorkEditorState) {
        _uiState.update { it.copy(workEditor = transform(it.workEditor)) }
    }

    fun autoFillWorkWithGroq() {
        val state = _uiState.value
        val title = state.workEditor.title.trim()
        if (title.isBlank()) {
            showToast("Escribe el título de la obra primero.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            updateWorkEditor { it.copy(isAutoFilling = true) }
            val result = groqClient.autoFillWork(state.config.groqApiKey, title)
            result.onSuccess { s ->
                updateWorkEditor {
                    it.copy(
                        isAutoFilling = false,
                        title = s.title.ifBlank { it.title },
                        type = s.type.ifBlank { it.type },
                        status = s.status.ifBlank { it.status },
                        author = s.author,
                        artist = s.artist,
                        synopsis = s.synopsis.ifBlank { it.synopsis },
                        genres = if (s.genres.isNotEmpty()) s.genres.joinToString(", ") else it.genres,
                        altTitles = if (s.altTitles.isNotEmpty()) s.altTitles.joinToString(", ") else it.altTitles,
                        tags = if (s.tags.isNotEmpty()) s.tags.joinToString(", ") else it.tags,
                        year = s.year?.toString() ?: it.year,
                        demographic = s.demographic.ifBlank { it.demographic }
                    )
                }
                showToast("¡Datos autocompletados con Groq!", MessageTone.SUCCESS)
            }.onFailure { err ->
                updateWorkEditor { it.copy(isAutoFilling = false) }
                showToast(err.message ?: "Error al consultar Groq.", MessageTone.ERROR)
            }
        }
    }

    fun uploadWorkImage(uri: Uri, isBanner: Boolean) {
        val config = _uiState.value.config
        if (!config.isTelegramConfigured) {
            showToast("Configura tu Bot Token y Chat ID en Ajustes.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            updateWorkEditor {
                if (isBanner) it.copy(isUploadingBanner = true) else it.copy(isUploadingCover = true)
            }
            try {
                val (fileName, mime, bytes) = withContext(Dispatchers.IO) {
                    val docFile = DocumentFile.fromSingleUri(app, uri)
                    val resolvedName = docFile?.name ?: if (isBanner) "banner.jpg" else "cover.jpg"
                    val resolvedMime = app.contentResolver.getType(uri) ?: ZipAndFolderExtractor.mimeTypeFor(resolvedName)
                    val resolvedBytes = ZipAndFolderExtractor.readUriBytes(app, uri)
                    Triple(resolvedName, resolvedMime, resolvedBytes)
                }
                val res = telegramClient.uploadImage(
                    botToken = config.telegramBotToken,
                    chatId = config.telegramChatId,
                    bytes = bytes,
                    fileName = fileName,
                    mimeType = mime
                )
                updateWorkEditor {
                    if (isBanner) it.copy(banner = res.fileId, isUploadingBanner = false)
                    else it.copy(cover = res.fileId, isUploadingCover = false)
                }
                firestoreRepo.invalidateClientCache(config)
                showToast(if (isBanner) "Banner subido a Telegram." else "Portada subida a Telegram.", MessageTone.SUCCESS)
            } catch (e: Exception) {
                updateWorkEditor {
                    if (isBanner) it.copy(isUploadingBanner = false) else it.copy(isUploadingCover = false)
                }
                showToast("Error subiendo imagen: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun saveWork() {
        val state = _uiState.value
        val ed = state.workEditor
        if (ed.title.isBlank()) {
            showToast("El título es obligatorio.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            updateWorkEditor { it.copy(isSaving = true) }
            try {
                val work = Work(
                    id = ed.workId,
                    title = ed.title.trim(),
                    type = ed.type,
                    status = ed.status,
                    author = ed.author.trim(),
                    artist = ed.artist.trim(),
                    synopsis = ed.synopsis.trim(),
                    genres = ed.genres.split(",").map { it.trim() }.filter { it.isNotBlank() },
                    altTitles = ed.altTitles.split(",").map { it.trim() }.filter { it.isNotBlank() },
                    year = ed.year.trim().toIntOrNull(),
                    demographic = ed.demographic,
                    tags = ed.tags.split(",").map { it.trim() }.filter { it.isNotBlank() },
                    rating = ed.rating.trim().replace(",", ".").toDoubleOrNull() ?: 0.0,
                    featured = ed.featured,
                    cover = ed.cover.trim(),
                    banner = ed.banner.trim(),
                    maintenanceNotice = ed.maintenanceNotice.trim()
                )
                val savedId = firestoreRepo.saveWork(state.config, work)
                updateWorkEditor { it.copy(workId = savedId, isSaving = false) }
                showToast(
                    if (ed.workId.isBlank()) "Obra creada correctamente." else "Obra actualizada.",
                    MessageTone.SUCCESS
                )
                refreshWorks()
                loadChapters(savedId)
            } catch (e: Exception) {
                updateWorkEditor { it.copy(isSaving = false) }
                showToast("Error guardando obra: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun deleteWork(workId: String) {
        viewModelScope.launch {
            try {
                val tgResult = firestoreRepo.deleteWork(_uiState.value.config, workId, telegramClient)
                val extra = if (tgResult.failed > 0) " (${tgResult.failed} mensajes TG >48h no borrados)" else ""
                showToast("Obra eliminada.$extra", MessageTone.SUCCESS)
                if (_uiState.value.workEditor.workId == workId) closeWorkEditor()
                refreshWorks()
            } catch (e: Exception) {
                showToast("Error eliminando obra: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    // ==================== CHAPTERS ====================

    fun loadChapters(workId: String) {
        if (workId.isBlank()) return
        viewModelScope.launch {
            updateWorkEditor { it.copy(isLoadingChapters = true) }
            try {
                val list = firestoreRepo.fetchChapters(_uiState.value.config, workId)
                updateWorkEditor { it.copy(chapters = list, isLoadingChapters = false) }
            } catch (e: Exception) {
                updateWorkEditor { it.copy(isLoadingChapters = false) }
                showToast("Error cargando capítulos: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun createSingleChapter() {
        val workId = _uiState.value.workEditor.workId
        if (workId.isBlank()) {
            showToast("Primero guarda la obra.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            try {
                val created = firestoreRepo.createSingleChapter(_uiState.value.config, workId)
                val chLabel = ChapterNumberParser.formatNumber(created.number)
                showToast("Capítulo $chLabel creado.", MessageTone.SUCCESS)
                loadChapters(workId)
            } catch (e: Exception) {
                showToast("Error creando capítulo: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun createBatchChapters() {
        val workId = _uiState.value.workEditor.workId
        val count = _uiState.value.workEditor.batchChapterCount.toIntOrNull()
        if (workId.isBlank()) {
            showToast("Primero guarda la obra.", MessageTone.ERROR)
            return
        }
        if (count == null || count !in 1..500) {
            showToast("Introduce una cantidad válida (1–500).", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            try {
                firestoreRepo.createBatchChapters(_uiState.value.config, workId, count)
                updateWorkEditor { it.copy(batchChapterCount = "") }
                showToast("Se crearon $count capítulos.", MessageTone.SUCCESS)
                loadChapters(workId)
            } catch (e: Exception) {
                showToast("Error creando lote: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun updateChapterMeta(chapterId: String, newNumber: Double, newTitle: String) {
        val workId = _uiState.value.workEditor.workId
        if (workId.isBlank()) return
        if (newNumber < 0.0) {
            showToast("El número de capítulo debe ser 0 o mayor.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            try {
                firestoreRepo.updateChapterMeta(_uiState.value.config, workId, chapterId, newNumber, newTitle)
                showToast("Capítulo actualizado a Cap. ${ChapterNumberParser.formatNumber(newNumber)}.", MessageTone.SUCCESS)
                loadChapters(workId)
            } catch (e: Exception) {
                showToast("Error actualizando capítulo: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun renumberChapters(updates: List<Pair<String, Double>>) {
        val workId = _uiState.value.workEditor.workId
        if (workId.isBlank() || updates.isEmpty()) return
        if (updates.any { it.second < 0.0 }) {
            showToast("Ningún capítulo puede quedar con número negativo.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            try {
                updateWorkEditor { it.copy(isLoadingChapters = true) }
                firestoreRepo.renumberChapters(_uiState.value.config, workId, updates)
                showToast("Se renumeraron ${updates.size} capítulo(s).", MessageTone.SUCCESS)
                loadChapters(workId)
            } catch (e: Exception) {
                updateWorkEditor { it.copy(isLoadingChapters = false) }
                showToast("Error renumerando capítulos: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun deleteChapter(chapterId: String) {
        val workId = _uiState.value.workEditor.workId
        if (workId.isBlank()) return
        viewModelScope.launch {
            try {
                val res = firestoreRepo.deleteChapter(_uiState.value.config, workId, chapterId, telegramClient)
                val extra = if (res.failed > 0) " (algunos msg TG >48h)" else ""
                showToast("Capítulo eliminado.$extra", MessageTone.SUCCESS)
                loadChapters(workId)
            } catch (e: Exception) {
                showToast("Error eliminando capítulo: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun deleteAllChapters() {
        val workId = _uiState.value.workEditor.workId
        if (workId.isBlank()) return
        viewModelScope.launch {
            try {
                val res = firestoreRepo.deleteAllChapters(_uiState.value.config, workId, telegramClient)
                val extra = if (res.failed > 0) " (algunos msg TG >48h)" else ""
                showToast("Todos los capítulos eliminados.$extra", MessageTone.SUCCESS)
                loadChapters(workId)
            } catch (e: Exception) {
                showToast("Error borrando capítulos: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun enqueueManualZips(uris: List<Uri>) {
        val ed = _uiState.value.workEditor
        if (ed.workId.isBlank() || uris.isEmpty()) {
            showToast("Guarda la obra antes de importar ZIP/CBZ.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            var queued = 0
            var skipped = 0
            var skippedExisting = 0
            var failed = 0
            var lastError = ""
            showToast("Preparando ${uris.size} archivo(s)...", MessageTone.INFO)

            val config = _uiState.value.config
            withContext(Dispatchers.IO) {
                val existingUploaded = if (config.isFirebaseConfigured) {
                    try {
                        firestoreRepo.fetchUploadedChapterNumbers(config, ed.workId)
                    } catch (_: Exception) {
                        emptySet()
                    }
                } else emptySet()

                val candidates = mutableListOf<Triple<Uri, String, Double>>()
                for (uri in uris) {
                    try {
                        val docFile = DocumentFile.fromSingleUri(app, uri)
                        val name = docFile?.name ?: uri.lastPathSegment ?: "capitulo.cbz"
                        val chapterNum = ChapterNumberParser.extract(name)
                        if (chapterNum == null) {
                            skipped++
                            continue
                        }
                        if (existingUploaded.any { kotlin.math.abs(it - chapterNum) < 0.0001 }) {
                            skippedExisting++
                            continue
                        }
                        candidates.add(Triple(uri, name, chapterNum))
                    } catch (e: Exception) {
                        failed++
                        lastError = e.message ?: "Error leyendo archivo"
                    }
                }

                // Orden numérico estricto: 0, 1, 2, ..., 9, 10, 11 (nunca 1, 10, 2)
                candidates.sortWith { a, b ->
                    val numCmp = a.third.compareTo(b.third)
                    if (numCmp != 0) numCmp else ChapterNumberParser.naturalCompare(a.second, b.second)
                }

                for ((uri, name, chapterNum) in candidates) {
                    try {
                        val localFile = ZipAndFolderExtractor.copyArchiveToLocalQueue(app, uri, name)
                        val pageCount = ZipFile(localFile).use {
                            ZipAndFolderExtractor.listPagesFromZipFile(it).size
                        }
                        if (pageCount == 0) {
                            localFile.delete()
                            failed++
                            lastError = "\"$name\" no contiene imágenes válidas."
                            continue
                        }
                        val sourceKey = "manual|$uri|${System.currentTimeMillis()}"
                        db.uploadJobDao().insert(
                            UploadJobEntity(
                                sourceKey = sourceKey,
                                sourceUri = Uri.fromFile(localFile).toString(),
                                sourceName = name,
                                workId = ed.workId,
                                workTitle = ed.title,
                                chapterNumber = chapterNum,
                                status = JobStatus.QUEUED,
                                totalPages = pageCount
                            )
                        )
                        queued++
                    } catch (e: Exception) {
                        failed++
                        lastError = e.message ?: "Error leyendo archivo"
                    }
                }
            }

            if (queued > 0) {
                WorkScheduler.enqueueUploadNow(app, config.wifiOnlyUploads)
                val extras = buildList {
                    if (skippedExisting > 0) add("$skippedExisting ya existentes omitidos")
                    if (skipped > 0) add("$skipped sin número")
                    if (failed > 0) add("$failed con error")
                }
                val suffix = if (extras.isNotEmpty()) " (${extras.joinToString(", ")})" else ""
                showToast("$queued capítulo(s) añadido(s) a la cola.$suffix", MessageTone.SUCCESS)
            } else if (skippedExisting > 0 && failed == 0 && skipped == 0) {
                showToast("Omitidos: los $skippedExisting capítulo(s) ya existen en Nébula.", MessageTone.INFO)
            } else if (failed > 0) {
                showToast("Error al importar: $lastError", MessageTone.ERROR)
            } else {
                showToast("No se detectó número de capítulo en los archivos.", MessageTone.ERROR)
            }
        }
    }

    fun enqueueZipForChapter(uri: Uri, chapterId: String, chapterNumber: Double) {
        val ed = _uiState.value.workEditor
        if (ed.workId.isBlank()) return
        viewModelScope.launch {
            try {
                val (name, localFile, pageCount) = withContext(Dispatchers.IO) {
                    val docFile = DocumentFile.fromSingleUri(app, uri)
                    val resolvedName = docFile?.name ?: "cap_${ChapterNumberParser.formatNumber(chapterNumber)}.cbz"
                    val copied = ZipAndFolderExtractor.copyArchiveToLocalQueue(app, uri, resolvedName)
                    val count = ZipFile(copied).use {
                        ZipAndFolderExtractor.listPagesFromZipFile(it).size
                    }
                    Triple(resolvedName, copied, count)
                }
                if (pageCount == 0) {
                    localFile.delete()
                    showToast("El archivo \"$name\" no contiene imágenes válidas.", MessageTone.ERROR)
                    return@launch
                }
                db.uploadJobDao().insert(
                    UploadJobEntity(
                        sourceKey = "manual|$uri|${System.currentTimeMillis()}",
                        sourceUri = Uri.fromFile(localFile).toString(),
                        sourceName = name,
                        workId = ed.workId,
                        workTitle = ed.title,
                        chapterId = chapterId,
                        chapterNumber = chapterNumber,
                        status = JobStatus.QUEUED,
                        totalPages = pageCount
                    )
                )
                WorkScheduler.enqueueUploadNow(app, _uiState.value.config.wifiOnlyUploads)
                showToast("Cap. ${ChapterNumberParser.formatNumber(chapterNumber)} encolado para subir.", MessageTone.SUCCESS)
            } catch (e: Exception) {
                showToast("Error al importar archivo: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    // ==================== WATCHER & QUEUE ====================

    fun onWatchedFolderSelected(uri: Uri) {
        try {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: Exception) {
            showToast("No se pudo persistir el permiso: ${e.message}", MessageTone.ERROR)
            return
        }
        val doc = DocumentFile.fromTreeUri(app, uri)
        val displayName = doc?.name ?: uri.lastPathSegment ?: "Carpeta seleccionada"
        viewModelScope.launch {
            settings.setWatchedFolder(uri.toString(), displayName)
            db.watcherLogDao().insert(
                WatcherLogEntity(
                    level = "SUCCESS",
                    tag = "Config",
                    message = "Carpeta vigilada establecida: $displayName"
                )
            )
            showToast("Carpeta vigilada: $displayName", MessageTone.SUCCESS)
            if (_uiState.value.config.watcherEnabled) {
                WorkScheduler.syncWatcherSchedule(app, true, _uiState.value.config.scanIntervalMinutes)
                WorkScheduler.scanNow(app)
            }
        }
    }

    fun clearWatchedFolder() {
        viewModelScope.launch {
            settings.clearWatchedFolder()
            WorkScheduler.syncWatcherSchedule(app, false, 15)
            showToast("Vigilancia desactivada y carpeta liberada.", MessageTone.INFO)
        }
    }

    fun toggleWatcher(enabled: Boolean) {
        val config = _uiState.value.config
        if (enabled && config.watchedFolderUri.isBlank()) {
            showToast("Primero selecciona una carpeta para vigilar.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            settings.setWatcherEnabled(enabled)
            WorkScheduler.syncWatcherSchedule(app, enabled, config.scanIntervalMinutes)
            db.watcherLogDao().insert(
                WatcherLogEntity(
                    level = "INFO",
                    tag = "Watcher",
                    message = if (enabled) "Vigilancia activada (cada ${config.scanIntervalMinutes} min)." else "Vigilancia pausada por el usuario."
                )
            )
            if (enabled) {
                WorkScheduler.scanNow(app)
                showToast("Vigilancia automática activada.", MessageTone.SUCCESS)
            } else {
                showToast("Vigilancia automática desactivada.", MessageTone.INFO)
            }
        }
    }

    fun setScanInterval(minutes: Int) {
        viewModelScope.launch {
            settings.setScanIntervalMinutes(minutes)
            if (_uiState.value.config.watcherEnabled) {
                WorkScheduler.syncWatcherSchedule(app, true, minutes)
            }
            showToast("Intervalo actualizado: cada $minutes min.", MessageTone.INFO)
        }
    }

    fun setForceDocsUnder30(enabled: Boolean) {
        viewModelScope.launch { settings.setForceDocumentsUnder30(enabled) }
    }

    fun setWifiOnlyUploads(enabled: Boolean) {
        viewModelScope.launch { settings.setWifiOnlyUploads(enabled) }
    }

    fun triggerManualScan() {
        if (_uiState.value.config.watchedFolderUri.isBlank()) {
            showToast("Selecciona primero una carpeta para vigilar.", MessageTone.ERROR)
            return
        }
        WorkScheduler.scanNow(app)
        showToast("Escaneando carpeta en segundo plano...", MessageTone.INFO)
    }

    fun assignJobToWork(jobId: Long, work: Work, chapterNumber: Double) {
        viewModelScope.launch {
            val job = db.uploadJobDao().getById(jobId) ?: return@launch
            db.uploadJobDao().update(
                job.copy(
                    workId = work.id,
                    workTitle = work.title,
                    chapterNumber = chapterNumber,
                    status = JobStatus.QUEUED,
                    errorMessage = "",
                    updatedAt = System.currentTimeMillis()
                )
            )
            WorkScheduler.enqueueUploadNow(app, _uiState.value.config.wifiOnlyUploads)
            showToast("Asignado a ${work.title} Cap. ${ChapterNumberParser.formatNumber(chapterNumber)}", MessageTone.SUCCESS)
        }
    }

    fun retryJob(jobId: Long) {
        viewModelScope.launch {
            val job = db.uploadJobDao().getById(jobId) ?: return@launch
            db.uploadJobDao().update(
                job.copy(
                    status = JobStatus.QUEUED,
                    retryCount = 0,
                    errorMessage = "",
                    updatedAt = System.currentTimeMillis()
                )
            )
            WorkScheduler.enqueueUploadNow(app, _uiState.value.config.wifiOnlyUploads)
            showToast("Reintentando subida...", MessageTone.INFO)
        }
    }

    fun cancelJob(jobId: Long) {
        viewModelScope.launch {
            val job = db.uploadJobDao().getById(jobId)
            db.uploadJobDao().updateStatus(jobId, JobStatus.CANCELLED, "Cancelado por el usuario")
            withContext(Dispatchers.IO) {
                com.example.worker.UploadCheckpointStore.delete(app, jobId)
                if (job != null) {
                    ZipAndFolderExtractor.deleteLocalQueueFile(job.sourceUri)
                }
            }
            showToast("Tarea cancelada.", MessageTone.INFO)
        }
    }

    fun deleteJob(jobId: Long) {
        viewModelScope.launch {
            val job = db.uploadJobDao().getById(jobId)
            db.uploadJobDao().deleteById(jobId)
            withContext(Dispatchers.IO) {
                com.example.worker.UploadCheckpointStore.delete(app, jobId)
                if (job != null) {
                    ZipAndFolderExtractor.deleteLocalQueueFile(job.sourceUri)
                }
            }
        }
    }

    fun clearCompletedJobs() {
        viewModelScope.launch {
            db.uploadJobDao().clearCompleted()
            showToast("Historial completado limpiado.", MessageTone.INFO)
        }
    }

    fun resetProcessedFilesCache() {
        viewModelScope.launch {
            db.processedFileDao().clearAll()
            showToast("Registro de archivos detectados reiniciado.", MessageTone.INFO)
        }
    }

    fun clearWatcherLogs() {
        viewModelScope.launch {
            db.watcherLogDao().clearAll()
        }
    }

    // ==================== SHOP ====================

    fun refreshShopItems() {
        val config = _uiState.value.config
        if (!config.isFirebaseConfigured) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingShop = true) }
            try {
                val items = firestoreRepo.fetchShopItems(config)
                _uiState.update { it.copy(shopItems = items, isLoadingShop = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoadingShop = false) }
                showToast("Error cargando tienda: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun updateShopEditor(transform: (ShopEditorState) -> ShopEditorState) {
        _uiState.update { it.copy(shopEditor = transform(it.shopEditor)) }
    }

    fun uploadShopAsset(uri: Uri) {
        val config = _uiState.value.config
        if (!config.isTelegramConfigured) {
            showToast("Configura tu Bot Token y Chat ID en Ajustes.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            updateShopEditor { it.copy(isUploadingAsset = true) }
            try {
                val (name, mime, bytes) = withContext(Dispatchers.IO) {
                    val docFile = DocumentFile.fromSingleUri(app, uri)
                    val resolvedName = docFile?.name ?: "avatar.png"
                    val resolvedMime = app.contentResolver.getType(uri) ?: ZipAndFolderExtractor.mimeTypeFor(resolvedName)
                    val resolvedBytes = ZipAndFolderExtractor.readUriBytes(app, uri)
                    Triple(resolvedName, resolvedMime, resolvedBytes)
                }
                val res = telegramClient.uploadImage(
                    botToken = config.telegramBotToken,
                    chatId = config.telegramChatId,
                    bytes = bytes,
                    fileName = name,
                    mimeType = mime
                )
                updateShopEditor { it.copy(uploadedFileId = res.fileId, isUploadingAsset = false) }
                showToast("Imagen subida a Telegram.", MessageTone.SUCCESS)
            } catch (e: Exception) {
                updateShopEditor { it.copy(isUploadingAsset = false) }
                showToast("Error subiendo imagen: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun saveShopItem() {
        val ed = _uiState.value.shopEditor
        if (ed.name.isBlank()) {
            showToast("El nombre del ítem es obligatorio.", MessageTone.ERROR)
            return
        }
        if (ed.type == "avatar" && ed.uploadedFileId.isBlank()) {
            showToast("Sube una imagen para el avatar.", MessageTone.ERROR)
            return
        }
        viewModelScope.launch {
            updateShopEditor { it.copy(isSaving = true) }
            try {
                firestoreRepo.addShopItem(
                    config = _uiState.value.config,
                    name = ed.name,
                    type = ed.type,
                    rarity = ed.rarity,
                    price = ed.price.toIntOrNull() ?: 500,
                    chance = ed.chance.toIntOrNull() ?: 5,
                    uploadedFileId = ed.uploadedFileId.takeIf { ed.type == "avatar" }
                )
                _uiState.update { it.copy(shopEditor = ShopEditorState()) }
                showToast("¡Ítem añadido al cofre!", MessageTone.SUCCESS)
                refreshShopItems()
            } catch (e: Exception) {
                updateShopEditor { it.copy(isSaving = false) }
                showToast("Error guardando ítem: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    fun deleteShopItem(itemId: String) {
        viewModelScope.launch {
            try {
                firestoreRepo.deleteShopItem(_uiState.value.config, itemId)
                showToast("Ítem eliminado.", MessageTone.SUCCESS)
                refreshShopItems()
            } catch (e: Exception) {
                showToast("Error eliminando ítem: ${e.message}", MessageTone.ERROR)
            }
        }
    }

    // ==================== SETTINGS ====================

    fun saveCredentials(
        firebaseApiKey: String,
        firebaseAuthDomain: String,
        firebaseProjectId: String,
        firebaseStorageBucket: String,
        firebaseMessagingSenderId: String,
        firebaseAppId: String,
        adminUid: String,
        workerUrl: String,
        notificationsWorkerUrl: String,
        telegramBotToken: String,
        telegramChatId: String,
        groqApiKey: String
    ) {
        viewModelScope.launch {
            settings.saveCredentials(
                firebaseApiKey = firebaseApiKey,
                firebaseAuthDomain = firebaseAuthDomain,
                firebaseProjectId = firebaseProjectId,
                firebaseStorageBucket = firebaseStorageBucket,
                firebaseMessagingSenderId = firebaseMessagingSenderId,
                firebaseAppId = firebaseAppId,
                adminUid = adminUid,
                workerUrl = workerUrl,
                notificationsWorkerUrl = notificationsWorkerUrl,
                telegramBotToken = telegramBotToken,
                telegramChatId = telegramChatId,
                groqApiKey = groqApiKey
            )
            _uiState.update { it.copy(showFirebaseSetupOnLogin = false, authError = "") }
            showToast("Configuración guardada en el dispositivo.", MessageTone.SUCCESS)
        }
    }

    fun testNotificationsWorker(workerUrl: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingNotificationsWorker = true,
                    notificationsWorkerStatusMessage = "Verificando Worker de notificaciones..."
                )
            }
            try {
                val health = app.notificationsClient.checkWorkerHealth(workerUrl)
                val details = listOfNotNull(
                    health.service.takeIf { it.isNotBlank() },
                    health.mode.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                val suffix = if (details.isNotBlank()) " ($details)" else ""
                _uiState.update {
                    it.copy(
                        isTestingNotificationsWorker = false,
                        notificationsWorkerStatusMessage = "✅ Worker operativo$suffix"
                    )
                }
            } catch (err: Exception) {
                _uiState.update {
                    it.copy(
                        isTestingNotificationsWorker = false,
                        notificationsWorkerStatusMessage = "❌ ${err.message ?: "No se pudo conectar"}"
                    )
                }
            }
        }
    }

    fun testTelegramConnection(botToken: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingTelegram = true, telegramStatusMessage = "Verificando bot...") }
            val result = telegramClient.testConnection(botToken)
            result.onSuccess { username ->
                _uiState.update {
                    it.copy(
                        isTestingTelegram = false,
                        telegramStatusMessage = "✅ Bot conectado: $username"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isTestingTelegram = false,
                        telegramStatusMessage = "❌ ${err.message}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        authStateListener?.let { attachedAuth?.removeAuthStateListener(it) }
    }
}
