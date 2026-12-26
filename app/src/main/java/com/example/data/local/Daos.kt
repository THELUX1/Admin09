package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadJobDao {
    @Query(
        "SELECT id, sourceKey, sourceUri, sourceName, workFolderName, isFolderSource, workId, workTitle, " +
            "chapterId, chapterNumber, status, uploadedPages, totalPages, failedPages, retryCount, " +
            "nextRetryAt, errorMessage, '[]' AS uploadedFileIdsJson, '[]' AS uploadedMessageIdsJson, " +
            "createdAt, updatedAt FROM upload_jobs " +
            "ORDER BY " +
            "CASE status WHEN 'UPLOADING' THEN 0 WHEN 'RATE_LIMITED' THEN 1 WHEN 'QUEUED' THEN 2 WHEN 'UNMATCHED' THEN 3 WHEN 'ERROR' THEN 4 ELSE 5 END ASC, " +
            "CASE WHEN status IN ('UPLOADING', 'RATE_LIMITED', 'QUEUED') THEN LOWER(workTitle) ELSE '' END ASC, " +
            "CASE WHEN status IN ('UPLOADING', 'RATE_LIMITED', 'QUEUED') THEN chapterNumber ELSE 0 END ASC, " +
            "createdAt DESC, id ASC " +
            "LIMIT 150"
    )
    fun observeAll(): Flow<List<UploadJobEntity>>

    @Query(
        "SELECT id, sourceKey, sourceUri, sourceName, workFolderName, isFolderSource, workId, workTitle, " +
            "chapterId, chapterNumber, status, uploadedPages, totalPages, failedPages, retryCount, " +
            "nextRetryAt, errorMessage, '[]' AS uploadedFileIdsJson, '[]' AS uploadedMessageIdsJson, " +
            "createdAt, updatedAt FROM upload_jobs WHERE workId = :workId " +
            "ORDER BY chapterNumber DESC, createdAt DESC LIMIT 150"
    )
    fun observeByWork(workId: String): Flow<List<UploadJobEntity>>

    @Query(
        "SELECT * FROM upload_jobs " +
            "WHERE status IN ('QUEUED', 'UPLOADING', 'RATE_LIMITED') " +
            "ORDER BY " +
            "CASE status WHEN 'UPLOADING' THEN 0 WHEN 'RATE_LIMITED' THEN 1 ELSE 2 END ASC, " +
            "LOWER(workTitle) ASC, " +
            "workId ASC, " +
            "chapterNumber ASC, " +
            "createdAt ASC, " +
            "id ASC " +
            "LIMIT 1"
    )
    suspend fun getNextRunnableJob(): UploadJobEntity?

    @Query("SELECT COUNT(*) FROM upload_jobs WHERE status IN ('QUEUED', 'UPLOADING', 'RATE_LIMITED')")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM upload_jobs WHERE status IN ('QUEUED', 'UPLOADING', 'RATE_LIMITED')")
    suspend fun getActiveCount(): Int

    @Query("SELECT * FROM upload_jobs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): UploadJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(job: UploadJobEntity): Long

    @Update
    suspend fun update(job: UploadJobEntity)

    @Query("UPDATE upload_jobs SET status = :status, errorMessage = :error, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, error: String = "", updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM upload_jobs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM upload_jobs WHERE status IN ('DONE', 'CANCELLED')")
    suspend fun clearCompleted()
}

@Dao
interface ProcessedFileDao {
    @Query("SELECT EXISTS(SELECT 1 FROM processed_files WHERE sourceKey = :sourceKey)")
    suspend fun existsByKey(sourceKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: ProcessedFileEntity): Long

    @Query("UPDATE processed_files SET status = :status, jobId = :jobId WHERE sourceKey = :sourceKey")
    suspend fun updateStatus(sourceKey: String, status: String, jobId: Long)

    @Query("DELETE FROM processed_files WHERE sourceKey = :sourceKey")
    suspend fun deleteByKey(sourceKey: String)

    @Query("DELETE FROM processed_files")
    suspend fun clearAll()
}

@Dao
interface WatcherLogDao {
    @Query("SELECT * FROM watcher_logs ORDER BY timestamp DESC LIMIT 120")
    fun observeRecent(): Flow<List<WatcherLogEntity>>

    @Insert
    suspend fun insert(log: WatcherLogEntity)

    @Query("DELETE FROM watcher_logs WHERE id NOT IN (SELECT id FROM watcher_logs ORDER BY timestamp DESC LIMIT 200)")
    suspend fun trimOldLogs()

    @Query("DELETE FROM watcher_logs")
    suspend fun clearAll()
}

@Dao
interface TelegramRateDao {
    @Insert
    suspend fun insert(event: TelegramRateEventEntity)

    @Query("SELECT COUNT(*) FROM telegram_rate_events WHERE chatId = :chatId AND timestamp >= :sinceMillis")
    suspend fun countSince(chatId: String, sinceMillis: Long): Int

    @Query("SELECT MIN(timestamp) FROM telegram_rate_events WHERE chatId = :chatId AND timestamp >= :sinceMillis")
    suspend fun oldestSince(chatId: String, sinceMillis: Long): Long?

    @Query("DELETE FROM telegram_rate_events WHERE timestamp < :beforeMillis")
    suspend fun pruneBefore(beforeMillis: Long)
}
