package com.docufusion.app.ui.pdf

import com.docufusion.app.PdfTool

import androidx.compose.material.icons.filled.ZoomOut

import androidx.compose.material.icons.filled.ZoomIn

import androidx.compose.material.icons.filled.Search

import androidx.compose.material.icons.filled.Print

import androidx.compose.material.icons.filled.Share

import androidx.compose.material.icons.filled.MoreVert

import androidx.compose.foundation.layout.imePadding

import androidx.compose.ui.layout.onSizeChanged

import androidx.compose.ui.focus.focusRequester

import androidx.compose.material.icons.filled.Description

import androidx.compose.runtime.mutableFloatStateOf

import com.docufusion.app.ui.common.pinchZoom

import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.layout.fillMaxHeight
import com.docufusion.app.ui.common.readable
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Approval
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.PasswordDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.common.WhiteStatusBarIcons
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.pdf.PdfEdit
import com.docufusion.core.pdf.ImgGeom
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.key
import com.docufusion.core.pdf.PdfPageImage
import com.docufusion.core.pdf.PdfTextLine
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GridView
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SignTool(val label: String, val hint: String) {
    EDIT("Escribir", "Toca el texto y escribe directamente, como en Escribe. Toca una imagen para moverla, cambiar su tamaño o girarla, y un espacio vacío para añadir texto nuevo."),
    TEXT("Texto nuevo", "Toca donde quieras escribir y escribe directamente"),
    SIGN("Firma", "Toca donde quieras poner tu firma"),
    HIGHLIGHT("Resaltar", "Arrastra el dedo sobre lo que quieras resaltar"),
    NOTE("Nota", "Toca donde quieras dejar un comentario"),
    STAMP("Sello", "Toca donde quieras poner el sello"),
    IMAGE("Imagen", "Toca una imagen para moverla, cambiar su tamaño o girarla; toca un espacio vacío para insertar una nueva"),
    WORDART("ArteLetra", "Toca donde quieras poner el ArteLetra; tócalo después para moverlo"),
}

/** Imagen seleccionada: una del propio PDF o una añadida en la app. */
sealed class ImageSel(val page: Int) {
    class Own(val img: PdfPageImage) : ImageSel(img.page)
    class Added(val edit: PdfEdit.Image) : ImageSel(edit.page)
}

class FillSignViewModel(app: Application) : AndroidViewModel(app) {
    /** Zoom de las páginas (1 = ancho de la pantalla). */
    var zoom by mutableFloatStateOf(1f)
    private val files = app.fileStore
    val tools = PdfTools(files.tempDir)
    var file: File? = null; private set
    var name by mutableStateOf(""); private set
    var uri: Uri? = null; private set
    fun renamed(n: String, u: Uri?) { name = n; uri = u }
    var password: String? = null; private set
    var needsPassword by mutableStateOf(false)
    var thumbs by mutableStateOf<PdfThumbnailer?>(null); private set
    var pageCount by mutableIntStateOf(0); private set
    var tool by mutableStateOf(SignTool.EDIT)
    /** Líneas de texto editables de cada página (se leen al verla). */
    val lines = mutableStateMapOf<Int, List<PdfTextLine>>()
    private val loadingLines = HashSet<Int>()
    var saved by mutableStateOf<String?>(null)
    val edits = mutableStateListOf<PdfEdit>()
    var signature by mutableStateOf<File?>(null)
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<File?>(null)
    private var loaded: String? = null

    fun load(f: File, n: String, u: Uri?) {
        // Tras guardar se sigue con el archivo nuevo: no volver a la copia anterior.
        if (loaded != null) return
        loaded = f.absolutePath; file = f; name = n; uri = u
        open(null)
    }

    fun open(pw: String?) {
        val f = file ?: return
        viewModelScope.launch {
            try {
                pageCount = withContext(Dispatchers.IO) { tools.pageCount(f, pw) }
                password = pw; needsPassword = false
                lines.clear(); loadingLines.clear(); previews.clear()
                thumbs?.close(); thumbs = PdfThumbnailer(f, pw, tools)
            } catch (e: PdfPasswordRequiredException) {
                if (pw != null) error = "Contraseña incorrecta"
                needsPassword = true
            } catch (e: Exception) { error = e.message }
        }
    }

