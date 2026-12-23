package com.example.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {
    const val CHANNEL_UPLOADS = "nebula_uploads"
    const val CHANNEL_WATCHER = "nebula_watcher"

    const val NOTIF_UPLOAD_PROGRESS_ID = 1001
    const val NOTIF_WATCHER_ALERT_ID = 1002

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val uploadsChannel = NotificationChannel(
            CHANNEL_UPLOADS,
            context.getString(R.string.notification_channel_uploads_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_uploads_desc)
            setShowBadge(false)
        }

        val watcherChannel = NotificationChannel(
            CHANNEL_WATCHER,
            context.getString(R.string.notification_channel_watcher_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_watcher_desc)
        }

        nm.createNotificationChannel(uploadsChannel)
        nm.createNotificationChannel(watcherChannel)
    }

    private fun mainPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildUploadProgressNotification(
        context: Context,
        title: String,
        subtitle: String,
        current: Int,
        total: Int
    ) = NotificationCompat.Builder(context, CHANNEL_UPLOADS)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(title)
        .setContentText(subtitle)
        .setContentIntent(mainPendingIntent(context))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(total.coerceAtLeast(1), current.coerceAtLeast(0), total <= 0)
        .build()

    fun notifyWatcher(context: Context, title: String, message: String, id: Int = NOTIF_WATCHER_ALERT_ID) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(context, CHANNEL_WATCHER)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(mainPendingIntent(context))
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(id, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS aún no concedido en API 33+
        }
    }

    fun notifyUploadComplete(context: Context, title: String, message: String, id: Int) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(context, CHANNEL_WATCHER)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(mainPendingIntent(context))
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(id, notif)
        } catch (_: SecurityException) {
        }
    }
}
