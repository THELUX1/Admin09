package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Work
import com.example.ui.components.CoverThumbnail
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SecondaryActionButton
import com.example.ui.theme.NebulaBg
import com.example.ui.theme.NebulaGold
import com.example.ui.theme.NebulaGoldInk
import com.example.ui.theme.NebulaGoldLight
import com.example.ui.theme.NebulaLine
import com.example.ui.theme.NebulaMuted
import com.example.ui.theme.NebulaRed
import com.example.ui.theme.NebulaSurface
import com.example.ui.theme.NebulaSurface2
import com.example.ui.theme.NebulaText
import com.example.ui.viewmodel.AppUiState

@Composable
fun WorksScreen(
    uiState: AppUiState,
    onSearchChange: (String) -> Unit,
    onSelectFilter: (String) -> Unit,
    onNewWork: () -> Unit,
    onEditWork: (Work) -> Unit,
    onDeleteWork: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDelete by remember { mutableStateOf<Work?>(null) }
    val filters = listOf("Todas", "Destacadas", "Mantenimiento", "Manga", "Manhwa", "Manhua", "Webtoon")

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Obras (${uiState.filteredWorks.size})",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NebulaGoldLight
                )
                SecondaryActionButton(
                    text = "Nueva",
                    onClick = onNewWork,
                    icon = Icons.Rounded.Add,
                    modifier = Modifier.testTag("works_new_button")
                )
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("works_search_input"),
                placeholder = { Text("Buscar por título, autor o alternativo...", color = NebulaMuted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = NebulaMuted) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = NebulaText),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NebulaSurface,
                    unfocusedContainerColor = NebulaSurface,
                    focusedBorderColor = NebulaGold,
                    unfocusedBorderColor = NebulaLine,
                    cursorColor = NebulaGoldLight
                )
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { f ->
                    FilterChip(
                        selected = uiState.selectedWorkFilter == f,
                        onClick = { onSelectFilter(f) },
                        label = { Text(f, style = MaterialTheme.typography.labelSmall) },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NebulaGold,
                            selectedLabelColor = NebulaGoldInk,
                            containerColor = NebulaSurface,
                            labelColor = NebulaMuted
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = uiState.selectedWorkFilter == f,
                            borderColor = NebulaLine,
                            selectedBorderColor = NebulaGold
                        )
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (uiState.filteredWorks.isEmpty()) {
                item {
                    ObsidianCard {
                        EmptyStateBox(
                            icon = Icons.Rounded.LibraryBooks,
                            title = "Sin resultados",
                            subtitle = if (uiState.isLoadingWorks) "Cargando obras..." else "No hay obras que coincidan con tu búsqueda."
                        )
                    }
                }
            } else {
                items(uiState.filteredWorks, key = { it.id }) { work ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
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
                                width = 54.dp,
                                height = 76.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = work.title.ifBlank { "Sin título" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = NebulaText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (work.featured) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Rounded.Star, contentDescription = "Destacada", tint = NebulaGoldLight, modifier = Modifier.size(16.dp))
                                    }
                                    if (work.maintenanceNotice.isNotBlank()) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Rounded.Warning, contentDescription = "En mantenimiento", tint = NebulaGold, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "${work.type} · ${work.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NebulaMuted,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${work.chaptersCount} caps · ★ ${if (work.rating > 0) work.rating else "N/A"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NebulaGoldLight
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = { onEditWork(work) },
                                    modifier = Modifier.testTag("edit_work_${work.id}")
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Editar ${work.title}", tint = NebulaGoldLight)
                                }
                                IconButton(
                                    onClick = { pendingDelete = work },
                                    modifier = Modifier.testTag("delete_work_${work.id}")
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Eliminar ${work.title}", tint = NebulaRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { work ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = NebulaSurface2,
            title = { Text("Eliminar obra", color = NebulaText) },
            text = {
                Text(
                    "¿Eliminar \"${work.title}\"? Se borrarán todos sus capítulos y se intentará borrar sus imágenes de Telegram (solo funciona con mensajes <48h).",
                    color = NebulaMuted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteWork(work.id)
                    pendingDelete = null
                }) {
                    Text("Eliminar", color = NebulaRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancelar", color = NebulaGoldLight)
                }
            }
        )
    }
}
