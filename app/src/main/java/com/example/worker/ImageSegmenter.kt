package com.example.worker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Plan determinista de segmentos verticales para una imagen grande (> 15 MB).
 * Garantiza continuidad exacta: primer segmento en Y=0, cada segmento inicia
 * exactamente donde terminó el anterior, y el último cubre todos los píxeles restantes.
 */
data class SegmentSlicePlan(
    val index: Int,
    val yStart: Int,
    val yEnd: Int,
    val height: Int
)

data class ImageSegmentationPlan(
    val originalImageId: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val rawWidth: Int,
    val rawHeight: Int,
    val exifOrientation: Int,
    val targetFormat: String = ImageSegmenter.OUTPUT_FORMAT,
    val slices: List<SegmentSlicePlan>
) {
    val segmentCount: Int get() = slices.size
}

/**
 * Divide automáticamente imágenes mayores a 15 MB en segmentos verticales de ~2000 px
 * conservando ancho y orientación originales, sin huecos ni superposiciones, y
 * codificando cada segmento a WebP de alta calidad con gestión estricta de memoria.
 */
object ImageSegmenter {

    const val SEGMENT_THRESHOLD_BYTES: Long = 15L * 1024L * 1024L
    const val TARGET_SEGMENT_HEIGHT_PX: Int = 2_000
    const val WEBP_QUALITY: Int = 90
    const val OUTPUT_FORMAT: String = "webp"
    const val OUTPUT_MIME_TYPE: String = "image/webp"

    fun needsSegmentation(fileSizeBytes: Long): Boolean = fileSizeBytes > SEGMENT_THRESHOLD_BYTES

    fun buildOriginalImageId(pageIndex: Int, fileName: String): String {
        val base = fileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .replace(Regex("""[^a-zA-Z0-9_-]"""), "_")
            .trim('_')
            .take(40)
            .ifBlank { "page" }
        return "p${pageIndex}_$base"
    }

