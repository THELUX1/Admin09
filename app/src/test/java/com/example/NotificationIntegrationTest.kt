package com.example

import com.example.data.remote.NotificationResult
import com.example.worker.ChapterUploadWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationIntegrationTest {

    @Test
    fun shouldNotifyAfterUpload_notifiesOnlyWhenChapterWasMissingOrEmpty() {
        assertTrue(ChapterUploadWorker.shouldNotifyAfterUpload(null))
        assertTrue(ChapterUploadWorker.shouldNotifyAfterUpload(0))
        assertFalse(ChapterUploadWorker.shouldNotifyAfterUpload(1))
        assertFalse(ChapterUploadWorker.shouldNotifyAfterUpload(24))
    }

    @Test
    fun classifyNotificationOutcome_sentAndDone_isSuccessWithoutWarning() {
        val result = NotificationResult(
            ok = true,
            status = "sent",
            done = true,
            sentCount = 42,
            failureCount = 1,
            staleTokensCleaned = 1
        )
        assertFalse(result.isIncomplete)
        val outcome = ChapterUploadWorker.classifyNotificationOutcome(result, "Obra · Cap. 1")
        assertEquals("SUCCESS", outcome.logLevel)
        assertNull(outcome.warningMessage)
        assertNull(outcome.notificationTitle)
    }

    @Test
    fun classifyNotificationOutcome_skippedStates_areInfoWithoutWarning() {
        val noTokens = NotificationResult(
            ok = true,
            status = "skipped_no_tokens",
            done = true,
            sentCount = 0,
            failureCount = 0,
            staleTokensCleaned = 0
        )
        val duplicate = NotificationResult(
            ok = true,
            status = "skipped_duplicate",
            done = true,
            sentCount = 0,
            failureCount = 0,
            staleTokensCleaned = 0
        )
        val noTokensOutcome = ChapterUploadWorker.classifyNotificationOutcome(noTokens, "Obra · Cap. 2")
        assertEquals("INFO", noTokensOutcome.logLevel)
        assertNull(noTokensOutcome.warningMessage)

        val duplicateOutcome = ChapterUploadWorker.classifyNotificationOutcome(duplicate, "Obra · Cap. 2")
        assertEquals("INFO", duplicateOutcome.logLevel)
        assertNull(duplicateOutcome.warningMessage)
    }

    @Test
    fun classifyNotificationOutcome_partial_isNeverTreatedAsSuccess() {
        val partialEvenWithOkTrue = NotificationResult(
            ok = true,
            status = "partial",
            done = false,
            sentCount = 25,
            failureCount = 2,
            staleTokensCleaned = 0,
            batchToken = "token_continuacion_123456"
        )
        assertTrue(partialEvenWithOkTrue.isIncomplete)
        val outcome = ChapterUploadWorker.classifyNotificationOutcome(partialEvenWithOkTrue, "Obra · Cap. 3")
        assertEquals("WARN", outcome.logLevel)
        assertNotNull(outcome.warningMessage)
        assertEquals("Capítulo publicado (aviso push incompleto)", outcome.notificationTitle)
        assertTrue(outcome.logMessage.contains("parcial/incompleta"))
        assertTrue(outcome.logMessage.contains("pendiente de reanudar"))
    }

    @Test
    fun classifyNotificationOutcome_maxBatchesReached_isNeverTreatedAsSuccess() {
        val maxBatches = NotificationResult(
            ok = false,
            status = "max_batches_reached",
            done = false,
            sentCount = 5000,
            failureCount = 12,
            staleTokensCleaned = 4,
            batchToken = "token_lote_final_123456"
        )
        assertTrue(maxBatches.isIncomplete)
        val outcome = ChapterUploadWorker.classifyNotificationOutcome(maxBatches, "Obra · Cap. 4")
        assertEquals("WARN", outcome.logLevel)
        assertNotNull(outcome.warningMessage)
        assertEquals("Capítulo publicado (aviso push incompleto)", outcome.notificationTitle)
        assertTrue(outcome.logMessage.contains("límite de lotes alcanzado"))
        assertTrue(outcome.logMessage.contains("pendiente de reanudar"))
    }

    @Test
    fun classifyNotificationOutcome_sentWithDoneFalse_isTreatedAsIncompleteWarning() {
        val incompleteSent = NotificationResult(
            ok = true,
            status = "sent",
            done = false,
            sentCount = 10,
            failureCount = 0,
            staleTokensCleaned = 0
        )
        assertTrue(incompleteSent.isIncomplete)
        val outcome = ChapterUploadWorker.classifyNotificationOutcome(incompleteSent, "Obra · Cap. 5")
        assertEquals("WARN", outcome.logLevel)
        assertNotNull(outcome.warningMessage)
        assertEquals("Capítulo publicado (aviso push incompleto)", outcome.notificationTitle)
    }

    @Test
    fun classifyNotificationOutcome_okFalseWithDoneTrue_isWarning() {
        val failed = NotificationResult(
            ok = false,
            status = "unknown",
            done = true,
            sentCount = 0,
            failureCount = 3,
            staleTokensCleaned = 0
        )
        val outcome = ChapterUploadWorker.classifyNotificationOutcome(failed, "Obra · Cap. 6")
        assertEquals("WARN", outcome.logLevel)
        assertNotNull(outcome.warningMessage)
        assertEquals("Capítulo publicado (sin aviso push)", outcome.notificationTitle)
    }
}
