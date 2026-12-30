package com.example.data.remote

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Excepción equivalente a NebulaNotificationError de nebula-notifications-client.js.
 */
class NebulaNotificationError(
    message: String,
    val code: String = "WORKER_ERROR",
    val status: Int = 0,
    val batch: Int = 0,
    val batchToken: String = "",
    val lastResult: NotificationResult? = null
) : IOException(message)

data class NotificationWorkerHealth(
    val ok: Boolean,
    val service: String = "",
    val mode: String = ""
)

data class NotificationProgress(
    val batch: Int,
    val status: String,
    val done: Boolean,
    val batchSent: Int,
    val batchFailed: Int,
    val batchStaleCleaned: Int,
    val sentCount: Int,
    val failureCount: Int,
    val staleTokensCleaned: Int
)

data class NotificationResult(
    val ok: Boolean,
    val status: String,
    val done: Boolean,
    val sentCount: Int,
    val failureCount: Int,
    val staleTokensCleaned: Int,
    val existingStatus: String? = null,
    val batchToken: String? = null
) {
    val isIncomplete: Boolean
        get() = !done || status == "partial" || status == "max_batches_reached"
}

/**
 * Cliente nativo Kotlin equivalente al contrato exacto de nebula-notifications-client.js.
 *
 * Garantías de diseño y seguridad:
 * - CERO secretos privados (ni Service Account, ni ADMIN_UIDS, ni contraseñas).
 * - Solo envía el Firebase ID Token temporal del administrador autenticado.
 * - Valida URL (HTTPS obligatorio salvo localhost/127.0.0.1) y formato de workId/chapterId.
 * - Continúa automáticamente los lotes paginados hasta que `done == true`.
 * - Renueva el ID Token si caduca (HTTP 401) y reintenta fallos transitorios en lotes
 *   de continuación sin duplicar envíos completados.
 */
class NebulaNotificationsClient {

    private fun buildClient(timeoutMs: Long): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .build()

    /**
     * Comprueba que el Worker esté en línea (`GET /health`).
     */
    suspend fun checkWorkerHealth(
        workerUrl: String,
        timeoutMs: Long = 10_000L
    ): NotificationWorkerHealth = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeWorkerUrl(workerUrl)
        val request = Request.Builder()
            .url("$cleanUrl/health")
            .get()
            .build()

