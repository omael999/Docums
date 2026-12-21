package com.docufusion.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.io.Mime
import com.docufusion.app.io.RecentDoc
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface Screen {
    data object Main : Screen
    /** file == null => documento nuevo en blanco */
    /** [fromPdf]: documento sacado de un PDF; "Guardar" crea un PDF en [pdfTarget] (o pregunta dónde). */
    data class Editor(val file: File?, val name: String, val uri: Uri?, val fromPdf: Boolean = false, val pdfTarget: Uri? = null) : Screen
    data class Organizer(val file: File, val name: String, val uri: Uri?) : Screen
    data class Tool(val tool: PdfTool, val input: LocalFile? = null) : Screen
    data class Viewer(val file: File, val name: String, val type: DocType, val uri: Uri? = null) : Screen
    data class PdfSign(val file: File, val name: String, val uri: Uri?) : Screen
    /** Herramientas nuevas: escanear, leer texto (OCR), comprimir, convertir y plantillas. */
    data object Scan : Screen
    data class Ocr(val input: LocalFile? = null) : Screen
    data class Compress(val input: LocalFile? = null) : Screen
    data object Convert : Screen
    data object Templates : Screen
}

enum class MainTab { DOCS, PHONE, MERGE, TOOLS }

enum class PdfTool(val title: String, val subtitle: String, val done: String) {
    ORGANIZE("Organizar páginas", "Reordenar, girar, duplicar y eliminar", "Organizado"),
    FILL_SIGN("Editar PDF", "Cambia el texto, firma, resalta y comenta", "Editado"),
    PAGE_NUMBERS("Números de página", "Añade \"Página X de Y\"", "Numerado"),
    WATERMARK("Marca de agua", "Texto diagonal semitransparente", "Marca de agua"),
    SIGNATURE("Estampar imagen", "Coloca un sello o logotipo", "Con sello"),
    EXTRACT("Extraer páginas", "Crea un PDF con las páginas elegidas", "Extracto"),
    SPLIT("Dividir en páginas", "Un PDF por cada página", "Dividido"),
    PROTECT("Proteger con contraseña", "Cifrado AES", "Protegido"),
    UNLOCK("Quitar contraseña", "Guarda una copia sin protección", "Sin contraseña"),
    IMAGES_TO_PDF("Imágenes a PDF", "Fotos o capturas en un solo PDF", "De imágenes"),
    TO_PDF("Convertir a PDF", "Documentos de Escribe, Calcula o Presenta (y .odt, .doc, .xls…) a PDF", "Convertido a PDF"),
}