    /**
     * Inspecciona dimensiones y orientación EXIF sin cargar píxeles en memoria.
     */
    fun planSegments(imageFile: File, originalImageId: String): ImageSegmentationPlan {
        if (!imageFile.exists() || imageFile.length() <= 0L) {
            throw IOException("No se encontró el archivo de imagen para segmentar.")
        }

        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            inScaled = false
        }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) {
            throw IOException("No se pudieron leer las dimensiones de la imagen para segmentarla.")
        }

        val orientation = readExifOrientation(imageFile)
        val swapsAxes = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE

        val origW = if (swapsAxes) rawH else rawW
        val origH = if (swapsAxes) rawW else rawH

        val slices = buildExactSlices(origH)
        return ImageSegmentationPlan(
            originalImageId = originalImageId,
            originalWidth = origW,
            originalHeight = origH,
            rawWidth = rawW,
            rawHeight = rawH,
            exifOrientation = orientation,
            slices = slices
        )
    }

    /**
     * Construye cortes exactos [0, H) sin huecos ni solapamientos.
     */
    fun buildExactSlices(totalHeight: Int, targetHeight: Int = TARGET_SEGMENT_HEIGHT_PX): List<SegmentSlicePlan> {
        require(totalHeight > 0) { "La altura de la imagen debe ser positiva." }
        require(targetHeight > 0) { "La altura objetivo debe ser positiva." }

        val slices = mutableListOf<SegmentSlicePlan>()
        var y = 0
        var index = 0
        while (y < totalHeight) {
            val yEnd = minOf(y + targetHeight, totalHeight)
            slices.add(
                SegmentSlicePlan(
                    index = index,
                    yStart = y,
                    yEnd = yEnd,
                    height = yEnd - y
                )
            )
            y = yEnd
            index++
        }
        return slices
    }

    /**
     * Abre un BitmapRegionDecoder si el formato lo soporta (JPEG/PNG/WebP y HEIF/AVIF en API 31+).
     * El llamador debe cerrar/reciclar el decoder en finally.
     */
    fun openRegionDecoderOrNull(imageFile: File): BitmapRegionDecoder? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(imageFile.absolutePath)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(imageFile.absolutePath, false)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extrae únicamente el segmento indicado usando BitmapRegionDecoder, aplica la
     * orientación EXIF exacta sin redimensionar y codifica a WebP de alta calidad.
     * Si BitmapRegionDecoder no soporta el formato, utiliza el Bitmap completo de respaldo.
     */
    fun encodeSegmentToWebp(
        imageFile: File,
        plan: ImageSegmentationPlan,
        slice: SegmentSlicePlan,
        regionDecoder: BitmapRegionDecoder?,
        fallbackFullBitmap: () -> Bitmap
    ): ByteArray {
        var rawSlice: Bitmap? = null
        var orientedSlice: Bitmap? = null
        var ownsOriented = false

        try {
            val decodeOpts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inSampleSize = 1
                inScaled = false
            }

            if (regionDecoder != null) {
                val srcRect = mapOrientedSliceToRawRect(
                    rawW = plan.rawWidth,
                    rawH = plan.rawHeight,
                    yStart = slice.yStart,
                    yEnd = slice.yEnd,
                    orientation = plan.exifOrientation
                )
                rawSlice = regionDecoder.decodeRegion(srcRect, decodeOpts)
                    ?: throw IOException("No se pudo decodificar el segmento ${slice.index} (Y=${slice.yStart}..${slice.yEnd}).")
                orientedSlice = applyOrientation(rawSlice, plan.exifOrientation)
                ownsOriented = orientedSlice !== rawSlice
            } else {
                val full = fallbackFullBitmap()
                orientedSlice = Bitmap.createBitmap(
                    full,
                    0,
                    slice.yStart,
                    plan.originalWidth,
                    slice.height
                )
                ownsOriented = orientedSlice !== full
            }

            val finalBitmap = orientedSlice
                ?: throw IOException("Segmento ${slice.index} vacío.")

            if (finalBitmap.width != plan.originalWidth || finalBitmap.height != slice.height) {
                throw IOException(
                    "Dimensiones inesperadas en segmento ${slice.index}: " +
                        "${finalBitmap.width}x${finalBitmap.height} (esperado ${plan.originalWidth}x${slice.height})."
                )
            }

            return compressToWebp(finalBitmap)
        } finally {
            if (ownsOriented) {
                orientedSlice?.let { if (!it.isRecycled) it.recycle() }
            }
            rawSlice?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    /**
     * Decodifica el bitmap completo ya orientado (solo como respaldo si el codec
     * no soporta BitmapRegionDecoder).
     */
    fun decodeFullOrientedBitmap(imageFile: File, orientation: Int): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            inScaled = false
        }
        val raw = BitmapFactory.decodeFile(imageFile.absolutePath, opts)
            ?: throw IOException("No se pudo decodificar la imagen completa para segmentación.")
        val oriented = applyOrientation(raw, orientation)
        if (oriented !== raw && !raw.isRecycled) {
            raw.recycle()
        }
        return oriented
    }

    private fun readExifOrientation(imageFile: File): Int {
        return try {
            val exif = ExifInterface(imageFile.absolutePath)
            exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun mapOrientedSliceToRawRect(
        rawW: Int,
        rawH: Int,
        yStart: Int,
        yEnd: Int,
        orientation: Int
    ): Rect {
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                Rect(0, rawH - yEnd, rawW, rawH - yStart)

            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSPOSE ->
                Rect(yStart, 0, yEnd, rawH)

            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSVERSE ->
                Rect(rawW - yEnd, 0, rawW - yStart, rawH)

            else ->
                Rect(0, yStart, rawW, yEnd)
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
    }

    private fun compressToWebp(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream(256 * 1024)
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val ok = bitmap.compress(format, WEBP_QUALITY, out)
        if (!ok || out.size() == 0) {
            throw IOException("Error al codificar segmento en formato WebP.")
        }
        return out.toByteArray()
    }

    fun formatExtensionFromMime(mimeType: String, fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in setOf("jpg", "jpeg", "png", "webp", "avif", "gif")) {
            return if (ext == "jpeg") "jpg" else ext
        }
        return when (mimeType.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/avif" -> "avif"
            "image/gif" -> "gif"
            else -> "jpg"
        }
    }
}
