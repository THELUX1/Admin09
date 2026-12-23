package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.JobStatus
import com.example.data.local.UploadJobEntity
import com.example.data.model.Chapter
import com.example.data.model.ChapterNumberParser
import com.example.data.model.NebulaConstants
import com.example.ui.components.DangerButton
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
import com.example.ui.viewmodel.WorkEditorState

@Composable
fun WorkEditorScreen(
    editor: WorkEditorState,
    uploadJobs: List<UploadJobEntity>,
    onBack: () -> Unit,
    onUpdate: ((WorkEditorState) -> WorkEditorState) -> Unit,
    onAutoFill: () -> Unit,
    onUploadImage: (Uri, Boolean) -> Unit,
    onSaveWork: () -> Unit,
    onCreateSingleChapter: () -> Unit,
    onCreateBatchChapters: () -> Unit,
    onDeleteChapter: (String) -> Unit,
    onDeleteAllChapters: () -> Unit,
    onImportMultiZips: (List<Uri>) -> Unit,
    onUploadZipToChapter: (Uri, String, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var activeChapterForZip by remember { mutableStateOf<Chapter?>(null) }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUploadImage(uri, false)
    }
    val bannerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUploadImage(uri, true)
    }
    val multiZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onImportMultiZips(uris)
    }
    val singleZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val ch = activeChapterForZip
        if (uri != null && ch != null) {
            onUploadZipToChapter(uri, ch.id, ch.number)
        }
        activeChapterForZip = null
    }

    val workJobs = remember(uploadJobs, editor.workId) {
        uploadJobs.filter { it.workId == editor.workId && editor.workId.isNotBlank() }
    }

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver", tint = NebulaGoldLight)
            }
            Text(
                text = if (editor.workId.isBlank()) "Nueva Obra" else "Editar Obra",
                style = MaterialTheme.typography.headlineSmall,
                color = NebulaGoldLight,
                modifier = Modifier.weight(1f)
            )
            if (editor.workId.isNotBlank()) {
                StatusPill(text = "${editor.chapters.size} caps", color = NebulaGoldLight)
                Spacer(Modifier.width(8.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Datos de la obra
            item {
                ObsidianCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        NebulaTextField(
                            value = editor.title,
                            onValueChange = { v -> onUpdate { it.copy(title = v) } },
                            label = "Título Principal *",
                            placeholder = "Ej: Solo Leveling",
                            modifier = Modifier.weight(1f).testTag("editor_title_input")
                        )
                        SecondaryActionButton(
                            text = if (editor.isAutoFilling) "..." else "IA",
                            onClick = onAutoFill,
                            enabled = !editor.isAutoFilling,
                            icon = Icons.Rounded.AutoAwesome,
                            modifier = Modifier.height(54.dp).testTag("editor_ai_autofill_button")
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NebulaDropdown(
                            label = "Tipo *",
                            selected = editor.type,
                            options = NebulaConstants.WORK_TYPES,
                            onSelect = { v -> onUpdate { it.copy(type = v) } },
                            modifier = Modifier.weight(1f)
                        )
                        NebulaDropdown(
                            label = "Estado *",
                            selected = editor.status,
                            options = NebulaConstants.WORK_STATUSES,
                            onSelect = { v -> onUpdate { it.copy(status = v) } },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NebulaTextField(
                            value = editor.author,
                            onValueChange = { v -> onUpdate { it.copy(author = v) } },
                            label = "Autor",
                            placeholder = "Ej: Chugong",
                            modifier = Modifier.weight(1f)
                        )
                        NebulaTextField(
                            value = editor.artist,
                            onValueChange = { v -> onUpdate { it.copy(artist = v) } },
                            label = "Artista",
                            placeholder = "Ej: DUBU",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = editor.synopsis,
                        onValueChange = { v -> onUpdate { it.copy(synopsis = v) } },
                        label = "Sinopsis",
                        placeholder = "Descripción de la obra...",
                        singleLine = false,
                        maxLines = 6
                    )

                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = editor.genres,
                        onValueChange = { v -> onUpdate { it.copy(genres = v) } },
                        label = "Géneros (separados por coma) *",
                        placeholder = "Acción, Fantasía, Aventura"
                    )

                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = editor.altTitles,
                        onValueChange = { v -> onUpdate { it.copy(altTitles = v) } },
                        label = "Títulos Alternativos (separados por coma)",
                        placeholder = "Na Honjaman Level Up, I Level Up Alone"
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NebulaTextField(
                            value = editor.year,
                            onValueChange = { v -> onUpdate { it.copy(year = v) } },
                            label = "Año",
                            placeholder = "2018",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        NebulaDropdown(
                            label = "Demografía",
                            selected = editor.demographic.ifBlank { "Sin especificar" },
                            options = NebulaConstants.DEMOGRAPHICS.map { it.ifBlank { "Sin especificar" } },
                            onSelect = { v -> onUpdate { it.copy(demographic = if (v == "Sin especificar") "" else v) } },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NebulaTextField(
                            value = editor.tags,
                            onValueChange = { v -> onUpdate { it.copy(tags = v) } },
                            label = "Etiquetas",
                            placeholder = "Sistema, OP MC",
                            modifier = Modifier.weight(1.5f)
                        )
                        NebulaTextField(
                            value = editor.rating,
                            onValueChange = { v -> onUpdate { it.copy(rating = v) } },
                            label = "Nota",
                            placeholder = "9.8",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(0.8f)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = editor.maintenanceNotice,
                        onValueChange = { v -> onUpdate { it.copy(maintenanceNotice = v.take(500)) } },
                        label = "Aviso de mantenimiento (opcional)",
                        placeholder = "Si lo dejas vacío no se muestra aviso...",
                        singleLine = false,
                        maxLines = 4
                    )

                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NebulaSurface2,
                        border = BorderStroke(1.dp, NebulaLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Destacar esta obra en el inicio",
                                style = MaterialTheme.typography.titleSmall,
                                color = NebulaGoldLight
                            )
                            Switch(
                                checked = editor.featured,
                                onCheckedChange = { checked -> onUpdate { it.copy(featured = checked) } },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = NebulaGoldInk,
                                    checkedTrackColor = NebulaGold
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    NebulaTextField(
                        value = editor.cover,
                        onValueChange = { v -> onUpdate { it.copy(cover = v) } },
                        label = "Portada (URL o Telegram file_id) *",
                        placeholder = "https://... o file_id"
                    )
                    Spacer(Modifier.height(6.dp))
                    SecondaryActionButton(
                        text = if (editor.isUploadingCover) "Subiendo portada..." else "Subir Portada a Telegram",
                        onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !editor.isUploadingCover,
                        icon = Icons.Rounded.Image,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = editor.banner,
                        onValueChange = { v -> onUpdate { it.copy(banner = v) } },
                        label = "Banner (opcional)",
                        placeholder = "https://... o file_id"
                    )
                    Spacer(Modifier.height(6.dp))
                    SecondaryActionButton(
                        text = if (editor.isUploadingBanner) "Subiendo banner..." else "Subir Banner a Telegram",
                        onClick = { bannerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !editor.isUploadingBanner,
                        icon = Icons.Rounded.Image,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(18.dp))
                    GoldPrimaryButton(
                        text = if (editor.workId.isBlank()) "Crear Obra" else "Guardar Cambios",
                        onClick = onSaveWork,
                        loading = editor.isSaving,
                        icon = Icons.Rounded.Save,
                        modifier = Modifier.testTag("editor_save_work_button")
                    )
                }
            }

            // Gestión de Capítulos (visible una vez guardada la obra)
            if (editor.workId.isNotBlank()) {
                item {
                    ObsidianCard {
                        Text(
                            text = "Gestión de Capítulos",
                            style = MaterialTheme.typography.titleLarge,
                            color = NebulaGoldLight
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Importa varios ZIP/CBZ a la vez o crea capítulos vacíos. Todos respetan la cola de Telegram (20 msg/min).",
                            style = MaterialTheme.typography.bodySmall,
                            color = NebulaMuted
                        )

                        Spacer(Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            NebulaTextField(
                                value = editor.batchChapterCount,
                                onValueChange = { v -> onUpdate { it.copy(batchChapterCount = v) } },
                                label = "Crear lote",
                                placeholder = "Ej: 10",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            SecondaryActionButton(
                                text = "Crear lote",
                                onClick = onCreateBatchChapters,
                                modifier = Modifier.height(54.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        GoldPrimaryButton(
                            text = "Importar archivos ZIP / CBZ",
                            onClick = { multiZipPicker.launch(arrayOf("*/*")) },
                            icon = Icons.Rounded.FolderZip,
                            modifier = Modifier.testTag("editor_import_zips_button")
                        )

                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryActionButton(
                                text = "Añadir 1",
                                onClick = onCreateSingleChapter,
                                icon = Icons.Rounded.Add,
                                modifier = Modifier.weight(1f)
                            )
                            DangerButton(
                                text = "Borrar todos",
                                onClick = { showDeleteAllDialog = true },
                                icon = Icons.Rounded.DeleteSweep,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (editor.isLoadingChapters) {
                    item {
                        Text(
                            text = "Cargando capítulos...",
                            style = MaterialTheme.typography.bodySmall,
                            color = NebulaMuted,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    items(editor.chapters, key = { it.id }) { chapter ->
                        val activeJob = workJobs.firstOrNull {
                            it.chapterId == chapter.id ||
                                kotlin.math.abs(it.chapterNumber - chapter.number) < 0.0001
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = NebulaSurface2,
                            border = BorderStroke(1.dp, NebulaLine)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Capítulo ${chapter.displayNumber}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = NebulaText
                                        )
                                        val infoText = when (activeJob?.status) {
                                            JobStatus.QUEUED -> "En cola (${activeJob.totalPages} págs)"
                                            JobStatus.UPLOADING -> "Subiendo ${activeJob.uploadedPages}/${activeJob.totalPages}..."
                                            JobStatus.RATE_LIMITED -> "Límite Telegram: ${activeJob.errorMessage}"
                                            JobStatus.ERROR -> "Error: ${activeJob.errorMessage}"
                                            else -> "${chapter.pages.size} páginas"
                                        }
                                        val infoColor = when (activeJob?.status) {
                                            JobStatus.QUEUED, JobStatus.RATE_LIMITED -> NebulaGoldLight
                                            JobStatus.UPLOADING -> NebulaGold
                                            JobStatus.ERROR -> NebulaRed
                                            else -> if (chapter.pages.isNotEmpty()) NebulaGreen else NebulaMuted
                                        }
                                        Text(infoText, style = MaterialTheme.typography.bodySmall, color = infoColor)
                                    }
                                    Row {
                                        IconButton(onClick = {
                                            activeChapterForZip = chapter
                                            singleZipPicker.launch(arrayOf("*/*"))
                                        }) {
                                            Icon(
                                                Icons.Rounded.CloudUpload,
                                                contentDescription = "Subir ZIP al capítulo ${chapter.displayNumber}",
                                                tint = NebulaGoldLight
                                            )
                                        }
                                        IconButton(onClick = { onDeleteChapter(chapter.id) }) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Eliminar capítulo ${chapter.displayNumber}",
                                                tint = NebulaRed
                                            )
                                        }
                                    }
                                }
                                if (activeJob != null && activeJob.status in listOf(JobStatus.UPLOADING, JobStatus.RATE_LIMITED, JobStatus.QUEUED)) {
                                    Spacer(Modifier.height(6.dp))
                                    val pct = if (activeJob.totalPages > 0) {
                                        (activeJob.uploadedPages.toFloat() / activeJob.totalPages.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    LinearProgressIndicator(
                                        progress = { pct },
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                                        color = if (activeJob.status == JobStatus.RATE_LIMITED) NebulaGoldLight else NebulaGold,
                                        trackColor = NebulaBg
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            containerColor = NebulaSurface2,
            title = { Text("Borrar todos los capítulos", color = NebulaText) },
            text = {
                Text(
                    "Se eliminarán todos los capítulos de esta obra y se intentarán borrar sus mensajes de Telegram (<48h).",
                    color = NebulaMuted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteAllChapters()
                    showDeleteAllDialog = false
                }) {
                    Text("Borrar todos", color = NebulaRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("Cancelar", color = NebulaGoldLight)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NebulaDropdown(
    label: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NebulaMuted,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = selected,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = NebulaText),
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
                containerColor = NebulaSurface2
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option, color = NebulaText) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
