package com.example.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.ChapterNumberParser
import com.example.data.model.NebulaConstants
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

data class PageDescriptor(
    val displayName: String,
    val mimeType: String,
    val zipEntryName: String? = null,
    val documentUri: Uri? = null
)

/**
 * Extrae y lee páginas de capítulos desde archivos ZIP/CBZ o carpetas SAF con imágenes,
 * ordenando naturalmente y evitando cargar todo el capítulo en RAM a la vez.
 */
object ZipAndFolderExtractor {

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

    fun listPagesFromArchive(context: Context, archiveUri: Uri): List<PageDescriptor> {
        val pages = mutableListOf<PageDescriptor>()
        context.contentResolver.openInputStream(archiveUri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zis ->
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

    fun listPagesFromDocumentFile(folder: DocumentFile): List<PageDescriptor> {
        return folder.listFiles()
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

    fun readZipEntryBytes(context: Context, archiveUri: Uri, targetEntryName: String): ByteArray {
        context.contentResolver.openInputStream(archiveUri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name == targetEntryName) {
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (zis.read(buffer).also { read = it } != -1) {
                            out.write(buffer, 0, read)
                        }
                        zis.closeEntry()
                        return out.toByteArray()
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        throw IllegalStateException("No se encontró la página '$targetEntryName' en el ZIP/CBZ.")
    }

    fun readUriBytes(context: Context, uri: Uri): ByteArray {
        return context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("No se pudo leer el archivo: $uri")
    }
}
