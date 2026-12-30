package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.NebulaConfig
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.NebulaAtmosphere
import com.example.ui.components.NebulaTextField
import com.example.ui.components.ObsidianCard
import com.example.ui.components.SecondaryActionButton
import com.example.ui.components.StatusPill
import com.example.ui.theme.NebulaGold
import com.example.ui.theme.NebulaGoldLight
import com.example.ui.theme.NebulaGreen
import com.example.ui.theme.NebulaMuted
import com.example.ui.theme.NebulaRed

@Composable
fun LoginScreen(
    config: NebulaConfig,
    isSigningIn: Boolean,
    authError: String,
    showSetup: Boolean,
    onToggleSetup: (Boolean) -> Unit,
    onSignIn: (String, String) -> Unit,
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
    ) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var apiKey by remember(config.firebaseApiKey) { mutableStateOf(config.firebaseApiKey) }
    var projectId by remember(config.firebaseProjectId) { mutableStateOf(config.firebaseProjectId) }
    var authDomain by remember(config.firebaseAuthDomain) { mutableStateOf(config.firebaseAuthDomain) }
    var storageBucket by remember(config.firebaseStorageBucket) { mutableStateOf(config.firebaseStorageBucket) }
    var senderId by remember(config.firebaseMessagingSenderId) { mutableStateOf(config.firebaseMessagingSenderId) }
    var appId by remember(config.firebaseAppId) { mutableStateOf(config.firebaseAppId) }
    var adminUid by remember(config.adminUid) { mutableStateOf(config.adminUid) }
    var workerUrl by remember(config.workerUrl) { mutableStateOf(config.workerUrl) }
    var notificationsWorkerUrl by remember(config.notificationsWorkerUrl) { mutableStateOf(config.notificationsWorkerUrl) }
    var botToken by remember(config.telegramBotToken) { mutableStateOf(config.telegramBotToken) }
    var chatId by remember(config.telegramChatId) { mutableStateOf(config.telegramChatId) }
    var groqKey by remember(config.groqApiKey) { mutableStateOf(config.groqApiKey) }

    NebulaAtmosphere {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.nebula_admin_icon_1798010133394),
                    contentDescription = "Logo de Nébula Admin",
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .border(1.dp, NebulaGold.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                )

                Spacer(Modifier.height(18.dp))

                Text(
                    text = "Acceso Administrativo",
                    style = MaterialTheme.typography.displaySmall,
                    color = NebulaGoldLight,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Inicia sesión con tu cuenta administradora de Nébula.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NebulaMuted,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(14.dp))

                StatusPill(
                    text = if (config.isFirebaseConfigured) {
                        "Proyecto: ${config.firebaseProjectId}"
                    } else {
                        "Configura Firebase antes de entrar"
                    },
                    color = if (config.isFirebaseConfigured) NebulaGreen else NebulaGoldLight
                )

                Spacer(Modifier.height(20.dp))

                ObsidianCard(contentPadding = PaddingValues(20.dp)) {
                    NebulaTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = "Correo electrónico",
                        placeholder = "admin@ejemplo.com",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.testTag("login_email_input")
                    )
                    Spacer(Modifier.height(12.dp))
                    NebulaTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Contraseña",
                        placeholder = "••••••••",
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.testTag("login_password_input"),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showPassword) "Ocultar contraseña" else "Mostrar contraseña",
                                    tint = NebulaMuted
                                )
                            }
                        }
                    )

                    if (authError.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = authError,
                            style = MaterialTheme.typography.bodySmall,
                            color = NebulaRed
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    GoldPrimaryButton(
                        text = "Entrar al Panel",
                        onClick = { onSignIn(email, password) },
                        loading = isSigningIn,
                        icon = Icons.Rounded.AdminPanelSettings,
                        modifier = Modifier.testTag("login_submit_button")
                    )

                    Spacer(Modifier.height(12.dp))

                    SecondaryActionButton(
                        text = if (showSetup) "Ocultar credenciales" else "Configurar credenciales",
                        onClick = { onToggleSetup(!showSetup) },
                        icon = Icons.Rounded.Settings,
                        modifier = Modifier.fillMaxWidth().testTag("login_setup_toggle")
                    )
                }

                AnimatedVisibility(visible = showSetup) {
                    ObsidianCard(
                        modifier = Modifier.padding(top = 14.dp),
                        contentPadding = PaddingValues(18.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = NebulaGoldLight, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(
                                "Credenciales de Firebase y Telegram",
                                style = MaterialTheme.typography.titleMedium,
                                color = NebulaGoldLight
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Se guardan de forma persistente solo en este teléfono.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NebulaMuted
                        )
                        Spacer(Modifier.height(12.dp))
                        NebulaTextField(apiKey, { apiKey = it }, "Firebase API Key *", placeholder = "AIzaSy...")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(projectId, { projectId = it }, "Firebase Project ID *", placeholder = "stream-hs")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(appId, { appId = it }, "Firebase App ID *", placeholder = "1:875...:web:...")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(authDomain, { authDomain = it }, "Auth Domain", placeholder = "stream-hs.firebaseapp.com")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(storageBucket, { storageBucket = it }, "Storage Bucket")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(senderId, { senderId = it }, "Messaging Sender ID")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(adminUid, { adminUid = it }, "Admin UID permitido")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(workerUrl, { workerUrl = it }, "Cloudflare Worker URL (Imágenes Telegram)")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(
                            notificationsWorkerUrl,
                            { notificationsWorkerUrl = it },
                            "Worker de Notificaciones Push (opcional)",
                            placeholder = "https://nebula-notifications.tu-subdominio.workers.dev"
                        )
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(botToken, { botToken = it }, "Telegram Bot Token", placeholder = "123456:AA...")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(chatId, { chatId = it }, "Telegram Chat ID", placeholder = "-100...")
                        Spacer(Modifier.height(10.dp))
                        NebulaTextField(groqKey, { groqKey = it }, "Groq API Key (opcional)", placeholder = "gsk_...")
                        Spacer(Modifier.height(16.dp))
                        GoldPrimaryButton(
                            text = "Guardar Configuración",
                            onClick = {
                                onSaveCredentials(
                                    apiKey, authDomain, projectId, storageBucket, senderId, appId,
                                    adminUid, workerUrl, notificationsWorkerUrl, botToken, chatId, groqKey
                                )
                            },
                            modifier = Modifier.testTag("login_save_config_button")
                        )
                    }
                }
            }
        }
    }
}
