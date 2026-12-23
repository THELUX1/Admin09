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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Save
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
    onUpdateChapterMeta: (String, Double, String) -> Unit,
    onRenumberChapters: (List<Pair<String, Double>>) -> Unit,
    onDeleteChapter: (String) -> Unit,
    onDeleteAllChapters: () -> Unit,
    onImportMultiZips: (List<Uri>) -> Unit,
    onUploadZipToChapter: (Uri, String, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var showRenumberDialog by remember { mutableStateOf(false) }
    var chapterToEdit by remember { mutableStateOf<Chapter?>(null) }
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
                        if (editor.chapters.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            SecondaryActionButton(
                                text = "Renumerar capítulos (ej. desde 0, 1, 2...)",
                                onClick = { showRenumberDialog = true },
                                icon = Icons.Rounded.FormatListNumbered,
                                modifier = Modifier.fillMaxWidth().testTag("editor_renumber_chapters_button")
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
                                            text = if (chapter.title.isNotBlank()) {
                                                "Capítulo ${chapter.displayNumber} · ${chapter.title}"
                                            } else {
                                                "Capítulo ${chapter.displayNumber}"
                                            },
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
                                        IconButton(onClick = { chapterToEdit = chapter }) {
                                            Icon(
                                                Icons.Rounded.Edit,
                                                contentDescription = "Renombrar capítulo ${chapter.displayNumber}",
                                                tint = NebulaGoldLight
                                            )
                                        }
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

    chapterToEdit?.let { ch ->
        EditChapterDialog(
            chapter = ch,
            allChapters = editor.chapters,
            onDismiss = { chapterToEdit = null },
            onConfirm = { newNum, newTitle ->
                onUpdateChapterMeta(ch.id, newNum, newTitle)
                chapterToEdit = null
            }
        )
    }

    if (showRenumberDialog) {
        RenumberChaptersDialog(
            chapters = editor.chapters,
            onDismiss = { showRenumberDialog = false },
            onConfirm = { updates ->
                onRenumberChapters(updates)
                showRenumberDialog = false
            }
        )
    }
}

@Composable
private fun EditChapterDialog(
    chapter: Chapter,
    allChapters: List<Chapter>,
    onDismiss: () -> Unit,
    onConfirm: (Double, String) -> Unit
) {
    var numberText by remember(chapter.id) { mutableStateOf(chapter.displayNumber) }
    var titleText by remember(chapter.id) { mutableStateOf(chapter.title) }
    val parsed = numberText.replace(",", ".").trim().toDoubleOrNull()
    val duplicateExists = parsed != null && allChapters.any {
        it.id != chapter.id && kotlin.math.abs(it.number - parsed) < 0.0001
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NebulaSurface2,
        title = { Text("Editar Capítulo ${chapter.displayNumber}", color = NebulaText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NebulaTextField(
                    value = numberText,
                    onValueChange = { numberText = it },
                    label = "Número de capítulo (permite 0, 0.5, 1...)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                NebulaTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = "Título del capítulo (opcional)",
                    placeholder = "Ej: Prólogo"
                )
                if (parsed == null || parsed < 0.0) {
                    Text(
                        "Introduce un número válido mayor o igual a 0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NebulaRed
                    )
                } else if (duplicateExists) {
                    Text(
                        "Aviso: ya existe otro capítulo con el número ${ChapterNumberParser.formatNumber(parsed)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NebulaGoldLight
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null && parsed >= 0.0,
                onClick = {
                    if (parsed != null && parsed >= 0.0) onConfirm(parsed, titleText)
                }
            ) {
                Text("Guardar", color = if (parsed != null && parsed >= 0.0) NebulaGoldLight else NebulaMuted)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = NebulaMuted)
            }
        }
    )
}

@Composable
private fun RenumberChaptersDialog(
    chapters: List<Chapter>,
    onDismiss: () -> Unit,
    onConfirm: (List<Pair<String, Double>>) -> Unit
) {
    val sortedAsc = remember(chapters) { chapters.sortedBy { it.number } }
    val currentMin = sortedAsc.firstOrNull()?.number ?: 1.0
    var startText by remember {
        mutableStateOf(if (currentMin >= 1.0) "0" else "1")
    }
    var sequentialMode by remember { mutableStateOf(false) }

    val startNum = startText.replace(",", ".").trim().toDoubleOrNull()
    val plannedUpdates = remember(sortedAsc, startNum, sequentialMode) {
        if (startNum == null || startNum < 0.0 || sortedAsc.isEmpty()) {
            emptyList()
        } else if (sequentialMode) {
            sortedAsc.mapIndexed { idx, ch -> ch.id to (startNum + idx) }
        } else {
            val delta = startNum - currentMin
            sortedAsc.map { ch ->
                val shifted = kotlin.math.round((ch.number + delta) * 1000.0) / 1000.0
                ch.id to shifted
            }
        }
    }
    val hasNegative = plannedUpdates.any { it.second < 0.0 }
    val canApply = plannedUpdates.isNotEmpty() && !hasNegative

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NebulaSurface2,
        title = { Text("Renumerar capítulos", color = NebulaText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Cambia el número de inicio para toda la obra (${sortedAsc.size} capítulos).",
                    style = MaterialTheme.typography.bodySmall,
                    color = NebulaMuted
                )
                NebulaTextField(
                    value = startText,
                    onValueChange = { startText = it },
                    label = "Empezar desde",
                    placeholder = "0",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("0", "1").forEach { quick ->
                        FilterChip(
                            selected = startText.trim() == quick,
                            onClick = { startText = quick },
                            label = { Text("Desde $quick", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NebulaGold,
                                selectedLabelColor = NebulaGoldInk,
                                containerColor = NebulaBg,
                                labelColor = NebulaMuted
                            )
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !sequentialMode,
                        onClick = { sequentialMode = false },
                        label = { Text("Desplazar", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NebulaGold,
                            selectedLabelColor = NebulaGoldInk,
                            containerColor = NebulaBg,
                            labelColor = NebulaMuted
                        )
                    )
                    FilterChip(
                        selected = sequentialMode,
                        onClick = { sequentialMode = true },
                        label = { Text("Secuencial", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NebulaGold,
                            selectedLabelColor = NebulaGoldInk,
                            containerColor = NebulaBg,
                            labelColor = NebulaMuted
                        )
                    )
                }
                Text(
                    text = if (sequentialMode) {
                        "Asigna números seguidos (${startNum?.let(ChapterNumberParser::formatNumber) ?: "0"}, ${(startNum?.plus(1.0))?.let(ChapterNumberParser::formatNumber) ?: "1"}, ...)."
                    } else {
                        "Mantiene extras decimales (ej. 1.5 → 0.5 al empezar desde 0)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = NebulaMuted
                )
                if (plannedUpdates.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = NebulaBg,
                        border = BorderStroke(1.dp, NebulaLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("VISTA PREVIA", style = MaterialTheme.typography.labelSmall, color = NebulaMuted)
                            Spacer(Modifier.height(4.dp))
                            val previewCount = minOf(4, sortedAsc.size)
                            for (i in 0 until previewCount) {
                                val oldN = sortedAsc[i].displayNumber
                                val newN = ChapterNumberParser.formatNumber(plannedUpdates[i].second)
                                Text(
                                    text = "Cap. $oldN  →  Cap. $newN",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NebulaGoldLight
                                )
                            }
                            if (sortedAsc.size > 4) {
                                val lastOld = sortedAsc.last().displayNumber
                                val lastNew = ChapterNumberParser.formatNumber(plannedUpdates.last().second)
                                Text(
                                    text = "... · Cap. $lastOld  →  Cap. $lastNew",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NebulaMuted
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canApply,
                onClick = { onConfirm(plannedUpdates) }
            ) {
                Text("Aplicar", color = if (canApply) NebulaGoldLight else NebulaMuted)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = NebulaMuted)
            }
        }
    )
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
