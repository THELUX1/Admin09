package com.example.data.remote

import com.example.data.model.GroqWorkSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GroqClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun autoFillWork(
        apiKey: String,
        titleInput: String
    ): Result<GroqWorkSuggestion> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Configura tu GROQ_API_KEY en Ajustes para usar Autocompletar.")
            )
        }
        val cleanTitle = titleInput.trim()
        if (cleanTitle.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Escribe el título de la obra primero."))
        }

        val prompt = """
Eres un experto catalogador de cómics asiáticos. Tu única tarea es identificar la obra titulada "$cleanTitle" y devolver sus datos en JSON.

REGLAS CRÍTICAS:
1. La obra DEBE ser un manga, manhwa, manhua o webtoon. Si el título corresponde a un anime, película, serie de TV, novela ligera (sin adaptación a cómic) o videojuego, devuelve exactamente: {"error": "No es un manga/manhwa/manhua/webtoon"}
2. Si conoces la obra, DEBES rellenar TODOS los campos. No dejes autor ni artista vacíos si los conoces, aunque no estés 100% seguro. Usa tu mejor conocimiento; es mejor un nombre aproximado que un campo vacío.
3. Si la obra tiene títulos alternativos (en inglés, japonés, coreano, chino o abreviaturas), DEBES incluirlos todos en "altTitles".
4. Para "author" y "artist": si son la misma persona, repite el nombre en ambos. Si el artista es un estudio, ponlo en "artist".
5. El campo "type" debe ser exactamente uno de: "Manga", "Manhwa", "Manhua", "Webtoon", "Cómic".
6. El campo "status" debe ser exactamente uno de: "En emisión", "Finalizado", "En pausa", "Cancelado".
7. El campo "demographic" debe ser exactamente uno de: "Shonen", "Seinen", "Shojo", "Josei", "Kodomo", "Adulto", o "" si no aplica.
8. "genres" debe ser un array de al menos 2 géneros. "tags" debe ser un array.
9. "year" debe ser el año de inicio de publicación (número entero).
10. "synopsis" debe ser un resumen de 2-3 párrafos en español.

Devuelve ÚNICAMENTE el objeto JSON, sin markdown, sin comillas invertidas, sin texto antes ni después. Estructura exacta:
{
  "title": "Título oficial",
  "type": "Manga|Manhwa|Manhua|Webtoon|Cómic",
  "status": "En emisión|Finalizado|En pausa|Cancelado",
  "author": "Nombre del autor",
  "artist": "Nombre del artista o estudio",
  "synopsis": "Sinopsis de 2-3 párrafos",
  "genres": ["Género 1", "Género 2"],
  "altTitles": ["Título alternativo 1", "Título alternativo 2"],
  "tags": ["Etiqueta1", "Etiqueta2"],
  "year": 2020,
  "demographic": "Shonen|Seinen|Shojo|Josei|Kodomo|Adulto|"
}
""".trimIndent()

        try {
            val payload = JSONObject().apply {
                put("model", "openai/gpt-oss-120b")
                put(
                    "messages",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("role", "system")
                                .put("content", "Eres una base de datos de obras. Devuelves únicamente objetos JSON válidos, sin texto adicional.")
                        )
                        .put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", prompt)
                        )
                )
                put("temperature", 0.1)
                put("response_format", JSONObject().put("type", "json_object"))
            }

            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/chat/completions")
                .addHeader("Authorization", "Bearer ${apiKey.trim()}")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = try { JSONObject(body) } catch (_: Exception) { JSONObject() }

                if (!response.isSuccessful) {
                    if (response.code == 429) {
                        return@withContext Result.failure(IOException("Límite de Groq alcanzado. Espera un momento o revisa tu cuota."))
                    }
                    val errMsg = json.optJSONObject("error")?.optString("message").orEmpty()
                    return@withContext Result.failure(IOException(errMsg.ifBlank { "Error HTTP ${response.code}" }))
                }

                val rawText = json.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.replace("```json", "")
                    ?.replace("```", "")
                    ?.trim()
                    .orEmpty()

                if (rawText.isBlank()) {
                    return@withContext Result.failure(IOException("La IA no devolvió contenido."))
                }

                val aiObj = JSONObject(rawText)
                if (aiObj.has("error")) {
                    return@withContext Result.failure(IOException(aiObj.optString("error", "Obra no válida.")))
                }

                Result.success(
                    GroqWorkSuggestion(
                        title = aiObj.optString("title", cleanTitle),
                        type = aiObj.optString("type", "Manga"),
                        status = aiObj.optString("status", "En emisión"),
                        author = aiObj.optString("author", ""),
                        artist = aiObj.optString("artist", ""),
                        synopsis = aiObj.optString("synopsis", ""),
                        genres = aiObj.optJSONArray("genres").toStringList(),
                        altTitles = aiObj.optJSONArray("altTitles").toStringList(),
                        tags = aiObj.optJSONArray("tags").toStringList(),
                        year = aiObj.optInt("year", 0).takeIf { it > 1900 },
                        demographic = aiObj.optString("demographic", "")
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val item = optString(i).trim()
                if (item.isNotBlank()) add(item)
            }
        }
    }
}
