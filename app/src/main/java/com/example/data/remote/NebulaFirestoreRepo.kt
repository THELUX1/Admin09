package com.example.data.remote

import android.content.Context
import com.example.data.model.Chapter
import com.example.data.model.NebulaConfig
import com.example.data.model.ShopItem
import com.example.data.model.Work
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Repositorio Firestore 100% compatible con la estructura del panel web de Nébula:
 * - works/{workId}
 * - works/{workId}/chapters/{chapterId}
 * - shop_items/{itemId}
 * - config/app
 */
class NebulaFirestoreRepo(private val context: Context) {

    private fun db(config: NebulaConfig): FirebaseFirestore {
        return FirebaseProvider.getFirestore(context, config)
            ?: throw IllegalStateException("Firebase no está configurado. Ve a Ajustes y completa las credenciales.")
    }

    suspend fun fetchWorks(config: NebulaConfig): List<Work> {
        val snap = db(config).collection("works").get().await()
        return snap.documents
            .map { it.toWork() }
            .sortedBy { it.title.lowercase() }
    }

    suspend fun getWork(config: NebulaConfig, workId: String): Work? {
        val snap = db(config).collection("works").document(workId).get().await()
        return if (snap.exists()) snap.toWork() else null
    }

    suspend fun saveWork(config: NebulaConfig, work: Work): String {
        val firestore = db(config)
        val newNotice = work.maintenanceNotice.trim()

        var oldNotice = ""
        var oldNoticeVersion = 0L
        if (work.id.isNotBlank()) {
            val existing = firestore.collection("works").document(work.id).get().await()
            if (existing.exists()) {
                oldNotice = existing.getString("maintenanceNotice").orEmpty()
                oldNoticeVersion = existing.getLong("maintenanceNoticeVersion") ?: 0L
            }
        }

        val noticeChanged = newNotice != oldNotice
        val maintenanceNoticeVersion = if (noticeChanged) {
            if (newNotice.isNotBlank()) oldNoticeVersion + 1L else 0L
        } else {
            oldNoticeVersion
        }

        val data = hashMapOf<String, Any?>(
            "title" to work.title.trim(),
            "type" to work.type,
            "status" to work.status,
            "author" to work.author.trim(),
            "artist" to work.artist.trim(),
            "synopsis" to work.synopsis.trim(),
            "genres" to work.genres,
            "altTitles" to work.altTitles,
            "year" to work.year,
            "demographic" to work.demographic,
            "tags" to work.tags,
            "rating" to work.rating,
            "featured" to work.featured,
            "cover" to work.cover.trim(),
            "banner" to work.banner.trim(),
            "maintenanceNotice" to newNotice,
            "maintenanceNoticeVersion" to maintenanceNoticeVersion,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        if (work.featured) {
            data["featuredAt"] = System.currentTimeMillis()
        } else if (work.id.isNotBlank()) {
            data["featuredAt"] = null
        }

        val resultId = if (work.id.isNotBlank()) {
            firestore.collection("works").document(work.id).update(data).await()
            touchChapters(config, work.id)
            work.id
        } else {
            data["createdAt"] = FieldValue.serverTimestamp()
            data["chaptersCount"] = 0
            data["chaptersUpdatedAt"] = FieldValue.serverTimestamp()
            val ref = firestore.collection("works").add(data).await()
            ref.id
        }

        invalidateClientCache(config)
        return resultId
    }

    suspend fun deleteWork(
        config: NebulaConfig,
        workId: String,
        telegramClient: TelegramClient
    ): TelegramDeleteResult {
        val firestore = db(config)
        val chaptersSnap = firestore.collection("works").document(workId).collection("chapters").get().await()

        val allMessageIds = mutableListOf<Long>()
        chaptersSnap.documents.forEach { doc ->
            val ids = (doc.get("pageMessageIds") as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }.orEmpty()
            allMessageIds.addAll(ids)
        }

        val tgResult = if (allMessageIds.isNotEmpty() && config.isTelegramConfigured) {
            telegramClient.deleteMessages(config.telegramBotToken, config.telegramChatId, allMessageIds)
        } else {
            TelegramDeleteResult(0, 0)
        }

        if (chaptersSnap.documents.isNotEmpty()) {
            chaptersSnap.documents.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }

        firestore.collection("works").document(workId).delete().await()
        invalidateClientCache(config)
        return tgResult
    }

    suspend fun fetchChapters(config: NebulaConfig, workId: String): List<Chapter> {
        val snap = db(config)
            .collection("works")
            .document(workId)
            .collection("chapters")
            .orderBy("number", Query.Direction.DESCENDING)
            .get()
            .await()

        return snap.documents.map { it.toChapter() }
    }

    data class CreatedChapter(
        val id: String,
        val number: Double
    )

    suspend fun createSingleChapter(config: NebulaConfig, workId: String): CreatedChapter {
        val existing = fetchChapters(config, workId)
        val nextNum = (existing.maxOfOrNull { it.number } ?: 0.0) + 1.0
        val firestore = db(config)
        val data = hashMapOf(
            "number" to nextNum,
            "title" to "",
            "pages" to emptyList<String>(),
            "pageMessageIds" to emptyList<Long>(),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val ref = firestore.collection("works").document(workId).collection("chapters").add(data).await()
        incrementChaptersCount(firestore, workId, 1)
        touchChapters(config, workId)
        invalidateClientCache(config)
        return CreatedChapter(id = ref.id, number = nextNum)
    }

    suspend fun createBatchChapters(config: NebulaConfig, workId: String, count: Int): Int {
        val safeCount = count.coerceIn(1, 500)
        val existing = fetchChapters(config, workId)
        val startNum = (existing.maxOfOrNull { it.number } ?: 0.0) + 1.0
        val firestore = db(config)
        val col = firestore.collection("works").document(workId).collection("chapters")

        (0 until safeCount).toList().chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { idx ->
                val ref = col.document()
                batch.set(
                    ref,
                    hashMapOf(
                        "number" to (startNum + idx),
                        "title" to "",
                        "pages" to emptyList<String>(),
                        "pageMessageIds" to emptyList<Long>(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
        }

        incrementChaptersCount(firestore, workId, safeCount)
        touchChapters(config, workId)
        invalidateClientCache(config)
        return safeCount
    }

    /**
     * Busca el capítulo por número; si no existe, lo crea automáticamente y actualiza chaptersCount.
     */
    suspend fun ensureChapterExists(config: NebulaConfig, workId: String, chapterNumber: Double): String {
        val firestore = db(config)
        val col = firestore.collection("works").document(workId).collection("chapters")
        val snap = col.get().await()

        val found = snap.documents.firstOrNull { doc ->
            val num = (doc.get("number") as? Number)?.toDouble()
            num != null && kotlin.math.abs(num - chapterNumber) < 0.0001
        }
        if (found != null) return found.id

        val ref = col.add(
            hashMapOf(
                "number" to chapterNumber,
                "title" to "",
                "pages" to emptyList<String>(),
                "pageMessageIds" to emptyList<Long>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        incrementChaptersCount(firestore, workId, 1)
        touchChapters(config, workId)
        invalidateClientCache(config)
        return ref.id
    }

    suspend fun saveChapterPages(
        config: NebulaConfig,
        workId: String,
        chapterId: String,
        pages: List<String>,
        pageMessageIds: List<Long>,
        pageMetadata: List<Map<String, Any?>>? = null
    ) {
        val payload = hashMapOf<String, Any?>(
            "pages" to pages,
            "pageMessageIds" to pageMessageIds,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!pageMetadata.isNullOrEmpty()) {
            payload["pageMetadata"] = pageMetadata
        }

        db(config)
            .collection("works")
            .document(workId)
            .collection("chapters")
            .document(chapterId)
            .update(payload)
            .await()

        touchChapters(config, workId)
        invalidateClientCache(config)
    }

    /**
     * Devuelve el conjunto de números de capítulos que ya tienen al menos una página subida en Firestore.
     */
    suspend fun fetchUploadedChapterNumbers(config: NebulaConfig, workId: String): Set<Double> {
        val snap = db(config)
            .collection("works")
            .document(workId)
            .collection("chapters")
            .get()
            .await()

        return snap.documents.mapNotNull { doc ->
            val pages = doc.get("pages") as? List<*>
            if (pages.isNullOrEmpty()) return@mapNotNull null
            (doc.get("number") as? Number)?.toDouble()
        }.toSet()
    }

    /**
     * Busca un capítulo existente por número exacto (tolerancia 0.0001).
     */
    suspend fun findChapterByNumber(config: NebulaConfig, workId: String, chapterNumber: Double): Chapter? {
        val snap = db(config)
            .collection("works")
            .document(workId)
            .collection("chapters")
            .get()
            .await()

        return snap.documents.firstOrNull { doc ->
            val num = (doc.get("number") as? Number)?.toDouble()
            num != null && kotlin.math.abs(num - chapterNumber) < 0.0001
        }?.toChapter()
    }

    /**
     * Obtiene un capítulo específico por su ID de documento en Firestore (null si no existe).
     */
    suspend fun fetchChapterById(config: NebulaConfig, workId: String, chapterId: String): Chapter? {
        if (chapterId.isBlank()) return null
        val snap = db(config)
            .collection("works")
            .document(workId)
            .collection("chapters")
            .document(chapterId)
            .get()
            .await()

        return if (snap.exists()) snap.toChapter() else null
    }

    /**
     * Actualiza el número y título de un capítulo individual.
     */
    suspend fun updateChapterMeta(
        config: NebulaConfig,
        workId: String,
        chapterId: String,
        newNumber: Double,
        newTitle: String
    ) {
        db(config)
            .collection("works")
            .document(workId)
            .collection("chapters")
            .document(chapterId)
            .update(
                mapOf(
                    "number" to newNumber,
                    "title" to newTitle.trim(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            .await()

        touchChapters(config, workId)
        invalidateClientCache(config)
    }

    /**
     * Renumera múltiples capítulos en lotes de 400 (ej. desplazar de 1..N a 0..N-1).
     */
    suspend fun renumberChapters(
        config: NebulaConfig,
        workId: String,
        updates: List<Pair<String, Double>>
    ) {
        if (updates.isEmpty()) return
        val firestore = db(config)
        val col = firestore.collection("works").document(workId).collection("chapters")

        updates.chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { (chapterId, newNumber) ->
                batch.update(
                    col.document(chapterId),
                    mapOf(
                        "number" to newNumber,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
        }

        touchChapters(config, workId)
        invalidateClientCache(config)
    }

    suspend fun deleteChapter(
        config: NebulaConfig,
        workId: String,
        chapterId: String,
        telegramClient: TelegramClient
    ): TelegramDeleteResult {
        val firestore = db(config)
        val ref = firestore.collection("works").document(workId).collection("chapters").document(chapterId)
        val snap = ref.get().await()
        val messageIds = (snap.get("pageMessageIds") as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }.orEmpty()

        val tgResult = if (messageIds.isNotEmpty() && config.isTelegramConfigured) {
            telegramClient.deleteMessages(config.telegramBotToken, config.telegramChatId, messageIds)
        } else {
            TelegramDeleteResult(0, 0)
        }

        ref.delete().await()
        incrementChaptersCount(firestore, workId, -1)
        touchChapters(config, workId)
        invalidateClientCache(config)
        return tgResult
    }

    suspend fun deleteAllChapters(
        config: NebulaConfig,
        workId: String,
        telegramClient: TelegramClient
    ): TelegramDeleteResult {
        val firestore = db(config)
        val snap = firestore.collection("works").document(workId).collection("chapters").get().await()
        val allIds = mutableListOf<Long>()
        snap.documents.forEach { d ->
            val ids = (d.get("pageMessageIds") as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }.orEmpty()
            allIds.addAll(ids)
        }

        val tgResult = if (allIds.isNotEmpty() && config.isTelegramConfigured) {
            telegramClient.deleteMessages(config.telegramBotToken, config.telegramChatId, allIds)
        } else {
            TelegramDeleteResult(0, 0)
        }

        snap.documents.chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }

        firestore.collection("works").document(workId).update("chaptersCount", 0).await()
        touchChapters(config, workId)
        invalidateClientCache(config)
        return tgResult
    }

    suspend fun fetchShopItems(config: NebulaConfig): List<ShopItem> {
        val snap = db(config).collection("shop_items").get().await()
        return snap.documents.map { doc ->
            ShopItem(
                id = doc.id,
                name = doc.getString("name").orEmpty(),
                type = doc.getString("type").orEmpty().ifBlank { "avatar" },
                rarity = doc.getString("rarity").orEmpty().ifBlank { "common" },
                price = (doc.get("price") as? Number)?.toInt() ?: 0,
                chance = (doc.get("chance") as? Number)?.toInt() ?: 0,
                asset = doc.getString("asset").orEmpty(),
                telegramFileId = doc.getString("telegramFileId"),
                createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
            )
        }.sortedByDescending { it.createdAtMillis }
    }

    suspend fun addShopItem(
        config: NebulaConfig,
        name: String,
        type: String,
        rarity: String,
        price: Int,
        chance: Int,
        uploadedFileId: String?
    ) {
        val finalAsset = if (type == "frame") "frame-$rarity" else uploadedFileId.orEmpty()
        val data = hashMapOf<String, Any?>(
            "name" to name.trim(),
            "type" to type,
            "price" to price,
            "rarity" to rarity,
            "chance" to chance,
            "asset" to finalAsset,
            "telegramFileId" to if (type == "avatar") uploadedFileId else null,
            "createdAt" to FieldValue.serverTimestamp()
        )
        db(config).collection("shop_items").add(data).await()
    }

    suspend fun deleteShopItem(config: NebulaConfig, itemId: String) {
        db(config).collection("shop_items").document(itemId).delete().await()
    }

    suspend fun touchChapters(config: NebulaConfig, workId: String) {
        try {
            db(config).collection("works").document(workId)
                .update("chaptersUpdatedAt", FieldValue.serverTimestamp())
                .await()
        } catch (_: Exception) {
        }
    }

    suspend fun invalidateClientCache(config: NebulaConfig) {
        try {
            db(config).collection("config").document("app")
                .set(
                    mapOf(
                        "version" to System.currentTimeMillis(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                .await()
        } catch (_: Exception) {
        }
    }

    private suspend fun incrementChaptersCount(firestore: FirebaseFirestore, workId: String, delta: Int) {
        try {
            val workRef = firestore.collection("works").document(workId)
            val snap = workRef.get().await()
            if (snap.exists()) {
                val current = (snap.get("chaptersCount") as? Number)?.toInt() ?: 0
                workRef.update("chaptersCount", (current + delta).coerceAtLeast(0)).await()
            }
        } catch (_: Exception) {
        }
    }

    private fun DocumentSnapshot.toWork(): Work = Work(
        id = id,
        title = getString("title").orEmpty(),
        type = getString("type").orEmpty().ifBlank { "Manga" },
        status = getString("status").orEmpty().ifBlank { "En emisión" },
        author = getString("author").orEmpty(),
        artist = getString("artist").orEmpty(),
        synopsis = getString("synopsis").orEmpty(),
        genres = (get("genres") as? List<*>)?.mapNotNull { it?.toString() }.orEmpty(),
        altTitles = (get("altTitles") as? List<*>)?.mapNotNull { it?.toString() }.orEmpty(),
        year = (get("year") as? Number)?.toInt(),
        demographic = getString("demographic").orEmpty(),
        tags = (get("tags") as? List<*>)?.mapNotNull { it?.toString() }.orEmpty(),
        rating = (get("rating") as? Number)?.toDouble() ?: 0.0,
        featured = getBoolean("featured") ?: false,
        featuredAt = (get("featuredAt") as? Number)?.toLong(),
        cover = getString("cover").orEmpty(),
        banner = getString("banner").orEmpty(),
        maintenanceNotice = getString("maintenanceNotice").orEmpty(),
        maintenanceNoticeVersion = (get("maintenanceNoticeVersion") as? Number)?.toLong() ?: 0L,
        chaptersCount = (get("chaptersCount") as? Number)?.toInt() ?: 0,
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
        updatedAtMillis = getTimestamp("updatedAt")?.toDate()?.time ?: 0L
    )

    private fun DocumentSnapshot.toChapter(): Chapter = Chapter(
        id = id,
        number = (get("number") as? Number)?.toDouble() ?: 0.0,
        title = getString("title").orEmpty(),
        pages = (get("pages") as? List<*>)?.mapNotNull { it?.toString() }.orEmpty(),
        pageMessageIds = (get("pageMessageIds") as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }.orEmpty(),
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
        updatedAtMillis = getTimestamp("updatedAt")?.toDate()?.time ?: 0L
    )
}
