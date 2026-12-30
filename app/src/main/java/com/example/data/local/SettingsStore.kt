package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.model.NebulaConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.nebulaDataStore: DataStore<Preferences> by preferencesDataStore(name = "nebula_admin_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val FIREBASE_API_KEY = stringPreferencesKey("firebase_api_key")
        val FIREBASE_AUTH_DOMAIN = stringPreferencesKey("firebase_auth_domain")
        val FIREBASE_PROJECT_ID = stringPreferencesKey("firebase_project_id")
        val FIREBASE_STORAGE_BUCKET = stringPreferencesKey("firebase_storage_bucket")
        val FIREBASE_SENDER_ID = stringPreferencesKey("firebase_messaging_sender_id")
        val FIREBASE_APP_ID = stringPreferencesKey("firebase_app_id")
        val ADMIN_UID = stringPreferencesKey("admin_uid")
        val WORKER_URL = stringPreferencesKey("worker_url")
        val NOTIFICATIONS_WORKER_URL = stringPreferencesKey("notifications_worker_url")
        val TELEGRAM_BOT_TOKEN = stringPreferencesKey("telegram_bot_token")
        val TELEGRAM_CHAT_ID = stringPreferencesKey("telegram_chat_id")
        val GROQ_API_KEY = stringPreferencesKey("groq_api_key")
        val WATCHER_ENABLED = booleanPreferencesKey("watcher_enabled")
        val WATCHED_FOLDER_URI = stringPreferencesKey("watched_folder_uri")
        val WATCHED_FOLDER_NAME = stringPreferencesKey("watched_folder_name")
        val SCAN_INTERVAL_MINUTES = intPreferencesKey("scan_interval_minutes")
        val FORCE_DOCS_UNDER_30 = booleanPreferencesKey("force_docs_under_30")
        val WIFI_ONLY_UPLOADS = booleanPreferencesKey("wifi_only_uploads")
        val LAST_SCAN_TIMESTAMP = longPreferencesKey("last_scan_timestamp")
    }

    val configFlow: Flow<NebulaConfig> = context.nebulaDataStore.data.map { prefs ->
        NebulaConfig(
            firebaseApiKey = prefs[Keys.FIREBASE_API_KEY].orIfBlank(BuildConfig.NEBULA_FIREBASE_API_KEY),
            firebaseAuthDomain = prefs[Keys.FIREBASE_AUTH_DOMAIN].orIfBlank(BuildConfig.NEBULA_FIREBASE_AUTH_DOMAIN.ifBlank { "stream-hs.firebaseapp.com" }),
            firebaseProjectId = prefs[Keys.FIREBASE_PROJECT_ID].orIfBlank(BuildConfig.NEBULA_FIREBASE_PROJECT_ID.ifBlank { "stream-hs" }),
            firebaseStorageBucket = prefs[Keys.FIREBASE_STORAGE_BUCKET].orIfBlank(BuildConfig.NEBULA_FIREBASE_STORAGE_BUCKET.ifBlank { "stream-hs.firebasestorage.app" }),
            firebaseMessagingSenderId = prefs[Keys.FIREBASE_SENDER_ID].orIfBlank(BuildConfig.NEBULA_FIREBASE_MESSAGING_SENDER_ID.ifBlank { "875656637210" }),
            firebaseAppId = prefs[Keys.FIREBASE_APP_ID].orIfBlank(BuildConfig.NEBULA_FIREBASE_APP_ID.ifBlank { "1:875656637210:web:2f8978871a7be4bcd31aa3" }),
            adminUid = prefs[Keys.ADMIN_UID].orIfBlank(BuildConfig.NEBULA_ADMIN_UID.ifBlank { "f5u3nXAQbLTVoDtR65MtclCgf0l1" }),
            workerUrl = prefs[Keys.WORKER_URL].orIfBlank(BuildConfig.NEBULA_WORKER_URL.ifBlank { "https://nebula-upload.cristiandeniz669.workers.dev" }),
            notificationsWorkerUrl = prefs[Keys.NOTIFICATIONS_WORKER_URL].orIfBlank(BuildConfig.NEBULA_NOTIFICATIONS_WORKER_URL),
            telegramBotToken = prefs[Keys.TELEGRAM_BOT_TOKEN].orIfBlank(BuildConfig.TELEGRAM_BOT_TOKEN),
            telegramChatId = prefs[Keys.TELEGRAM_CHAT_ID].orIfBlank(BuildConfig.TELEGRAM_CHAT_ID),
            groqApiKey = prefs[Keys.GROQ_API_KEY].orIfBlank(BuildConfig.GROQ_API_KEY),
            watcherEnabled = prefs[Keys.WATCHER_ENABLED] ?: false,
            watchedFolderUri = prefs[Keys.WATCHED_FOLDER_URI].orEmpty(),
            watchedFolderName = prefs[Keys.WATCHED_FOLDER_NAME].orEmpty(),
            scanIntervalMinutes = (prefs[Keys.SCAN_INTERVAL_MINUTES] ?: 15).coerceAtLeast(15),
            forceDocumentsUnder30Pages = prefs[Keys.FORCE_DOCS_UNDER_30] ?: true,
            wifiOnlyUploads = prefs[Keys.WIFI_ONLY_UPLOADS] ?: false
        )
    }

    val lastScanTimestampFlow: Flow<Long> = context.nebulaDataStore.data.map { prefs ->
        prefs[Keys.LAST_SCAN_TIMESTAMP] ?: 0L
    }

    suspend fun getConfig(): NebulaConfig = configFlow.first()

    suspend fun saveCredentials(
        firebaseApiKey: String,
        firebaseAuthDomain: String,
        firebaseProjectId: String,
        firebaseStorageBucket: String,
        firebaseMessagingSenderId: String,
        firebaseAppId: String,
        adminUid: String,
        workerUrl: String,
        notificationsWorkerUrl: String = "",
        telegramBotToken: String,
        telegramChatId: String,
        groqApiKey: String
    ) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.FIREBASE_API_KEY] = firebaseApiKey.trim()
            prefs[Keys.FIREBASE_AUTH_DOMAIN] = firebaseAuthDomain.trim()
            prefs[Keys.FIREBASE_PROJECT_ID] = firebaseProjectId.trim()
            prefs[Keys.FIREBASE_STORAGE_BUCKET] = firebaseStorageBucket.trim()
            prefs[Keys.FIREBASE_SENDER_ID] = firebaseMessagingSenderId.trim()
            prefs[Keys.FIREBASE_APP_ID] = firebaseAppId.trim()
            prefs[Keys.ADMIN_UID] = adminUid.trim()
            prefs[Keys.WORKER_URL] = workerUrl.trim().trimEnd('/')
            prefs[Keys.NOTIFICATIONS_WORKER_URL] = notificationsWorkerUrl.trim().trimEnd('/')
            prefs[Keys.TELEGRAM_BOT_TOKEN] = telegramBotToken.trim()
            prefs[Keys.TELEGRAM_CHAT_ID] = telegramChatId.trim()
            prefs[Keys.GROQ_API_KEY] = groqApiKey.trim()
        }
    }

    suspend fun setWatchedFolder(uri: String, displayName: String) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.WATCHED_FOLDER_URI] = uri
            prefs[Keys.WATCHED_FOLDER_NAME] = displayName
        }
    }

    suspend fun clearWatchedFolder() {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.WATCHED_FOLDER_URI] = ""
            prefs[Keys.WATCHED_FOLDER_NAME] = ""
            prefs[Keys.WATCHER_ENABLED] = false
        }
    }

    suspend fun setWatcherEnabled(enabled: Boolean) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.WATCHER_ENABLED] = enabled
        }
    }

    suspend fun setScanIntervalMinutes(minutes: Int) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.SCAN_INTERVAL_MINUTES] = minutes.coerceAtLeast(15)
        }
    }

    suspend fun setForceDocumentsUnder30(enabled: Boolean) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.FORCE_DOCS_UNDER_30] = enabled
        }
    }

    suspend fun setWifiOnlyUploads(enabled: Boolean) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.WIFI_ONLY_UPLOADS] = enabled
        }
    }

    suspend fun setLastScanTimestamp(timestamp: Long) {
        context.nebulaDataStore.edit { prefs ->
            prefs[Keys.LAST_SCAN_TIMESTAMP] = timestamp
        }
    }

    private fun String?.orIfBlank(fallback: String): String {
        val cleanFallback = if (fallback == "CONFIG_IN_APP") "" else fallback
        return if (this.isNullOrBlank()) cleanFallback else this
    }
}
