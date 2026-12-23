package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.JobStatus
import com.example.data.local.UploadJobEntity
import com.example.data.model.Work
import com.example.ui.components.CoverThumbnail
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SecondaryActionButton
import com.example.ui.components.StatTile
import com.example.ui.components.StatusPill
import com.example.ui.theme.NebulaGold
import com.example.ui.theme.NebulaGoldInk
import com.example.ui.theme.NebulaGoldLight
import com.example.ui.theme.NebulaGreen
import com.example.ui.theme.NebulaLine
import com.example.ui.theme.NebulaMuted
import com.example.ui.theme.NebulaSurface
import com.example.ui.theme.NebulaSurface2
import com.example.ui.theme.NebulaText
import com.example.ui.viewmodel.AppUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    uiState: AppUiState,
    uploadJobs: List<UploadJobEntity>,
    onToggleWatcher: (Boolean) -> Unit,
    onScanNow: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWatcher: () -> Unit,
    onCreateNewWork: () -> Unit,
    onEditWork: (Work) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeQueueCount = uploadJobs.count {
        it.status == JobStatus.QUEUED || it.status == JobStatus.UPLOADING || it.status == JobStatus.RATE_LIMITED
    }
    val completedCount = uploadJobs.count { it.status == JobStatus.DONE }
    val unmatchedCount = uploadJobs.count { it.status == JobStatus.UNMATCHED }
    val lastScanText = if (uiState.lastScanTimestamp > 0L) {
        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(uiState.lastScanTimestamp))
    } else {
        "Nunca"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Panel Nébula",
                        style = MaterialTheme.typography.headlineMedium,
                        color = NebulaGoldLight
                    )
                    Text(
                        text = uiState.adminEmail.ifBlank { "Administrador" },
                        style = MaterialTheme.typography.bodySmall,
                        color = NebulaMuted
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("dashboard_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Actualizar datos",
                        tint = NebulaGoldLight
                    )
                }
            }
        }

        // Stats 2x2 Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatTile(
                    label = "Total Obras",
                    value = uiState.works.size.toString(),
                    accent = NebulaGoldLight,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Total Capítulos",
                    value = uiState.totalChapters.toString(),
                    accent = NebulaGoldLight,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatTile(
                    label = "En Cola",
                    value = activeQueueCount.toString(),
                    accent = if (activeQueueCount > 0) NebulaGold else NebulaText,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Auto-subidos",
                    value = completedCount.toString(),
                    accent = NebulaGreen,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Vigilancia en segundo plano card
        item {
            ObsidianCard(
                containerColor = NebulaSurface2,
                borderColor = if (uiState.config.watcherEnabled) NebulaGreen.copy(alpha = 0.55f) else NebulaLine
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderShared,
                            contentDescription = null,
                            tint = if (uiState.config.watcherEnabled) NebulaGreen else NebulaGoldLight,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Vigilancia automática",
                                style = MaterialTheme.typography.titleMedium,
                                color = NebulaText
                            )
                            Text(
                                text = if (uiState.config.watchedFolderName.isNotBlank()) {
                                    "Carpeta: ${uiState.config.watchedFolderName}"
                                } else {
                                    "Sin carpeta configurada"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = NebulaMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Switch(
                        checked = uiState.config.watcherEnabled,
                        onCheckedChange = onToggleWatcher,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = NebulaGoldInk,
                            checkedTrackColor = NebulaGreen
                        ),
                        modifier = Modifier.testTag("dashboard_watcher_switch")
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (uiState.config.watcherEnabled) {
                            "Activa · ${uiState.config.scanIntervalMinutes} min"
                        } else {
                            "Pausada"
                        },
                        color = if (uiState.config.watcherEnabled) NebulaGreen else NebulaMuted
                    )
                    StatusPill(text = "Último: $lastScanText", color = NebulaGoldLight)
                    if (unmatchedCount > 0) {
                        StatusPill(text = "$unmatchedCount sin asignar", color = NebulaGold)
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryActionButton(
                        text = "Escanear ahora",
                        onClick = onScanNow,
                        icon = Icons.Rounded.Sync,
                        modifier = Modifier.weight(1f).testTag("dashboard_scan_now_button")
                    )
                    SecondaryActionButton(
                        text = "Ver cola",
                        onClick = onOpenWatcher,
                        modifier = Modifier.weight(1f).testTag("dashboard_open_watcher_button")
                    )
                }
            }
        }

        // Quick CTA
        item {
            GoldPrimaryButton(
                text = "Nueva Obra",
                onClick = onCreateNewWork,
                icon = Icons.Rounded.Add,
                modifier = Modifier.testTag("dashboard_new_work_button")
            )
        }

        // Recent Works Header
        item {
            Text(
                text = "Últimas obras agregadas",
                style = MaterialTheme.typography.titleLarge,
                color = NebulaText,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (uiState.recentWorks.isEmpty()) {
            item {
                ObsidianCard {
                    EmptyStateBox(
                        icon = Icons.Rounded.MenuBook,
                        title = "Aún no hay obras",
                        subtitle = if (uiState.isLoadingWorks) {
                            "Cargando catálogo desde Firestore..."
                        } else {
                            "Crea tu primera obra o verifica tu conexión con Firebase."
                        }
                    )
                }
            }
        } else {
            items(uiState.recentWorks, key = { it.id }) { work ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditWork(work) },
                    shape = RoundedCornerShape(14.dp),
                    color = NebulaSurface,
                    border = BorderStroke(1.dp, NebulaLine)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverThumbnail(
                            imageUrl = uiState.config.getMediaUrl(work.cover),
                            contentDescription = "Portada de ${work.title}",
                            width = 50.dp,
                            height = 70.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = work.title.ifBlank { "Sin título" },
                                style = MaterialTheme.typography.titleMedium,
                                color = NebulaText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${work.type} · ${work.status} · ${work.chaptersCount} caps",
                                style = MaterialTheme.typography.bodySmall,
                                color = NebulaMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (work.featured) {
                            StatusPill(text = "★", color = NebulaGoldLight)
                        }
                    }
                }
            }
        }
    }
}
