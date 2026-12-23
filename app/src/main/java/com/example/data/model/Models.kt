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
                if (num != null && num > 0.0) return num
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
    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
    }

    fun findBestWorkMatch(folderOrFileName: String, works: List<Work>): Work? {
        val normalizedInput = normalize(folderOrFileName)
        if (normalizedInput.isBlank()) return null

        // 1. Coincidencia exacta con título o títulos alternativos
        works.firstOrNull { work ->
            normalize(work.title) == normalizedInput ||
                work.altTitles.any { normalize(it) == normalizedInput }
        }?.let { return it }

        // 2. Coincidencia por prefijo (ej: "Solo Leveling - Cap 12.cbz")
        return works
            .filter { work ->
                val nTitle = normalize(work.title)
                nTitle.length >= 3 && (normalizedInput.startsWith(nTitle) || normalizedInput.contains(nTitle))
            }
            .maxByOrNull { normalize(it.title).length }
    }
}
