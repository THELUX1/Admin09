package com.example.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

object WorkScheduler {
    private const val UNIQUE_WATCHER_PERIODIC = "nebula_folder_watcher_periodic"
    private const val UNIQUE_WATCHER_NOW = "nebula_folder_watcher_now"
    private const val UNIQUE_UPLOAD_QUEUE = "nebula_chapter_upload_queue"

    fun syncWatcherSchedule(context: Context, enabled: Boolean, intervalMinutes: Int) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_WATCHER_PERIODIC)
            return
        }

        val safeInterval = intervalMinutes.coerceAtLeast(15).toLong()
        val request = PeriodicWorkRequestBuilder<FolderWatchWorker>(safeInterval, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()

        wm.enqueueUniquePeriodicWork(
            UNIQUE_WATCHER_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scanNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<FolderWatchWorker>()
            .setInputData(workDataOf(FolderWatchWorker.KEY_MANUAL_SCAN to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WATCHER_NOW,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun enqueueUploadNow(context: Context, wifiOnly: Boolean = false) {
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<ChapterUploadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_UPLOAD_QUEUE,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
