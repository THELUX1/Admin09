package com.example.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Tras reiniciar el teléfono, confirma que la vigilancia periódica siga activa
 * si el usuario la dejó habilitada.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != "android.intent.action.QUICKBOOT_POWERON") {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = SettingsStore(context.applicationContext).getConfig()
                if (config.watcherEnabled && config.watchedFolderUri.isNotBlank()) {
                    WorkScheduler.syncWatcherSchedule(
                        context.applicationContext,
                        enabled = true,
                        intervalMinutes = config.scanIntervalMinutes
                    )
                    WorkScheduler.enqueueUploadNow(context.applicationContext, config.wifiOnlyUploads)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
