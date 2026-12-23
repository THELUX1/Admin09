package com.example.data.remote

import android.content.Context
import com.example.data.model.NebulaConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Inicializa Firebase dinámicamente usando la configuración de Nébula (sin depender
 * obligatoriamente de google-services.json), permitiendo compilar en GitHub Actions
 * y cambiar credenciales desde Ajustes.
 */
object FirebaseProvider {
    private const val APP_NAME = "nebula_admin_runtime"

    @Volatile
    private var currentFingerprint: String = ""

    @Synchronized
    fun getOrInitApp(context: Context, config: NebulaConfig): FirebaseApp? {
        if (!config.isFirebaseConfigured) return null

        val fingerprint = listOf(
            config.firebaseApiKey,
            config.firebaseProjectId,
            config.firebaseAppId,
            config.firebaseAuthDomain,
            config.firebaseStorageBucket,
            config.firebaseMessagingSenderId
        ).joinToString("|")

        val existing = FirebaseApp.getApps(context).firstOrNull { it.name == APP_NAME }
        if (existing != null && fingerprint == currentFingerprint) {
            return existing
        }

        if (existing != null && fingerprint != currentFingerprint) {
            try {
                existing.delete()
            } catch (_: Exception) {
            }
        }

        val options = FirebaseOptions.Builder()
            .setApiKey(config.firebaseApiKey)
            .setProjectId(config.firebaseProjectId)
            .setApplicationId(config.firebaseAppId)
            .apply {
                if (config.firebaseStorageBucket.isNotBlank()) {
                    setStorageBucket(config.firebaseStorageBucket)
                }
                if (config.firebaseMessagingSenderId.isNotBlank()) {
                    setGcmSenderId(config.firebaseMessagingSenderId)
                }
            }
            .build()

        return try {
            FirebaseApp.initializeApp(context.applicationContext, options, APP_NAME).also {
                currentFingerprint = fingerprint
            }
        } catch (_: IllegalStateException) {
            FirebaseApp.getInstance(APP_NAME).also {
                currentFingerprint = fingerprint
            }
        }
    }

    fun getAuth(context: Context, config: NebulaConfig): FirebaseAuth? {
        val app = getOrInitApp(context, config) ?: return null
        return FirebaseAuth.getInstance(app)
    }

    fun getFirestore(context: Context, config: NebulaConfig): FirebaseFirestore? {
        val app = getOrInitApp(context, config) ?: return null
        return FirebaseFirestore.getInstance(app)
    }
}