    /** Inserta una imagen de la galería con su esquina superior izquierda en [pos]. */
    fun addImage(page: Int, pos: Offset, image: Uri) {
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val data = com.docufusion.app.io.ImageInput.read(getApplication(), image)
                    files.newTempFile("." + data.ext).also { it.writeBytes(data.bytes) }
                }
                edits.add(PdfEdit.Image(page, pos.x.coerceIn(0f, 0.65f), pos.y.coerceIn(0f, 0.9f), 0.35f, f))
            } catch (e: Exception) { error = "No se pudo insertar la imagen: ${e.message}" }
        }
    }

    fun replaceEdit(old: PdfEdit, new: PdfEdit) {
        val i = edits.indexOf(old)
        if (i >= 0) edits[i] = new
    }

    // ------------------------------------------------------------------ imágenes

    /** Imágenes del propio PDF en cada página. */
    val images = mutableStateMapOf<Int, List<PdfPageImage>>()
    private val loadingImages = HashSet<Int>()
    var selImage by mutableStateOf<ImageSel?>(null)
    private val ownBitmaps = HashMap<String, Bitmap?>()

    fun loadImages(page: Int) {
        val f = file ?: return
        if (images.containsKey(page) || !loadingImages.add(page)) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { tools.pageImages(f, password, page) }.getOrDefault(emptyList()) }
            if (file == f) images[page] = list
            loadingImages.remove(page)
        }
    }

    suspend fun ownBitmap(img: PdfPageImage): Bitmap? {
        val k = "${img.page}:${img.id}:${file?.absolutePath}"
        if (ownBitmaps.containsKey(k)) return ownBitmaps[k]
        val f = file ?: return null
        val b = withContext(Dispatchers.IO) { runCatching { tools.imageBitmap(f, password, img.page, img.id) }.getOrNull() }
        ownBitmaps[k] = b
        return b
    }

    /** Último cambio de una imagen del PDF (null = sin cambios). */
    fun ownChange(img: PdfPageImage): PdfEdit.MoveImage? =
        edits.lastOrNull { it is PdfEdit.MoveImage && it.page == img.page && it.image.id == img.id } as PdfEdit.MoveImage?

    /** Dónde está ahora una imagen del PDF (null = borrada). */
    fun ownGeom(img: PdfPageImage): ImgGeom? = ownChange(img).let { if (it == null) img.geom else it.geom }

    fun moveOwn(img: PdfPageImage, g: ImgGeom?) {
        if (g != null && g == ownGeom(img)) return
        edits.add(PdfEdit.MoveImage(img.page, img, g))
        if (g == null) selImage = null
    }

    /** Geometría (en puntos) de una imagen añadida en la app. */
    fun addedGeom(e: PdfEdit.Image, pageW: Float, pageH: Float, aspect: Float?): ImgGeom {
        val w = e.w * pageW
        val h = e.h?.let { it * pageH } ?: (w / (aspect ?: 1f))
        return ImgGeom(e.x * pageW + w / 2, e.y * pageH + h / 2, w, h, e.rot)
    }

    fun moveAdded(e: PdfEdit.Image, g: ImgGeom, pageW: Float, pageH: Float) {
        val n = PdfEdit.Image(e.page, (g.cx - g.w / 2) / pageW, (g.cy - g.h / 2) / pageH, g.w / pageW, e.file, g.h / pageH, g.rot)
        replaceEdit(e, n)
        if ((selImage as? ImageSel.Added)?.edit === e) selImage = ImageSel.Added(n)
    }

    /** Selecciona la imagen del PDF que hay bajo el dedo ([pos] en fracciones de la página). */
    fun selectImageAt(page: Int, pos: Offset, pageSize: Pair<Float, Float>): Boolean {
        val x = pos.x * pageSize.first; val y = pos.y * pageSize.second
        val hit = images[page].orEmpty().mapNotNull { img -> ownGeom(img)?.let { img to it } }
            .filter { (_, g) -> g.contains(x, y, 2f) }
            .minByOrNull { (_, g) -> g.w * g.h }
            ?: return false
        commitActive()
        selImage = ImageSel.Own(hit.first)
        return true
    }

    fun loadLines(page: Int) {
        loadImages(page)
        val f = file ?: return
        if (lines.containsKey(page) || !loadingLines.add(page)) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { tools.textLines(f, password, page) }.getOrDefault(emptyList()) }
            if (file == f) lines[page] = list
            loadingLines.remove(page)
        }
    }

    // ------------------------------------------------------------------ escritura directa

    /** Texto que se está escribiendo sobre la página (null = ninguno). */
    var active by mutableStateOf<ActiveText?>(null); private set
    /** Alto actual del cuadro de escritura, en fracción de la página. */
    var activeHeight by mutableFloatStateOf(0f)
    /** Texto ya escrito en cada párrafo (por su clave), para seguir editándolo. */
    private val paraText = HashMap<String, Pair<String, List<Int>>>()
    private val paraCache = HashMap<Int, Pair<List<PdfTextLine>, List<PdfPara>>>()
    private var newCounter = 0

    /** Las páginas vistas no tienen ni una letra: es un escaneo. */
    val looksScanned: Boolean get() = lines.isNotEmpty() && lines.values.all { it.isEmpty() }

    fun paragraphs(page: Int): List<PdfPara> {
        val ls = lines[page] ?: return emptyList()
        paraCache[page]?.let { (src, ps) -> if (src === ls) return ps }
        return groupParagraphs(page, ls).also { paraCache[page] = ls to it }
    }

    fun updateActive(v: androidx.compose.ui.text.input.TextFieldValue) { active = active?.typed(v) }

    // ------------------------------------------------------------------ vista previa real

    /**
     * Cada página con texto cambiado se dibuja a partir del PDF ya modificado (igual que al guardar),
     * así no hace falta tapar nada con blanco: clave del contenido -> imagen de la página.
     */
    val previews = mutableStateMapOf<Int, Pair<String, Bitmap>>()
    /** Letras del propio PDF del párrafo que se está escribiendo, por formato (sin ella, una parecida del teléfono). */
    var activeFonts by mutableStateOf<Map<Int, FontFamily>>(emptyMap()); private set
    private val fontCache = HashMap<String, FontFamily?>()

    /**
     * Cambios de una página para la vista previa. El párrafo que se escribe y la imagen seleccionada
     * salen quitados: se dibujan encima, en vivo.
     */
    fun previewEdits(page: Int): List<PdfEdit> {
        val a = active
        val sel = (selImage as? ImageSel.Own)?.img?.takeIf { it.page == page }
        val list = edits.filter {
            it.page == page && (it is PdfEdit.ReplaceText || it is PdfEdit.Text || (it is PdfEdit.MoveImage && it.image.id != sel?.id)) &&
                (a == null || groupOf(it) != a.group)
        }.toMutableList()
        if (a != null && a.page == page) a.para?.lines?.forEach { list += PdfEdit.ReplaceText(page, it, "", a.group) }
        if (sel != null) list += PdfEdit.MoveImage(page, sel, null)
        return list
    }

    fun previewKey(list: List<PdfEdit>, widthPx: Int): String = "$widthPx|" + list.joinToString("¦") { e ->
        when (e) {
            is PdfEdit.ReplaceText -> "r${e.line.id}=${e.text}*${e.scale}${e.pieces.orEmpty()}"
            is PdfEdit.Text -> "t${e.x},${e.y},${e.sizePt},${e.rgb},${e.bold},${e.italic},${e.serif}=${e.text}"
            is PdfEdit.MoveImage -> "m${e.image.id}=${e.geom}"
            else -> ""
        }
    }

    suspend fun renderPreview(page: Int, key: String, list: List<PdfEdit>, widthPx: Int) {
        val f = file ?: return
        if (list.isEmpty()) { previews.remove(page); return }
        if (previews[page]?.first == key) return
        val bmp = withContext(Dispatchers.IO) {
            val out = files.newTempFile(".pdf")
            try {
                tools.previewPage(f, password, page, list, out)
                android.os.ParcelFileDescriptor.open(out, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    android.graphics.pdf.PdfRenderer(pfd).use { r ->
                        r.openPage(0).use { pg ->
                            val h = (widthPx * pg.height / pg.width.toFloat()).toInt().coerceIn(1, widthPx * 4)
                            Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(android.graphics.Color.WHITE)
                                pg.render(it, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null } finally { out.delete() }
        }
        if (bmp != null && file == f) previews[page] = key to bmp
    }

    /** Carga las letras del PDF del párrafo para escribir con ellas (si el PDF las trae). */
    private fun loadActiveFonts(p: PdfPara) {
        val f = file ?: return
        activeFonts = emptyMap()
        viewModelScope.launch {
            fun key(i: Int) = "${f.absolutePath}:${p.page}:${p.styles[i].look.fontName}"
            val missing = p.styles.indices.filter { !fontCache.containsKey(key(it)) }.distinctBy { key(it) }
            if (missing.isNotEmpty()) {
                val loaded = withContext(Dispatchers.IO) {
                    tools.lineFonts(f, password, p.page, missing.map { p.styles[it].line to p.styles[it].span }).map { bytes ->
                        runCatching {
                            val tf = files.newTempFile(".ttf").apply { writeBytes(bytes ?: return@runCatching null) }
                            val t = android.graphics.Typeface.createFromFile(tf)
                            if (t == null || t == android.graphics.Typeface.DEFAULT) null else FontFamily(androidx.compose.ui.text.font.Typeface(t))
                        }.getOrNull()
                    }
                }
                missing.forEachIndexed { n, i -> fontCache[key(i)] = loaded[n] }
            }
            if (active?.group != p.key) return@launch
            activeFonts = p.styles.indices.mapNotNull { i -> fontCache[key(i)]?.let { i to it } }.toMap()
        }
    }

    /** Toque sobre la página con la herramienta de escribir: abre el párrafo tocado o un texto nuevo. */
    fun tapToWrite(page: Int, pos: Offset, pageSize: Pair<Float, Float>) {
        val a = active
        if (a != null && a.page == page && a.contains(pos, activeHeight)) return   // el propio cuadro mueve el cursor
        commitActive()
        // Si la página aún se está leyendo, se espera: antes se abría un texto nuevo encima del que ya había
        if (tool == SignTool.EDIT && lines[page] == null) {
            loadLines(page); busy = true
            viewModelScope.launch {
                var n = 0; while (lines[page] == null && n++ < 200) kotlinx.coroutines.delay(100)
                busy = false
                if (lines[page] != null) tapToWrite(page, pos, pageSize)
            }
            return
        }
        if (tool == SignTool.EDIT) paragraphs(page).mapNotNull { p -> p.distance(pos)?.let { p to it } }.minByOrNull { it.second }?.first?.let { p ->
            val typed = paraText[p.key]
            active = ActiveText.forPara(p, typed?.first ?: p.original, if (typed != null) typed.first.length else p.caretAt(pos, pageSize.first), pageSize, typed?.second)
            activeHeight = p.bottom - p.y
            loadActiveFonts(p)
            return
        }
        // Una imagen: se selecciona (con sus controladores) en lugar de abrir un texto nuevo encima
        if (tool == SignTool.EDIT && selectImageAt(page, pos, pageSize)) return
        // ¿Un texto nuevo que ya se había escrito? Se vuelve a editar
        val existing = edits.lastOrNull { e ->
            e is PdfEdit.Text && e.page == page && e.group?.startsWith("t") == true && run {
                val lines = e.text.split('\n')
                val wFrac = lines.maxOf { it.length } * e.sizePt * 0.55f / pageSize.first
                val hFrac = lines.size * e.sizePt * 1.25f / pageSize.second
                pos.x >= e.x - 0.01f && pos.x <= e.x + wFrac + 0.02f && pos.y >= e.y - 0.01f && pos.y <= e.y + hFrac + 0.01f
            }
        } as PdfEdit.Text?
        active = if (existing != null) ActiveText.newText(page, Offset(existing.x, existing.y), existing.group!!, existing.text, existing.sizePt, existing.rgb, pageSize)
        else ActiveText.newText(page, Offset(pos.x, (pos.y - 0.008f).coerceAtLeast(0f)), "t${newCounter++}", "", 12f, 0x1A1A1A, pageSize)
        activeHeight = 0.02f
    }

    /** Termina de escribir: lo escrito pasa a ser cambios del PDF (se guardan con "Guardar"). */
    fun commitActive() {
        val a = active ?: return
        active = null
        val group = a.group
        edits.removeAll { groupOf(it) == group }
        if (a.para != null) {
            if (a.value.text == a.para.original) paraText.remove(group) else paraText[group] = a.value.text to a.styles
        }
        edits.addAll(commitToEdits(a))
    }

    /** Deshace el último cambio (todo un párrafo escrito cuenta como uno). */
    fun undo() {
        if (active != null) { active = null; return }
        selImage = null
        val last = edits.lastOrNull() ?: return
        val g = groupOf(last)
        if (g != null) { edits.removeAll { groupOf(it) == g }; paraText.remove(g) } else edits.removeAt(edits.size - 1)
    }

    val hasChanges: Boolean get() = edits.isNotEmpty() || active?.let { it.value.text != (it.para?.original ?: "") } == true

    /** Cambia (o vuelve a cambiar) el texto de una línea del PDF. */
    fun replaceLine(page: Int, line: PdfTextLine, text: String) {
        edits.removeAll { it is PdfEdit.ReplaceText && it.page == page && it.line.id == line.id }
        if (text != line.text) edits.add(PdfEdit.ReplaceText(page, line, text))
    }

    fun replacementFor(page: Int, line: PdfTextLine): PdfEdit.ReplaceText? =
        edits.firstOrNull { it is PdfEdit.ReplaceText && it.page == page && it.line.id == line.id } as PdfEdit.ReplaceText?

    /**
     * Guarda los cambios. Si el PDF viene de un archivo del teléfono, se escribe encima del original
     * y se sigue editando; si no, se ofrece la copia para compartirla o guardarla.
     */
    fun save(onDone: (File) -> Unit) {
        val f = file ?: return
        if (edits.isEmpty()) return
        viewModelScope.launch {
            busy = true
            try {
                val out = files.newExportFile(name)
                withContext(Dispatchers.IO) { tools.applyEdits(f, password, out, edits.toList()) }
                val target = uri
                val wroteOriginal = target != null && runCatching { files.exportTo(out, target) }.isSuccess
                onDone(out)
                if (wroteOriginal) {
                    edits.clear(); paraText.clear(); paraCache.clear(); previews.clear(); active = null; selImage = null; images.clear(); ownBitmaps.clear()
                    file = out; loaded = out.absolutePath
                    open(null)
                    saved = "Guardado en \"$name\""
                } else {
                    if (target != null) saved = "No se pudo escribir en el archivo original: se guardó una copia"
                    result = out
                }
            } catch (e: Exception) { error = e.message ?: e.toString() } finally { busy = false }
        }
    }

    /** El PDF tal como se ve ahora (con los cambios sin guardar aplicados), en un archivo temporal. */
    suspend fun currentPdf(): File? {
        commitActive()
        val f = file ?: return null
        busy = true
        return try {
            withContext(Dispatchers.IO) {
                val out = files.newExportFile(name)
                if (edits.isEmpty()) f.copyTo(out, overwrite = true) else tools.applyEdits(f, password, out, edits.toList())
                out
            }
        } catch (e: Exception) { error = e.message ?: e.toString(); null } finally { busy = false }
    }

    /** Guarda en otro sitio; luego "Guardar" escribe en ese archivo nuevo. */
    fun saveAs(target: Uri, onDone: (File) -> Unit) {
        viewModelScope.launch {
            val out = currentPdf() ?: return@launch
            runCatching { files.exportTo(out, target) }
                .onSuccess {
                    runCatching { files.tryPersistPermission(target) }
                    uri = target; name = files.displayName(target)
                    onDone(out)
                    edits.clear(); paraText.clear(); paraCache.clear(); previews.clear(); active = null; selImage = null; images.clear(); ownBitmaps.clear()
                    file = out; loaded = out.absolutePath
                    open(null)
                    saved = "Guardado en \"$name\""
                }
                .onFailure { error = "No se pudo guardar: ${it.message}" }
        }
    }

    // ------------------------------------------------------------------ buscar

    /** Líneas que coinciden con la búsqueda, por página. */
    val searchHits = mutableStateMapOf<Int, List<PdfTextLine>>()
    var scrollToPage by mutableStateOf<Int?>(null)

    fun search(q: String, onCount: (Int) -> Unit) {
        val f = file ?: return
        val query = q.trim()
        searchHits.clear()
        if (query.isEmpty()) return
        viewModelScope.launch {
            busy = true
            try {
                val hits = withContext(Dispatchers.IO) {
                    (0 until pageCount).associateWith { pg ->
                        (lines[pg] ?: runCatching { tools.textLines(f, password, pg) }.getOrDefault(emptyList()))
                            .filter { it.text.contains(query, ignoreCase = true) }
                    }.filterValues { it.isNotEmpty() }
                }
                searchHits.putAll(hits)
                onCount(hits.values.sumOf { it.size })
                hits.keys.minOrNull()?.let { scrollToPage = it }
            } finally { busy = false }
        }
    }

    /** Guarda el trazo de la firma como PNG transparente recortado. */
    fun saveSignature(strokes: List<List<Offset>>, widthPx: Int, heightPx: Int) {
        val pts = strokes.flatten()
        if (pts.isEmpty()) return
        val minX = pts.minOf { it.x } - 12; val maxX = pts.maxOf { it.x } + 12
        val minY = pts.minOf { it.y } - 12; val maxY = pts.maxOf { it.y } + 12
        val w = (maxX - minX).roundToInt().coerceIn(8, widthPx); val h = (maxY - minY).roundToInt().coerceIn(8, heightPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint().apply {
            color = 0xFF14275C.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = 7f
            strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; isAntiAlias = true
        }
        for (s in strokes) {
            val path = android.graphics.Path()
            s.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x - minX, p.y - minY) else path.lineTo(p.x - minX, p.y - minY) }
            if (s.size == 1) path.lineTo(s[0].x - minX + 0.5f, s[0].y - minY)
            c.drawPath(path, paint)
        }
        val out = files.newTempFile(".png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        signature = out
    }

    override fun onCleared() { thumbs?.close() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillSignScreen(app: AppViewModel, screen: Screen.PdfSign) {
    WhiteStatusBarIcons()
    val vm: FillSignViewModel = viewModel(key = "sign:" + screen.file.absolutePath)
    LaunchedEffect(screen) { vm.load(screen.file, screen.name, screen.uri) }
    val c = AppTheme.colors
    var pending by remember { mutableStateOf<Pair<Int, Offset>?>(null) }   // página y punto (fracciones) a la espera de texto
    var pendingImage by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    var placing by remember { mutableStateOf<PdfEdit?>(null) }                  // imagen o WordArt tocado
    val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u ->
        val p = pendingImage; pendingImage = null
        if (u != null && p != null) vm.addImage(p.first, p.second, u)
    }
    var askSignature by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    val saveAs = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(com.docufusion.app.io.Mime.PDF)) { u ->
        if (u != null) vm.saveAs(u) { app.record(it, vm.name, DocType.PDF, "Guardado", u) }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(vm.scrollToPage) { vm.scrollToPage?.let { listState.animateScrollToItem(it + 1); vm.scrollToPage = null } }
    var confirmExit by remember { mutableStateOf(false) }
    BackHandler { vm.commitActive(); if (vm.edits.isNotEmpty() && vm.result == null) confirmExit = true else app.back() }

    Scaffold(
        containerColor = c.workspace,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DocType.PDF.bar(), titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                navigationIcon = { IconButton(onClick = { vm.commitActive(); if (vm.edits.isNotEmpty() && vm.result == null) confirmExit = true else app.back() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                title = {
                    com.docufusion.app.ui.common.RenamableTitle(vm.name, "Editar PDF") { newBase ->
                        app.rename(vm.file, vm.name, vm.uri, newBase) { n, u -> vm.renamed(n, u) }
                    }
                },
                actions = {
                    IconButton(onClick = { vm.undo() }, enabled = vm.edits.isNotEmpty() || vm.active != null) {
                        Icon(Icons.AutoMirrored.Filled.Undo, "Deshacer")
                    }
                    IconButton(onClick = {
                        val f = vm.file
                        if (f != null) app.push(Screen.Organizer(f, vm.name, vm.uri))
                    }, enabled = !vm.hasChanges) { Icon(Icons.Filled.GridView, "Organizar páginas") }
                    IconButton(onClick = { vm.commitActive(); vm.save { app.record(it, vm.name, DocType.PDF, "Editado", vm.uri) } }, enabled = vm.hasChanges) {
                        Icon(Icons.Filled.Save, "Guardar")
                    }
                    PdfMenu(app, vm, onFind = { showFind = true }, onSaveAs = { saveAs.launch(vm.name) })
                },
            )
        },
        bottomBar = { SignToolbar(vm, onAsText = {
            val f = vm.file
            if (f != null) app.editPdfAsText(f, vm.name, vm.uri, vm.password)
        }) { askSignature = true } },
    ) { padding ->
        val thumbs = vm.thumbs
        // Zoom con dos dedos: las páginas se agrandan y se pueden recorrer también de lado
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(padding).imePadding().fillMaxSize()
            .pinchZoom({ vm.zoom }, 1f, 4f) { vm.zoom = it }) {
        val baseW = minOf(maxWidth, 900.dp)
        val viewW = maxWidth
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        androidx.compose.foundation.layout.Box(Modifier.width(maxOf(viewW, baseW * vm.zoom)).fillMaxHeight()) {
        LazyColumn(Modifier.align(Alignment.TopCenter).width(baseW * vm.zoom).fillMaxHeight(), state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(if (vm.tool == SignTool.EDIT && vm.looksScanned) "Este PDF es una foto o un escaneo: no tiene letras que se puedan cambiar. Puedes escribir encima, o sacar su texto con «Leer texto», en la pantalla de inicio." else vm.tool.hint, Modifier.fillMaxWidth().background(c.card, RoundedCornerShape(12.dp)).padding(12.dp),
                    color = c.muted, style = MaterialTheme.typography.bodyMedium)
            }
            items((0 until vm.pageCount).toList()) { index ->
                SignPage(vm, thumbs, index, onPlace = { placing = it },
                    onTap = { pos ->
                        when (vm.tool) {
                            SignTool.EDIT, SignTool.TEXT -> {}   // se escribe directamente (lo gestiona la página)
                            SignTool.SIGN -> if (vm.signature == null) { askSignature = true } else {
                                vm.edits.add(PdfEdit.Image(index, (pos.x - 0.15f).coerceIn(0f, 0.7f), (pos.y - 0.03f).coerceIn(0f, 0.95f), 0.3f, vm.signature!!))
                            }
                            SignTool.HIGHLIGHT -> {}
                            SignTool.IMAGE -> {
                                pendingImage = index to pos
                                pickImage.launch(androidx.activity.result.PickVisualMediaRequest(
                                    androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                            else -> pending = index to pos
                        }
                    })
            }
        }
        }
        }
        }
        BusyOverlay(vm.busy, "Guardando el PDF…")
    }

    pending?.let { (page, pos) ->
        when (vm.tool) {
            SignTool.STAMP -> StampDialog(onDismiss = { pending = null }) { label, rgb ->
                vm.edits.add(PdfEdit.Stamp(page, pos.x, pos.y, label, rgb)); pending = null
            }
            SignTool.WORDART -> com.docufusion.app.ui.common.WordArtDialog(initialSize = 32f, onDismiss = { pending = null }) { t, st, sz ->
                vm.edits.add(PdfEdit.WordArt(page, pos.x.coerceIn(0f, 0.9f), pos.y.coerceIn(0f, 0.95f), t, st, sz)); pending = null
            }
            else -> TextDialog(if (vm.tool == SignTool.NOTE) "Comentario" else "Texto", onDismiss = { pending = null }) { text, size ->
                if (vm.tool == SignTool.NOTE) vm.edits.add(PdfEdit.Note(page, pos.x, pos.y, text))
                else vm.edits.add(PdfEdit.Text(page, pos.x, pos.y, text, size))
                pending = null
            }
        }
    }
    if (askSignature) SignaturePad(onDismiss = { askSignature = false }) { strokes, w, h ->
        vm.saveSignature(strokes, w, h); askSignature = false; vm.tool = SignTool.SIGN
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("¿Salir sin guardar?") },
        text = { Text("Perderás los cambios de texto, las firmas y las marcas que añadiste.") },
        confirmButton = { TextButton(onClick = { confirmExit = false; app.back() }) { Text("Salir sin guardar") } },
        dismissButton = { Button(onClick = { confirmExit = false; vm.save { app.record(it, vm.name, DocType.PDF, "Editado", vm.uri) } }) { Text("Guardar") } },
    )
    ErrorDialog(vm.error) { vm.error = null }
    if (showFind) FindInPdfDialog(vm) { showFind = false }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(vm.saved) {
        vm.saved?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show(); vm.saved = null }
    }
    placing?.let { e ->
        val size by produceState<Pair<Float, Float>?>(null, e.page) { value = vm.thumbs?.pageSizePt(e.page) }
        val (pw, ph) = size ?: (595f to 842f)
        var restyle by remember(e) { mutableStateOf(false) }
        if (restyle && e is PdfEdit.WordArt) com.docufusion.app.ui.common.WordArtDialog(e.text, e.style, e.sizePt, editing = true,
            onDismiss = { restyle = false }) { t, st, sz ->
            val n = PdfEdit.WordArt(e.page, e.x, e.y, t, st, sz); vm.replaceEdit(e, n); placing = n; restyle = false
        } else PdfPlaceDialog(e, pw, ph,
            onDismiss = { placing = null },
            onApply = { n -> vm.replaceEdit(e, n); placing = null; vm.selImage = null },
            onDelete = { vm.edits.remove(e); placing = null; vm.selImage = null },
            onRestyle = if (e is PdfEdit.WordArt) ({ restyle = true }) else null)
    }
    if (vm.needsPassword) PasswordDialog(vm.name, onConfirm = { vm.open(it) }, onDismiss = { vm.needsPassword = false; app.back() })
    vm.result?.let { f ->
        Dialog(onDismissRequest = { vm.result = null; vm.edits.clear() }) {
            Surface(shape = RoundedCornerShape(20.dp)) { ResultCard(f, DocType.PDF, "PDF editado") }
        }
    }
}

@Composable
private fun SignToolbar(vm: FillSignViewModel, onAsText: () -> Unit, onDrawSignature: () -> Unit) {
    val c = AppTheme.colors
    Surface(color = c.card, shadowElevation = 6.dp) {
        Row(Modifier.navigationBarsPadding().fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Editar el PDF como un documento de Escribe (texto que fluye, páginas, encabezado…)
            Column(
                Modifier.width(92.dp).background(DocType.DOCX.tone().copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                    .pointerInput(Unit) { detectTapGestures { onAsText() } }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Description, null, tint = DocType.DOCX.tone())
                Text("Como Escribe", style = MaterialTheme.typography.labelMedium, color = DocType.DOCX.tone(), maxLines = 1)
            }
            for (t in SignTool.entries) {
                val selected = vm.tool == t
                val icon = when (t) {
                    SignTool.EDIT -> Icons.Filled.EditNote
                    SignTool.TEXT -> Icons.Filled.TextFields; SignTool.SIGN -> Icons.Filled.Draw
                    SignTool.HIGHLIGHT -> Icons.Filled.BorderColor; SignTool.NOTE -> Icons.Filled.StickyNote2
                    SignTool.STAMP -> Icons.Filled.Approval
                    SignTool.IMAGE -> Icons.Filled.Image
                    SignTool.WORDART -> Icons.Filled.FormatColorText
                }
                Column(
                    Modifier.width(76.dp)
                        .background(if (selected) DocType.PDF.tone().copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(14.dp))
                        .pointerInput(t) { detectTapGestures { vm.commitActive(); vm.tool = t; if (t == SignTool.SIGN && vm.signature == null) onDrawSignature() } }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, null, tint = if (selected) DocType.PDF.tone() else c.muted)
                    Text(t.label, style = MaterialTheme.typography.labelMedium, color = if (selected) DocType.PDF.tone() else c.muted)
                }
            }
            if (vm.signature != null) TextButton(onClick = onDrawSignature) { Text("Nueva firma") }
        }
    }
}

@Composable
private fun SignPage(vm: FillSignViewModel, thumbs: PdfThumbnailer?, index: Int, onPlace: (PdfEdit) -> Unit, onTap: (Offset) -> Unit) {
    val res = if (vm.zoom > 1.6f) 2200 else 1200
    val bmp by produceState<Bitmap?>(null, thumbs, index, res) { value = thumbs?.renderLarge(index, res) }
    val sizePt by produceState<Pair<Float, Float>?>(null, thumbs, index) { value = thumbs?.pageSizePt(index) }
    val aspect = bmp?.let { it.width.toFloat() / it.height } ?: sizePt?.let { it.first / it.second } ?: 0.707f
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    if (vm.tool == SignTool.EDIT) LaunchedEffect(index, vm.thumbs) { vm.loadLines(index) }
    LaunchedEffect(index, vm.thumbs) { vm.loadImages(index) }
    // Posición de la imagen seleccionada mientras se arrastra
    var live by remember { mutableStateOf<ImgGeom?>(null) }
    val sel = vm.selImage?.takeIf { it.page == index }
    LaunchedEffect(sel) { live = null }
    val pageSize = sizePt ?: (595f to 842f)
    val signatureBmp by produceState<Bitmap?>(null, vm.signature) {
        value = vm.signature?.let { f -> withContext(Dispatchers.IO) { BitmapFactory.decodeFile(f.absolutePath) } }
    }
    Column {
        Text("Página ${index + 1}", style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.muted,
            modifier = Modifier.padding(bottom = 4.dp))
        BoxWithConstraints(
            Modifier.fillMaxWidth().semantics { contentDescription = "Página ${index + 1}" }.aspectRatio(aspect).background(Color.White).border(1.dp, AppTheme.colors.line)
                .pointerInput(vm.tool) {
                    if (vm.tool == SignTool.HIGHLIGHT) {
                        detectDragGestures(
                            onDragStart = { dragStart = it; dragNow = it },
                            onDrag = { change, _ -> dragNow = change.position },
                            onDragEnd = {
                                val a = dragStart; val b = dragNow
                                if (a != null && b != null && size.width > 0) {
                                    val x = minOf(a.x, b.x) / size.width; val y = minOf(a.y, b.y) / size.height
                                    val w = abs(a.x - b.x) / size.width; val h = abs(a.y - b.y) / size.height
                                    if (w > 0.01f) vm.edits.add(PdfEdit.Highlight(index, x, y, w, h.coerceAtLeast(0.012f)))
                                }
                                dragStart = null; dragNow = null
                            },
                        )
                    } else detectTapGestures { p ->
                        val o = Offset(p.x / size.width, p.y / size.height)
                        // Con una imagen seleccionada, tocar fuera solo la deselecciona (como en Word)
                        if (vm.selImage != null) { vm.selImage = null; return@detectTapGestures }
                        if (vm.tool == SignTool.IMAGE && vm.selectImageAt(index, o, sizePt ?: (595f to 842f))) return@detectTapGestures
                        if (vm.tool == SignTool.EDIT || vm.tool == SignTool.TEXT) vm.tapToWrite(index, o, sizePt ?: (595f to 842f)) else onTap(o)
                    }
                },
        ) {
            val density = LocalDensity.current
            val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
            val ptToPx = sizePt?.let { wPx / it.first } ?: (wPx / 595f)
            // Con texto cambiado se ve la página ya modificada de verdad (sin tapar nada con blanco)
            val pvList = vm.previewEdits(index)
            val pvKey = vm.previewKey(pvList, res)
            LaunchedEffect(pvKey) { vm.renderPreview(index, pvKey, pvList, res) }
            val pv = vm.previews[index]?.takeIf { pvList.isNotEmpty() }
            val fresh = pv?.first == pvKey
            (pv?.second ?: bmp)?.let { Image(it.asImageBitmap(), "Página ${index + 1}", Modifier.fillMaxSize()) }
            // Imágenes del PDF movidas, giradas o borradas: se tapa su sitio original y se dibujan en el nuevo
            for (img in vm.images[index].orEmpty()) key(img.id) {
                val selected = (sel as? ImageSel.Own)?.img?.id == img.id
                val now = if (selected && live != null) live else vm.ownGeom(img)
                // Con la vista previa lista, la imagen ya está movida de verdad en la página
                val changed = (vm.ownChange(img) != null && !fresh) || selected
                if (changed) {
                if (!fresh) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val cs = img.geom.corners()
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(cs[0].first * ptToPx, cs[0].second * ptToPx)
                        for (i in 1..3) lineTo(cs[i].first * ptToPx, cs[i].second * ptToPx)
                        close()
                    }
                    drawPath(path, Color.White)
                }
                if (now != null) {
                    val ib by produceState<Bitmap?>(null, img.id, vm.file) { value = vm.ownBitmap(img) }
                    ib?.let { PlacedBitmap(it, now, ptToPx, "Imagen movida") }
                }
                }
            }
            // Coincidencias de "Buscar"
            for (l in vm.searchHits[index].orEmpty()) {
                Box(Modifier.offset { IntOffset((l.x * wPx).roundToInt() - 2, (l.y * hPx).roundToInt() - 2) }
                    .size(with(density) { (l.w * wPx + 4).toDp() }, with(density) { (l.h * hPx + 4).toDp() })
                    .background(Color(0x66FFD600), RoundedCornerShape(2.dp)))
            }
            // Párrafos que se pueden escribir: un marco discreto alrededor de cada uno
            val act = vm.active?.takeIf { it.page == index }
            if (vm.tool == SignTool.EDIT && act == null) for (p in vm.paragraphs(index)) {
                Box(Modifier.offset { IntOffset((p.x * wPx).roundToInt() - 3, (p.y * hPx).roundToInt() - 2) }
                    .size(with(density) { ((p.right - p.x) * wPx + 6).toDp() }, with(density) { ((p.bottom - p.y) * hPx + 4).toDp() })
                    .border(1.dp, DocType.PDF.tone().copy(alpha = 0.22f), RoundedCornerShape(3.dp)))
            }
            // Vista previa de lo que se va a añadir (menos lo que se está escribiendo ahora)
            for (e in vm.edits.filter { it.page == index && (act == null || groupOf(it) != act.group) }) {
                when (e) {
                    is PdfEdit.ReplaceText -> if (!fresh) {
                        val l = e.line
                        // Tapa la línea original y muestra el texto nuevo en el mismo sitio, tamaño y color
                        Box(Modifier.offset { IntOffset((l.x * wPx).roundToInt() - 1, (l.y * hPx).roundToInt() - 1) }
                            .size(with(density) { (l.w * wPx + 2).toDp() }, with(density) { (l.h * hPx + 2).toDp() })
                            .background(Color.White))
                        if (e.text.isNotBlank()) Text(e.text,
                            Modifier.offset { IntOffset((l.x * wPx).roundToInt(), (l.y * hPx).roundToInt()) }.background(Color.White),
                            color = Color(0xFF000000 or l.rgb.toLong()),
                            fontSize = with(density) { (l.sizePt * ptToPx).toSp() },
                            lineHeight = with(density) { (l.sizePt * ptToPx * 1.2f).toSp() },
                            fontFamily = if (l.serif) FontFamily.Serif else FontFamily.SansSerif,
                            fontWeight = if (l.bold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (l.italic) FontStyle.Italic else FontStyle.Normal,
                            softWrap = false)
                    }
                    is PdfEdit.Highlight -> Box(Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                        .size(with(density) { (e.w * wPx).toDp() }, with(density) { (e.h * hPx).toDp() })
                        .background(Color(0x61FFE34D)))
                    is PdfEdit.Text -> if (!fresh) Text(e.text, Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) },
                        color = Color(0xFF000000 or e.rgb.toLong()), fontSize = with(density) { (e.sizePt * ptToPx).toSp() },
                        lineHeight = with(density) { (e.sizePt * ptToPx * 1.25f).toSp() },
                        fontFamily = if (e.serif) FontFamily.Serif else FontFamily.SansSerif,
                        fontWeight = if (e.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (e.italic) FontStyle.Italic else FontStyle.Normal, softWrap = false)
                    is PdfEdit.Image -> {
                        val img by produceState(if (e.file == vm.signature) signatureBmp else null, e.file, signatureBmp) {
                            value = if (e.file == vm.signature) signatureBmp
                            else withContext(Dispatchers.IO) { runCatching { decodePreview(e.file) }.getOrNull() }
                        }
                        img?.let { s ->
                            val selected = (sel as? ImageSel.Added)?.edit === e
                            val g = if (selected && live != null) live!! else vm.addedGeom(e, pageSize.first, pageSize.second, s.width.toFloat() / s.height)
                            PlacedBitmap(s, g, ptToPx, if (e.file == vm.signature) "Firma" else "Imagen",
                                Modifier.clickable { vm.commitActive(); vm.selImage = ImageSel.Added(e) })
                        }
                    }
                    is PdfEdit.WordArt -> com.docufusion.app.ui.common.WordArtText(e.text, with(density) { (e.sizePt * ptToPx).toSp() }, e.style,
                        Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }.clickable { onPlace(e) })
                    is PdfEdit.MoveImage -> {}   // se dibuja con las imágenes del PDF
                    is PdfEdit.Note -> Box(Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                        .size(with(density) { (24 * ptToPx).toDp() }).background(Color(0xFFFFD84D), RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center) { Icon(Icons.Filled.StickyNote2, e.text, tint = Color(0xFF6B4E00)) }
                    is PdfEdit.Stamp -> Text(e.label, Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                        .border(2.dp, Color(0xFF000000 or e.rgb.toLong()), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                        color = Color(0xFF000000 or e.rgb.toLong()), fontWeight = FontWeight.Bold,
                        fontSize = with(density) { (18f * ptToPx).toSp() })
                }
            }
            // Escribiendo: se tapa el párrafo original y se escribe encima, con su letra, tamaño y color
            if (act != null) {
                // Solo mientras se prepara la página sin el párrafo (un instante) se tapa el original
                if (!fresh) act.para?.let { p ->
                    Box(Modifier.offset { IntOffset((p.x * wPx).roundToInt() - 2, (p.y * hPx).roundToInt() - 2) }
                        .size(with(density) { ((p.right - p.x) * wPx + 4).toDp() }, with(density) { ((p.bottom - p.y) * hPx + 4).toDp() })
                        .background(Color.White))
                }
                val focus = remember(act.group) { androidx.compose.ui.focus.FocusRequester() }
                val para = act.para
                val fonts = vm.activeFonts
                val linePx = act.pitch?.let { it * hPx } ?: (act.sizePt * ptToPx * 1.2f)
                // Formato de cada trozo: su letra, tamaño y color (la del teléfono se ajusta al ancho de la del PDF)
                fun look(i: Int): androidx.compose.ui.text.SpanStyle {
                    val st = para!!.styles[i]; val own = fonts[i]
                    val k = if (own != null) 1f else st.ratio.coerceIn(0.8f, 1.15f)
                    return androidx.compose.ui.text.SpanStyle(
                        color = Color(0xFF000000 or st.look.rgb.toLong()),
                        fontSize = with(density) { (st.look.sizePt * ptToPx * k).toSp() },
                        letterSpacing = androidx.compose.ui.unit.TextUnit(st.look.tracking / k, androidx.compose.ui.unit.TextUnitType.Em),
                        fontFamily = own ?: if (st.look.serif) FontFamily.Serif else FontFamily.SansSerif,
                        fontWeight = if (st.look.bold && own == null) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (st.look.italic && own == null) FontStyle.Italic else FontStyle.Normal)
                }
                val paint = androidx.compose.ui.text.input.VisualTransformation { t ->
                    val styles = act.styles
                    if (para == null || styles.size != t.length) return@VisualTransformation androidx.compose.ui.text.input.TransformedText(t, androidx.compose.ui.text.input.OffsetMapping.Identity)
                    val b2 = androidx.compose.ui.text.AnnotatedString.Builder(t.text)
                    var i = 0
                    while (i < styles.size) {
                        var j = i
                        while (j < styles.size && styles[j] == styles[i]) j++
                        b2.addStyle(look(styles[i]), i, j); i = j
                    }
                    androidx.compose.ui.text.input.TransformedText(b2.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
                }
                // La primera línea se apoya justo donde se apoyaba la del PDF
                var baseline by remember(act.group) { mutableStateOf<Float?>(null) }
                val topPx = if (para != null && baseline != null) act.y * hPx + para.first.sizePt * ptToPx * 0.82f - baseline!! else act.y * hPx
                val slackPx = act.sizePt * ptToPx * 0.35f
                androidx.compose.foundation.text.BasicTextField(
                    value = act.value, onValueChange = { vm.updateActive(it) },
                    modifier = Modifier.offset { IntOffset((act.x * wPx).roundToInt(), topPx.roundToInt()) }
                        .width(with(density) { (act.w * wPx + slackPx).toDp() })
                        .focusRequester(focus)
                        .onSizeChanged { vm.activeHeight = it.height / hPx },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color(0xFF000000 or act.rgb.toLong()),
                        fontSize = with(density) { (act.sizePt * ptToPx).toSp() },
                        lineHeight = with(density) { linePx.coerceAtLeast(act.sizePt * ptToPx).toSp() },
                        textAlign = when (para?.align) {
                            ParaAlign.CENTER -> androidx.compose.ui.text.style.TextAlign.Center
                            ParaAlign.RIGHT -> androidx.compose.ui.text.style.TextAlign.Right
                            else -> androidx.compose.ui.text.style.TextAlign.Left
                        },
                        fontFamily = if (act.serif) FontFamily.Serif else FontFamily.SansSerif,
                    ),
                    visualTransformation = paint,
                    onTextLayout = { baseline = it.firstBaseline },
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(DocType.PDF.tone()),
                )
                LaunchedEffect(act.group) { runCatching { focus.requestFocus() } }
            }
            // Imagen seleccionada: controladores para mover, escalar y girar
            when (val s = sel) {
                is ImageSel.Own -> vm.ownGeom(s.img)?.let { g0 ->
                    ImageHandles(live ?: g0, ptToPx, wPx,
                        onLive = { live = it },
                        onCommit = { vm.moveOwn(s.img, it); live = null },
                        onDelete = { vm.moveOwn(s.img, null) },
                        onDone = { vm.selImage = null })
                }
                is ImageSel.Added -> {
                    val e = s.edit
                    val ib by produceState<Bitmap?>(null, e.file) {
                        value = withContext(Dispatchers.IO) { runCatching { decodePreview(e.file) }.getOrNull() }
                    }
                    val aspect = ib?.let { it.width.toFloat() / it.height }
                    if (e.h != null || aspect != null) ImageHandles(live ?: vm.addedGeom(e, pageSize.first, pageSize.second, aspect), ptToPx, wPx,
                        onLive = { live = it },
                        onCommit = { vm.moveAdded(e, it, pageSize.first, pageSize.second); live = null },
                        onDelete = { vm.edits.remove(e); vm.selImage = null },
                        onDone = { vm.selImage = null },
                        onMore = { onPlace(e) })
                }
                null -> {}
            }
            val a = dragStart; val b = dragNow
            if (a != null && b != null) Box(Modifier.offset { IntOffset(minOf(a.x, b.x).roundToInt(), minOf(a.y, b.y).roundToInt()) }
                .size(with(density) { abs(a.x - b.x).toDp() }, with(density) { abs(a.y - b.y).toDp() }).background(Color(0x61FFE34D)))
        }
    }
}

/** Imagen colocada con su centro, tamaño y giro (en puntos de la página). */
@Composable
private fun PlacedBitmap(b: Bitmap, g: ImgGeom, ptToPx: Float, description: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    Image(b.asImageBitmap(), description,
        Modifier.offset { IntOffset(((g.cx - g.w / 2) * ptToPx).roundToInt(), ((g.cy - g.h / 2) * ptToPx).roundToInt()) }
            .size(with(density) { (g.w * ptToPx).toDp() }, with(density) { (g.h * ptToPx).toDp() })
            .graphicsLayer { rotationZ = g.rot; if (g.flip) scaleY = -1f }
            .then(modifier),
        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
}

/** La línea que hay bajo el dedo (con un poco de margen para que sea fácil acertar). */
private fun lineAt(lines: List<PdfTextLine>, p: Offset): PdfTextLine? =
    lines.filter { l ->
        val padY = l.h * 0.35f; val padX = 0.01f
        p.x >= l.x - padX && p.x <= l.x + l.w + padX && p.y >= l.y - padY && p.y <= l.y + l.h + padY
    }.minByOrNull { l -> kotlin.math.abs(p.y - (l.y + l.h / 2)) }

/** Cambiar el texto de una línea del PDF, como en un procesador de textos. */
@Composable
private fun EditLineDialog(line: PdfTextLine, current: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar texto") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = if (line.serif) FontFamily.Serif else FontFamily.SansSerif,
                        fontWeight = if (line.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (line.italic) FontStyle.Italic else FontStyle.Normal,
                    ))
                Text(
                    listOfNotNull(line.fontName.ifBlank { null }, "${"%.1f".format(line.sizePt).removeSuffix(",0").removeSuffix(".0")} pt").joinToString(", "),
                    Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.muted,
                )
                TextButton(onClick = { onOk("") }, Modifier.padding(top = 4.dp)) { Text("Borrar esta línea") }
            }
        },
        confirmButton = { Button(onClick = { onOk(text) }) { Text("Cambiar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun TextDialog(title: String, onDismiss: () -> Unit, onOk: (String, Float) -> Unit) {
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(12f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (title == "Texto") Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tamaño", Modifier.weight(1f))
                    for (s in listOf(9f, 12f, 16f, 22f)) TextButton(onClick = { size = s }) {
                        Text("${s.toInt()}", fontWeight = if (size == s) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onOk(text, size) }, enabled = text.isNotBlank()) { Text("Añadir") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun StampDialog(onDismiss: () -> Unit, onOk: (String, Int) -> Unit) {
    val stamps = listOf("APROBADO" to 0x2E7D32, "RECIBIDO" to 0x1565C0, "PAGADO" to 0x2E7D32, "CONFIDENCIAL" to 0xC62828,
        "RECHAZADO" to 0xC62828, "BORRADOR" to 0x6D6D6D, "REVISADO" to 0x6A1B9A)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Elige un sello") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, rgb) in stamps) {
                    val col = Color(0xFF000000 or rgb.toLong())
                    Text(label, Modifier.border(2.dp, col, RoundedCornerShape(3.dp))
                        .pointerInput(label) { detectTapGestures { onOk(label, rgb) } }
                        .padding(horizontal = 10.dp, vertical = 4.dp), color = col, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Panel para firmar con el dedo. */
@Composable
private fun SignaturePad(onDismiss: () -> Unit, onDone: (List<List<Offset>>, Int, Int) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(1 to 1) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = AppTheme.colors.card) {
            Column(Modifier.padding(16.dp)) {
                Text("Dibuja tu firma", style = MaterialTheme.typography.titleLarge, color = AppTheme.colors.ink)
                Canvas(
                    Modifier.padding(vertical = 12.dp).fillMaxWidth().height(200.dp)
                        .background(Color.White, RoundedCornerShape(12.dp)).border(1.dp, AppTheme.colors.line, RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            padSize = size.width to size.height
                            detectDragGestures(
                                onDragStart = { current = listOf(it) },
                                onDrag = { change, _ -> current = current + change.position },
                                onDragEnd = { strokes.add(current); current = emptyList() },
                            )
                        },
                ) {
                    // Línea de firma
                    drawLine(Color(0xFFB0B8C1), Offset(24f, size.height * 0.75f), Offset(size.width - 24f, size.height * 0.75f), 2f)
                    for (s in strokes + listOf(current)) {
                        if (s.size < 2) continue
                        val path = Path().apply { moveTo(s[0].x, s[0].y); s.drop(1).forEach { lineTo(it.x, it.y) } }
                        drawPath(path, Color(0xFF14275C), style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { strokes.clear() }) { Text("Borrar") }
                    Box(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancelar") }
                    Button(onClick = { onDone(strokes.toList(), padSize.first, padSize.second) }, enabled = strokes.isNotEmpty()) { Text("Usar firma") }
                }
            }
        }
    }
}


/** Miniatura de una imagen insertada (reducida para no gastar memoria). */
private fun decodePreview(f: File): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.absolutePath, o)
    var s = 1
    while (maxOf(o.outWidth, o.outHeight) / s > 1000) s *= 2
    return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
}

/** Posición y tamaño exactos (en cm) de una imagen o WordArt añadido al PDF. */
@Composable
private fun PdfPlaceDialog(e: PdfEdit, pageWPt: Float, pageHPt: Float, onDismiss: () -> Unit, onApply: (PdfEdit) -> Unit,
                           onDelete: () -> Unit, onRestyle: (() -> Unit)?) {
    val cmPerPt = 2.54 / 72.0
    val wCm = pageWPt * cmPerPt; val hCm = pageHPt * cmPerPt
    val img = e as? PdfEdit.Image
    val art = e as? PdfEdit.WordArt
    val ex = img?.x ?: art?.x ?: 0f; val ey = img?.y ?: art?.y ?: 0f
    val ratio = img?.let { i -> i.h?.let { (it * hCm) / (i.w * wCm) } } ?: img?.file?.let { f ->
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.absolutePath, o)
        if (o.outWidth > 0) o.outHeight.toDouble() / o.outWidth else 1.0
    } ?: 1.0
    var x by remember { mutableStateOf(com.docufusion.app.ui.common.formatCm(ex * wCm)) }
    var y by remember { mutableStateOf(com.docufusion.app.ui.common.formatCm(ey * hCm)) }
    var w by remember { mutableStateOf(img?.let { com.docufusion.app.ui.common.formatCm(it.w * wCm) } ?: "") }
    var h by remember { mutableStateOf(img?.let { com.docufusion.app.ui.common.formatCm((it.h?.let { v -> v * hCm }) ?: (it.w * wCm * ratio)) } ?: "") }
    var keep by remember { mutableStateOf(true) }
    val parse: (String) -> Double? = { com.docufusion.app.ui.common.parseCm(it) }
    fun result(): PdfEdit? {
        val xv = parse(x) ?: return null; val yv = parse(y) ?: return null
        val fx = (xv / wCm).toFloat().coerceIn(0f, 0.98f); val fy = (yv / hCm).toFloat().coerceIn(0f, 0.98f)
        return when {
            img != null -> {
                val wv = parse(w)?.takeIf { it > 0.1 } ?: return null; val hv = parse(h)?.takeIf { it > 0.1 } ?: return null
                PdfEdit.Image(img.page, fx, fy, (wv / wCm).toFloat(), img.file, (hv / hCm).toFloat(), img.rot)
            }
            art != null -> PdfEdit.WordArt(art.page, fx, fy, art.text, art.style, art.sizePt)
            else -> null
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (art != null) "ArteLetra: posición" else "Imagen: tamaño y posición") },
        text = {
            Column {
                Text("Página de ${com.docufusion.app.ui.common.formatCm(wCm)} × ${com.docufusion.app.ui.common.formatCm(hCm)} cm, medida desde la esquina superior izquierda.",
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                if (img != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.docufusion.app.ui.common.CmField("Ancho", w, { v -> w = v; if (keep) parse(v)?.let { h = com.docufusion.app.ui.common.formatCm(it * ratio) } }, Modifier.weight(1f))
                        com.docufusion.app.ui.common.CmField("Alto", h, { v -> h = v; if (keep && ratio > 0) parse(v)?.let { w = com.docufusion.app.ui.common.formatCm(it / ratio) } }, Modifier.weight(1f))
                    }
                    com.docufusion.app.ui.common.KeepRatio(keep) { keep = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.docufusion.app.ui.common.CmField("Horizontal", x, { x = it }, Modifier.weight(1f))
                    com.docufusion.app.ui.common.CmField("Vertical", y, { y = it }, Modifier.weight(1f))
                }
                if (img != null) TextButton(onClick = { parse(w)?.let { x = com.docufusion.app.ui.common.formatCm((wCm - it) / 2) } }) { Text("Centrar en la página") }
                Row {
                    if (onRestyle != null) TextButton(onClick = onRestyle) { Text("Texto y estilo") }
                    TextButton(onClick = onDelete) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { Button(onClick = { result()?.let(onApply) }, enabled = result() != null) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}


/** Menú ⋮ del PDF: guardar, compartir, imprimir, buscar, editar como Escribe, herramientas y zoom. */
@Composable
private fun PdfMenu(app: AppViewModel, vm: FillSignViewModel, onFind: () -> Unit, onSaveAs: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val store = (context.applicationContext as Application).fileStore
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Más") }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            @Composable fun Item(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
                androidx.compose.material3.DropdownMenuItem(text = { Text(text) }, enabled = enabled,
                    leadingIcon = icon?.let { { Icon(it, null) } }, onClick = { open = false; onClick() })
            Item("Guardar como…", Icons.Filled.Save) { onSaveAs() }
            Item("Compartir", Icons.Filled.Share) {
                scope.launch { vm.currentPdf()?.let { context.startActivity(store.shareIntent(listOf(it), com.docufusion.app.io.Mime.PDF)) } }
            }
            Item("Imprimir", Icons.Filled.Print) {
                scope.launch { vm.currentPdf()?.let { com.docufusion.app.io.Printing.printPdf(context, it, vm.name) } }
            }
            Item("Buscar texto", Icons.Filled.Search) { onFind() }
            Item("Editar como Escribe", Icons.Filled.Description) { vm.file?.let { app.editPdfAsText(it, vm.name, vm.uri, vm.password) } }
            androidx.compose.material3.HorizontalDivider()
            // Herramientas de PDF con este documento (con los cambios ya guardados)
            val ready = !vm.hasChanges
            Item("Organizar páginas", Icons.Filled.GridView, ready) { vm.file?.let { app.push(Screen.Organizer(it, vm.name, vm.uri)) } }
            for (t in listOf(PdfTool.PAGE_NUMBERS, PdfTool.WATERMARK, PdfTool.SIGNATURE, PdfTool.EXTRACT, PdfTool.SPLIT, PdfTool.PROTECT, PdfTool.UNLOCK)) {
                Item(t.title, null, ready) {
                    vm.file?.let { app.push(Screen.Tool(t, com.docufusion.app.io.LocalFile(it, vm.name, DocType.PDF, vm.uri))) }
                }
            }
            if (!ready) Text("Guarda los cambios para usar las herramientas", Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.muted)
            androidx.compose.material3.HorizontalDivider()
            Item("Acercar (o pellizca con dos dedos)", Icons.Filled.ZoomIn) { vm.zoom = (vm.zoom + 0.5f).coerceAtMost(4f) }
            Item("Alejar", Icons.Filled.ZoomOut) { vm.zoom = (vm.zoom - 0.5f).coerceAtLeast(1f) }
            Item("Página completa", null) { vm.zoom = 1f }
        }
    }
}

/** Buscar un texto en todas las páginas; las coincidencias se marcan en amarillo. */
@Composable
private fun FindInPdfDialog(vm: FillSignViewModel, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var count by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar texto") },
        text = {
            Column {
                OutlinedTextField(q, { q = it; count = null }, label = { Text("Texto") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (q.isNotBlank()) vm.search(q) { count = it } }))
                count?.let { n ->
                    val pages = vm.searchHits.keys.sorted().map { it + 1 }
                    Text(if (n == 0) "No se encontró" else "$n coincidencias en ${if (pages.size == 1) "la página" else "las páginas"} ${pages.joinToString(", ")}",
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = { vm.search(q) { count = it } }, enabled = q.isNotBlank()) { Text("Buscar") } },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = { vm.searchHits.clear(); onDismiss() }) { Text("Quitar marcas") }
                TextButton(onClick = onDismiss) { Text("Cerrar") }
            }
        },
    )
}
