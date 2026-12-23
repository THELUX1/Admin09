package com.example.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.ChapterNumberParser
import com.example.data.model.NebulaConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class PageDescriptor(
    val displayName: String,
    val mimeType: String,
    val zipEntryName: String? = null,
    val documentUri: Uri? = null
)

class InvalidArchiveException(message: String) : IllegalStateException(message)

/**
 * Extractor eficiente y seguro contra OOM / ANR / pérdida de permisos SAF.
 * - Copia los archivos importados manualmente a almacenamiento interno (`filesDir/nebula_queue/`).
 * - Usa ZipFile de acceso aleatorio O(1) en lugar de re-escanear ZipInputStream por cada página.
 * - Detecta archivos corruptos o RAR/CBR renombrados a CBZ.
 */
object ZipAndFolderExtractor {

    private const val QUEUE_DIR_NAME = "nebula_queue"
    private const val COPY_BUFFER_SIZE = 64 * 1024

    fun getQueueDir(context: Context): File {
        val dir = File(context.filesDir, QUEUE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isLocalQueueFile(uriString: String): Boolean {
        return uriString.startsWith("file://") && uriString.contains("/$QUEUE_DIR_NAME/")
    }

    fun deleteLocalQueueFile(uriString: String) {
        try {
            if (!isLocalQueueFile(uriString)) return
            val path = Uri.parse(uriString).path ?: return
            val file = File(path)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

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
     * Copia un archivo ZIP/CBZ desde un Uri (content:// o file://) a una copia local
     * persistente en filesDir/nebula_queue/ usando buffer de 64 KB.
     */
    fun copyUriToQueueFile(context: Context, uri: Uri, displayName: String): File {
        val safeName = displayName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            .take(80)
            .ifBlank { "chapter.cbz" }
        val target = File(getQueueDir(context), "${UUID.randomUUID()}_$safeName")
        streamUriToFile(context, uri, target)
        return target
    }

    /**
     * Copia un archivo SAF a un destino temporal en cacheDir para poder leerlo con ZipFile O(1).
     */
    fun copyUriToTempArchive(context: Context, uri: Uri): File {
        val target = File(context.cacheDir, "nebula_tmp_${UUID.randomUUID()}.cbz")
        streamUriToFile(context, uri, target)
        return target
    }

    private fun streamUriToFile(context: Context, uri: Uri, target: File) {
        try {
            val input = if (uri.scheme == "file" && uri.path != null) {
                FileInputStream(File(uri.path!!))
            } else {
                context.contentResolver.openInputStream(uri)
            } ?: throw InvalidArchiveException("No se pudo abrir el archivo (permiso denegado o no existe).")

            input.buffered(COPY_BUFFER_SIZE).use { src ->
                FileOutputStream(target).buffered(COPY_BUFFER_SIZE).use { dst ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var total = 0L
                    var read: Int
                    while (src.read(buffer).also { read = it } != -1) {
                        dst.write(buffer, 0, read)
                        total += read
                    }
                    if (total == 0L) {
                        throw InvalidArchiveException("El archivo está vacío (0 bytes).")
                    }
                }
            }
            validateZipHeader(target)
        } catch (e: Exception) {
            if (target.exists()) target.delete()
            throw e
        }
    }

    private fun validateZipHeader(file: File) {
        FileInputStream(file).use { fis ->
            val header = ByteArray(4)
            val read = fis.read(header)
            if (read < 4) {
                throw InvalidArchiveException("Archivo demasiado pequeño o dañado.")
            }
            // ZIP/CBZ magic bytes: PK\x03\x04, PK\x05\x06 (empty zip), PK\x07\x08 (spanned zip)
            val isZip = header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            val isRar = header[0] == 0x52.toByte() && header[1] == 0x61.toByte() && header[2] == 0x72.toByte()
            val is7z = header[0] == 0x37.toByte() && header[1] == 0x7A.toByte()
            if (isRar) {
                throw InvalidArchiveException("El archivo está en formato RAR/CBR. Conviértelo a ZIP/CBZ.")
            }
            if (is7z) {
                throw InvalidArchiveException("El archivo está en formato 7z. Conviértelo a ZIP/CBZ.")
            }
            if (!isZip) {
                throw InvalidArchiveException("El archivo no es un ZIP/CBZ válido.")
            }
        }
    }

    /**
     * Lista las páginas de un ZipFile local ya abierto en orden natural.
     */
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

    /**
     * Acceso O(1) a una página dentro de un ZipFile abierto.
     */
    fun readEntryBytes(zipFile: ZipFile, entryName: String): ByteArray {
        val entry = zipFile.getEntry(entryName)
            ?: throw InvalidArchiveException("No se encontró la página '$entryName' en el ZIP/CBZ.")
        zipFile.getInputStream(entry).buffered(COPY_BUFFER_SIZE).use { input ->
            val out = ByteArrayOutputStream(entry.size.takeIf { it in 1..(64 * 1024 * 1024) }?.toInt() ?: 65536)
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    /**
     * Lista páginas desde un archivo local o URI SAF.
     */
    fun listPagesFromArchiveFile(file: File): List<PageDescriptor> {
        validateZipHeader(file)
        return ZipFile(file).use { zip -> listPagesFromZipFile(zip) }
    }

    fun listPagesFromFolder(context: Context, folderUri: Uri): List<PageDescriptor> {
        val dir = DocumentFile.fromTreeUri(context, folderUri)
            ?: DocumentFile.fromSingleUri(context, folderUri)
            ?: throw InvalidArchiveException("No se pudo acceder a la carpeta del capítulo.")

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
        return context.contentResolver.openInputStream(uri)?.buffered(COPY_BUFFER_SIZE)?.use { it.readBytes() }
            ?: throw InvalidArchiveException("No se pudo leer el archivo: $uri")
    }
}
