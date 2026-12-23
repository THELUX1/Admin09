package com.example.worker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Metadatos persistentes de cada segmento subido a Telegram.
 */
data class SegmentUploadMeta(
    val index: Int,
    val fileId: String,
    val messageId: Long,
    val yStart: Int,
    val yEnd: Int,
    val height: Int,
    val width: Int,
    val format: String,
    val originalImageId: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("index", index)
        put("fileId", fileId)
        put("messageId", messageId)
        put("yStart", yStart)
        put("yEnd", yEnd)
        put("height", height)
        put("width", width)
        put("format", format)
        put("originalImageId", originalImageId)
    }

    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "index" to index,
        "fileId" to fileId,
        "messageId" to messageId,
        "yStart" to yStart,
        "yEnd" to yEnd,
        "height" to height,
        "width" to width,
        "format" to format,
        "originalImageId" to originalImageId
    )

    companion object {
        fun fromJson(obj: JSONObject): SegmentUploadMeta = SegmentUploadMeta(
            index = obj.getInt("index"),
            fileId = obj.getString("fileId"),
            messageId = obj.getLong("messageId"),
            yStart = obj.getInt("yStart"),
            yEnd = obj.getInt("yEnd"),
            height = obj.getInt("height"),
            width = obj.getInt("width"),
            format = obj.optString("format", ImageSegmenter.OUTPUT_FORMAT),
            originalImageId = obj.optString("originalImageId", "")
        )
    }
}

/**
 * Metadatos completos de una página original (normal o segmented).
 */
data class PageUploadMeta(
    val index: Int,
    val originalImageId: String,
    val type: String, // "normal" o "segmented"
    val format: String,
    val fileId: String = "",
    val messageId: Long = 0L,
    val originalWidth: Int = 0,
    val originalHeight: Int = 0,
    val segmentCount: Int = 0,
    val segments: List<SegmentUploadMeta> = emptyList()
) {
    val isSegmented: Boolean get() = type == TYPE_SEGMENTED

    fun toJson(): JSONObject = JSONObject().apply {
        put("index", index)
        put("originalImageId", originalImageId)
        put("type", type)
        put("format", format)
        if (isSegmented) {
            put("originalWidth", originalWidth)
            put("originalHeight", originalHeight)
            put("segmentCount", segmentCount)
            put("segments", JSONArray().apply { segments.forEach { put(it.toJson()) } })
        } else {
            put("fileId", fileId)
            put("messageId", messageId)
        }
    }

    fun toFirestoreMap(): Map<String, Any?> {
        return if (isSegmented) {
            mapOf(
                "index" to index,
                "originalImageId" to originalImageId,
                "type" to TYPE_SEGMENTED,
                "originalWidth" to originalWidth,
                "originalHeight" to originalHeight,
                "segmentCount" to segmentCount,
                "format" to format,
                "segments" to segments.sortedBy { it.index }.map { it.toFirestoreMap() }
            )
        } else {
            mapOf(
                "index" to index,
                "originalImageId" to originalImageId,
                "type" to TYPE_NORMAL,
                "fileId" to fileId,
                "messageId" to messageId,
                "format" to format
            )
        }
    }

    companion object {
        const val TYPE_NORMAL = "normal"
        const val TYPE_SEGMENTED = "segmented"

        fun fromJson(obj: JSONObject): PageUploadMeta {
            val type = obj.optString("type", TYPE_NORMAL)
            val segmentsArr = obj.optJSONArray("segments")
            val segments = if (segmentsArr != null) {
                List(segmentsArr.length()) { i -> SegmentUploadMeta.fromJson(segmentsArr.getJSONObject(i)) }
            } else {
                emptyList()
            }
            return PageUploadMeta(
                index = obj.getInt("index"),
                originalImageId = obj.optString("originalImageId", "p${obj.getInt("index")}"),
                type = type,
                format = obj.optString("format", ""),
                fileId = obj.optString("fileId", ""),
                messageId = obj.optLong("messageId", 0L),
                originalWidth = obj.optInt("originalWidth", 0),
                originalHeight = obj.optInt("originalHeight", 0),
                segmentCount = obj.optInt("segmentCount", segments.size),
                segments = segments
            )
        }
    }
}

/**
 * Estado parcial en disco para evitar subir dos veces el mismo segmento ante reintentos o cierres.
 */
data class InProgressSegmentedPage(
    val pageIndex: Int,
    val originalImageId: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val segmentCount: Int,
    val format: String,
    val uploadedSegments: List<SegmentUploadMeta>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pageIndex", pageIndex)
        put("originalImageId", originalImageId)
        put("originalWidth", originalWidth)
        put("originalHeight", originalHeight)
        put("segmentCount", segmentCount)
        put("format", format)
        put("uploadedSegments", JSONArray().apply { uploadedSegments.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject): InProgressSegmentedPage {
            val arr = obj.optJSONArray("uploadedSegments")
            val segs = if (arr != null) {
                List(arr.length()) { i -> SegmentUploadMeta.fromJson(arr.getJSONObject(i)) }
            } else emptyList()
            return InProgressSegmentedPage(
                pageIndex = obj.getInt("pageIndex"),
                originalImageId = obj.getString("originalImageId"),
                originalWidth = obj.getInt("originalWidth"),
                originalHeight = obj.getInt("originalHeight"),
                segmentCount = obj.getInt("segmentCount"),
                format = obj.optString("format", ImageSegmenter.OUTPUT_FORMAT),
                uploadedSegments = segs
            )
        }
    }
}

