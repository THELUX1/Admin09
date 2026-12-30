package com.example.data.model

import java.text.Normalizer
import java.util.Locale

data class NebulaConfig(
    val firebaseApiKey: String = "",
    val firebaseAuthDomain: String = "stream-hs.firebaseapp.com",
    val firebaseProjectId: String = "stream-hs",
    val firebaseStorageBucket: String = "stream-hs.firebasestorage.app",
    val firebaseMessagingSenderId: String = "875656637210",
    val firebaseAppId: String = "1:875656637210:web:2f8978871a7be4bcd31aa3",
    val adminUid: String = "f5u3nXAQbLTVoDtR65MtclCgf0l1",
    val workerUrl: String = "https://nebula-upload.cristiandeniz669.workers.dev",
    val notificationsWorkerUrl: String = "",
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val groqApiKey: String = "",
    val watcherEnabled: Boolean = false,
    val watchedFolderUri: String = "",
    val watchedFolderName: String = "",
    val scanIntervalMinutes: Int = 15,
    val forceDocumentsUnder30Pages: Boolean = true,
    val wifiOnlyUploads: Boolean = false
) {
    val isFirebaseConfigured: Boolean
        get() = firebaseApiKey.isNotBlank() &&
            firebaseProjectId.isNotBlank() &&
            firebaseAppId.isNotBlank()

    val isTelegramConfigured: Boolean
        get() = telegramBotToken.isNotBlank() && telegramChatId.isNotBlank()

    fun getMediaUrl(fileIdOrUrl: String?): String? {
        if (fileIdOrUrl.isNullOrBlank()) return null
        if (fileIdOrUrl.startsWith("http://") || fileIdOrUrl.startsWith("https://")) {
            return fileIdOrUrl
        }
        val cleanWorker = workerUrl.trimEnd('/')
        if (cleanWorker.isBlank()) return null
        val encoded = java.net.URLEncoder.encode(fileIdOrUrl, "UTF-8")
        return "$cleanWorker/?file_id=$encoded&type=image"
    }
}

data class Work(
    val id: String = "",
    val title: String = "",
    val type: String = "Manga",
    val status: String = "En emisión",
    val author: String = "",
    val artist: String = "",
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val altTitles: List<String> = emptyList(),
    val year: Int? = null,
    val demographic: String = "",
    val tags: List<String> = emptyList(),
    val rating: Double = 0.0,
    val featured: Boolean = false,
    val featuredAt: Long? = null,
    val cover: String = "",
    val banner: String = "",
    val maintenanceNotice: String = "",
    val maintenanceNoticeVersion: Long = 0L,
    val chaptersCount: Int = 0,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

data class Chapter(
    val id: String = "",
    val number: Double = 1.0,
    val title: String = "",
    val pages: List<String> = emptyList(),
    val pageMessageIds: List<Long> = emptyList(),
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    val displayNumber: String
        get() = if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()
}

data class ShopItem(
    val id: String = "",
    val name: String = "",
    val type: String = "avatar",
    val rarity: String = "common",
    val price: Int = 500,
    val chance: Int = 5,
    val asset: String = "",
    val telegramFileId: String? = null,
    val createdAtMillis: Long = 0L
)

data class GroqWorkSuggestion(
    val title: String = "",
    val type: String = "Manga",
    val status: String = "En emisión",
    val author: String = "",
    val artist: String = "",
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val altTitles: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val demographic: String = ""
)

object NebulaConstants {
    val WORK_TYPES = listOf("Manga", "Manhwa", "Manhua", "Webtoon", "Cómic", "Novela")
    val WORK_STATUSES = listOf("En emisión", "Finalizado", "En pausa", "Cancelado")
    val DEMOGRAPHICS = listOf("", "Shonen", "Seinen", "Shojo", "Josei", "Kodomo", "Adulto")
    val SHOP_TYPES = listOf("avatar" to "Avatar", "frame" to "Marco (Frame)")
    val SHOP_RARITIES = listOf(
        "common" to "Común",
        "rare" to "Raro",
        "epic" to "Épico",
        "legendary" to "Legendario",
        "mythic" to "Mítico"
    )
    val SCAN_INTERVALS = listOf(15, 30, 60, 180, 360)
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "avif", "gif")
    val ARCHIVE_EXTENSIONS = setOf("zip", "cbz")
}

/**
 * Replica exacta del parser de capítulos de import-zip.js.
 */
