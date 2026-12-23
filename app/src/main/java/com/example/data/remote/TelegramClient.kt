package com.example.data.remote

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class TelegramUploadResult(
    val fileId: String,
    val messageId: Long
)

data class TelegramDeleteResult(
    val deleted: Int,
    val failed: Int
)

class TelegramRateLimitException(val retryAfterSeconds: Int, message: String) : IOException(message)
class TelegramPermanentException(message: String) : IOException(message)

class TelegramClient(
    private val rateLimiter: TelegramRateLimiter
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    /**
     * Prueba la conectividad del bot con Telegram getMe.
     */
    suspend fun testConnection(botToken: String): Result<String> = withContext(Dispatchers.IO) {
        if (botToken.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Falta el Bot Token de Telegram."))
        }
        try {
            val request = Request.Builder()
                .url("https://api.telegram.org/bot${botToken.trim()}/getMe")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                if (response.isSuccessful && json.optBoolean("ok")) {
                    val user = json.optJSONObject("result")
                    val username = user?.optString("username").orEmpty()
                    Result.success("@$username")
                } else {
                    Result.failure(IOException(json.optString("description", "Token inválido")))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Sube una imagen a Telegram respetando la lógica de telegram-utils.js:
     * - Si forceAsDocument, GIF, AVIF, >9MB, dimensiones desconocidas, aspectRatio > 20 o width+height > 10000 -> sendDocument
     * - En otro caso intenta sendPhoto, y si falla por dimensiones/formato/proceso -> sendDocument
     * - Respeta rate limit de 20 msg/min y NO reintenta infinitamente errores permanentes 4xx.
     */
    suspend fun uploadImage(
        botToken: String,
        chatId: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        forceAsDocument: Boolean = false,
        maxRetries: Int = 3,
        onRateLimitWait: (suspend (Int, String) -> Unit)? = null
    ): TelegramUploadResult = withContext(Dispatchers.IO) {
        require(botToken.isNotBlank()) { "Falta el Bot Token de Telegram." }
        require(chatId.isNotBlank()) { "Falta el Chat ID de Telegram." }

        val shouldSendAsDoc = forceAsDocument ||
            bytes.size > MAX_PHOTO_BYTES ||
            mimeType.equals("image/gif", ignoreCase = true) ||
            mimeType.equals("image/avif", ignoreCase = true) ||
            fileName.endsWith(".gif", ignoreCase = true) ||
            fileName.endsWith(".avif", ignoreCase = true) ||
            requiresDocumentByDimensions(bytes)

        var attempt = 0
        var uploaded: TelegramUploadResult? = null
        while (uploaded == null) {
            attempt++
            rateLimiter.acquireSlot(chatId, onRateLimitWait)

            try {
                uploaded = if (shouldSendAsDoc) {
                    sendDocument(botToken, chatId, bytes, fileName, mimeType)
                } else {
                    try {
                        sendPhoto(botToken, chatId, bytes, fileName, mimeType)
                    } catch (_: InvalidPhotoDimensionsException) {
                        rateLimiter.acquireSlot(chatId, onRateLimitWait)
                        sendDocument(botToken, chatId, bytes, fileName, mimeType)
                    }
                }
            } catch (e: TelegramPermanentException) {
                throw e
            } catch (e: TelegramRateLimitException) {
                if (attempt > maxRetries) throw e
                onRateLimitWait?.invoke(e.retryAfterSeconds, "Telegram 429: esperando ${e.retryAfterSeconds}s")
                rateLimiter.recordRetryAfter(chatId, e.retryAfterSeconds)
            } catch (e: IOException) {
                if (attempt > maxRetries) throw e
                val backoffSec = (attempt * 3).coerceAtMost(15)
                onRateLimitWait?.invoke(backoffSec, "Reintento $attempt/$maxRetries tras error de red")
                kotlinx.coroutines.delay(backoffSec * 1000L)
            }
        }
        uploaded
    }

    private fun requiresDocumentByDimensions(bytes: ByteArray): Boolean {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            val w = opts.outWidth
            val h = opts.outHeight
            if (w <= 0 || h <= 0) return true
            val maxDim = maxOf(w, h).toDouble()
            val minDim = minOf(w, h).toDouble()
            (maxDim / minDim) > 20.0 || (w + h) > 10_000
        } catch (_: Exception) {
            true
        }
    }

    private fun sendPhoto(
        botToken: String,
        chatId: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String
    ): TelegramUploadResult {
        val safeName = ensureExtension(fileName, mimeType)
        val safeMime = resolveMimeType(safeName, mimeType)
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.trim())
            .addFormDataPart(
                "photo",
                safeName,
                bytes.toRequestBody(safeMime.toMediaTypeOrNull())
            )
            .build()

        val request = Request.Builder()
            .url("https://api.telegram.org/bot${botToken.trim()}/sendPhoto")
            .post(requestBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = parseJsonSafely(raw)

            if (response.code == 429) {
                val retryAfter = json?.optJSONObject("parameters")?.optInt("retry_after", 10) ?: 10
                throw TelegramRateLimitException(retryAfter, "Too Many Requests (retry_after=$retryAfter)")
            }

            if (response.isSuccessful && json?.optBoolean("ok") == true) {
                val result = json.getJSONObject("result")
                val photos = result.getJSONArray("photo")
                val bestPhoto = photos.getJSONObject(photos.length() - 1)
                return TelegramUploadResult(
                    fileId = bestPhoto.getString("file_id"),
                    messageId = result.getLong("message_id")
                )
            }

            val description = json?.optString("description").orEmpty()
            if (description.contains("PHOTO_INVALID_DIMENSIONS", ignoreCase = true) ||
                description.contains("width and height", ignoreCase = true) ||
                description.contains("IMAGE_PROCESS_FAILED", ignoreCase = true) ||
                description.contains("PHOTO_EXT_INVALID", ignoreCase = true) ||
                description.contains("too big", ignoreCase = true)
            ) {
                throw InvalidPhotoDimensionsException(description)
            }
            val msg = description.ifBlank { "Error al subir foto a Telegram (HTTP ${response.code})" }
            if (response.code in 400..499) {
                throw TelegramPermanentException(msg)
            }
            throw IOException(msg)
        }
    }

    private fun sendDocument(
        botToken: String,
        chatId: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String
    ): TelegramUploadResult {
        val safeName = ensureExtension(fileName, mimeType)
        val safeMime = resolveMimeType(safeName, mimeType)
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.trim())
            .addFormDataPart("disable_content_type_detection", "true")
            .addFormDataPart(
                "document",
                safeName,
                bytes.toRequestBody(safeMime.toMediaTypeOrNull())
            )
            .build()

        val request = Request.Builder()
            .url("https://api.telegram.org/bot${botToken.trim()}/sendDocument")
            .post(requestBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = parseJsonSafely(raw)

            if (response.code == 429) {
                val retryAfter = json?.optJSONObject("parameters")?.optInt("retry_after", 10) ?: 10
                throw TelegramRateLimitException(retryAfter, "Too Many Requests (retry_after=$retryAfter)")
            }

            if (response.isSuccessful && json?.optBoolean("ok") == true) {
                val result = json.getJSONObject("result")
                val doc = result.optJSONObject("document")
                    ?: throw IOException("Telegram no devolvió documento en la respuesta.")
                val fileId = doc.optString("file_id")
                if (fileId.isBlank()) {
                    throw IOException("Telegram no devolvió file_id del documento.")
                }
                return TelegramUploadResult(
                    fileId = fileId,
                    messageId = result.getLong("message_id")
                )
            }

            val description = json?.optString("description").orEmpty()
            val msg = description.ifBlank { "Error al subir documento a Telegram (HTTP ${response.code})" }
            if (response.code in 400..499) {
                throw TelegramPermanentException(msg)
            }
            throw IOException(msg)
        }
    }

    /**
     * Borra mensajes de Telegram en bloques de hasta 100 IDs (igual que telegram-utils.js).
     */
    suspend fun deleteMessages(
        botToken: String,
        chatId: String,
        messageIds: List<Long>
    ): TelegramDeleteResult = withContext(Dispatchers.IO) {
        val validIds = messageIds.filter { it > 0L }.distinct()
        if (validIds.isEmpty() || botToken.isBlank() || chatId.isBlank()) {
            return@withContext TelegramDeleteResult(0, 0)
        }

        var deleted = 0
        var failed = 0
        val mediaType = "application/json; charset=utf-8".toMediaType()

        validIds.chunked(100).forEach { chunk ->
            try {
                val payload = JSONObject().apply {
                    put("chat_id", chatId.trim())
                    put("message_ids", JSONArray(chunk))
                }
                val request = Request.Builder()
                    .url("https://api.telegram.org/bot${botToken.trim()}/deleteMessages")
                    .post(payload.toString().toRequestBody(mediaType))
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val json = parseJsonSafely(response.body?.string().orEmpty())
                    if (response.isSuccessful && json?.optBoolean("ok") == true) {
                        deleted += chunk.size
                    } else {
                        failed += chunk.size
                    }
                }
            } catch (_: Exception) {
                failed += chunk.size
            }
        }

        TelegramDeleteResult(deleted = deleted, failed = failed)
    }

    private fun ensureExtension(fileName: String, mimeType: String): String {
        val rawName = fileName.substringAfterLast('/').substringAfterLast('\\')
        val extCandidate = rawName.substringAfterLast('.', "").lowercase()
        val ext = if (rawName.contains('.') && extCandidate.matches(Regex("""[a-z0-9]{2,5}"""))) {
            extCandidate
        } else {
            when (mimeType.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "image/avif" -> "avif"
                else -> "jpg"
            }
        }
        val base = rawName.substringBeforeLast('.').ifBlank { "page" }
            .replace(Regex("""[^a-zA-Z0-9_-]"""), "_")
            .take(40)
            .ifBlank { "page" }
        return "$base.$ext"
    }

    private fun resolveMimeType(fileName: String, fallback: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "avif" -> "image/avif"
            else -> fallback.ifBlank { "image/jpeg" }
        }
    }

    private fun parseJsonSafely(raw: String): JSONObject? = try {
        JSONObject(raw)
    } catch (_: Exception) {
        null
    }

    private class InvalidPhotoDimensionsException(message: String) : IOException(message)

    companion object {
        private const val MAX_PHOTO_BYTES = 9 * 1024 * 1024
    }
}