/** Navegación y acciones comunes de la app. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val files = app.fileStore
    private val recents = app.recentStore
    private val phone = app.phoneFiles

    val stack = mutableStateListOf<Screen>(Screen.Main)
    var tab by mutableStateOf(MainTab.DOCS)
    val pendingMerge = mutableStateListOf<Uri>()
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var info by mutableStateOf<String?>(null)
    /** Intent externo (ver con otra app) que la Activity debe lanzar. */
    var externalIntent by mutableStateOf<Intent?>(null)

    val current: Screen get() = stack.last()

    fun push(s: Screen) { stack.add(s) }

    fun back(): Boolean {
        if (stack.size > 1) { stack.removeAt(stack.size - 1); return true }
        if (tab != MainTab.DOCS) { tab = MainTab.DOCS; return true }
        return false
    }

    fun newDocument() = push(Screen.Editor(null, "Documento nuevo.docx", null))

    fun openUri(uri: Uri, persist: Boolean = true) {
        viewModelScope.launch {
            busy = true
            try {
                if (persist) files.tryPersistPermission(uri)
                // Con acceso a los archivos, "Guardar" escribe directamente en el archivo del teléfono.
                val onPhone = if (phone.hasAccess()) files.resolvePhonePath(uri) else null
                if (onPhone != null) {
                    val f = files.import(Uri.fromFile(onPhone))
                    openLocal(f.copy(name = onPhone.name))
                } else openLocal(files.import(uri))
            } catch (e: Exception) {
                error = e.message ?: "No se pudo abrir el archivo"
            } finally { busy = false }
        }
    }

    /** Abre un documento del teléfono: se edita una copia y "Guardar" la escribe encima del original. */
    fun openPhone(d: com.docufusion.app.io.PhoneDoc) {
        viewModelScope.launch {
            busy = true
            try {
                if (!d.file.exists()) { error = "\"${d.name}\" ya no está en el teléfono."; return@launch }
                val f = files.import(Uri.fromFile(d.file))
                openLocal(f.copy(name = d.name))
            } catch (e: Exception) {
                error = e.message ?: "No se pudo abrir el archivo"
            } finally { busy = false }
        }
    }

    /**
     * Cambia el nombre de un documento abierto: el del archivo del teléfono (si se puede) y el de
     * la lista de recientes. [onDone] recibe el nombre nuevo y la ubicación nueva del original.
     */
    fun rename(file: File?, oldName: String, uri: Uri?, newBase: String, onDone: (String, Uri?) -> Unit) {
        val ext = oldName.substringAfterLast('.', "").takeIf { oldName.contains('.') && it.length in 2..5 }
        val newName = newBase.trim().replace(Regex("[/\\\\:*?\"<>|]"), "") + (ext?.let { ".$it" } ?: "")
        if (newName.isBlank() || newName == oldName) return
        viewModelScope.launch {
            var newUri = uri
            if (uri != null) {
                try { newUri = withContext(Dispatchers.IO) { files.renameSource(uri, newName) } }
                catch (e: Exception) { info = "Cambió el nombre en Docums. ${e.message}" }
            }
            recents.rename(file?.absolutePath, uri, newName, newUri)
            onDone(newName, newUri)
        }
    }

    fun openRecent(r: RecentDoc) {
        if (r.file.exists()) openLocal(LocalFile(r.file, r.name, r.type, r.sourceUri))
        else if (r.sourceUri != null) openUri(r.sourceUri!!, persist = false)
        else error = "\"${r.name}\" ya no está disponible."
    }

    fun removeRecent(r: RecentDoc) = recents.remove(r.id)
    fun clearRecents() = recents.clear()

    fun openLocal(f: LocalFile, note: String = "Abierto") {
        when (f.type) {
            DocType.DOCX -> {
                recents.touch(f.file, f.name, f.type, f.sourceUri, note)
                push(Screen.Editor(f.file, f.name, f.sourceUri))
            }
            DocType.PDF -> {
                recents.touch(f.file, f.name, f.type, f.sourceUri, note)
                // El PDF se abre como un documento: se ve entero y se edita su texto directamente.
                push(Screen.PdfSign(f.file, f.name, f.sourceUri))
            }
            DocType.IMAGE -> push(Screen.Tool(PdfTool.IMAGES_TO_PDF, f))
            DocType.PPTX, DocType.XLSX -> {
                recents.touch(f.file, f.name, f.type, f.sourceUri, note)
                push(Screen.Viewer(f.file, f.name, f.type, f.sourceUri))
            }
            DocType.LEGACY_OFFICE -> convertAndOpen(f)
            DocType.UNKNOWN -> error = "Tipo de archivo no compatible: ${f.name}"
        }
    }

    /** Convierte un documento (Escribe, Calcula, Presenta u otro formato compatible) a PDF y lo abre. */
    fun convertToPdf(f: LocalFile) {
        viewModelScope.launch {
            busy = true
            try {
                val out = withContext(Dispatchers.IO) { com.docufusion.app.io.OfficePdf.convert(getApplication(), files, f) }
                val name = f.name.substringBeforeLast('.') + ".pdf"
                info = "\"$name\" creado. Usa Guardar o Compartir para llevarlo a otra carpeta o app."
                openLocal(LocalFile(out, name, DocType.PDF), "Convertido a PDF")
            } catch (e: Exception) {
                android.util.Log.e("Docums", "A PDF", e)
                error = e.message ?: "No se pudo convertir a PDF"
            } catch (e: OutOfMemoryError) {
                error = "\"${f.name}\" es demasiado grande para convertirlo en este teléfono."
            } finally { busy = false }
        }
    }

    /**
     * Abre un PDF en Escribe para cambiarlo con texto que fluye (párrafos, tablas, imágenes…).
     * "Guardar" crea un PDF nuevo junto al original ("nombre (editado).pdf"); el original no cambia.
     */
    fun editPdfAsText(f: File, name: String, uri: Uri?, password: String?) {
        viewModelScope.launch {
            busy = true
            try {
                val base = name.substringBeforeLast('.').ifBlank { "Documento" }
                val (out, res) = withContext(Dispatchers.IO) {
                    val tmp = files.newExportFile("$base.docx")
                    val r = com.docufusion.core.pdf.PdfToDocx.convert(com.docufusion.core.pdf.PdfTools(files.tempDir), f, password, tmp)
                    // Encabezado, pie y números de página que se repetían en el PDF
                    if (r.header != null || r.footer != null || r.pageNumbers) {
                        val fixed = files.newExportFile("$base.docx")
                        runCatching {
                            com.docufusion.core.docx.DocxDocument.open(tmp).use { d ->
                                r.header?.let { d.setHeader(it, com.docufusion.core.docx.Alignment.CENTER) }
                                d.setFooter(r.footer.orEmpty(), com.docufusion.core.docx.Alignment.CENTER,
                                    if (r.pageNumbers) com.docufusion.core.docx.DocxDocument.PageNumberStyle.NUMBER else com.docufusion.core.docx.DocxDocument.PageNumberStyle.NONE,
                                    com.docufusion.core.docx.Alignment.CENTER)
                                fixed.outputStream().buffered().use { d.save(it) }
                            }
                        }.onSuccess { tmp.delete() }.getOrNull()?.let { fixed to r } ?: (tmp to r)
                    } else tmp to r
                }
                // Destino al guardar: junto al original, sin pisar nada
                val target = uri?.takeIf { it.scheme == "file" }?.path?.let { File(it) }?.parentFile?.let { dir ->
                    var t = File(dir, "$base (editado).pdf"); var n = 2
                    while (t.exists()) { t = File(dir, "$base (editado $n).pdf"); n++ }
                    Uri.fromFile(t)
                }
                info = if (!res.hasText) "Este PDF no tiene texto que se pueda leer (parece escaneado): sus páginas se abren como imágenes."
                    else "Abierto como Escribe: cambia el texto libremente. Al guardar se crea " +
                        (target?.lastPathSegment?.let { "\"$it\"" } ?: "un PDF nuevo") + " y el original no cambia."
                push(Screen.Editor(out, "$base.pdf", null, fromPdf = true, pdfTarget = target))
            } catch (e: com.docufusion.core.pdf.PdfPasswordRequiredException) {
                error = "Este PDF tiene contraseña: ábrelo primero con ella."
            } catch (e: Exception) {
                android.util.Log.e("Docums", "PDF a Escribe", e)
                error = "No se pudo abrir \"$name\" como Escribe: ${e.message ?: "error desconocido"}"
            } catch (e: OutOfMemoryError) {
                error = "\"$name\" es demasiado grande para abrirlo como Escribe en este teléfono."
            } finally { busy = false }
        }
    }

    /** Convierte OpenDocument, CSV, TXT, RTF, .doc, .xls o .ppt y lo abre en Escribe, Calcula o Presenta. */
    private fun convertAndOpen(f: LocalFile) {
        viewModelScope.launch {
            busy = true
            try {
                val conv = withContext(Dispatchers.IO) { com.docufusion.app.io.Converter.convert(getApplication<Application>(), files, f) }
                info = "Convertido desde ${com.docufusion.app.io.Converter.formatName(f.name)}: al guardar se crea \"${conv.name}\" y el original no cambia."
                openLocal(conv, "Convertido de ${f.name.substringAfterLast('.').uppercase()}")
            } catch (e: Exception) {
                android.util.Log.e("Docums", "No se pudo convertir ${f.name}", e)
                error = e.message ?: "No se pudo convertir \"${f.name}\""
            } finally { busy = false }
        }
    }

    /** Registra en la lista principal un documento generado por la app (unido, editado…). */
    fun record(file: File, name: String, type: DocType, note: String, uri: Uri? = null, pages: Int? = null) =
        recents.touch(file, name, type, uri, note, pages)

    fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data?.let { openUri(it, persist = false) }
            Intent.ACTION_SEND -> intent.streamUris().takeIf { it.isNotEmpty() }?.let { addToMerge(it) }
            Intent.ACTION_SEND_MULTIPLE -> intent.streamUris().takeIf { it.isNotEmpty() }?.let { addToMerge(it) }
        }
    }

    private fun addToMerge(uris: List<Uri>) {
        pendingMerge.addAll(uris)
        while (stack.size > 1) stack.removeAt(stack.size - 1)
        tab = MainTab.MERGE
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamUris(): List<Uri> {
        if (action == Intent.ACTION_SEND) {
            val u = if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            return listOfNotNull(u)
        }
        return (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)).orEmpty()
    }
}
