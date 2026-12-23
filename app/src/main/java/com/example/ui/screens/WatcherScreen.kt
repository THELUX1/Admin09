package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.JobStatus
import com.example.data.local.UploadJobEntity
import com.example.data.local.WatcherLogEntity
import com.example.data.model.ChapterNumberParser
import com.example.data.model.NebulaConstants
import com.example.data.model.Work
import com.example.ui.components.DangerButton
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.NebulaTextField
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SecondaryActionButton
import com.example.ui.components.StatusPill
import com.example.ui.theme.NebulaBg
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
import com.example.ui.viewmodel.AppUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WatcherScreen(
    uiState: AppUiState,
    uploadJobs: List<UploadJobEntity>,
    logs: List<WatcherLogEntity>,
    onFolderSelected: (Uri) -> Unit,
    onClearFolder: () -> Unit,
    onToggleWatcher: (Boolean) -> Unit,
    onSetInterval: (Int) -> Unit,
    onSetForceDocsUnder30: (Boolean) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onScanNow: () -> Unit,
    onAssignJob: (Long, Work, Double) -> Unit,
    onRetryJob: (Long) -> Unit,
    onCancelJob: (Long) -> Unit,
    onDeleteJob: (Long) -> Unit,
    onClearCompleted: () -> Unit,
    onResetProcessedCache: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var jobToAssign by remember { mutableStateOf<UploadJobEntity?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderSelected(uri)
    }

    var hasNotifPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPermission = granted
    }

    val lastScanStr = remember(uiState.lastScanTimestamp) {
        if (uiState.lastScanTimestamp > 0L) {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(uiState.lastScanTimestamp))
        } else "Nunca"
    }
    val logTimeFormatter = remember {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }
    val visibleLogs = remember(logs) { logs.take(40) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Vigilancia y Cola",
                style = MaterialTheme.typography.headlineMedium,
                color = NebulaGoldLight
            )
            Text(
                text = "Detecta capítulos nuevos en segundo plano (WorkManager + SAF persistente) y los sube respetando el límite de Telegram (20 msg/min).",
                style = MaterialTheme.typography.bodySmall,
                color = NebulaMuted
            )
        }

        // Config card
        item {
            ObsidianCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Vigilancia automática", style = MaterialTheme.typography.titleMedium, color = NebulaText)
                        Text(
                            text = if (uiState.config.watcherEnabled) "Activa en segundo plano" else "Desactivada",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.config.watcherEnabled) NebulaGreen else NebulaMuted
                        )
                    }
                    Switch(
                        checked = uiState.config.watcherEnabled,
                        onCheckedChange = onToggleWatcher,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = NebulaGoldInk,
                            checkedTrackColor = NebulaGreen
                        ),
                        modifier = Modifier.testTag("watcher_master_switch")
                    )
                }

                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NebulaBg,
                    border = BorderStroke(1.dp, NebulaLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("CARPETA VIGILADA", style = MaterialTheme.typography.labelSmall, color = NebulaMuted)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = uiState.config.watchedFolderName.ifBlank { "Ninguna carpeta seleccionada" },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (uiState.config.watchedFolderName.isNotBlank()) NebulaGoldLight else NebulaMuted
                        )
                        if (uiState.config.watchedFolderUri.isNotBlank()) {
                            Text(
                                text = "Permiso SAF persistente activo entre reinicios",
                                style = MaterialTheme.typography.bodySmall,
                                color = NebulaGreen
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Último escaneo: $lastScanStr", style = MaterialTheme.typography.bodySmall, color = NebulaMuted)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoldPrimaryButton(
                        text = "Elegir carpeta",
                        onClick = { folderPicker.launch(null) },
                        icon = Icons.Rounded.FolderOpen,
                        modifier = Modifier.weight(1f).testTag("watcher_pick_folder_button")
                    )
                    if (uiState.config.watchedFolderUri.isNotBlank()) {
                        DangerButton(
                            text = "Quitar",
                            onClick = onClearFolder,
                            icon = Icons.Rounded.Close
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Frecuencia de escaneo (mínimo Android: 15 min)", style = MaterialTheme.typography.labelSmall, color = NebulaMuted)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NebulaConstants.SCAN_INTERVALS.forEach { mins ->
                        val label = if (mins < 60) "${mins} min" else "${mins / 60} h"
                        FilterChip(
                            selected = uiState.config.scanIntervalMinutes == mins,
                            onClick = { onSetInterval(mins) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            shape = RoundedCornerShape(20.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NebulaGold,
                                selectedLabelColor = NebulaGoldInk,
                                containerColor = NebulaBg,
                                labelColor = NebulaMuted
                            )
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                ToggleSettingRow(
                    title = "Forzar documentos (<30 páginas)",
                    subtitle = "Evita compresión de Telegram en capítulos cortos",
                    checked = uiState.config.forceDocumentsUnder30Pages,
                    onCheckedChange = onSetForceDocsUnder30
                )
                Spacer(Modifier.height(8.dp))
                ToggleSettingRow(
                    title = "Subir solo con Wi-Fi",
                    subtitle = "Ahorra datos móviles en subidas grandes",
                    checked = uiState.config.wifiOnlyUploads,
                    onCheckedChange = onSetWifiOnly
                )

                Spacer(Modifier.height(12.dp))
                SecondaryActionButton(
                    text = "Escanear carpeta ahora",
                    onClick = onScanNow,
                    icon = Icons.Rounded.Sync,
                    modifier = Modifier.fillMaxWidth().testTag("watcher_scan_now_button")
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Estructura soportada: <Carpeta>/<Fuente>/<Obra>/capitulo1.cbz (ej: Downloads/tmo/El Último Jugador del Apocalipsis/cap1.cbz), carpetas de imágenes o <Obra>/cap1.cbz directo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NebulaMuted
                )
            }
        }

        // Permisos rápidos
        item {
            ObsidianCard(containerColor = NebulaSurface2) {
                Text("Permisos del sistema", style = MaterialTheme.typography.titleMedium, color = NebulaGoldLight)
                Spacer(Modifier.height(8.dp))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                    SecondaryActionButton(
                        text = "Permitir notificaciones de progreso",
                        onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        icon = Icons.Rounded.NotificationsActive,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NebulaGreen, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Notificaciones activas", style = MaterialTheme.typography.bodySmall, color = NebulaGreen)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                SecondaryActionButton(
                    text = "Ajustes de batería (sin restricciones)",
                    onClick = {
                        try {
                            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(fallback)
                        }
                    },
                    icon = Icons.Rounded.BatteryChargingFull,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Cola de subidas
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cola de subidas (${uploadJobs.size})", style = MaterialTheme.typography.titleLarge, color = NebulaText)
                TextButton(onClick = onClearCompleted) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = NebulaGoldLight, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Limpiar listos", color = NebulaGoldLight)
                }
            }
        }

        if (uploadJobs.isEmpty()) {
            item {
                ObsidianCard {
                    EmptyStateBox(
                        icon = Icons.Rounded.Sync,
                        title = "Cola vacía",
                        subtitle = "Los capítulos detectados automáticamente o importados manualmente aparecerán aquí."
                    )
                }
            }
        } else {
            items(uploadJobs, key = { "job_${it.id}" }, contentType = { "job" }) { job ->
                QueueJobCard(
                    job = job,
                    onAssign = { jobToAssign = job },
                    onRetry = { onRetryJob(job.id) },
                    onCancel = { onCancelJob(job.id) },
                    onDelete = { onDeleteJob(job.id) }
                )
            }
        }

        // Logs de actividad
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Registro de actividad", style = MaterialTheme.typography.titleLarge, color = NebulaText)
                Row {
                    TextButton(onClick = onResetProcessedCache) {
                        Text("Re-escanear todo", color = NebulaMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = onClearLogs) {
                        Text("Limpiar", color = NebulaGoldLight, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (logs.isEmpty()) {
            item {
                ObsidianCard {
                    Text("Sin eventos todavía.", style = MaterialTheme.typography.bodySmall, color = NebulaMuted)
                }
            }
        } else {
            items(visibleLogs, key = { "log_${it.id}" }, contentType = { "log" }) { entry ->
                val color = when (entry.level) {
                    "SUCCESS" -> NebulaGreen
                    "WARN" -> NebulaGoldLight
                    "ERROR" -> NebulaRed
                    else -> NebulaMuted
                }
                val timeStr = remember(entry.timestamp) {
                    logTimeFormatter.format(Date(entry.timestamp))
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NebulaSurface,
                    border = BorderStroke(1.dp, NebulaLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(timeStr, style = MaterialTheme.typography.labelSmall, color = NebulaMuted)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "[${entry.tag}] ${entry.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = color,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    jobToAssign?.let { job ->
        AssignWorkDialog(
            job = job,
            works = uiState.works,
            onDismiss = { jobToAssign = null },
            onConfirm = { work, chNum ->
                onAssignJob(job.id, work, chNum)
                jobToAssign = null
            }
        )
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = NebulaText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = NebulaMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = NebulaGoldInk,
                checkedTrackColor = NebulaGold
            )
        )
    }
}

@Composable
private fun QueueJobCard(
    job: UploadJobEntity,
    onAssign: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val (label, color) = when (job.status) {
        JobStatus.UPLOADING -> "Subiendo" to NebulaGold
        JobStatus.RATE_LIMITED -> "Pausa TG" to NebulaGoldLight
        JobStatus.QUEUED -> "En cola" to NebulaGoldLight
        JobStatus.UNMATCHED -> "Sin asignar" to NebulaGold
        JobStatus.DONE -> "Publicado" to NebulaGreen
        JobStatus.ERROR -> "Error" to NebulaRed
        else -> "Cancelado" to NebulaMuted
    }

    val pct = if (job.totalPages > 0) {
        (job.uploadedPages.toFloat() / job.totalPages.toFloat()).coerceIn(0f, 1f)
    } else 0f

    ObsidianCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (job.workTitle.isNotBlank()) {
                        "${job.workTitle} · Cap. ${ChapterNumberParser.formatNumber(job.chapterNumber)}"
                    } else job.sourceName,
                    style = MaterialTheme.typography.titleMedium,
                    color = NebulaText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = job.sourceName,
                    style = MaterialTheme.typography.bodySmall,
                    color = NebulaMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(text = label, color = color)
        }

        if (job.totalPages > 0) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { pct },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                color = color,
                trackColor = NebulaBg
            )
            Spacer(Modifier.height(4.dp))
            Text("${job.uploadedPages}/${job.totalPages} páginas", style = MaterialTheme.typography.labelSmall, color = NebulaMuted)
        }

        if (job.errorMessage.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = job.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = if (job.status == JobStatus.ERROR) NebulaRed else NebulaGoldLight,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.status == JobStatus.UNMATCHED) {
                SecondaryActionButton(text = "Asignar obra", onClick = onAssign, icon = Icons.Rounded.Link, modifier = Modifier.weight(1f))
            }
            if (job.status == JobStatus.ERROR || job.status == JobStatus.CANCELLED) {
                SecondaryActionButton(text = "Reintentar", onClick = onRetry, icon = Icons.Rounded.Refresh, modifier = Modifier.weight(1f))
            }
            if (job.status == JobStatus.QUEUED) {
                SecondaryActionButton(text = "Iniciar", onClick = onRetry, icon = Icons.Rounded.PlayArrow, modifier = Modifier.weight(1f))
            }
            if (job.status in listOf(JobStatus.QUEUED, JobStatus.UPLOADING, JobStatus.RATE_LIMITED)) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancelar tarea", tint = NebulaRed)
                }
            } else {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Eliminar registro", tint = NebulaMuted)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignWorkDialog(
    job: UploadJobEntity,
    works: List<Work>,
    onDismiss: () -> Unit,
    onConfirm: (Work, Double) -> Unit
) {
    var selectedWork by remember { mutableStateOf(works.firstOrNull()) }
    var expanded by remember { mutableStateOf(false) }
    var chapterText by remember {
        mutableStateOf(
            if (job.errorMessage.contains("No se detectó", ignoreCase = true)) {
                "1"
            } else {
                ChapterNumberParser.formatNumber(job.chapterNumber)
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NebulaSurface2,
        title = { Text("Asignar a una obra", color = NebulaText) },
        text = {
            Column {
                Text("Archivo: ${job.sourceName}", style = MaterialTheme.typography.bodySmall, color = NebulaMuted)
                Spacer(Modifier.height(12.dp))
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = selectedWork?.title ?: "Selecciona una obra",
                        onValueChange = {},
                        readOnly = true,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = NebulaBg,
                            unfocusedContainerColor = NebulaBg,
                            focusedBorderColor = NebulaGold,
                            unfocusedBorderColor = NebulaLine
                        )
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        containerColor = NebulaSurface
                    ) {
                        works.forEach { w ->
                            DropdownMenuItem(
                                text = { Text(w.title, color = NebulaText) },
                                onClick = {
                                    selectedWork = w
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                NebulaTextField(
                    value = chapterText,
                    onValueChange = { chapterText = it },
                    label = "Número de capítulo",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val w = selectedWork
                val ch = chapterText.replace(",", ".").toDoubleOrNull()
                if (w != null && ch != null && ch >= 0.0) {
                    onConfirm(w, ch)
                }
            }) {
                Text("Encolar subida", color = NebulaGoldLight)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = NebulaMuted)
            }
        }
    )
}
