package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.JobStatus
import com.example.ui.components.FloatingUploadBanner
import com.example.ui.components.NebulaAtmosphere
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ShopScreen
import com.example.ui.screens.WatcherScreen
import com.example.ui.screens.WorkEditorScreen
import com.example.ui.screens.WorksScreen
import com.example.ui.theme.NebulaGold
import com.example.ui.theme.NebulaGoldInk
import com.example.ui.theme.NebulaGoldLight
import com.example.ui.theme.NebulaGreen
import com.example.ui.theme.NebulaLine
import com.example.ui.theme.NebulaMuted
import com.example.ui.theme.NebulaRed
import com.example.ui.theme.NebulaSurface
import com.example.ui.theme.NebulaSurface2
import com.example.ui.theme.NebulaText
import com.example.ui.theme.NebulaTheme
import com.example.ui.viewmodel.AdminTab
import com.example.ui.viewmodel.AppViewModel
import com.example.ui.viewmodel.MessageTone

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            NebulaTheme {
                NebulaAdminApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun NebulaAdminApp(viewModel: AppViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val uploadJobs by viewModel.uploadJobs.collectAsStateWithLifecycle()
    val watcherLogs by viewModel.watcherLogs.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.toast?.id) {
        val toast = uiState.toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = toast.text,
            duration = if (toast.tone == MessageTone.ERROR) SnackbarDuration.Long else SnackbarDuration.Short
        )
        viewModel.clearToast()
    }

    if (uiState.isAuthChecking) {
        NebulaAtmosphere {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NebulaGoldLight)
            }
        }
        return
    }

    if (!uiState.isAuthenticated) {
        LoginScreen(
            config = uiState.config,
            isSigningIn = uiState.isSigningIn,
            authError = uiState.authError,
            showSetup = uiState.showFirebaseSetupOnLogin,
            onToggleSetup = viewModel::toggleFirebaseSetupOnLogin,
            onSignIn = viewModel::signIn,
            onSaveCredentials = viewModel::saveCredentials
        )
        return
    }

    val activeJobs = uploadJobs.filter {
        it.status == JobStatus.UPLOADING || it.status == JobStatus.RATE_LIMITED || it.status == JobStatus.QUEUED
    }
    val currentActiveJob = activeJobs.firstOrNull { it.status == JobStatus.UPLOADING || it.status == JobStatus.RATE_LIMITED }
        ?: activeJobs.firstOrNull()

    NebulaAtmosphere {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    val borderColor = when (uiState.toast?.tone) {
                        MessageTone.ERROR -> NebulaRed
                        MessageTone.SUCCESS -> NebulaGreen
                        else -> NebulaGold
                    }
                    Snackbar(
                        snackbarData = data,
                        containerColor = NebulaSurface2,
                        contentColor = NebulaText,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                    )
                }
            },
            bottomBar = {
                if (!uiState.isEditingWork) {
                    NavigationBar(
                        containerColor = NebulaSurface,
                        contentColor = NebulaGoldLight,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        AdminTab.entries.forEach { tab ->
                            val selected = uiState.activeTab == tab
                            val icon = when (tab) {
                                AdminTab.DASHBOARD -> if (selected) Icons.Rounded.Dashboard else Icons.Outlined.Dashboard
                                AdminTab.WORKS -> if (selected) Icons.Rounded.LibraryBooks else Icons.Outlined.LibraryBooks
                                AdminTab.WATCHER -> if (selected) Icons.Rounded.FolderShared else Icons.Outlined.FolderShared
                                AdminTab.SHOP -> if (selected) Icons.Rounded.CardGiftcard else Icons.Outlined.CardGiftcard
                                AdminTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NebulaGoldInk,
                                    selectedTextColor = NebulaGoldLight,
                                    indicatorColor = NebulaGold,
                                    unselectedIconColor = NebulaMuted,
                                    unselectedTextColor = NebulaMuted
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (uiState.isEditingWork) {
                    WorkEditorScreen(
                        editor = uiState.workEditor,
                        uploadJobs = uploadJobs,
                        onBack = viewModel::closeWorkEditor,
                        onUpdate = viewModel::updateWorkEditor,
                        onAutoFill = viewModel::autoFillWorkWithGroq,
                        onUploadImage = viewModel::uploadWorkImage,
                        onSaveWork = viewModel::saveWork,
                        onCreateSingleChapter = viewModel::createSingleChapter,
                        onCreateBatchChapters = viewModel::createBatchChapters,
                        onUpdateChapterMeta = viewModel::updateChapterMeta,
                        onRenumberChapters = viewModel::renumberChapters,
                        onDeleteChapter = viewModel::deleteChapter,
                        onDeleteAllChapters = viewModel::deleteAllChapters,
                        onImportMultiZips = viewModel::enqueueManualZips,
                        onUploadZipToChapter = viewModel::enqueueZipForChapter,
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .align(Alignment.TopCenter)
                    )
                } else {
                    when (uiState.activeTab) {
                        AdminTab.DASHBOARD -> DashboardScreen(
                            uiState = uiState,
                            uploadJobs = uploadJobs,
                            onToggleWatcher = viewModel::toggleWatcher,
                            onScanNow = viewModel::triggerManualScan,
                            onRefresh = {
                                viewModel.refreshWorks()
                                viewModel.refreshShopItems()
                            },
                            onOpenWatcher = { viewModel.selectTab(AdminTab.WATCHER) },
                            onCreateNewWork = viewModel::openNewWorkEditor,
                            onEditWork = viewModel::openWorkEditor,
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .align(Alignment.TopCenter)
                        )

                        AdminTab.WORKS -> WorksScreen(
                            uiState = uiState,
                            onSearchChange = viewModel::updateSearchQuery,
                            onSelectFilter = viewModel::selectWorkFilter,
                            onNewWork = viewModel::openNewWorkEditor,
                            onEditWork = viewModel::openWorkEditor,
                            onDeleteWork = viewModel::deleteWork,
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .align(Alignment.TopCenter)
                        )

                        AdminTab.WATCHER -> WatcherScreen(
                            uiState = uiState,
                            uploadJobs = uploadJobs,
                            logs = watcherLogs,
                            onFolderSelected = viewModel::onWatchedFolderSelected,
                            onClearFolder = viewModel::clearWatchedFolder,
                            onToggleWatcher = viewModel::toggleWatcher,
                            onSetInterval = viewModel::setScanInterval,
                            onSetForceDocsUnder30 = viewModel::setForceDocsUnder30,
                            onSetWifiOnly = viewModel::setWifiOnlyUploads,
                            onScanNow = viewModel::triggerManualScan,
                            onAssignJob = viewModel::assignJobToWork,
                            onRetryJob = viewModel::retryJob,
                            onCancelJob = viewModel::cancelJob,
                            onDeleteJob = viewModel::deleteJob,
                            onClearCompleted = viewModel::clearCompletedJobs,
                            onResetProcessedCache = viewModel::resetProcessedFilesCache,
                            onClearLogs = viewModel::clearWatcherLogs,
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .align(Alignment.TopCenter)
                        )

                        AdminTab.SHOP -> ShopScreen(
                            uiState = uiState,
                            onUpdateEditor = viewModel::updateShopEditor,
                            onUploadAsset = viewModel::uploadShopAsset,
                            onSaveItem = viewModel::saveShopItem,
                            onDeleteItem = viewModel::deleteShopItem,
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .align(Alignment.TopCenter)
                        )

                        AdminTab.SETTINGS -> SettingsScreen(
                            uiState = uiState,
                            onSaveCredentials = viewModel::saveCredentials,
                            onTestTelegram = viewModel::testTelegramConnection,
                            onTestNotificationsWorker = viewModel::testNotificationsWorker,
                            onSignOut = viewModel::signOut,
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .align(Alignment.TopCenter)
                        )
                    }
                }

                // Floating upload progress banner (matches floatingUploadPanel of the web admin)
                if (currentActiveJob != null && uiState.activeTab != AdminTab.WATCHER && !uiState.isEditingWork) {
                    FloatingUploadBanner(
                        activeJob = currentActiveJob,
                        queuedCount = activeJobs.size,
                        onClick = { viewModel.selectTab(AdminTab.WATCHER) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 640.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