        try {
            buildClient(timeoutMs).newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = parseJsonSafely(raw)
                val ok = json?.optBoolean("ok", false) == true
                if (!response.isSuccessful || !ok) {
                    val errMsg = json?.optString("error").orEmpty()
                        .ifBlank { "El Worker respondió HTTP ${response.code} en /health." }
                    throw NebulaNotificationError(
                        message = errMsg,
                        code = mapHttpErrorCode(response.code),
                        status = response.code
                    )
                }
                NotificationWorkerHealth(
                    ok = true,
                    service = json?.optString("service").orEmpty(),
                    mode = json?.optString("mode").orEmpty()
                )
            }
        } catch (e: NebulaNotificationError) {
            throw e
        } catch (_: SocketTimeoutException) {
            throw NebulaNotificationError(
                message = "Tiempo de espera agotado al contactar con el Worker ($timeoutMs ms).",
                code = "TIMEOUT"
            )
        } catch (e: IOException) {
            throw NebulaNotificationError(
                message = "Error de red al contactar con el Worker de notificaciones: ${e.message ?: "sin conexión"}",
                code = "NETWORK_ERROR"
            )
        }
    }

    /**
     * Solicita al Cloudflare Worker enviar notificaciones FCM a los seguidores de una obra
     * tras confirmar la CREACIÓN de un capítulo nuevo en Firestore.
     */
    suspend fun notifyNewChapter(
        workerUrl: String,
        auth: FirebaseAuth?,
        workId: String,
        chapterId: String,
        initialBatchToken: String = "",
        maxBatches: Int = DEFAULT_MAX_BATCHES,
        maxBatchRetries: Int = DEFAULT_MAX_RETRIES,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onProgress: ((NotificationProgress) -> Unit)? = null
    ): NotificationResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeWorkerUrl(workerUrl)
        val cleanWorkId = validateDocumentId(workId, "workId")
        val cleanChapterId = validateDocumentId(chapterId, "chapterId")

        var batchToken = initialBatchToken.trim()
        if (batchToken.isNotEmpty() && !BATCH_TOKEN_REGEX.matches(batchToken)) {
            throw NebulaNotificationError("batchToken inválido.", code = "INVALID_INPUT")
        }

        val safeMaxBatches = if (maxBatches in 1..1000) maxBatches else DEFAULT_MAX_BATCHES
        val safeMaxRetries = if (maxBatchRetries in 0..5) maxBatchRetries else DEFAULT_MAX_RETRIES
        val safeTimeoutMs = if (timeoutMs >= 3_000L) timeoutMs else DEFAULT_TIMEOUT_MS
        val client = buildClient(safeTimeoutMs)
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()

        var batch = 0
        var lastResult: NotificationResult? = null

        while (batch < safeMaxBatches) {
            batch++
            var attempt = 0
            var refreshedOn401 = false
            var batchData: JSONObject? = null

            while (batchData == null) {
                val bearerToken = try {
                    resolveIdToken(auth = auth, forceRefresh = refreshedOn401)
                } catch (authErr: NebulaNotificationError) {
                    throw NebulaNotificationError(
                        message = authErr.message ?: "Error de autenticación.",
                        code = authErr.code,
                        status = authErr.status,
                        batch = batch,
                        batchToken = batchToken,
                        lastResult = lastResult
                    )
                }

                val payload = JSONObject().apply {
                    put("workId", cleanWorkId)
                    put("chapterId", cleanChapterId)
                    if (batchToken.isNotEmpty()) {
                        put("batchToken", batchToken)
                    }
                }

                val request = Request.Builder()
                    .url("$cleanUrl/notify-chapter")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer $bearerToken")
                    .build()

                val responsePair: Pair<Int, String> = try {
                    client.newCall(request).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                } catch (e: SocketTimeoutException) {
                    val retryable = batchToken.isNotEmpty()
                    if (retryable && attempt < safeMaxRetries) {
                        attempt++
                        delay(600L * attempt)
                        continue
                    }
                    throw NebulaNotificationError(
                        message = "Tiempo de espera agotado al contactar con el Worker ($safeTimeoutMs ms).",
                        code = "TIMEOUT",
                        batch = batch,
                        batchToken = batchToken,
                        lastResult = lastResult
                    )
                } catch (e: IOException) {
                    val retryable = batchToken.isNotEmpty()
                    if (retryable && attempt < safeMaxRetries) {
                        attempt++
                        delay(600L * attempt)
                        continue
                    }
                    throw NebulaNotificationError(
                        message = "Error de red al contactar con el Worker de notificaciones: ${e.message ?: "sin conexión"}",
                        code = "NETWORK_ERROR",
                        batch = batch,
                        batchToken = batchToken,
                        lastResult = lastResult
                    )
                }

                val (statusCode, rawBody) = responsePair
                val parsed = parseJsonSafely(rawBody)

                if (statusCode == 401 && auth?.currentUser != null && !refreshedOn401) {
                    refreshedOn401 = true
                    continue
                }

                val explicitFail = parsed?.has("ok") == true && !parsed.optBoolean("ok", true)
                if (statusCode !in 200..299 || explicitFail) {
                    val message = parsed?.optString("error").orEmpty()
                        .ifBlank { "Error del Worker de notificaciones (HTTP $statusCode)." }
                    val isConcurrentLock = statusCode == 409 &&
                        message.contains("concurrent batch", ignoreCase = true)
                    val isTransientServer = statusCode in 500..504

                    if ((isConcurrentLock || (batchToken.isNotEmpty() && isTransientServer)) && attempt < safeMaxRetries) {
                        attempt++
                        delay(600L * attempt)
                        continue
                    }

                    throw NebulaNotificationError(
                        message = message,
                        code = mapHttpErrorCode(statusCode),
                        status = statusCode,
                        batch = batch,
                        batchToken = batchToken,
                        lastResult = lastResult
                    )
                }

                batchData = parsed ?: JSONObject()
            }

            val data = batchData
            val statusStr = data.optString("status", "unknown")
            val done = data.optBoolean("done", false)
            val nextBatchToken = data.optString("batchToken", "").trim()

            val result = NotificationResult(
                ok = data.optBoolean("ok", true),
                status = statusStr,
                done = done,
                sentCount = data.optInt("sentCount", 0),
                failureCount = data.optInt("failureCount", 0),
                staleTokensCleaned = data.optInt("staleTokensCleaned", 0),
                existingStatus = data.optString("existingStatus").takeIf { it.isNotBlank() },
                batchToken = nextBatchToken.takeIf { it.isNotBlank() }
            )
            lastResult = result

            onProgress?.invoke(
                NotificationProgress(
                    batch = batch,
                    status = statusStr,
                    done = done,
                    batchSent = data.optInt("batchSent", 0),
                    batchFailed = data.optInt("batchFailed", 0),
                    batchStaleCleaned = data.optInt("batchStaleCleaned", 0),
                    sentCount = result.sentCount,
                    failureCount = result.failureCount,
                    staleTokensCleaned = result.staleTokensCleaned
                )
            )

            if (done || nextBatchToken.isEmpty()) {
                return@withContext if (result.isIncomplete) {
                    result.copy(ok = false, done = false)
                } else {
                    result
                }
            }

            batchToken = nextBatchToken
        }

        NotificationResult(
            ok = false,
            status = "max_batches_reached",
            done = false,
            sentCount = lastResult?.sentCount ?: 0,
            failureCount = lastResult?.failureCount ?: 0,
            staleTokensCleaned = lastResult?.staleTokensCleaned ?: 0,
            batchToken = batchToken
        )
    }

    private suspend fun resolveIdToken(auth: FirebaseAuth?, forceRefresh: Boolean): String {
        val user = auth?.currentUser
            ?: throw NebulaNotificationError(
                message = "No hay un Firebase ID Token válido. Verifica que el administrador haya iniciado sesión.",
                code = "AUTH_REQUIRED",
                status = 401
            )

        val token = try {
            user.getIdToken(forceRefresh).await().token.orEmpty().trim()
        } catch (e: Exception) {
            throw NebulaNotificationError(
                message = "No se pudo obtener el Firebase ID Token: ${e.localizedMessage ?: "error de sesión"}",
                code = "AUTH_REQUIRED",
                status = 401
            )
        }

        if (token.isEmpty()) {
            throw NebulaNotificationError(
                message = "No hay un Firebase ID Token válido. Verifica que el administrador haya iniciado sesión.",
                code = "AUTH_REQUIRED",
                status = 401
            )
        }
        return token
    }

    private fun normalizeWorkerUrl(workerUrl: String): String {
        val raw = workerUrl.trim().trimEnd('/')
        if (raw.isEmpty()) {
            throw NebulaNotificationError(
                message = "Falta configurar la URL pública del Worker de notificaciones.",
                code = "INVALID_INPUT"
            )
        }

        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            throw NebulaNotificationError("La URL del Worker de notificaciones no es válida.", code = "INVALID_INPUT")
        }

        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val isLocalHttp = scheme == "http" && (host == "localhost" || host == "127.0.0.1")
        if (scheme != "https" && !isLocalHttp) {
            throw NebulaNotificationError(
                message = "La URL del Worker de notificaciones debe usar HTTPS (solo se permite HTTP en localhost/127.0.0.1).",
                code = "INVALID_INPUT"
            )
        }
        if (host.isEmpty()) {
            throw NebulaNotificationError("La URL del Worker de notificaciones no es válida.", code = "INVALID_INPUT")
        }
        if (!uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) {
            throw NebulaNotificationError(
                message = "La URL del Worker de notificaciones no debe incluir query params ni fragmentos.",
                code = "INVALID_INPUT"
            )
        }

        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        val pathPart = uri.rawPath.orEmpty().trimEnd('/')
        return "$scheme://$host$portPart$pathPart"
    }

    private fun validateDocumentId(value: String, label: String): String {
        val clean = value.trim()
        if (!ID_REGEX.matches(clean)) {
            throw NebulaNotificationError(
                message = "$label inválido. Debe contener entre 1 y 128 caracteres (letras, números, '_' o '-').",
                code = "INVALID_INPUT"
            )
        }
        return clean
    }

    private fun mapHttpErrorCode(status: Int): String = when (status) {
        401 -> "UNAUTHORIZED"
        403 -> "FORBIDDEN"
        404 -> "NOT_FOUND"
        409 -> "CONFLICT"
        400, 415 -> "INVALID_INPUT"
        else -> "WORKER_ERROR"
    }

    private fun parseJsonSafely(raw: String): JSONObject? = try {
        if (raw.isBlank()) null else JSONObject(raw)
    } catch (_: Exception) {
        null
    }

    companion object {
        private val ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,128}$""")
        private val BATCH_TOKEN_REGEX = Regex("""^[A-Za-z0-9_-]{16,128}$""")
        private const val DEFAULT_MAX_BATCHES = 200
        private const val DEFAULT_TIMEOUT_MS = 25_000L
        private const val DEFAULT_MAX_RETRIES = 2
    }
}
