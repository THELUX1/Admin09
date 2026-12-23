package com.example.data.remote

import com.example.data.local.TelegramRateDao
import com.example.data.local.TelegramRateEventEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Limita las subidas a Telegram respetando estrictamente 20 mensajes por minuto por chat
 * usando una ventana deslizante persistente en Room (sobrevive a reinicios y múltiples jobs).
 */
class TelegramRateLimiter(
    private val rateDao: TelegramRateDao,
    private val maxPerMinute: Int = 20,
    private val windowMillis: Long = 60_000L,
    private val minSpacingMillis: Long = 3_100L
) {
    private val mutex = Mutex()
    private var lastSentByChat = mutableMapOf<String, Long>()

    suspend fun acquireSlot(
        chatId: String,
        onWaiting: (suspend (waitSeconds: Int, reason: String) -> Unit)? = null
    ) {
        while (true) {
            val waitMs: Long
            val reason: String
            mutex.withLock {
                val now = System.currentTimeMillis()
                rateDao.pruneBefore(now - windowMillis - 5_000L)

                val count = rateDao.countSince(chatId, now - windowMillis)
                val lastSent = lastSentByChat[chatId] ?: 0L
                val spacingWait = (lastSent + minSpacingMillis) - now

                if (count >= maxPerMinute) {
                    val oldest = rateDao.oldestSince(chatId, now - windowMillis) ?: now
                    waitMs = ((oldest + windowMillis) - now).coerceAtLeast(1_000L) + 400L
                    reason = "Límite Telegram ($maxPerMinute msg/min alcanzado)"
                } else if (spacingWait > 0L) {
                    waitMs = spacingWait
                    reason = "Espaciado seguro entre envíos"
                } else {
                    rateDao.insert(TelegramRateEventEntity(chatId = chatId, timestamp = now))
                    lastSentByChat[chatId] = now
                    return
                }
            }

            val waitSeconds = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
            onWaiting?.invoke(waitSeconds, reason)
            delay(waitMs)
        }
    }

    suspend fun recordRetryAfter(chatId: String, retryAfterSeconds: Int) {
        val waitMs = (retryAfterSeconds.coerceAtLeast(1) * 1000L) + 500L
        delay(waitMs)
    }
}
