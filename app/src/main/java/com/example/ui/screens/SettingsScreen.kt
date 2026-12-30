package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.components.DangerButton
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.NebulaTextField
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SecondaryActionButton
import com.example.ui.theme.NebulaGoldLight
import com.example.ui.theme.NebulaGreen
import com.example.ui.theme.NebulaMuted
import com.example.ui.theme.NebulaRed
import com.example.ui.viewmodel.AppUiState

@Composable
fun SettingsScreen(
    uiState: AppUiState,
    onSaveCredentials: (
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
    ) -> Unit,
    onTestTelegram: (String) -> Unit,
    onTestNotificationsWorker: (String) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cfg = uiState.config
    var apiKey by remember(cfg.firebaseApiKey) { mutableStateOf(cfg.firebaseApiKey) }
    var authDomain by remember(cfg.firebaseAuthDomain) { mutableStateOf(cfg.firebaseAuthDomain) }
    var projectId by remember(cfg.firebaseProjectId) { mutableStateOf(cfg.firebaseProjectId) }
    var storageBucket by remember(cfg.firebaseStorageBucket) { mutableStateOf(cfg.firebaseStorageBucket) }
    var senderId by remember(cfg.firebaseMessagingSenderId) { mutableStateOf(cfg.firebaseMessagingSenderId) }
    var appId by remember(cfg.firebaseAppId) { mutableStateOf(cfg.firebaseAppId) }
    var adminUid by remember(cfg.adminUid) { mutableStateOf(cfg.adminUid) }
    var workerUrl by remember(cfg.workerUrl) { mutableStateOf(cfg.workerUrl) }
    var notificationsWorkerUrl by remember(cfg.notificationsWorkerUrl) { mutableStateOf(cfg.notificationsWorkerUrl) }
    var botToken by remember(cfg.telegramBotToken) { mutableStateOf(cfg.telegramBotToken) }
    var chatId by remember(cfg.telegramChatId) { mutableStateOf(cfg.telegramChatId) }
    var groqKey by remember(cfg.groqApiKey) { mutableStateOf(cfg.groqApiKey) }

    var showSecrets by remember { mutableStateOf(false) }
    val secretTransform = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation()

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Ajustes", style = MaterialTheme.typography.headlineMedium, color = NebulaGoldLight)
            Text(
                "Credenciales persistentes para conectar con tu proyecto Firebase, Cloudflare Worker, Telegram Bot y Groq.",
                style = MaterialTheme.typography.bodySmall,
                color = NebulaMuted
            )
        }

        // Telegram
        item {
            ObsidianCard {
                Text("Telegram Bot API", style = MaterialTheme.typography.titleMedium, color = NebulaGoldLight)
                Spacer(Modifier.height(10.dp))
                NebulaTextField(
                    value = botToken,
                    onValueChange = { botToken = it },
                    label = "Bot Token",
                    placeholder = "123456789:AA...",
                    visualTransformation = secretTransform,
                    trailingIcon = {
                        IconButton(onClick = { showSecrets = !showSecrets }) {
                            Icon(
                                if (showSecrets) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showSecrets) "Ocultar tokens" else "Mostrar tokens",
                                tint = NebulaMuted
                            )
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
                NebulaTextField(
                    value = chatId,
                    onValueChange = { chatId = it },
                    label = "Chat / Channel ID",
                    placeholder = "-100..."
                )
                Spacer(Modifier.height(10.dp))
                SecondaryActionButton(
                    text = if (uiState.isTestingTelegram) "Probando..." else "Probar conexión con Telegram",
                    onClick = { onTestTelegram(botToken) },
                    enabled = !uiState.isTestingTelegram,
                    icon = Icons.Rounded.Send,
                    modifier = Modifier.fillMaxWidth()
                )
                if (uiState.telegramStatusMessage.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = uiState.telegramStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.telegramStatusMessage.startsWith("✅")) NebulaGreen else NebulaRed
                    )
                }
            }
        }

        // Firebase + Worker
        item {
            ObsidianCard {
                Text("Firebase & Cloudflare Worker", style = MaterialTheme.typography.titleMedium, color = NebulaGoldLight)
                Spacer(Modifier.height(10.dp))
                NebulaTextField(apiKey, { apiKey = it }, "Firebase API Key", visualTransformation = secretTransform)
                Spacer(Modifier.height(10.dp))
                NebulaTextField(projectId, { projectId = it }, "Project ID", placeholder = "stream-hs")
                Spacer(Modifier.height(10.dp))
                NebulaTextField(appId, { appId = it }, "App ID")
                Spacer(Modifier.height(10.dp))
                NebulaTextField(authDomain, { authDomain = it }, "Auth Domain")
                Spacer(Modifier.height(10.dp))
                NebulaTextField(storageBucket, { storageBucket = it }, "Storage Bucket")
                Spacer(Modifier.height(10.dp))
                NebulaTextField(senderId, { senderId = it }, "Messaging Sender ID")
                Spacer(Modifier.height(10.dp))
                NebulaTextField(adminUid, { adminUid = it }, "Admin UID permitido")
                Spacer(Modifier.height(10.dp))
                NebulaTextField(workerUrl, { workerUrl = it }, "Cloudflare Worker URL (Imágenes Telegram)")
            }
        }

        // Notificaciones Push (FCM)
        item {
            ObsidianCard {
                Text("Notificaciones Push (FCM)", style = MaterialTheme.typography.titleMedium, color = NebulaGoldLight)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Solo se requiere la URL pública del Worker de notificaciones. Nunca pegues claves privadas de Firebase aquí.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NebulaMuted
                )
                Spacer(Modifier.height(10.dp))
                NebulaTextField(
                    value = notificationsWorkerUrl,
                    onValueChange = { notificationsWorkerUrl = it },
                    label = "Worker de Notificaciones Push (FCM)",
                    placeholder = "https://nebula-notifications.tu-subdominio.workers.dev",
                    modifier = Modifier.testTag("settings_notifications_worker_url_input")
                )
                Spacer(Modifier.height(10.dp))
                SecondaryActionButton(
                    text = if (uiState.isTestingNotificationsWorker) "Probando..." else "Probar Worker de notificaciones",
                    onClick = { onTestNotificationsWorker(notificationsWorkerUrl) },
                    enabled = !uiState.isTestingNotificationsWorker,
                    icon = Icons.Rounded.NotificationsActive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_test_notifications_worker_button")
                )
                if (uiState.notificationsWorkerStatusMessage.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = uiState.notificationsWorkerStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.notificationsWorkerStatusMessage.startsWith("✅")) NebulaGreen else NebulaRed
                    )
                }
            }
        }

        // Groq
        item {
            ObsidianCard {
                Text("Groq IA (Autocompletar obras)", style = MaterialTheme.typography.titleMedium, color = NebulaGoldLight)
                Spacer(Modifier.height(10.dp))
                NebulaTextField(
                    value = groqKey,
                    onValueChange = { groqKey = it },
                    label = "GROQ_API_KEY (opcional)",
                    placeholder = "gsk_...",
                    visualTransformation = secretTransform
                )
            }
        }

        item {
            GoldPrimaryButton(
                text = "Guardar Configuración",
                onClick = {
                    onSaveCredentials(
                        apiKey, authDomain, projectId, storageBucket, senderId, appId,
                        adminUid, workerUrl, notificationsWorkerUrl, botToken, chatId, groqKey
                    )
                },
                icon = Icons.Rounded.Save,
                modifier = Modifier.testTag("settings_save_button")
            )
            Spacer(Modifier.height(12.dp))
            DangerButton(
                text = "Cerrar sesión (${uiState.adminEmail})",
                onClick = onSignOut,
                icon = Icons.AutoMirrored.Rounded.Logout,
                modifier = Modifier.fillMaxWidth().testTag("settings_logout_button")
            )
        }
    }
}
