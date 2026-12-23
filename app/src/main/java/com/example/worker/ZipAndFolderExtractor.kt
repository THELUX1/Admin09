package com.example.worker

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.ChapterNumberParser
import com.example.data.model.NebulaConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class PageDescriptor(
    val displayName: String,
    val mimeType: String,
    val zipEntryName: String? = null,
    val documentUri: Uri? = null
)

/**
 * Extrae y lee páginas de capítulos desde archivos ZIP/CBZ o carpetas SAF con imágenes,
 * ordenando naturalmente y usando ZipFile para lectura O(1) sin saturar RAM ni SAF.
 */
object ZipAndFolderExtractor {

    private const val QUEUE_DIR_NAME = "nebula_queue"

    fun isImageFile(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val lower = name.lowercase()
        if (lower.startsWith("__") || lower.contains("/.") || lower.startsWith(".")) return false
        val ext = lower.substringAfterLast('.', "")
        return ext in NebulaConstants.IMAGE_EXTENSIONS
    }

    fun isArchiveFile(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val ext = name.lowercase().substringAfterLast('.', "")
        return ext in NebulaConstants.ARCHIVE_EXTENSIONS
    }

    fun mimeTypeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
    }

    /**
     * Copia un ZIP/CBZ desde un URI SAF al almacenamiento interno de cola (nebula_queue)
     * y valida la firma PK para detectar archivos RAR/7z renombrados a .cbz.
     */
    fun copyArchiveToLocalQueue(context: Context, sourceUri: Uri, originalName: String): File {
        val queueDir = File(context.filesDir, QUEUE_DIR_NAME).apply { mkdirs() }
        val ext = originalName.substringAfterLast('.', "cbz").lowercase().let {
            if (it in NebulaConstants.ARCHIVE_EXTENSIONS) it else "cbz"
        }
        val destFile = File(queueDir, "${System.currentTimeMillis()}_${UUID.randomUUID()}.$ext")
        try {
            val input = if (sourceUri.scheme == "file" && sourceUri.path != null) {
                File(sourceUri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(sourceUri)
            } ?: throw IOException("No se pudo abrir el archivo: $originalName")

            input.use { raw ->
                destFile.outputStream().buffered(64 * 1024).use { out ->
                    raw.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            validateZipHeader(destFile, originalName)
            return destFile
        } catch (e: Exception) {
            destFile.delete()
            throw e
        }
    }

    fun copyArchiveToTempFile(context: Context, sourceUri: Uri): File {
        val tempFile = File(context.cacheDir, "zip_${System.currentTimeMillis()}_${UUID.randomUUID()}.zip")
        try {
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: throw IOException("No se pudo abrir el archivo comprimido.")
            input.use { raw ->
                tempFile.outputStream().buffered(64 * 1024).use { out ->
                    raw.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            validateZipHeader(tempFile, sourceUri.lastPathSegment ?: "archivo")
            return tempFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun deleteLocalQueueFile(sourceUriString: String) {
        try {
            val uri = Uri.parse(sourceUriString)
            if (uri.scheme != "file") return
            val path = uri.path ?: return
            val file = File(path)
            if (file.parentFile?.name == QUEUE_DIR_NAME && file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun validateZipHeader(file: File, displayName: String) {
        if (!file.exists() || file.length() < 4L) {
            throw IOException("El archivo \"$displayName\" está vacío o dañado.")
        }
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        val isZip = header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        if (!isZip) {
            val isRar = header[0] == 0x52.toByte() && header[1] == 0x61.toByte() &&
                header[2] == 0x72.toByte() && header[3] == 0x21.toByte()
            val is7z = header[0] == 0x37.toByte() && header[1] == 0x7A.toByte() &&
                header[2] == 0xBC.toByte() && header[3] == 0xAF.toByte()
            val reason = when {
                isRar -> "es un RAR/CBR renombrado a .cbz/.zip. Conviértelo a ZIP/CBZ."
                is7z -> "es un archivo 7z renombrado. Conviértelo a ZIP/CBZ."
                else -> "no es un archivo ZIP/CBZ válido."
            }
            throw IOException("\"$displayName\" $reason")
        }
    }

    fun listPagesFromZipFile(zipFile: ZipFile): List<PageDescriptor> {
        val pages = mutableListOf<PageDescriptor>()
        val entries = zipFile.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory && isImageFile(entry.name)) {
                pages.add(
                    PageDescriptor(
                        displayName = entry.name.substringAfterLast('/'),
                        mimeType = mimeTypeFor(entry.name),
                        zipEntryName = entry.name
                    )
                )
            }
        }
        return pages.sortedWith { a, b ->
            ChapterNumberParser.naturalCompare(a.zipEntryName.orEmpty(), b.zipEntryName.orEmpty())
        }
    }

    fun readZipFileEntryBytes(zipFile: ZipFile, targetEntryName: String): ByteArray {
        val entry = zipFile.getEntry(targetEntryName)
            ?: throw IOException("No se encontró la página '$targetEntryName' en el ZIP/CBZ.")
        zipFile.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream(entry.size.takeIf { it in 1L..16_000_000L }?.toInt() ?: 32 * 1024)
            input.copyTo(out, bufferSize = 32 * 1024)
            return out.toByteArray()
        }
    }

    fun listPagesFromArchive(context: Context, archiveUri: Uri): List<PageDescriptor> {
        if (archiveUri.scheme == "file" && archiveUri.path != null) {
            val file = File(archiveUri.path!!)
            ZipFile(file).use { return listPagesFromZipFile(it) }
        }

        val pages = mutableListOf<PageDescriptor>()
        context.contentResolver.openInputStream(archiveUri)?.use { raw ->
            ZipInputStream(raw.buffered(64 * 1024)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && isImageFile(entry.name)) {
                        pages.add(
                            PageDescriptor(
                                displayName = entry.name.substringAfterLast('/'),
                                mimeType = mimeTypeFor(entry.name),
                                zipEntryName = entry.name
                            )
                        )
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalStateException("No se pudo abrir el archivo comprimido: $archiveUri")

        return pages.sortedWith { a, b ->
            ChapterNumberParser.naturalCompare(a.zipEntryName.orEmpty(), b.zipEntryName.orEmpty())
        }
    }

    fun listPagesFromFolder(context: Context, folderUri: Uri): List<PageDescriptor> {
        val dir = DocumentFile.fromTreeUri(context, folderUri)
            ?: DocumentFile.fromSingleUri(context, folderUri)
            ?: throw IllegalStateException("No se pudo acceder a la carpeta del capítulo.")

        return dir.listFiles()
            .filter { it.isFile && isImageFile(it.name) }
            .sortedWith { a, b ->
                ChapterNumberParser.naturalCompare(a.name.orEmpty(), b.name.orEmpty())
            }
            .map { file ->
                val name = file.name.orEmpty()
                PageDescriptor(
                    displayName = name,
                    mimeType = file.type ?: mimeTypeFor(name),
                    documentUri = file.uri
                )
            }
    }

    fun readUriBytes(context: Context, uri: Uri): ByteArray {
        return context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("No se pudo leer el archivo: $uri")
    }

    fun getZipEntrySize(zipFile: ZipFile, targetEntryName: String): Long {
        return zipFile.getEntry(targetEntryName)?.size ?: -1L
    }

    fun extractZipEntryToFile(zipFile: ZipFile, targetEntryName: String, destFile: File): Long {
        val entry = zipFile.getEntry(targetEntryName)
            ?: throw IOException("No se encontró la página '$targetEntryName' en el ZIP/CBZ.")
        zipFile.getInputStream(entry).use { input ->
            destFile.outputStream().buffered(64 * 1024).use { out ->
                return input.copyTo(out, bufferSize = 64 * 1024)
            }
        }
    }

    fun getUriFileSize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
                } else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    fun copyUriToFile(context: Context, uri: Uri, destFile: File): Long {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir el archivo: $uri")
        input.use { raw ->
            destFile.outputStream().buffered(64 * 1024).use { out ->
                return raw.copyTo(out, bufferSize = 64 * 1024)
            }
        }
    }
}
