package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.NebulaConstants
import com.example.ui.components.CoverThumbnail
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.NebulaTextField
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SecondaryActionButton
import com.example.ui.components.StatusPill
import com.example.ui.theme.NebulaBg
import com.example.ui.theme.NebulaGold
import com.example.ui.theme.NebulaGoldLight
import com.example.ui.theme.NebulaLine
import com.example.ui.theme.NebulaMuted
import com.example.ui.theme.NebulaRed
import com.example.ui.theme.NebulaSurface
import com.example.ui.theme.NebulaSurface2
import com.example.ui.theme.NebulaText
import com.example.ui.theme.RarityCommon
import com.example.ui.theme.RarityEpic
import com.example.ui.theme.RarityLegendary
import com.example.ui.theme.RarityMythic
import com.example.ui.theme.RarityRare
import com.example.ui.viewmodel.AppUiState
import com.example.ui.viewmodel.ShopEditorState

@Composable
fun ShopScreen(
    uiState: AppUiState,
    onUpdateEditor: ((ShopEditorState) -> ShopEditorState) -> Unit,
    onUploadAsset: (Uri) -> Unit,
    onSaveItem: () -> Unit,
    onDeleteItem: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ed = uiState.shopEditor
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUploadAsset(uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Tienda y Cofres", style = MaterialTheme.typography.headlineMedium, color = NebulaGoldLight)
            Text(
                "Crea avatares y marcos compatibles con la colección shop_items de Nébula.",
                style = MaterialTheme.typography.bodySmall,
                color = NebulaMuted
            )
        }

        item {
            ObsidianCard(containerColor = NebulaSurface2) {
                Text("Añadir nuevo ítem", style = MaterialTheme.typography.titleMedium, color = NebulaGoldLight)
                Spacer(Modifier.height(12.dp))
                NebulaTextField(
                    value = ed.name,
                    onValueChange = { v -> onUpdateEditor { it.copy(name = v) } },
                    label = "Nombre del ítem *",
                    placeholder = "Ej: Avatar Legendario"
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShopDropdown(
                        label = "Tipo",
                        selectedKey = ed.type,
                        options = NebulaConstants.SHOP_TYPES,
                        onSelect = { k -> onUpdateEditor { it.copy(type = k) } },
                        modifier = Modifier.weight(1f)
                    )
                    ShopDropdown(
                        label = "Rareza",
                        selectedKey = ed.rarity,
                        options = NebulaConstants.SHOP_RARITIES,
                        onSelect = { k -> onUpdateEditor { it.copy(rarity = k) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NebulaTextField(
                        value = ed.price,
                        onValueChange = { v -> onUpdateEditor { it.copy(price = v) } },
                        label = "Precio (Monedas)",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    NebulaTextField(
                        value = ed.chance,
                        onValueChange = { v -> onUpdateEditor { it.copy(chance = v) } },
                        label = "Probabilidad (%)",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                if (ed.type == "avatar") {
                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = ed.uploadedFileId,
                        onValueChange = {},
                        label = "Imagen en Telegram",
                        placeholder = "Se llenará al subir",
                        readOnly = true
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryActionButton(
                        text = if (ed.isUploadingAsset) "Subiendo..." else "Subir imagen del avatar",
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !ed.isUploadingAsset,
                        icon = Icons.Rounded.CloudUpload,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(16.dp))
                GoldPrimaryButton(
                    text = "Guardar Ítem en el Cofre",
                    onClick = onSaveItem,
                    loading = ed.isSaving,
                    icon = Icons.Rounded.Save,
                    modifier = Modifier.testTag("shop_save_item_button")
                )
            }
        }

        item {
            Text("Ítems actuales (${uiState.shopItems.size})", style = MaterialTheme.typography.titleLarge, color = NebulaText)
        }

        if (uiState.shopItems.isEmpty()) {
            item {
                ObsidianCard {
                    EmptyStateBox(
                        icon = Icons.Rounded.CardGiftcard,
                        title = "Sin ítems en la tienda",
                        subtitle = if (uiState.isLoadingShop) "Cargando..." else "Crea el primer avatar o marco arriba."
                    )
                }
            }
        } else {
            items(uiState.shopItems, key = { it.id }) { item ->
                val rarityColor = when (item.rarity.lowercase()) {
                    "rare" -> RarityRare
                    "epic" -> RarityEpic
                    "legendary" -> RarityLegendary
                    "mythic" -> RarityMythic
                    else -> RarityCommon
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = NebulaSurface,
                    border = BorderStroke(1.dp, NebulaLine)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverThumbnail(
                            imageUrl = uiState.config.getMediaUrl(item.telegramFileId),
                            contentDescription = item.name,
                            width = 52.dp,
                            height = 52.dp,
                            cornerRadius = 10.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NebulaText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(6.dp))
                                StatusPill(text = item.rarity, color = rarityColor)
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Tipo: ${item.type} · ${item.price} monedas · ${item.chance}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = NebulaMuted,
                                maxLines = 1
                            )
                        }
                        IconButton(onClick = { onDeleteItem(item.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Eliminar ${item.name}", tint = NebulaRed)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShopDropdown(
    label: String,
    selectedKey: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selectedKey }?.second ?: selectedKey

    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = NebulaMuted, modifier = Modifier.padding(bottom = 6.dp))
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = selectedLabel,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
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
                options.forEach { (key, display) ->
                    DropdownMenuItem(
                        text = { Text(display, color = NebulaText) },
                        onClick = {
                            onSelect(key)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
