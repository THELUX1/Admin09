package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object JobStatus {
    const val UNMATCHED = "UNMATCHED"
    const val QUEUED = "QUEUED"
    const val UPLOADING = "UPLOADING"
    const val RATE_LIMITED = "RATE_LIMITED"
    const val DONE = "DONE"
    const val ERROR = "ERROR"
    const val CANCELLED = "CANCELLED"
}

@Entity(tableName = "upload_jobs")
data class UploadJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceKey: String,
    val sourceUri: String,
    val sourceName: String,
    val workFolderName: String = "",
    val isFolderSource: Boolean = false,
    val workId: String = "",
    val workTitle: String = "",
    val chapterId: String = "",
    val chapterNumber: Double = 0.0,
    val status: String = JobStatus.QUEUED,
    val uploadedPages: Int = 0,
    val totalPages: Int = 0,
    val failedPages: Int = 0,
    val retryCount: Int = 0,
    val nextRetryAt: Long = 0L,
    val errorMessage: String = "",
    val uploadedFileIdsJson: String = "[]",
    val uploadedMessageIdsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "processed_files",
    indices = [Index(value = ["sourceKey"], unique = true)]
)
data class ProcessedFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceKey: String,
    val sourceUri: String,
    val fileName: String,
    val fileSize: Long,
    val lastModified: Long,
    val jobId: Long = 0,
    val status: String = JobStatus.QUEUED,
    val detectedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "watcher_logs")
data class WatcherLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val level: String, // INFO, SUCCESS, WARN, ERROR
    val tag: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "telegram_rate_events")
data class TelegramRateEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: String,
    val timestamp: Long = System.currentTimeMillis()
)
