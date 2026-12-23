package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        UploadJobEntity::class,
        ProcessedFileEntity::class,
        WatcherLogEntity::class,
        TelegramRateEventEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NebulaDatabase : RoomDatabase() {
    abstract fun uploadJobDao(): UploadJobDao
    abstract fun processedFileDao(): ProcessedFileDao
    abstract fun watcherLogDao(): WatcherLogDao
    abstract fun telegramRateDao(): TelegramRateDao

    companion object {
        @Volatile
        private var INSTANCE: NebulaDatabase? = null

        fun getInstance(context: Context): NebulaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NebulaDatabase::class.java,
                    "nebula_admin.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
