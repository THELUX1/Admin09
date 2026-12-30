package com.example.ui.viewmodel

import com.example.data.model.Chapter
import com.example.data.model.NebulaConfig
import com.example.data.model.ShopItem
import com.example.data.model.Work

enum class AdminTab(val label: String) {
    DASHBOARD("Inicio"),
    WORKS("Obras"),
    WATCHER("Vigilancia"),
    SHOP("Tienda"),
    SETTINGS("Ajustes")
}

data class WorkEditorState(
    val workId: String = "",
    val title: String = "",
    val type: String = "Manga",
    val status: String = "En emisión",
    val author: String = "",
    val artist: String = "",
    val synopsis: String = "",
    val genres: String = "",
    val altTitles: String = "",
    val year: String = "",
    val demographic: String = "",
    val tags: String = "",
    val rating: String = "",
    val featured: Boolean = false,
    val maintenanceNotice: String = "",
    val cover: String = "",
    val banner: String = "",
    val isSaving: Boolean = false,
    val isAutoFilling: Boolean = false,
    val isUploadingCover: Boolean = false,
    val isUploadingBanner: Boolean = false,
    val chapters: List<Chapter> = emptyList(),
    val isLoadingChapters: Boolean = false,
    val batchChapterCount: String = ""
)

data class ShopEditorState(
    val name: String = "",
    val type: String = "avatar",
    val rarity: String = "common",
    val price: String = "500",
    val chance: String = "5",
    val uploadedFileId: String = "",
    val isUploadingAsset: Boolean = false,
    val isSaving: Boolean = false
)

enum class MessageTone { INFO, SUCCESS, ERROR }

data class ToastMessage(
    val id: Long = System.currentTimeMillis(),
    val text: String,
    val tone: MessageTone = MessageTone.INFO
)

data class AppUiState(
    val config: NebulaConfig = NebulaConfig(),
    val isAuthenticated: Boolean = false,
    val isAuthChecking: Boolean = true,
    val isSigningIn: Boolean = false,
    val adminEmail: String = "",
    val authError: String = "",
    val activeTab: AdminTab = AdminTab.DASHBOARD,
    val isEditingWork: Boolean = false,
    val showFirebaseSetupOnLogin: Boolean = false,
    val works: List<Work> = emptyList(),
    val isLoadingWorks: Boolean = false,
    val searchQuery: String = "",
    val selectedWorkFilter: String = "Todas",
    val workEditor: WorkEditorState = WorkEditorState(),
    val shopItems: List<ShopItem> = emptyList(),
    val isLoadingShop: Boolean = false,
    val shopEditor: ShopEditorState = ShopEditorState(),
    val lastScanTimestamp: Long = 0L,
    val isTestingTelegram: Boolean = false,
    val telegramStatusMessage: String = "",
    val isTestingNotificationsWorker: Boolean = false,
    val notificationsWorkerStatusMessage: String = "",
    val toast: ToastMessage? = null
) {
    val totalChapters: Int
        get() = works.sumOf { it.chaptersCount }

    val filteredWorks: List<Work>
        get() {
            val q = searchQuery.trim().lowercase()
            return works.filter { work ->
                val matchesQuery = q.isBlank() ||
                    work.title.lowercase().contains(q) ||
                    work.altTitles.any { it.lowercase().contains(q) } ||
                    work.author.lowercase().contains(q)
                val matchesFilter = when (selectedWorkFilter) {
                    "Todas" -> true
                    "Destacadas" -> work.featured
                    "Mantenimiento" -> work.maintenanceNotice.isNotBlank()
                    else -> work.type.equals(selectedWorkFilter, ignoreCase = true)
                }
                matchesQuery && matchesFilter
            }
        }

    val recentWorks: List<Work>
        get() = works.sortedByDescending { it.createdAtMillis }.take(5)
}
