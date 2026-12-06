package com.docufusion.app.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.docufusion.app.fileStore
import com.docufusion.app.preloader
import com.docufusion.core.docx.Alignment
import com.docufusion.core.docx.Block
import com.docufusion.core.docx.DocxDocument
import com.docufusion.core.docx.RunFormat
import com.docufusion.core.docx.RunLook
import com.docufusion.core.docx.descendants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/** Poner el cursor en un párrafo. [y]: altura (px desde el principio del bloque) para elegir la parte visible si el párrafo está partido entre dos hojas. */
/** Portapapeles de Escribe: lo copiado con imágenes y formato (sirve también entre documentos). */
object EditorClipboard { var clip by mutableStateOf<DocxDocument.RichClip?>(null) }

data class FocusRequest(val key: Long, val start: Int, val end: Int = start, val y: Int? = null)

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val files = app.fileStore

    var doc: DocxDocument? by mutableStateOf(null); private set
    var title by mutableStateOf("Documento")
    var sourceUri: Uri? = null; private set
    var workingFile: File? = null; private set

    /** Cambia con cada modificación: la interfaz lo usa para volver a leer el modelo. */
    var version by mutableIntStateOf(0); private set
    var blocks by mutableStateOf<List<Block>>(emptyList()); private set
    var listLabels by mutableStateOf<Map<Element, String>>(emptyMap()); private set

    var active by mutableStateOf<Element?>(null); private set
    var selection by mutableStateOf(TextRange.Zero); private set
    var focusRequest by mutableStateOf<FocusRequest?>(null)
    var scrollToBlock by mutableStateOf<Int?>(null)

    var dirty by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    /** Zoom de la hoja: 1 = la página entera a lo ancho de la pantalla. */
    var zoom by mutableFloatStateOf(1f)

    private var typingIn: Element? = null
    private var loadedKey: String? = null
    private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(file: File?, name: String, uri: Uri?) {
        val key = file?.absolutePath ?: "blank"
        if (loadedKey == key) return
        loadedKey = key
        title = name
        sourceUri = uri
        viewModelScope.launch {
            busy = true
            try {
                val d = withContext(Dispatchers.IO) {
                    if (file == null) DocxDocument.createBlank()
                    else getApplication<Application>().preloader.takeDocx(file) ?: DocxDocument.open(file)
                }
                workingFile = file
                doc = d
                refresh(structure = true)
                dirty = file == null || fromPdf
                schedulePagination(0)
            } catch (e: Exception) {
                error = e.message ?: "No se pudo abrir el documento"
            } catch (e: OutOfMemoryError) {
                error = "El documento es demasiado grande para la memoria del teléfono."
            } finally { busy = false }
        }
    }

    private fun refresh(structure: Boolean, labels: Boolean = true) {
        val d = doc ?: return
        if (structure) blocks = d.blocks()
        if (labels) listLabels = d.listLabels()
        version++
        dirty = true
        schedulePagination()
    }

    // ------------------------------------------------------------------ páginas

    /** Página (desde 0) en la que empieza cada bloque, como al imprimir el documento. */
    var pageOfBlock by mutableStateOf<IntArray?>(null); private set
    /** Número de páginas tal como se ven en pantalla (lo calcula la pantalla al repartir los bloques). */
    var pageCount by mutableIntStateOf(1)
    /** Alto aproximado de cada bloque (puntos) para los que aún no se han medido en pantalla, y saltos obligados. */
    var estHeightsPt by mutableStateOf(FloatArray(0)); private set
    var breakBefore by mutableStateOf(BooleanArray(0)); private set
    var breakAfter by mutableStateOf(BooleanArray(0)); private set
    /** Final de cada línea de cada párrafo (px desde el principio del bloque), para partir un párrafo entre dos hojas. */
    val lineBottoms = androidx.compose.runtime.mutableStateMapOf<Long, List<Int>>()
    var headerFooter by mutableStateOf<DocxDocument.HeaderFooterInfo?>(null); private set
    private var pagination: kotlinx.coroutines.Job? = null

    /** Recalcula los saltos de página poco después del último cambio (sin frenar la escritura). */
    private fun schedulePagination(delayMs: Long = 450) {
        pagination?.cancel()
        pagination = viewModelScope.launch {
            kotlinx.coroutines.delay(delayMs)
            val d = doc ?: return@launch
            val snap = runCatching { DocSnapshotter.take(d, blocks, listLabels) }.getOrNull() ?: return@launch
            headerFooter = snap.hf
            val result = withContext(Dispatchers.Default) { runCatching { DocPaginator(snap).run() }.getOrNull() } ?: return@launch
            if (snap.blocks.size == blocks.size) {
                pageOfBlock = result.blockPage
                estHeightsPt = result.heightsPt; breakBefore = result.breakBefore; breakAfter = result.breakAfter
            }
        }
    }

    // ------------------------------------------------------------------ seleccionar varios párrafos

    /** Bloques seleccionados (índices en [blocks]) o null si no se está seleccionando. */
    var blockSel by mutableStateOf<IntRange?>(null); private set
    private var selAnchor = 0
    val selecting: Boolean get() = blockSel != null
    val canPaste: Boolean get() = EditorClipboard.clip != null

    /** Empieza a seleccionar desde el párrafo donde está el cursor (o el primero). */
    fun startSelection(all: Boolean = false) {
        val d = doc ?: return
        if (blocks.isEmpty()) return
        if (all) { selAnchor = 0; blockSel = 0..blocks.lastIndex; return }
        val top = active?.takeIf { it.parentNode != null }?.let { d.topLevelBlockOf(it) }
        val i = blocks.indexOfFirst { it.el === top }.takeIf { it >= 0 } ?: 0
        selAnchor = i; blockSel = i..i
        message = "Toca otro párrafo para seleccionar hasta él"
    }

    /** Tocar un bloque amplía (o reduce) la selección desde el primero que se eligió. */
    fun tapInSelection(i: Int) { blockSel = minOf(selAnchor, i)..maxOf(selAnchor, i) }

    fun endSelection() { blockSel = null }

    private fun selectedEls(): List<Element> = blockSel?.mapNotNull { blocks.getOrNull(it)?.el }.orEmpty()

    /** Copia los párrafos seleccionados: texto, imágenes, tablas y formato. */
    fun copySelection(context: android.content.Context) {
        val d = doc ?: return
        val els = selectedEls().ifEmpty { return }
        val clip = d.copyBlocks(els)
        EditorClipboard.clip = clip
        runCatching {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Docums", clip.plain))
        }
        message = "Copiado: ${clip.count} ${if (clip.count == 1) "párrafo" else "párrafos"}" + if (clip.hasObjects) " con imágenes y tablas" else ""
    }

    fun cutSelection(context: android.content.Context) {
        copySelection(context)
        deleteSelection(silent = true)
        message = "Cortado"
    }

    fun deleteSelection(silent: Boolean = false) {
        val d = doc ?: return
        val els = selectedEls().ifEmpty { return }
        d.checkpoint(); typingIn = null
        d.deleteBlocks(els)
        blockSel = null
        refresh(structure = true)
        if (!silent) message = "Eliminado"
    }

    /** Pega lo copiado después de la selección (o del párrafo donde está el cursor). */
    fun pasteBlocks() {
        val d = doc ?: return
        val clip = EditorClipboard.clip ?: run { message = "No hay nada copiado"; return }
        val after = selectedEls().lastOrNull() ?: active?.takeIf { it.parentNode != null }?.let { d.topLevelBlockOf(it) }
            ?: blocks.lastOrNull()?.el ?: return
        d.checkpoint(); typingIn = null
        val pasted = d.pasteBlocks(clip, after)
        blockSel = null
        refresh(structure = true)
        pasted.lastOrNull()?.let { scrollToBlock = blocks.indexOfFirst { b -> b.el === it }.takeIf { i -> i >= 0 } }
        message = "Pegado"
    }

    // ------------------------------------------------------------------ encabezado y pie

    fun setHeaderFooter(
        headerText: String, headerAlign: Alignment, footerText: String, footerAlign: Alignment,
        numbers: DocxDocument.PageNumberStyle, numberAlign: Alignment, differentFirst: Boolean,
        headerDistCm: Float, footerDistCm: Float,
    ) {
        val d = doc ?: return
        val old = d.headerFooter()
        d.checkpoint(); typingIn = null
        if (headerText.trim() != old.headerText || (headerText.isNotBlank() && headerAlign != old.headerAlign)) d.setHeader(headerText, headerAlign)
        if (footerText.trim() != old.footerText || numbers != old.pageNumbers || (footerText.isNotBlank() && footerAlign != old.footerAlign) ||
            (numbers != DocxDocument.PageNumberStyle.NONE && numberAlign != old.pageNumberAlign)) d.setFooter(footerText, footerAlign, numbers, numberAlign)
        if (differentFirst != old.differentFirst) d.setDifferentFirst(differentFirst)
        val hd = cm(headerDistCm); val fd = cm(footerDistCm)
        if (kotlin.math.abs(hd - old.headerDistTwips) > 10 || kotlin.math.abs(fd - old.footerDistTwips) > 10) d.setHeaderFooterDistance(hd, fd)
        refresh(structure = false, labels = false)
        message = "Encabezado y pie de página actualizados"
    }

    // ------------------------------------------------------------------ PDF

    /** El documento viene de un PDF: "Guardar" crea un PDF. */
    var fromPdf by mutableStateOf(false)
    /** Dónde se guarda el PDF (junto al original) o null para preguntar. */
    var pdfTarget: Uri? = null

    /** Genera el PDF del documento en un archivo temporal, con sus páginas reales. */
    suspend fun renderPdf(): File? {
        val d = doc ?: return null
        busy = true
        return try {
            val snap = DocSnapshotter.take(d, blocks, listLabels)
            withContext(Dispatchers.IO) {
                val base = title.substringBeforeLast('.').ifBlank { "Documento" }
                val f = files.newExportFile("$base.pdf")
                f.outputStream().buffered().use { out -> DocPaginator(snap).writePdf(out) { part -> runCatching { d.readPart(part) }.getOrNull() } }
                f
            }
        } catch (e: Exception) {
            error = "No se pudo crear el PDF: ${e.message}"; null
        } catch (e: OutOfMemoryError) {
            error = "El documento es demasiado grande para crear el PDF en este teléfono."; null
        } finally { busy = false }
    }

    /** Guarda el PDF en [target]; luego los siguientes "Guardar" van al mismo sitio. */
    fun savePdf(target: Uri, onSaved: (File) -> Unit) {
        viewModelScope.launch {
            val f = renderPdf() ?: return@launch
            runCatching { files.exportTo(f, target) }
                .onSuccess {
                    pdfTarget = target
                    if (fromPdf) dirty = false
                    message = "PDF guardado"
                    runCatching { files.tryPersistPermission(target) }
                    onSaved(f)
                }
                .onFailure { error = "No se pudo guardar el PDF: ${it.message}" }
        }
    }

    // ------------------------------------------------------------------ escritura

    fun onFocus(p: Element, focused: Boolean) {
        if (focused) {
            active = p
        } else if (active === p) {
            typingIn = null
        }
    }

    /** Recibe cada cambio del cuadro de texto y lo aplica al documento. Devuelve el valor a mostrar. */
    fun onValueChange(p: Element, old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        val d = doc ?: return new
        active = p
        if (old.text == new.text) { selection = new.selection; return new }

        // Intro => párrafo nuevo
        val o = old.text; val n = new.text
        if (n.length == o.length + 1) {
            var k = 0
            while (k < o.length && o[k] == n[k]) k++
            if (n[k] == '\n' && o.substring(k) == n.substring(k + 1)) {
                d.checkpoint()
                val newP = d.splitParagraph(p, k)
                refresh(structure = true)
                focusRequest = FocusRequest(d.keyOf(newP), 0)
                typingIn = null
                return old.copy(selection = TextRange(k))
            }
        }
        // Texto pegado con saltos de línea: cada línea es un párrafo nuevo, como en Word
        run {
            var pre = 0
            val max = minOf(o.length, n.length)
            while (pre < max && o[pre] == n[pre]) pre++
            var suf = 0
            while (suf < max - pre && o[o.length - 1 - suf] == n[n.length - 1 - suf]) suf++
            val inserted = n.substring(pre, n.length - suf).replace("\r\n", "\n").replace('\r', '\n')
            val clip = EditorClipboard.clip
            if (clip != null && inserted.isNotBlank() && (clip.count > 1 || clip.hasObjects) &&
                inserted.trim() == clip.plain.replace("\r", "").trim()) {
                // El párrafo se parte donde está el cursor y lo copiado va en medio
                d.checkpoint()
                d.setText(p, o)
                val tail = if (pre < o.length) d.splitParagraph(p, pre) else null
                val pasted = d.pasteBlocks(clip, p)
                if (d.text(p).isEmpty() && p.descendants(com.docufusion.core.docx.Ns.WP, "inline").isEmpty()) d.deleteBlock(p)
                refresh(structure = true)
                (tail ?: pasted.lastOrNull())?.let { focusRequest = FocusRequest(d.keyOf(it), 0) }
                typingIn = null
                message = "Pegado con imágenes y formato"
                return TextFieldValue(o, TextRange(pre))
            }
            if (inserted.contains('\n')) {
                d.checkpoint()
                val prefix = o.substring(0, pre); val suffix = o.substring(o.length - suf)
                val lines = inserted.split('\n')
                d.setText(p, prefix + lines[0] + suffix)
                var cur = p
                var pos = prefix.length + lines[0].length
                for (i in 1 until lines.size) {
                    val np = d.splitParagraph(cur, pos)
                    d.setText(np, lines[i] + suffix)
                    cur = np; pos = lines[i].length
                }
                refresh(structure = true)
                focusRequest = FocusRequest(d.keyOf(cur), pos)
                typingIn = null
                return TextFieldValue(d.text(p), TextRange(d.text(p).length))
            }
        }
        if (typingIn !== p) { d.checkpoint(); typingIn = p }
        d.setText(p, n)
        val model = d.text(p)
        version++
        dirty = true
        schedulePagination(900)
        selection = clamp(new.selection, model.length)
        return new.copy(text = model, selection = selection)
    }

    private fun clamp(r: TextRange, len: Int) = TextRange(r.start.coerceIn(0, len), r.end.coerceIn(0, len))

    /** Retroceso al principio de un párrafo: se une con el anterior. */
    fun backspaceAtStart(p: Element): Boolean {
        val d = doc ?: return false
        d.checkpoint()
        val res = d.mergeWithPrevious(p) ?: return false
        refresh(structure = true)
        focusRequest = FocusRequest(d.keyOf(res.first), res.second)
        typingIn = null
        return true
    }

    // ------------------------------------------------------------------ formato

    private fun targetRange(p: Element): Pair<Int, Int> {
        val d = doc!!
        val s = selection.min; val e = selection.max
        if (s != e) return s to e
        // Sin selección: la palabra bajo el cursor.
        val t = d.text(p)
        var a = s.coerceIn(0, t.length); var b = a
        while (a > 0 && t[a - 1].isLetterOrDigit()) a--
        while (b < t.length && t[b].isLetterOrDigit()) b++
        return a to b
    }

    fun format(f: RunFormat) {
        val d = doc ?: return
        val p = active ?: run { message = "Toca un párrafo primero"; return }
        val (s, e) = targetRange(p)
        d.checkpoint(); typingIn = null
        d.applyFormat(p, s, e, f)
        refresh(structure = false, labels = false)
    }

    fun isActive(check: (RunLook) -> Boolean): Boolean {
        @Suppress("UNUSED_VARIABLE") val v = version
        val d = doc ?: return false
        val p = active ?: return false
        if (p.parentNode == null) return false
        val (s, e) = targetRange(p)
        return d.isFormatActive(p, s, e, check)
    }

    fun currentLook(): RunLook? {
        val d = doc ?: return null
        val p = active ?: return null
        if (p.parentNode == null) return null
        val t = d.spans(p)
        val pos = selection.min
        return (t.lastOrNull { it.start < pos && pos <= it.end } ?: t.firstOrNull())?.look ?: d.styles.runLook(p, null)
    }

    fun toggleBold() = format(RunFormat.Bold(!isActive { it.bold }))
    fun toggleItalic() = format(RunFormat.Italic(!isActive { it.italic }))
    fun toggleUnderline() = format(RunFormat.Underline(!isActive { it.underline }))
    fun toggleStrike() = format(RunFormat.Strike(!isActive { it.strike }))
    fun changeSize(delta: Float) {
        val cur = currentLook()?.sizePt ?: 11f
        format(RunFormat.Size((cur + delta).coerceIn(4f, 96f)))
    }

    private fun paragraphOp(structure: Boolean = false, op: (DocxDocument, Element) -> Unit) {
        val d = doc ?: return
        val p = active ?: run { message = "Toca un párrafo primero"; return }
        d.checkpoint(); typingIn = null
        op(d, p)
        refresh(structure = structure)
    }

    fun align(a: Alignment) = paragraphOp { d, p -> d.setAlignment(p, a) }
    fun heading(level: Int) = paragraphOp { d, p -> d.setHeading(p, level) }
    fun style(id: String) = paragraphOp { d, p -> d.setParagraphStyle(p, id) }
    fun bullets() = paragraphOp { d, p -> d.toggleList(p, numbered = false) }
    fun numbering() = paragraphOp { d, p -> d.toggleList(p, numbered = true) }
    fun indent(more: Boolean) = paragraphOp { d, p -> d.changeIndent(p, if (more) 720 else -720) }

    // ------------------------------------------------------------------ diseño de página e insertar

    /** dp de pantalla por punto de la página (lo fija la pantalla según el ancho de la hoja y el zoom). */
    var dpPerPt by mutableFloatStateOf(0.6f)

    /** Datos de la hoja (tamaño, orientación y márgenes), recalculados con cada cambio. */
    val pageSetup: DocxDocument.PageSetup?
        get() { @Suppress("UNUSED_VARIABLE") val v = version; return doc?.pageSetup() }

    private fun docOp(structure: Boolean = false, op: (DocxDocument) -> Unit) {
        val d = doc ?: return
        d.checkpoint(); typingIn = null
        op(d)
        refresh(structure = structure)
    }

    fun setPageSize(size: DocxDocument.PageSize) { docOp { it.setPageSize(size) }; message = "Hoja ${size.label.substringBefore(" (")}: las páginas se reparten de nuevo" }
    fun setOrientation(landscape: Boolean) { docOp { it.setOrientation(landscape) }; message = if (landscape) "Hoja en horizontal" else "Hoja en vertical" }
    fun setMargins(preset: DocxDocument.MarginPreset) = docOp { it.setMargins(preset) }
    fun setMarginsCm(top: Float, bottom: Float, left: Float, right: Float) =
        docOp { it.setMarginsCustom(cm(top), cm(bottom), cm(left), cm(right)) }
    private fun cm(v: Float) = (v * 566.93f).roundToInt()

    fun lineSpacing(multiple: Float) = paragraphOp { d, p -> d.setLineSpacing(p, multiple) }
    fun spaceBefore(pt: Int) = paragraphOp { d, p -> d.setSpaceBefore(p, pt) }
    fun spaceAfter(pt: Int) = paragraphOp { d, p -> d.setSpaceAfter(p, pt) }

    fun insertLink(url: String) {
        val d = doc ?: return
        val p = active ?: run { message = "Selecciona el texto del enlace"; return }
        val (s, e) = targetRange(p)
        if (s == e) { message = "Selecciona el texto del enlace"; return }
        d.checkpoint(); typingIn = null
        d.insertHyperlink(p, s, e, url)
        refresh(structure = false, labels = false)
    }

    fun insertDate() {
        val d = doc ?: return
        val p = active ?: run { message = "Toca un párrafo primero"; return }
        val text = java.text.SimpleDateFormat("d 'de' MMMM 'de' yyyy", java.util.Locale("es", "ES")).format(java.util.Date())
        d.checkpoint(); typingIn = null
        d.insertText(p, selection.max.coerceAtMost(d.text(p).length), text)
        refresh(structure = false, labels = false)
    }

    // ------------------------------------------------------------------ bloques

    private fun refBlock(): Element? {
        val d = doc ?: return null
        val a = active
        return if (a != null && a.parentNode != null) a else d.blocks().lastOrNull()?.el
    }

    fun insertParagraph() {
        val d = doc ?: return
        d.checkpoint()
        val p = d.insertParagraphAfter(refBlock())
        refresh(structure = true)
        focusRequest = FocusRequest(d.keyOf(p), 0)
    }

    fun insertTable(rows: Int, cols: Int) {
        val d = doc ?: return
        val ref = refBlock()?.let { d.topLevelBlockOf(it) } ?: return
        d.checkpoint()
        d.insertTableAfter(ref, rows, cols)
        refresh(structure = true)
    }

    fun addRow(tbl: Element) { val d = doc ?: return; d.checkpoint(); d.addTableRow(tbl); refresh(structure = true) }

    fun insertPageBreak() {
        val d = doc ?: return
        val ref = refBlock()?.let { d.topLevelBlockOf(it) } ?: return
        d.checkpoint(); d.insertPageBreakAfter(ref); refresh(structure = true)
    }

    fun insertImage(uri: Uri) {
        val d = doc ?: return
        val ref = refBlock()?.let { d.topLevelBlockOf(it) } ?: return
        viewModelScope.launch {
            busy = true
            try {
                val (bytes, ext, w, h) = withContext(Dispatchers.IO) { readImage(uri) }
                d.checkpoint()
                d.insertImageAfter(ref, bytes, ext, w, h)
                refresh(structure = true)
            } catch (e: Exception) {
                error = "No se pudo insertar la imagen: ${e.message}"
            } finally { busy = false }
        }
    }

    private fun readImage(uri: Uri) = com.docufusion.app.io.ImageInput.read(getApplication<Application>(), uri)

    fun moveBlock(el: Element, up: Boolean) {
        val d = doc ?: return
        d.checkpoint(); if (d.moveBlock(el, up)) refresh(structure = true)
    }

    fun deleteBlock(el: Element) {
        val d = doc ?: return
        d.checkpoint(); d.deleteBlock(el)
        if (active === el) active = null
        refresh(structure = true)
    }

    fun duplicateBlock(el: Element) {
        val d = doc ?: return
        d.checkpoint(); d.duplicateBlock(el); refresh(structure = true)
    }

    fun mergeWithPrevious(p: Element) { backspaceAtStart(p) }

    // ------------------------------------------------------------------ deshacer, buscar

    fun undo() { val d = doc ?: return; if (d.undo()) { active = null; typingIn = null; refresh(structure = true) } }
    fun redo() { val d = doc ?: return; if (d.redo()) { active = null; typingIn = null; refresh(structure = true) } }

    fun findNext(query: String, matchCase: Boolean, fromStart: Boolean): Int {
        val d = doc ?: return 0
        val matches = d.find(query, matchCase)
        if (matches.isEmpty()) { message = "Sin resultados"; return 0 }
        val paragraphs = d.allParagraphs()
        val curIdx = active?.let { a -> paragraphs.indexOfFirst { it === a } } ?: -1
        val next = if (fromStart) matches.first() else matches.firstOrNull { m ->
            val pi = paragraphs.indexOfFirst { it === m.paragraph }
            pi > curIdx || (pi == curIdx && m.start > selection.min)
        } ?: matches.first()
        val top = d.topLevelBlockOf(next.paragraph)
        scrollToBlock = blocks.indexOfFirst { it.el === top }.takeIf { it >= 0 }
        focusRequest = FocusRequest(d.keyOf(next.paragraph), next.start, next.end)
        return matches.size
    }

    fun replaceAll(query: String, replacement: String, matchCase: Boolean) {
        val d = doc ?: return
        d.checkpoint()
        val n = d.replaceAll(query, replacement, matchCase)
        refresh(structure = true)
        message = if (n == 0) "Sin resultados" else "$n reemplazos"
    }

    fun wordCount(): Int = doc?.wordCount() ?: 0

    // ------------------------------------------------------------------ imágenes (vista previa)

    fun imagesIn(p: Element): List<String> = doc?.imagePartsIn(p).orEmpty()

    // ------------------------------------------------------------------ imágenes y WordArt: tamaño y posición

    fun drawingsIn(p: Element): List<DocxDocument.DocDrawing> = runCatching { doc?.drawingsIn(p).orEmpty() }.getOrDefault(emptyList())
    val textWidthEmu: Long get() = doc?.textWidthEmu ?: 5_760_000L

    /** Objeto seleccionado (párrafo e índice) para el cuadro de tamaño y posición. */
    var selectedDrawing by mutableStateOf<Pair<Element, Int>?>(null)

    fun setDrawingLayout(p: Element, index: Int, layout: DocxDocument.DrawingLayout) {
        val d = doc ?: return
        d.checkpoint(); d.setDrawingLayout(p, index, layout); refresh(structure = false)
    }

    fun deleteDrawing(p: Element, index: Int) {
        val d = doc ?: return
        d.checkpoint(); d.deleteDrawing(p, index); refresh(structure = true)
    }

    fun insertWordArt(text: String, style: com.docufusion.core.office.WordArtStyle, sizePt: Float) {
        val d = doc ?: return
        val ref = refBlock()?.let { d.topLevelBlockOf(it) } ?: return
        d.checkpoint(); d.insertWordArtAfter(ref, text, style, sizePt); refresh(structure = true)
    }

    fun setWordArt(p: Element, index: Int, text: String, style: com.docufusion.core.office.WordArtStyle, sizePt: Float) {
        val d = doc ?: return
        d.checkpoint(); d.setWordArt(p, index, text, style, sizePt); refresh(structure = false)
    }

    /** Nombre nuevo (y ubicación nueva del original, si se renombró también en el teléfono). */
    fun renamed(name: String, uri: Uri?) { title = name; sourceUri = uri }

    suspend fun bitmap(part: String): Bitmap? {
        bitmaps.get(part)?.let { return it }
        val d = doc ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = d.readPart(part)
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1
                while (maxOf(o.outWidth, o.outHeight) / s > 1200) s *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()?.also { bitmaps.put(part, it) }
        }
    }

    // ------------------------------------------------------------------ guardar

    /** Guarda en un archivo nuevo de la caché y devuelve su ruta. */
    suspend fun saveToFile(): File? {
        val d = doc ?: return null
        busy = true
        return try {
            withContext(Dispatchers.IO) {
                val f = files.newExportFile(if (title.endsWith(".docx", true)) title else "$title.docx")
                f.outputStream().buffered().use { d.save(it) }
                f
            }
        } catch (e: Exception) {
            error = "No se pudo guardar: ${e.message}"; null
        } finally { busy = false }
    }

    /** Guarda sobre el documento original (si se abrió con permiso de escritura). */
    fun save(onSaved: (File) -> Unit) {
        viewModelScope.launch {
            val f = saveToFile() ?: return@launch
            val uri = sourceUri
            if (uri != null) {
                runCatching { files.exportTo(f, uri) }
                    .onSuccess { dirty = false; message = "Guardado"; onSaved(f) }
                    .onFailure { message = "No se puede escribir en el original: usa \"Guardar como…\"" }
            } else {
                message = "Usa \"Guardar como…\" para elegir dónde guardarlo"
                onSaved(f)
            }
        }
    }

    fun saveAs(target: Uri, onSaved: (File) -> Unit) {
        viewModelScope.launch {
            val f = saveToFile() ?: return@launch
            runCatching { files.exportTo(f, target) }
                .onSuccess {
                    sourceUri = target; dirty = false; message = "Guardado"
                    runCatching { files.tryPersistPermission(target) }
                    onSaved(f)
                }
                .onFailure { error = "No se pudo guardar: ${it.message}" }
        }
    }

    override fun onCleared() {
        doc?.close()
        bitmaps.evictAll()
    }
}
