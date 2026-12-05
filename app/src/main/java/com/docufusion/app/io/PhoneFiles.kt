package com.docufusion.app.io

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Un documento guardado en el almacenamiento del teléfono (Descargas, Documentos, WhatsApp…). */
data class PhoneDoc(
    val path: String,
    val name: String,
    val type: DocType,
    val size: Long,
    val modified: Long,
    val folder: String,
) {
    val file get() = File(path)
}

/**
 * Busca en el teléfono los Word, PDF, PowerPoint y Excel.
 * Primero pregunta al índice de Android (instantáneo) y luego recorre las carpetas
 * para encontrar los que el índice todavía no conoce.
 */
class PhoneFiles(private val context: Context) {
    private val _items = MutableStateFlow<List<PhoneDoc>>(emptyList())
    val items: StateFlow<List<PhoneDoc>> = _items
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning
    private val mutex = Mutex()
    private var lastScan = 0L

    companion object {
        // Además de los propios, los que se convierten al abrirlos (menos .txt y .csv, que hay demasiados)
        val EXTENSIONS = setOf("docx", "docm", "dotx", "pdf", "pptx", "ppsx", "xlsx", "xlsm",
            "odt", "ods", "odp", "rtf", "doc", "xls", "ppt", "pps")
        private const val MAX_DEPTH = 9
        private val SKIP_DIRS = setOf("Android/data", "Android/obb")

        fun typeOf(name: String): DocType = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> DocType.PDF
            "docx", "docm", "dotx" -> DocType.DOCX
            "pptx", "ppsx" -> DocType.PPTX
            "xlsx", "xlsm" -> DocType.XLSX
            else -> Converter.targetType(name)
        }
    }

    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Pantalla de Ajustes "Acceso a todos los archivos" de esta app (Android 11+). */
    fun accessSettingsIntent(): Intent =
        runCatching {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName))
        }.getOrElse { Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION) }

    /** Vuelve a buscar si hace más de [maxAgeMs] de la última búsqueda (o si [force]). */
    suspend fun refresh(force: Boolean = false, maxAgeMs: Long = 30_000) {
        if (!hasAccess()) { _items.value = emptyList(); return }
        if (!force && System.currentTimeMillis() - lastScan < maxAgeMs && _items.value.isNotEmpty()) return
        mutex.withLock {
            _scanning.value = true
            try {
                val found = LinkedHashMap<String, PhoneDoc>()
                withContext(Dispatchers.IO) { queryIndex(found) }
                publish(found)
                withContext(Dispatchers.IO) { walk(found) }
                publish(found)
                lastScan = System.currentTimeMillis()
            } finally { _scanning.value = false }
        }
    }

    /** Actualiza un archivo concreto después de guardarlo (tamaño y fecha). */
    fun touched(path: String) {
        val f = File(path)
        if (!f.exists()) return
        val updated = _items.value.map { if (it.path == path) it.copy(size = f.length(), modified = f.lastModified()) else it }
        _items.value = updated.sortedByDescending { it.modified }
    }

    private fun publish(found: Map<String, PhoneDoc>) {
        _items.value = found.values.filter { it.file.exists() }.sortedByDescending { it.modified }
    }

    private fun root(): File = Environment.getExternalStorageDirectory()

    private fun add(found: MutableMap<String, PhoneDoc>, f: File) {
        val name = f.name
        if (name.startsWith("~$") || name.startsWith(".")) return       // archivos de bloqueo de Office y ocultos
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in EXTENSIONS) return
        val size = f.length()
        if (size <= 0) return
        found[f.absolutePath] = PhoneDoc(f.absolutePath, name, typeOf(name), size, f.lastModified(), folderLabel(f))
    }

    /** Nombre corto y reconocible de la carpeta: "Descargas", "WhatsApp", "Documentos/Facturas"… */
    fun folderLabel(f: File): String {
        val rootPath = root().absolutePath
        val rel = f.parentFile?.absolutePath?.removePrefix(rootPath)?.trim('/') ?: return ""
        return when {
            rel.isEmpty() -> "Almacenamiento interno"
            rel.contains("WhatsApp", ignoreCase = true) -> "WhatsApp"
            rel.contains("Telegram", ignoreCase = true) -> "Telegram"
            rel.equals("Download", true) -> "Descargas"
            rel.startsWith("Download/", true) -> "Descargas/" + rel.substringAfter('/')
            rel.equals("Documents", true) -> "Documentos"
            rel.startsWith("Documents/", true) -> "Documentos/" + rel.substringAfter('/')
            else -> rel
        }
    }

    @Suppress("DEPRECATION")
    private fun queryIndex(found: MutableMap<String, PhoneDoc>) {
        val uri = MediaStore.Files.getContentUri("external")
        val selection = EXTENSIONS.joinToString(" OR ") { "${MediaStore.Files.FileColumns.DATA} LIKE ?" }
        val args = EXTENSIONS.map { "%.$it" }.toTypedArray()
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.Files.FileColumns.DATA), selection, args, null)?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(0) ?: continue
                    val f = File(path)
                    if (f.isFile) add(found, f)
                }
            }
        }
    }

    private fun walk(found: MutableMap<String, PhoneDoc>) {
        val base = root()
        val basePath = base.absolutePath
        fun visit(dir: File, depth: Int) {
            if (depth > MAX_DEPTH) return
            val rel = dir.absolutePath.removePrefix(basePath).trim('/')
            if (SKIP_DIRS.any { rel.equals(it, true) }) return
            val children = dir.listFiles() ?: return
            for (c in children) {
                if (c.name.startsWith(".")) continue
                if (c.isDirectory) visit(c, depth + 1) else add(found, c)
            }
        }
        runCatching { visit(base, 0) }
    }
}