data class JobUploadCheckpoint(
    val completedPages: List<PageUploadMeta> = emptyList(),
    val inProgressPage: InProgressSegmentedPage? = null
) {
    fun hasAnySegmentedPage(): Boolean = completedPages.any { it.isSegmented }

    fun toFlatFileIds(): List<String> = buildList {
        completedPages.sortedBy { it.index }.forEach { page ->
            if (page.isSegmented) {
                page.segments.sortedBy { it.index }.forEach { add(it.fileId) }
            } else {
                add(page.fileId)
            }
        }
    }

    fun toFlatMessageIds(): List<Long> = buildList {
        completedPages.sortedBy { it.index }.forEach { page ->
            if (page.isSegmented) {
                page.segments.sortedBy { it.index }.forEach { add(it.messageId) }
            } else {
                add(page.messageId)
            }
        }
    }

    /**
     * Valida integridad completa antes de registrar en Firestore.
     */
    fun validateForFirestore(expectedPageCount: Int): String? {
        if (completedPages.size != expectedPageCount) {
            return "Páginas completadas (${completedPages.size}) no coincide con el total ($expectedPageCount)."
        }
        val sorted = completedPages.sortedBy { it.index }
        sorted.forEachIndexed { idx, page ->
            if (page.index != idx) {
                return "Orden de páginas inconsistente en índice $idx."
            }
            if (page.isSegmented) {
                if (page.segmentCount <= 0 || page.segments.size != page.segmentCount) {
                    return "Imagen ${page.index + 1} incompleta (${page.segments.size}/${page.segmentCount} segmentos)."
                }
                val segs = page.segments.sortedBy { it.index }
                var expectedY = 0
                segs.forEachIndexed { sIdx, seg ->
                    if (seg.index != sIdx) {
                        return "Orden inválido en segmento $sIdx de imagen ${page.index + 1}."
                    }
                    if (seg.fileId.isBlank()) {
                        return "Segmento $sIdx de imagen ${page.index + 1} no tiene file_id de Telegram."
                    }
                    if (seg.yStart != expectedY || seg.yEnd <= seg.yStart || seg.height != (seg.yEnd - seg.yStart)) {
                        return "Coordenadas discontinuas en segmento $sIdx de imagen ${page.index + 1}."
                    }
                    expectedY = seg.yEnd
                }
                if (expectedY != page.originalHeight) {
                    return "Altura total reconstruida ($expectedY) no coincide con la original (${page.originalHeight}) en imagen ${page.index + 1}."
                }
            } else {
                if (page.fileId.isBlank()) {
                    return "Imagen ${page.index + 1} no tiene file_id de Telegram."
                }
            }
        }
        return null
    }
}

/**
 * Almacena checkpoints atómicos por job en filesDir/nebula_upload_state/
 * sin alterar el esquema SQLite existente ni sufrir el límite de CursorWindow.
 */
object UploadCheckpointStore {
    private const val DIR_NAME = "nebula_upload_state"

    private fun stateFile(context: Context, jobId: Long): File {
        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        return File(dir, "job_$jobId.json")
    }

    fun load(context: Context, jobId: Long): JobUploadCheckpoint? {
        val file = stateFile(context, jobId)
        if (!file.exists()) return null
        return try {
            val root = JSONObject(file.readText())
            val pagesArr = root.optJSONArray("completedPages") ?: JSONArray()
            val pages = List(pagesArr.length()) { i -> PageUploadMeta.fromJson(pagesArr.getJSONObject(i)) }
            val inProgress = root.optJSONObject("inProgressPage")?.let { InProgressSegmentedPage.fromJson(it) }
            JobUploadCheckpoint(completedPages = pages, inProgressPage = inProgress)
        } catch (_: Exception) {
            null
        }
    }

    fun save(context: Context, jobId: Long, checkpoint: JobUploadCheckpoint) {
        val target = stateFile(context, jobId)
        val temp = File(target.parentFile, "${target.name}.tmp")
        val root = JSONObject().apply {
            put("completedPages", JSONArray().apply {
                checkpoint.completedPages.forEach { put(it.toJson()) }
            })
            if (checkpoint.inProgressPage != null) {
                put("inProgressPage", checkpoint.inProgressPage.toJson())
            }
        }
        temp.writeText(root.toString())
        if (!temp.renameTo(target)) {
            target.writeText(root.toString())
            temp.delete()
        }
    }

    fun delete(context: Context, jobId: Long) {
        try {
            val file = stateFile(context, jobId)
            if (file.exists()) file.delete()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            if (tmp.exists()) tmp.delete()
        } catch (_: Exception) {
        }
    }
}
