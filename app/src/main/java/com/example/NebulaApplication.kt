package com.example

import android.app.Application
import com.example.data.local.NebulaDatabase
import com.example.data.local.SettingsStore
import com.example.data.remote.GroqClient
import com.example.data.remote.NebulaFirestoreRepo
import com.example.data.remote.NebulaNotificationsClient
import com.example.data.remote.TelegramClient
import com.example.data.remote.TelegramRateLimiter
import com.example.worker.NotificationHelper

class NebulaApplication : Application() {
    lateinit var database: NebulaDatabase
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var firestoreRepo: NebulaFirestoreRepo
        private set
    lateinit var rateLimiter: TelegramRateLimiter
        private set
    lateinit var telegramClient: TelegramClient
        private set
    lateinit var groqClient: GroqClient
        private set
    lateinit var notificationsClient: NebulaNotificationsClient
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        database = NebulaDatabase.getInstance(this)
        settingsStore = SettingsStore(this)
        firestoreRepo = NebulaFirestoreRepo(this)
        rateLimiter = TelegramRateLimiter(database.telegramRateDao())
        telegramClient = TelegramClient(rateLimiter)
        groqClient = GroqClient()
        notificationsClient = NebulaNotificationsClient()
    }
}