object ChapterNumberParser {
    private val patterns = listOf(
        Regex("""cap[ií]?tulo\s*[._-]?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""\bcap\s*[._-]?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""\bchapter\s*[._-]?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""\bch\s*[._-]?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""(\d+(?:\.\d+)?)""")
    )

    fun extract(filename: String): Double? {
        val base = filename
            .replace(Regex("""\.(zip|cbz)$""", RegexOption.IGNORE_CASE), "")
            .trim()
        for (pattern in patterns) {
            val match = pattern.find(base)
            if (match != null) {
                val num = match.groupValues[1].toDoubleOrNull()
                if (num != null && num >= 0.0) return num
            }
        }
        return null
    }

    fun formatNumber(num: Double): String =
        if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()

    /**
     * Comparación natural alfanumérica equivalente a localeCompare(..., { numeric: true }).
     */
    fun naturalCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val la = a.lowercase(Locale.ROOT)
        val lb = b.lowercase(Locale.ROOT)

        while (ia < la.length && ib < lb.length) {
            val ca = la[ia]
            val cb = lb[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var endA = ia
                while (endA < la.length && la[endA].isDigit()) endA++
                var endB = ib
                while (endB < lb.length && lb[endB].isDigit()) endB++

                val numA = la.substring(ia, endA).trimStart('0')
                val numB = lb.substring(ib, endB).trimStart('0')
                val lenCmp = numA.length.compareTo(numB.length)
                if (lenCmp != 0) return lenCmp
                val valCmp = numA.compareTo(numB)
                if (valCmp != 0) return valCmp
                ia = endA
                ib = endB
            } else {
                val cmp = ca.compareTo(cb)
                if (cmp != 0) return cmp
                ia++
                ib++
            }
        }
        return la.length.compareTo(lb.length)
    }
}

object TitleMatcher {
    private val bracketTagRegex = Regex("""\[[^\]]*\]|\([^\)]*\)""")

    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
    }

    private fun stripTags(raw: String): String =
        raw.replace(bracketTagRegex, " ").trim()

    fun findBestWorkMatch(folderOrFileName: String, works: List<Work>): Work? {
        if (works.isEmpty()) return null

        val normRaw = normalize(folderOrFileName)
        val normStripped = normalize(stripTags(folderOrFileName))
        val candidates = listOf(normRaw, normStripped).filter { it.isNotBlank() }.distinct()
        if (candidates.isEmpty()) return null

        // 1. Coincidencia exacta con título o títulos alternativos
        for (candidate in candidates) {
            works.firstOrNull { work ->
                normalize(work.title) == candidate ||
                    work.altTitles.any { normalize(it) == candidate }
            }?.let { return it }
        }

        // 2. Coincidencia contenida con límite de palabra (título o altTitles, mínimo 4 chars)
        val boundaryMatch = works.mapNotNull { work ->
            val allNames = (listOf(work.title) + work.altTitles)
                .map { normalize(it) }
                .filter { it.length >= 4 }
            val bestLen = allNames.mapNotNull { nTitle ->
                val wordBoundary = Regex("""(?:^|\s)${Regex.escape(nTitle)}(?:$|\s)""")
                val matched = candidates.any { c -> wordBoundary.containsMatchIn(c) }
                if (matched) nTitle.length else null
            }.maxOrNull()
            if (bestLen != null) work to bestLen else null
        }.maxByOrNull { it.second }?.first

        if (boundaryMatch != null) return boundaryMatch

        // 3. Coincidencia alta por palabras (tolerante a sufijos de fuentes como "tmo", "manhwa", "esp")
        val inputTokens = normStripped.split(" ").filter { it.length >= 2 }.toSet()
        if (inputTokens.isEmpty()) return null

        return works.mapNotNull { work ->
            val bestScore = (listOf(work.title) + work.altTitles).maxOfOrNull { name ->
                val nameTokens = normalize(name).split(" ").filter { it.length >= 2 }.toSet()
                if (nameTokens.size < 2) {
                    0.0
                } else {
                    val overlap = nameTokens.intersect(inputTokens).size.toDouble()
                    val recall = overlap / nameTokens.size
                    val precision = overlap / inputTokens.size
                    if (recall >= 0.85 && precision >= 0.5) recall * 0.7 + precision * 0.3 else 0.0
                }
            } ?: 0.0
            if (bestScore > 0.0) work to bestScore else null
        }.maxByOrNull { it.second }?.first
    }
}

