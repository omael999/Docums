package com.docufusion.app.io

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class DocType { PDF, DOCX, PPTX, XLSX, IMAGE, LEGACY_OFFICE, UNKNOWN }

data class LocalFile(val file: File, val name: String, val type: DocType, val sourceUri: Uri? = null)

object Mime {
    const val PDF = "application/pdf"
    const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    fun of(type: DocType) = when (type) {
        DocType.PDF -> PDF
        DocType.DOCX -> DOCX
        DocType.PPTX -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        DocType.XLSX -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        DocType.IMAGE -> "image/*"
        else -> "application/octet-stream"
    }
}

/**
 * Todos los documentos se copian primero a la caché de la app: así los procesos pesados
 * trabajan sobre archivos locales (rápido y sin cierres por permisos del proveedor),
 * y el original del usuario nunca se modifica hasta que él decide guardar.
 */
class FileStore(private val context: Context) {
    private val importDir = File(context.cacheDir, "import").apply { mkdirs() }
    val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
    val tempDir = File(context.cacheDir, "tmp").apply { mkdirs() }

    fun displayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "documento"
    }

    fun typeOf(name: String, mime: String?): DocType {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            mime == Mime.PDF || ext == "pdf" -> DocType.PDF
            mime == Mime.DOCX || ext == "docx" || ext == "docm" || ext == "dotx" -> DocType.DOCX
            ext == "pptx" || ext == "ppsx" -> DocType.PPTX
            ext == "xlsx" || ext == "xlsm" -> DocType.XLSX
            ext in Converter.EXTENSIONS -> DocType.LEGACY_OFFICE   // se convierte al abrirlo
            mime?.startsWith("image/") == true || ext in setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "bmp") -> DocType.IMAGE
            else -> DocType.UNKNOWN
        }
    }

    /** Copia el contenido de [uri] a la caché. Llamar desde una corrutina. */
    suspend fun import(uri: Uri): LocalFile = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val mime = context.contentResolver.getType(uri)
        val dir = File(importDir, System.nanoTime().toString()).apply { mkdirs() }
        val dest = File(dir, safeName(name))
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { input.copyTo(it, 256 * 1024) }
        } ?: throw IOException("No se pudo leer \"$name\"")
        LocalFile(dest, name, typeOf(name, mime), uri)
    }

    /**
     * Ruta real en el teléfono de un documento abierto con "Abrir con" (si se puede saber),
     * para guardar los cambios directamente en el original.
     */
    fun resolvePhonePath(uri: Uri): File? = runCatching {
        val f: File? = when {
            uri.scheme == "file" -> uri.path?.let { File(it) }
            uri.authority == "com.android.externalstorage.documents" -> {
                val id = android.provider.DocumentsContract.getDocumentId(uri)
                val (vol, rel) = id.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                if (vol.equals("primary", true)) File(android.os.Environment.getExternalStorageDirectory(), rel)
                else File("/storage/$vol", rel)
            }
            else -> context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { File(it) } else null
            }
        }
        f?.takeIf { it.isFile && it.canRead() }
    }.getOrNull()

    /**
     * Cambia el nombre del documento original en el teléfono. Devuelve su ubicación nueva.
     * Lanza una excepción con un mensaje claro si no se puede.
     */
    fun renameSource(uri: Uri, newName: String): Uri {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: throw java.io.IOException("Ruta no válida"))
            val target = File(f.parentFile, newName)
            if (target.absolutePath == f.absolutePath) return uri
            if (target.exists()) throw java.io.IOException("Ya hay un archivo llamado \"$newName\" en esa carpeta.")
            if (!f.renameTo(target)) throw java.io.IOException("Android no permitió cambiar el nombre del archivo.")
            runCatching { android.media.MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath, target.absolutePath), null, null) }
            return Uri.fromFile(target)
        }
        return runCatching { android.provider.DocumentsContract.renameDocument(context.contentResolver, uri, newName) }.getOrNull()
            ?: throw java.io.IOException("La app de la que viene este archivo no permite cambiarle el nombre.")
    }

    /** Pide permiso persistente de lectura/escritura (para poder "Guardar" sobre el original). */
    fun tryPersistPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    /** Escribe [file] en [uri] (el destino elegido por el usuario). */
    suspend fun exportTo(file: File, uri: Uri) = withContext(Dispatchers.IO) {
        val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: throw IOException("No se puede escribir en el destino")
        out.use { o -> file.inputStream().use { it.copyTo(o, 256 * 1024) } }
    }

    fun newExportFile(name: String): File {
        val dir = File(exportDir, System.nanoTime().toString()).apply { mkdirs() }
        return File(dir, safeName(name))
    }

    fun newTempFile(suffix: String): File = File.createTempFile("df_", suffix, tempDir)

    fun uriFor(file: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)

    fun shareIntent(files: List<File>, mime: String): Intent {
        val uris = files.map { uriFor(it) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = mime
        intent.clipData = ClipData.newRawUri("", uris[0]).also { cd -> uris.drop(1).forEach { cd.addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(intent, "Compartir")
    }

    fun viewIntent(file: File, mime: String): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(file), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Limpia archivos de sesiones anteriores (más de 2 días), salvo los de [keep]. */
    fun cleanup(keep: Set<String> = emptySet()) {
        val limit = System.currentTimeMillis() - 2L * 24 * 3600 * 1000
        val keepDirs = keep.mapNotNull { File(it).parentFile?.absolutePath }.toSet()
        for (root in listOf(importDir, exportDir, tempDir)) {
            root.listFiles()?.forEach {
                if (it.lastModified() < limit && it.absolutePath !in keepDirs && it.absolutePath !in keep) it.deleteRecursively()
            }
        }
    }

    companion object {
        fun safeName(name: String): String {
            val cleaned = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim()
            if (cleaned.length <= 120) return cleaned.ifEmpty { "documento" }
            // Un nombre muy largo se corta sin perder la extensión
            val ext = cleaned.substringAfterLast('.', "").takeIf { it.length in 1..5 }?.let { ".$it" } ?: ""
            return cleaned.removeSuffix(ext).take(120 - ext.length).trim() + ext
        }

        fun extensionForMime(mime: String?): String =
            mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "bin"
    }
}
