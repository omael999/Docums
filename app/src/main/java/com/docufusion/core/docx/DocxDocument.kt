package com.docufusion.core.docx

import org.w3c.dom.Element
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Cambios de formato de carácter que el editor puede aplicar a una selección. */
sealed class RunFormat {
    data class Bold(val on: Boolean) : RunFormat()
    data class Italic(val on: Boolean) : RunFormat()
    data class Underline(val on: Boolean) : RunFormat()
    data class Strike(val on: Boolean) : RunFormat()
    data class Size(val pt: Float) : RunFormat()
    data class Color(val hex: String?) : RunFormat()
    data class Highlight(val name: String?) : RunFormat()
    data class Font(val name: String) : RunFormat()
    data class VerticalAlign(val value: String?) : RunFormat() // "superscript", "subscript" o null
    object Clear : RunFormat()
}

sealed class Block(val key: Long, val el: Element) {
    class Para(key: Long, el: Element) : Block(key, el)
    class Table(key: Long, el: Element, val rows: List<List<List<Element>>>) : Block(key, el)
    class Other(key: Long, el: Element, val label: String) : Block(key, el)
}

data class Span(val start: Int, val end: Int, val look: RunLook, val isObject: Boolean)

data class Match(val paragraph: Element, val start: Int, val end: Int)

/**
 * Documento de Word abierto para edición. Todo lo que el editor no toca (secciones,
 * encabezados, gráficos, campos, propiedades…) se guarda tal cual estaba.
 */
class DocxDocument private constructor(private val pkg: OoxmlPackage) : Closeable {

    val mainPart = pkg.mainDocumentPart()
    private val doc = pkg.xml(mainPart)
    val body: Element get() = doc.documentElement.childW("body") ?: throw DocxException("Documento sin cuerpo")
    private val theme = ThemeInfo.read(pkg, mainPart)
    private var resolverCache: StyleResolver? = null
    val styles: StyleResolver
        get() = resolverCache ?: StyleResolver(
            pkg.relatedPart(mainPart, RelType.STYLES)?.let { pkg.xml(it).documentElement }, theme
        ).also { resolverCache = it }

    private val keys = IdentityHashMap<Element, Long>()
    private var nextKey = 1L
    private val undoStack = ArrayDeque<Element>()
    private val redoStack = ArrayDeque<Element>()

    companion object {
        fun open(file: File): DocxDocument = DocxDocument(OoxmlPackage.open(file))
        fun createBlank(): DocxDocument = DocxDocument(OoxmlPackage.fromParts(BlankDocx.parts()))
        private const val MAX_UNDO = 40
        /** Marcas del número de página y del total en el texto de encabezados y pies. */
        const val PAGE = ""
        const val PAGES = ""
    }

    fun keyOf(e: Element): Long = keys.getOrPut(e) { nextKey++ }

    // ------------------------------------------------------------------ estructura

    fun blocks(): List<Block> {
        val out = ArrayList<Block>()
        fun add(container: Element) {
            for (c in container.childElements()) {
                if (c.namespaceURI != Ns.W) continue
                when (c.localName) {
                    "p" -> out.add(Block.Para(keyOf(c), c))
                    "tbl" -> out.add(Block.Table(keyOf(c), c, tableCells(c)))
                    "sdt" -> c.childW("sdtContent")?.let { add(it) }
                    "customXml" -> add(c)
                    "sectPr", "bookmarkStart", "bookmarkEnd", "proofErr", "permStart", "permEnd",
                    "commentRangeStart", "commentRangeEnd" -> {}
                    else -> out.add(Block.Other(keyOf(c), c, "Contenido especial (${c.localName})"))
                }
            }
        }
        add(body)
        return out
    }

    private fun tableCells(tbl: Element): List<List<List<Element>>> =
        tbl.childrenW("tr").map { tr ->
            tr.childrenW("tc").map { tc -> tc.childElements().filter { it.isW("p") } }
        }

    /** Todos los párrafos editables (cuerpo, tablas, cuadros de texto), sin duplicados de compatibilidad. */
    fun allParagraphs(): List<Element> = body.descendantsW("p").filter { p ->
        var n = p.parentNode
        var ok = true
        while (n != null && n !== body) {
            if (n is Element && n.namespaceURI == Ns.MC && n.localName == "Fallback") { ok = false; break }
            n = n.parentNode
        }
        ok
    }

    // ------------------------------------------------------------------ lectura para la interfaz

    fun text(p: Element): String = ParagraphText.text(p)

    fun paragraphLook(p: Element): ParagraphLook = styles.paragraphLook(p)

    fun spans(p: Element): List<Span> {
        val out = ArrayList<Span>()
        for (t in ParagraphText.tokens(p)) {
            if (t.text.isEmpty()) continue
            val look = styles.runLook(p, t.run)
            val obj = t.kind == ParagraphText.Kind.OBJECT
            val last = out.lastOrNull()
            if (last != null && last.end == t.start && last.look == look && !obj && !last.isObject) {
                out[out.size - 1] = last.copy(end = t.end)
            } else out.add(Span(t.start, t.end, look, obj))
        }
        return out
    }

    /** Etiquetas de listas ("1.", "a)", "•") de cada párrafo numerado, en orden de documento. */
    fun listLabels(): Map<Element, String> {
        val numbering = Numbering.read(pkg, mainPart) ?: return emptyMap()
        val out = IdentityHashMap<Element, String>()
        val counters = HashMap<String, IntArray>()
        val startedNum = HashSet<String>()
        for (p in allParagraphs()) {
            val look = styles.paragraphLook(p)
            val numId = look.numId ?: continue
            val def = numbering.definition(numId) ?: continue
            val lvl = look.ilvl.coerceIn(0, 8)
            val c = counters.getOrPut(def.abstractId) { IntArray(9) { 0 } }
            if (startedNum.add(numId)) def.startOverrides.forEach { (l, v) -> c[l] = v - 1 }
            c[lvl] += 1
            if (c[lvl] < def.level(lvl).start) c[lvl] = def.level(lvl).start
            for (k in lvl + 1 until 9) c[k] = 0
            out[p] = def.label(lvl, c)
        }
        return out
    }

    fun wordCount(): Int = allParagraphs().sumOf { p ->
        text(p).split(Regex("[\\s\\uFFFC]+")).count { it.isNotBlank() }
    }

    fun isFormatActive(p: Element, start: Int, end: Int, check: (RunLook) -> Boolean): Boolean {
        val toks = ParagraphText.tokens(p).filter { it.text.isNotEmpty() && it.kind == ParagraphText.Kind.TEXT }
        val inRange = if (start == end) {
            listOfNotNull(toks.lastOrNull { it.start < start && start <= it.end } ?: toks.firstOrNull())
        } else toks.filter { it.start < end && it.end > start }
        if (inRange.isEmpty()) return check(styles.runLook(p, null))
        return inRange.all { check(styles.runLook(p, it.run)) }
    }

    // ------------------------------------------------------------------ deshacer / rehacer

    /** Guarda el estado actual del cuerpo antes de una operación. */
    fun checkpoint() {
        undoStack.addLast(body.cloneNode(true) as Element)
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
    }

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    fun undo(): Boolean {
        val prev = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(body.cloneNode(true) as Element)
        doc.documentElement.replaceChild(prev, body)
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(body.cloneNode(true) as Element)
        doc.documentElement.replaceChild(next, body)
        return true
    }

    // ------------------------------------------------------------------ edición de texto

    fun setText(p: Element, text: String) = ParagraphText.setText(p, text)

    fun applyFormat(p: Element, start: Int, end: Int, format: RunFormat) {
        if (end <= start) {
            // Sin selección: se aplica a la marca de párrafo (texto que se escriba en un párrafo vacío).
            if (text(p).isEmpty()) applyToRPr(ensureOrdered(ensurePPr(p), "rPr", SchemaOrder.PPR), format)
            return
        }
        for (r in ParagraphText.runsInRange(p, start, end, split = true)) applyToRPr(ensureRPr(r), format)
    }

    private fun applyToRPr(rPr: Element, f: RunFormat) {
        fun toggle(name: String, on: Boolean) {
            val e = rPr.wNew(name)
            if (!on) e.setW("val", "0")
            setOrdered(rPr, e, SchemaOrder.RPR)
        }
        fun set(name: String, vararg attrs: Pair<String, String>) {
            val e = rPr.wNew(name)
            for ((k, v) in attrs) e.setW(k, v)
            setOrdered(rPr, e, SchemaOrder.RPR)
        }
        fun drop(name: String) { rPr.childW(name)?.remove() }
        when (f) {
            is RunFormat.Bold -> { toggle("b", f.on); toggle("bCs", f.on) }
            is RunFormat.Italic -> { toggle("i", f.on); toggle("iCs", f.on) }
            is RunFormat.Underline -> set("u", "val" to if (f.on) "single" else "none")
            is RunFormat.Strike -> toggle("strike", f.on)
            is RunFormat.Size -> {
                val hp = (f.pt * 2).roundToInt().coerceIn(2, 3276).toString()
                set("sz", "val" to hp); set("szCs", "val" to hp)
            }
            is RunFormat.Color -> if (f.hex == null) drop("color") else set("color", "val" to f.hex.removePrefix("#").uppercase())
            is RunFormat.Highlight -> if (f.name == null) { drop("highlight"); drop("shd") } else set("highlight", "val" to f.name)
            is RunFormat.Font -> set("rFonts", "ascii" to f.name, "hAnsi" to f.name, "cs" to f.name, "eastAsia" to f.name)
            is RunFormat.VerticalAlign -> if (f.value == null) drop("vertAlign") else set("vertAlign", "val" to f.value)
            RunFormat.Clear -> rPr.childElements()
                .filter { it.namespaceURI == Ns.W && it.localName !in setOf("rStyle", "ins", "del", "rPrChange") }
                .forEach { it.remove() }
        }
    }

    // ------------------------------------------------------------------ formato de párrafo

    fun setAlignment(p: Element, a: Alignment) {
        val jc = p.wNew("jc")
        jc.setW("val", when (a) { Alignment.LEFT -> "left"; Alignment.CENTER -> "center"; Alignment.RIGHT -> "right"; Alignment.JUSTIFY -> "both" })
        setOrdered(ensurePPr(p), jc, SchemaOrder.PPR)
    }

    fun setParagraphStyle(p: Element, styleId: String?) {
        val pPr = ensurePPr(p)
        if (styleId == null) { pPr.childW("pStyle")?.remove(); return }
        val ps = p.wNew("pStyle"); ps.setW("val", styleId)
        setOrdered(pPr, ps, SchemaOrder.PPR)
    }

    /** Aplica "Título N" (1-3) o vuelve al estilo normal (level = 0). Crea el estilo si no existe. */
    fun setHeading(p: Element, level: Int) {
        if (level <= 0) { setParagraphStyle(p, styles.defaultParagraphStyle); return }
        val id = styles.findStyleByName("heading $level") ?: ensureHeadingStyle(level)
        setParagraphStyle(p, id)
    }

    private fun ensureHeadingStyle(level: Int): String {
        val part = pkg.relatedPart(mainPart, RelType.STYLES) ?: throw DocxException("El documento no tiene estilos")
        val sd = pkg.xml(part)
        var id = "Heading$level"
        var n = 2
        while (sd.documentElement.childrenW("style").any { it.wAttr("styleId") == id }) { id = "Heading${level}_$n"; n++ }
        val size = when (level) { 1 -> 32; 2 -> 26; else -> 24 }
        val xml = """<w:style xmlns:w="${Ns.W}" w:type="paragraph" w:styleId="$id"><w:name w:val="heading $level"/>""" +
            (styles.defaultParagraphStyle?.let { """<w:basedOn w:val="$it"/>""" } ?: "") +
            """<w:qFormat/><w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="240" w:after="80"/><w:outlineLvl w:val="${level - 1}"/></w:pPr>""" +
            """<w:rPr><w:b/><w:color w:val="1F3864"/><w:sz w:val="$size"/><w:szCs w:val="$size"/></w:rPr></w:style>"""
        val el = sd.importNode(Xml.parse(xml.toByteArray()).documentElement, true)
        sd.documentElement.appendChild(el)
        resolverCache = null
        return id
    }

    fun changeIndent(p: Element, deltaTwips: Int) {
        val look = paragraphLook(p)
        if (look.numId != null) { changeListLevel(p, if (deltaTwips > 0) 1 else -1); return }
        val ind = ensureOrdered(ensurePPr(p), "ind", SchemaOrder.PPR)
        val cur = (ind.wAttr("left") ?: ind.wAttr("start"))?.toIntOrNull() ?: look.indentLeftTwips
        ind.removeW("start")
        ind.setW("left", (cur + deltaTwips).coerceAtLeast(0).toString())
    }

    // ------------------------------------------------------------------ listas

    fun toggleList(p: Element, numbered: Boolean) {
        val look = paragraphLook(p)
        val numbering = Numbering.read(pkg, mainPart)
        val currentIsNumbered = look.numId?.let { numbering?.definition(it)?.level(0)?.format?.let { f -> f != "bullet" } }
        val pPr = ensurePPr(p)
        if (look.numId != null && currentIsNumbered == numbered) {
            // Quitar la lista
            val np = p.wNew("numPr")
            val id = p.wNew("numId"); id.setW("val", "0"); np.appendChild(id)
            if (pPr.childW("numPr") != null && styleHasNumbering(look.styleId) == false) pPr.childW("numPr")?.remove()
            else setOrdered(pPr, np, SchemaOrder.PPR)
            return
        }
        val numId = Numbering.ensureSimpleList(pkg, mainPart, numbered)
        val np = p.wNew("numPr")
        val ilvl = p.wNew("ilvl"); ilvl.setW("val", look.ilvl.coerceIn(0, 8).toString())
        val nid = p.wNew("numId"); nid.setW("val", numId)
        np.appendChild(ilvl); np.appendChild(nid)
        setOrdered(pPr, np, SchemaOrder.PPR)
        val listStyle = styles.findStyleByName("list paragraph")
        if (listStyle != null && (look.styleId == null || look.styleId == styles.defaultParagraphStyle)) {
            setParagraphStyle(p, listStyle)
        }
    }

    private fun styleHasNumbering(styleId: String?): Boolean {
        if (styleId == null) return false
        val part = pkg.relatedPart(mainPart, RelType.STYLES) ?: return false
        val s = pkg.xml(part).documentElement.childrenW("style").firstOrNull { it.wAttr("styleId") == styleId } ?: return false
        return s.childW("pPr")?.childW("numPr") != null
    }

    fun changeListLevel(p: Element, delta: Int) {
        val pPr = p.childW("pPr") ?: return
        val np = pPr.childW("numPr") ?: return
        val ilvl = np.childW("ilvl") ?: p.wNew("ilvl").also { np.insertBefore(it, np.firstChild) }
        val cur = ilvl.wAttr("val")?.toIntOrNull() ?: 0
        ilvl.setW("val", (cur + delta).coerceIn(0, 8).toString())
    }

    // ------------------------------------------------------------------ párrafos y bloques

    /** Divide el párrafo en [pos] (tecla Intro). Devuelve el párrafo nuevo. */
    fun splitParagraph(p: Element, pos: Int): Element {
        val len = text(p).length
        val newP = p.cloneNode(true) as Element
        (p.parentNode as Element).insertAfter(newP, p)
        // El salto de sección (si lo hay) se queda en el último párrafo.
        p.childW("pPr")?.childW("sectPr")?.remove()
        newP.allDescendants().filter {
            it.isW("bookmarkStart") || it.isW("bookmarkEnd") || it.isW("commentRangeStart") || it.isW("commentRangeEnd")
        }.forEach { it.remove() }
        stripW14(newP)
        ParagraphText.delete(p, pos, len)
        ParagraphText.delete(newP, 0, pos)
        if (pos >= len) {
            // Al final de un título, el siguiente párrafo usa el estilo "siguiente" (normalmente Normal).
            val styleId = paragraphLook(p).styleId
            val next = styleId?.let { nextStyleOf(it) }
            if (next != null && next != styleId) setParagraphStyle(newP, next)
        }
        return newP
    }

    private fun nextStyleOf(id: String): String? {
        val part = pkg.relatedPart(mainPart, RelType.STYLES) ?: return null
        return pkg.xml(part).documentElement.childrenW("style").firstOrNull { it.wAttr("styleId") == id }
            ?.childW("next")?.wAttr("val")
    }

    /** Une el párrafo con el anterior. Devuelve (párrafo anterior, posición del cursor) o null. */
    fun mergeWithPrevious(p: Element): Pair<Element, Int>? {
        var prev = p.previousSibling
        while (prev != null && prev !is Element) prev = prev.previousSibling
        if (prev !is Element || !prev.isW("p")) return null
        val caret = text(prev).length
        val sect = p.childW("pPr")?.childW("sectPr")
        for (c in p.childElements()) if (!c.isW("pPr")) prev.appendChild(c)
        if (sect != null) setOrdered(ensurePPr(prev), sect, SchemaOrder.PPR)
        p.remove()
        return prev to caret
    }

    fun insertParagraphAfter(ref: Element?, text: String = ""): Element {
        val p = doc.w("p")
        if (ref != null) {
            // Hereda el estilo del párrafo de referencia (sin numeración ni saltos de sección).
            ref.childW("pPr")?.let { pPr ->
                val copy = pPr.cloneNode(true) as Element
                copy.childW("sectPr")?.remove()
                copy.childW("pageBreakBefore")?.remove()
                copy.childW("numPr")?.remove()
                p.appendChild(copy)
            }
            // Después de un título se continúa con su estilo "siguiente" (normalmente Normal).
            val styleId = paragraphLook(ref).styleId
            styleId?.let { nextStyleOf(it) }?.takeIf { it != styleId }?.let { setParagraphStyle(p, it) }
            (ref.parentNode as Element).insertAfter(p, ref)
        } else {
            val first = body.firstChild
            if (first == null) body.appendChild(p) else body.insertBefore(p, first)
        }
        if (text.isNotEmpty()) ParagraphText.insert(p, 0, text)
        return p
    }

    fun deleteBlock(el: Element) {
        val parent = el.parentNode as? Element ?: return
        val hasSect = el.childW("pPr")?.childW("sectPr") != null
        val onlyParaInCell = parent.isW("tc") && parent.childrenW("p").size <= 1 && el.isW("p")
        if (hasSect || onlyParaInCell) {
            if (el.isW("p")) ParagraphText.delete(el, 0, text(el).length)
            return
        }
        el.remove()
        if (body.childrenW("p").isEmpty() && body.childrenW("tbl").isEmpty()) {
            val sect = body.childW("sectPr")
            val p = doc.w("p")
            if (sect != null) body.insertBefore(p, sect) else body.appendChild(p)
        }
        ensureParagraphAfterTables()
    }

    fun moveBlock(el: Element, up: Boolean): Boolean {
        val parent = el.parentNode as? Element ?: return false
        val siblings = parent.childElements().filter { it.isW("p") || it.isW("tbl") || it.isW("sdt") }
        val i = siblings.indexOf(el)
        if (i < 0) return false
        if (up) {
            if (i == 0) return false
            parent.insertBefore(el, siblings[i - 1])
        } else {
            if (i >= siblings.size - 1) return false
            parent.insertAfter(el, siblings[i + 1])
        }
        ensureParagraphAfterTables()
        return true
    }

    fun duplicateBlock(el: Element): Element {
        val copy = el.cloneNode(true) as Element
        copy.allDescendants(includeSelf = true).filter { it.isW("sectPr") }.forEach { it.remove() }
        stripW14(copy)
        renumberDrawings(copy)
        (el.parentNode as Element).insertAfter(copy, el)
        return copy
    }

    fun insertPageBreakAfter(ref: Element): Element {
        val p = doc.w("p")
        val r = doc.w("r")
        val br = doc.w("br"); br.setW("type", "page")
        r.appendChild(br); p.appendChild(r)
        (ref.parentNode as Element).insertAfter(p, ref)
        return p
    }

    // ------------------------------------------------------------------ tablas

    fun insertTableAfter(ref: Element, rows: Int, cols: Int): Element {
        val r = rows.coerceIn(1, 200)
        val c = cols.coerceIn(1, 30)
        val totalWidth = textWidthTwips()
        val colW = totalWidth / c
        val tbl = doc.w("tbl")
        val tblPr = doc.w("tblPr")
        val grid = styles.findStyleByName("table grid")
        if (grid != null) {
            val ts = doc.w("tblStyle"); ts.setW("val", grid); tblPr.appendChild(ts)
        }
        val tw = doc.w("tblW"); tw.setW("w", "0"); tw.setW("type", "auto"); tblPr.appendChild(tw)
        if (grid == null) {
            val borders = doc.w("tblBorders")
            for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) {
                val b = doc.w(side); b.setW("val", "single"); b.setW("sz", "4"); b.setW("space", "0"); b.setW("color", "auto")
                borders.appendChild(b)
            }
            tblPr.appendChild(borders)
        }
        val look = doc.w("tblLook"); look.setW("val", "04A0"); look.setW("firstRow", "1"); look.setW("lastRow", "0")
        look.setW("firstColumn", "1"); look.setW("lastColumn", "0"); look.setW("noHBand", "0"); look.setW("noVBand", "1")
        tblPr.appendChild(look)
        tbl.appendChild(tblPr)
        val tblGrid = doc.w("tblGrid")
        repeat(c) { val g = doc.w("gridCol"); g.setW("w", colW.toString()); tblGrid.appendChild(g) }
        tbl.appendChild(tblGrid)
        repeat(r) {
            val tr = doc.w("tr")
            repeat(c) {
                val tc = doc.w("tc")
                val tcPr = doc.w("tcPr")
                val tcW = doc.w("tcW"); tcW.setW("w", colW.toString()); tcW.setW("type", "dxa")
                tcPr.appendChild(tcW); tc.appendChild(tcPr)
                tc.appendChild(doc.w("p"))
                tr.appendChild(tc)
            }
            tbl.appendChild(tr)
        }
        (ref.parentNode as Element).insertAfter(tbl, ref)
        ensureParagraphAfterTables()
        return tbl
    }

    fun addTableRow(tbl: Element) {
        val last = tbl.childrenW("tr").lastOrNull() ?: return
        val copy = last.cloneNode(true) as Element
        stripW14(copy)
        for (tc in copy.childrenW("tc")) {
            val paras = tc.childrenW("p")
            paras.drop(1).forEach { it.remove() }
            paras.firstOrNull()?.let { ParagraphText.delete(it, 0, text(it).length) }
            tc.childElements().filter { it.isW("tbl") }.forEach { it.remove() }
        }
        tbl.insertAfter(copy, last)
    }

    fun deleteTableRow(tbl: Element, rowIndex: Int) {
        val rows = tbl.childrenW("tr")
        if (rows.size <= 1) { deleteBlock(tbl); return }
        rows.getOrNull(rowIndex)?.remove()
    }

    /** Word exige un párrafo después de una tabla al final del cuerpo o de una celda. */
    private fun ensureParagraphAfterTables() {
        val last = body.childElements().lastOrNull { !it.isW("sectPr") }
        if (last != null && last.isW("tbl")) {
            val p = doc.w("p")
            body.insertAfter(p, last)
        }
    }

    // ------------------------------------------------------------------ imágenes

    /** Inserta una imagen en un párrafo nuevo tras [ref], ajustada al ancho de la página. */
    fun insertImageAfter(ref: Element, bytes: ByteArray, extension: String, widthPx: Int, heightPx: Int): Element {
        val ext = extension.lowercase().removePrefix(".").let { if (it == "jpeg") "jpg" else it }
        val media = pkg.uniqueName("word/media/imagen_${System.currentTimeMillis()}.$ext")
        pkg.putBytes(media, bytes)
        pkg.ensureDefault(ext, ContentTypes.forImageExtension(ext))
        val rid = pkg.rels(mainPart).addToPart(RelType.IMAGE, media)

        val maxEmu = textWidthTwips().toLong() * 635L
        var cx = widthPx.coerceAtLeast(1).toLong() * 9525L
        var cy = heightPx.coerceAtLeast(1).toLong() * 9525L
        if (cx > maxEmu) { cy = cy * maxEmu / cx; cx = maxEmu }
        val id = nextDocPrId()
        val xml = """<w:p xmlns:w="${Ns.W}" xmlns:wp="${Ns.WP}" xmlns:a="${Ns.A}" xmlns:pic="${Ns.PIC}" xmlns:r="${Ns.R}">""" +
            """<w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/>""" +
            """<wp:effectExtent l="0" t="0" r="0" b="0"/><wp:docPr id="$id" name="Imagen $id"/>""" +
            """<wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect="1"/></wp:cNvGraphicFramePr>""" +
            """<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic>""" +
            """<pic:nvPicPr><pic:cNvPr id="$id" name="imagen.$ext"/><pic:cNvPicPr/></pic:nvPicPr>""" +
            """<pic:blipFill><a:blip r:embed="$rid"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>""" +
            """<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>""" +
            """</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
        val p = doc.importNode(Xml.parse(xml.toByteArray()).documentElement, true) as Element
        val jc = p.wNew("jc"); jc.setW("val", "center")
        setOrdered(ensurePPr(p), jc, SchemaOrder.PPR)
        (ref.parentNode as Element).insertAfter(p, ref)
        return p
    }

    private fun nextDocPrId(): Int =
        (doc.documentElement.descendants(Ns.WP, "docPr").mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 0) + 1

    private fun renumberDrawings(root: Element) {
        var id = nextDocPrId()
        for (d in root.descendants(Ns.WP, "docPr")) d.setAttribute("id", (id++).toString())
    }

    private fun stripW14(root: Element) {
        for (e in root.allDescendants(includeSelf = true)) {
            if (e.hasAttributeNS(Ns.W14, "paraId")) e.removeAttributeNS(Ns.W14, "paraId")
            if (e.hasAttributeNS(Ns.W14, "textId")) e.removeAttributeNS(Ns.W14, "textId")
        }
    }

    /** Ancho útil de la página (sin márgenes) en twips. */
    private fun textWidthTwips(): Int {
        val sect = body.childW("sectPr")
        val w = sect?.childW("pgSz")?.wAttr("w")?.toIntOrNull() ?: 12240
        val m = sect?.childW("pgMar")
        val l = m?.wAttr("left")?.toIntOrNull() ?: 1440
        val r = m?.wAttr("right")?.toIntOrNull() ?: 1440
        return (w - l - r).coerceAtLeast(2000)
    }

    /** Partes de imagen (word/media/…) que aparecen dentro del párrafo, para previsualizarlas. */
    fun imagePartsIn(p: Element): List<String> {
        val ids = p.descendants(Ns.A, "blip").map { it.getAttributeNS(Ns.R, "embed") } +
            p.allDescendants().filter { it.localName == "imagedata" }.map { it.getAttributeNS(Ns.R, "id") }
        val rels = pkg.rels(mainPart)
        return ids.filter { it.isNotEmpty() }.mapNotNull { id ->
            rels.byId(id)?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) }
        }.distinct()
    }

    fun readPart(name: String): ByteArray = pkg.bytes(name)

    // ------------------------------------------------------------------ imágenes y WordArt: tamaño y posición

    enum class WrapMode(val label: String) {
        INLINE("En línea con el texto"), SQUARE("Cuadrado"), TOP_BOTTOM("Arriba y abajo"),
        FRONT("Delante del texto"), BEHIND("Detrás del texto"),
    }

    enum class HAlign(val label: String) { LEFT("Izquierda"), CENTER("Centro"), RIGHT("Derecha"), CUSTOM("Exacta") }

    /** Tamaño y colocación de un objeto. Posición exacta: [xEmu] desde el margen izquierdo, [yEmu] desde el párrafo. */
    data class DrawingLayout(
        val widthEmu: Long, val heightEmu: Long, val wrap: WrapMode, val hAlign: HAlign,
        val xEmu: Long = 0, val yEmu: Long = 0,
    )

    /** Imagen o WordArt dentro de un párrafo. */
    data class DocDrawing(val index: Int, val layout: DrawingLayout, val imagePart: String?, val wordArt: com.docufusion.core.office.WordArtInfo?) {
        val isWordArt get() = wordArt != null
    }

    /** Ancho útil de la página (sin márgenes) en EMU, para dibujar los objetos a escala. */
    val textWidthEmu: Long get() = textWidthTwips().toLong() * 635L

    private fun drawingElements(p: Element): List<Element> =
        p.allDescendants().filter { it.namespaceURI == Ns.WP && (it.localName == "inline" || it.localName == "anchor") }
            .filter { d -> generateSequence(d.parentNode) { it.parentNode }.none { (it as? Element)?.localName == "txbxContent" } }

    fun drawingsIn(p: Element): List<DocDrawing> = drawingElements(p).mapIndexed { i, d -> readDrawing(p, i, d) }

    private fun Element.wpChild(local: String): Element? = childElements().firstOrNull { it.namespaceURI == Ns.WP && it.localName == local }

    private fun readDrawing(p: Element, index: Int, d: Element): DocDrawing {
        val ext = d.wpChild("extent")
        val cx = ext?.getAttribute("cx")?.toLongOrNull() ?: 0L
        val cy = ext?.getAttribute("cy")?.toLongOrNull() ?: 0L
        val layout = if (d.localName == "inline") {
            val jc = p.childW("pPr")?.childW("jc")?.wAttr("val")
            DrawingLayout(cx, cy, WrapMode.INLINE, when (jc) { "center" -> HAlign.CENTER; "right", "end" -> HAlign.RIGHT; else -> HAlign.LEFT })
        } else {
            val wrap = when {
                d.wpChild("wrapSquare") != null || d.wpChild("wrapTight") != null || d.wpChild("wrapThrough") != null -> WrapMode.SQUARE
                d.wpChild("wrapTopAndBottom") != null -> WrapMode.TOP_BOTTOM
                d.getAttribute("behindDoc") == "1" || d.getAttribute("behindDoc") == "true" -> WrapMode.BEHIND
                else -> WrapMode.FRONT
            }
            val ph = d.wpChild("positionH")
            val align = ph?.wpChild("align")?.textContent?.trim()
            val x = ph?.wpChild("posOffset")?.textContent?.trim()?.toLongOrNull() ?: 0L
            val y = d.wpChild("positionV")?.wpChild("posOffset")?.textContent?.trim()?.toLongOrNull() ?: 0L
            val h = when (align) { "left", "inside" -> HAlign.LEFT; "center" -> HAlign.CENTER; "right", "outside" -> HAlign.RIGHT; else -> HAlign.CUSTOM }
            DrawingLayout(cx, cy, wrap, h, x, y)
        }
        val blip = d.descendants(Ns.A, "blip").firstOrNull()?.getAttributeNS(Ns.R, "embed")?.ifEmpty { null }
        val part = blip?.let { id -> pkg.rels(mainPart).byId(id)?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) } }
        val wsp = d.descendants(Ns.WPS, "wsp").firstOrNull()
        val wordArt = wsp?.let { readWordArt(it) }
        return DocDrawing(index, layout, if (wordArt == null) part else null, wordArt)
    }

    private fun readWordArt(wsp: Element): com.docufusion.core.office.WordArtInfo? {
        val content = wsp.descendants(Ns.W, "txbxContent").firstOrNull() ?: return null
        val text = content.childrenW("p").joinToString("\n") { text(it) }.trimEnd()
        if (text.isBlank()) return null
        val rPr = content.descendantsW("r").firstOrNull()?.childW("rPr")
        val size = rPr?.childW("sz")?.wAttr("val")?.toFloatOrNull()?.div(2f) ?: 36f
        fun colorsIn(e: Element?): List<String> = e?.descendants(Ns.W14, "srgbClr")?.map { it.getAttributeNS(Ns.W14, "val") }.orEmpty()
        val fillEl = rPr?.childElements()?.firstOrNull { it.namespaceURI == Ns.W14 && it.localName == "textFill" }
        val fills = colorsIn(fillEl).ifEmpty { listOfNotNull(rPr?.childW("color")?.wAttr("val")) }
        val outlineEl = rPr?.childElements()?.firstOrNull { it.namespaceURI == Ns.W14 && it.localName == "textOutline" }
        val outline = if (outlineEl?.childElements()?.any { it.localName == "noFill" } == true) null else colorsIn(outlineEl).firstOrNull()
        val shadow = rPr?.childElements()?.any { it.namespaceURI == Ns.W14 && it.localName == "shadow" } == true
        val f1 = fills.firstOrNull(); val f2 = fills.getOrNull(1)
        val style = com.docufusion.core.office.WordArtStyle.entries.firstOrNull {
            it.fill.equals(f1, true) && (it.fill2 ?: "").equals(f2 ?: "", true) && (it.outline ?: "").equals(outline ?: "", true)
        }
        return com.docufusion.core.office.WordArtInfo(text, size, style, f1, f2, outline, shadow)
    }

    /** Cambia tamaño, ajuste del texto y posición del objeto número [index] del párrafo. */
    fun setDrawingLayout(p: Element, index: Int, layout: DrawingLayout) {
        val old = drawingElements(p).getOrNull(index) ?: return
        val doc = old.ownerDocument
        fun wp(local: String) = doc.createElementNS(Ns.WP, "wp:$local")
        val cx = layout.widthEmu.coerceAtLeast(Emu1); val cy = layout.heightEmu.coerceAtLeast(Emu1)
        val docPr = old.wpChild("docPr")
        val frame = old.wpChild("cNvGraphicFramePr")
        val graphic = old.childElements().firstOrNull { it.namespaceURI == Ns.A && it.localName == "graphic" } ?: return
        val el: Element
        if (layout.wrap == WrapMode.INLINE) {
            el = wp("inline")
            for (a in listOf("distT", "distB", "distL", "distR")) el.setAttribute(a, "0")
            el.appendChild(wp("extent").also { it.setAttribute("cx", "$cx"); it.setAttribute("cy", "$cy") })
            el.appendChild(effectExtent(doc))
            // En línea, la posición la da la alineación del párrafo (si el párrafo es solo el objeto).
            if (text(p).all { it == '\uFFFC' || it.isWhitespace() }) {
                val jc = p.wNew("jc"); jc.setW("val", when (layout.hAlign) { HAlign.CENTER -> "center"; HAlign.RIGHT -> "right"; else -> "left" })
                setOrdered(ensurePPr(p), jc, SchemaOrder.PPR)
            }
        } else {
            el = wp("anchor")
            el.setAttribute("distT", "0"); el.setAttribute("distB", "0")
            el.setAttribute("distL", "114300"); el.setAttribute("distR", "114300")
            el.setAttribute("simplePos", "0")
            el.setAttribute("relativeHeight", nextRelativeHeight().toString())
            el.setAttribute("behindDoc", if (layout.wrap == WrapMode.BEHIND) "1" else "0")
            el.setAttribute("locked", "0"); el.setAttribute("layoutInCell", "1"); el.setAttribute("allowOverlap", "1")
            el.appendChild(wp("simplePos").also { it.setAttribute("x", "0"); it.setAttribute("y", "0") })
            val ph = wp("positionH"); ph.setAttribute("relativeFrom", "margin")
            if (layout.hAlign == HAlign.CUSTOM) ph.appendChild(wp("posOffset").also { it.textContent = layout.xEmu.toString() })
            else ph.appendChild(wp("align").also { it.textContent = when (layout.hAlign) { HAlign.CENTER -> "center"; HAlign.RIGHT -> "right"; else -> "left" } })
            el.appendChild(ph)
            val pv = wp("positionV"); pv.setAttribute("relativeFrom", "paragraph")
            pv.appendChild(wp("posOffset").also { it.textContent = layout.yEmu.toString() })
            el.appendChild(pv)
            el.appendChild(wp("extent").also { it.setAttribute("cx", "$cx"); it.setAttribute("cy", "$cy") })
            el.appendChild(effectExtent(doc))
            el.appendChild(when (layout.wrap) {
                WrapMode.SQUARE -> wp("wrapSquare").also { it.setAttribute("wrapText", "bothSides") }
                WrapMode.TOP_BOTTOM -> wp("wrapTopAndBottom")
                else -> wp("wrapNone")
            })
        }
        docPr?.let { el.appendChild(it) } ?: el.appendChild(wp("docPr").also { it.setAttribute("id", nextDocPrId().toString()); it.setAttribute("name", "Objeto") })
        frame?.let { el.appendChild(it) } ?: el.appendChild(wp("cNvGraphicFramePr"))
        el.appendChild(graphic)
        // El tamaño también va en la forma o imagen de dentro
        for (xfrm in graphic.descendants(Ns.A, "xfrm")) {
            xfrm.childElements().firstOrNull { it.localName == "ext" }?.let { it.setAttribute("cx", "$cx"); it.setAttribute("cy", "$cy") }
            break
        }
        old.parentNode.replaceChild(el, old)
    }

    private val Emu1 = 12700L

    private fun effectExtent(doc: org.w3c.dom.Document) = doc.createElementNS(Ns.WP, "wp:effectExtent").also { e ->
        for (a in listOf("l", "t", "r", "b")) e.setAttribute(a, "0")
    }

    private fun nextRelativeHeight(): Long =
        (doc.documentElement.descendants(Ns.WP, "anchor").mapNotNull { it.getAttribute("relativeHeight").toLongOrNull() }.maxOrNull() ?: 251658240L) + 1024L

    /** Quita el objeto (imagen o WordArt) número [index] del párrafo. */
    fun deleteDrawing(p: Element, index: Int) {
        val d = drawingElements(p).getOrNull(index) ?: return
        val run = generateSequence(d as org.w3c.dom.Node) { it.parentNode }.firstOrNull { (it as? Element)?.isW("r") == true } as? Element
        (run ?: d).let { it.parentNode?.removeChild(it) }
    }

    /** Declara un espacio de nombres en la raíz (y lo marca como ignorable si hace falta). */
    private fun ensureRootNamespace(prefix: String, uri: String, ignorable: Boolean) {
        val root = doc.documentElement
        if (root.getAttribute("xmlns:$prefix").isEmpty()) root.setAttributeNS(Ns.XMLNS, "xmlns:$prefix", uri)
        if (ignorable) {
            if (root.getAttribute("xmlns:mc").isEmpty()) root.setAttributeNS(Ns.XMLNS, "xmlns:mc", Ns.MC)
            val ign = root.getAttributeNS(Ns.MC, "Ignorable").split(' ').filter { it.isNotBlank() }.toMutableList()
            if (prefix !in ign) { ign += prefix; root.setAttributeNS(Ns.MC, "mc:Ignorable", ign.joinToString(" ")) }
        }
    }

    /** Tamaño aproximado del cuadro de un WordArt para su texto. */
    private fun wordArtBox(text: String, sizePt: Float): Pair<Long, Long> {
        val lines = text.split('\n')
        val longest = lines.maxOf { it.length }.coerceAtLeast(1)
        val w = (longest * sizePt * 0.78f + 14f) * 12700f
        val h = (lines.size * sizePt * 1.3f + 8f) * 12700f
        return w.toLong().coerceAtMost(textWidthEmu) to h.toLong()
    }

    private fun wordArtRunPr(style: com.docufusion.core.office.WordArtStyle, sizePt: Float): String {
        val half = (sizePt * 2).roundToInt()
        val sb = StringBuilder("<w:rPr>")
        sb.append("""<w:rFonts w:ascii="${com.docufusion.core.office.WordArtStyle.FONT}" w:hAnsi="${com.docufusion.core.office.WordArtStyle.FONT}" w:cs="${com.docufusion.core.office.WordArtStyle.FONT}"/>""")
        sb.append("<w:b/><w:bCs/>")
        // Color de reserva para programas sin efectos de Word 2010 (p. ej. LibreOffice): si el relleno es
        // blanco y solo se ve por el contorno, se usa el color del contorno para que el texto no desaparezca.
        val fallback = if (style.fill.equals("FFFFFF", true) && style.outline != null) style.outline else style.fill
        sb.append("""<w:color w:val="$fallback"/><w:sz w:val="$half"/><w:szCs w:val="$half"/>""")
        if (style.shadow) sb.append("""<w14:shadow w14:blurRad="38100" w14:dist="25400" w14:dir="2700000" w14:sx="100000" w14:sy="100000" w14:kx="0" w14:ky="0" w14:algn="tl"><w14:srgbClr w14:val="000000"><w14:alpha w14:val="60000"/></w14:srgbClr></w14:shadow>""")
        if (style.outline != null) sb.append("""<w14:textOutline w14:w="${(style.outlineWidthPt * 12700).roundToInt()}" w14:cap="flat" w14:cmpd="sng" w14:algn="ctr"><w14:solidFill><w14:srgbClr w14:val="${style.outline}"/></w14:solidFill><w14:prstDash w14:val="solid"/><w14:round/></w14:textOutline>""")
        if (style.fill2 != null) sb.append("""<w14:textFill><w14:gradFill><w14:gsLst><w14:gs w14:pos="0"><w14:srgbClr w14:val="${style.fill}"/></w14:gs><w14:gs w14:pos="100000"><w14:srgbClr w14:val="${style.fill2}"/></w14:gs></w14:gsLst><w14:lin w14:ang="5400000" w14:scaled="0"/></w14:gradFill></w14:textFill>""")
        else sb.append("""<w14:textFill><w14:solidFill><w14:srgbClr w14:val="${style.fill}"/></w14:solidFill></w14:textFill>""")
        sb.append("</w:rPr>")
        return sb.toString()
    }

    private fun escapeXml(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun wordArtContent(text: String, style: com.docufusion.core.office.WordArtStyle, sizePt: Float): String =
        text.split('\n').joinToString("") { line ->
            """<w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r>${wordArtRunPr(style, sizePt)}<w:t xml:space="preserve">${escapeXml(line)}</w:t></w:r></w:p>"""
        }

    /** Inserta un WordArt (cuadro de texto con letras decoradas) en un párrafo nuevo tras [ref]. */
    fun insertWordArtAfter(ref: Element, text: String, style: com.docufusion.core.office.WordArtStyle, sizePt: Float = 40f): Element {
        ensureRootNamespace("w14", Ns.W14, ignorable = true)
        ensureRootNamespace("wps", Ns.WPS, ignorable = false)
        ensureRootNamespace("wp", Ns.WP, ignorable = false)
        val (cx, cy) = wordArtBox(text, sizePt)
        val id = nextDocPrId()
        val xml = """<w:p xmlns:w="${Ns.W}" xmlns:wp="${Ns.WP}" xmlns:a="${Ns.A}" xmlns:wps="${Ns.WPS}" xmlns:w14="${Ns.W14}" xmlns:r="${Ns.R}">""" +
            """<w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/><wp:effectExtent l="0" t="0" r="0" b="0"/>""" +
            """<wp:docPr id="$id" name="ArteLetra $id"/><wp:cNvGraphicFramePr/>""" +
            """<a:graphic><a:graphicData uri="${Ns.WPS}"><wps:wsp><wps:cNvSpPr txBox="1"/>""" +
            """<wps:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/><a:ln><a:noFill/></a:ln></wps:spPr>""" +
            """<wps:txbx><w:txbxContent>${wordArtContent(text, style, sizePt)}</w:txbxContent></wps:txbx>""" +
            """<wps:bodyPr rot="0" vert="horz" wrap="none" lIns="91440" tIns="45720" rIns="91440" bIns="45720" anchor="t" anchorCtr="0"><a:spAutoFit/></wps:bodyPr>""" +
            """</wps:wsp></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
        val p = doc.importNode(Xml.parse(xml.toByteArray()).documentElement, true) as Element
        (ref.parentNode as Element).insertAfter(p, ref)
        // Por defecto, centrado y con el texto arriba y abajo (no tapa nada)
        setDrawingLayout(p, 0, DrawingLayout(cx, cy, WrapMode.TOP_BOTTOM, HAlign.CENTER))
        return p
    }

    /** Cambia el texto, el estilo o el tamaño de letra de un WordArt (el cuadro se ajusta al texto). */
    fun setWordArt(p: Element, index: Int, text: String, style: com.docufusion.core.office.WordArtStyle, sizePt: Float) {
        val d = drawingElements(p).getOrNull(index) ?: return
        val content = d.descendants(Ns.W, "txbxContent").firstOrNull() ?: return
        ensureRootNamespace("w14", Ns.W14, ignorable = true)
        while (content.firstChild != null) content.removeChild(content.firstChild)
        val wrapper = Xml.parse(("""<w:txbxContent xmlns:w="${Ns.W}" xmlns:w14="${Ns.W14}">""" + wordArtContent(text, style, sizePt) + "</w:txbxContent>").toByteArray()).documentElement
        for (c in wrapper.childElements()) content.appendChild(doc.importNode(c, true))
        val old = readDrawing(p, index, d).layout
        val (cx, cy) = wordArtBox(text, sizePt)
        setDrawingLayout(p, index, old.copy(widthEmu = cx, heightEmu = cy))
    }

    /** Índice del bloque (en [blocks]) que contiene el elemento. */
    fun topLevelBlockOf(e: Element): Element? {
        var n: org.w3c.dom.Node? = e
        while (n != null) {
            val parent = n.parentNode
            if (parent === body || (parent is Element && parent.isW("sdtContent") && parent.parentNode?.parentNode === body)) {
                return n as? Element
            }
            n = parent
        }
        return null
    }

    // ------------------------------------------------------------------ diseño de página

    enum class MarginPreset(val label: String, val top: Int, val bottom: Int, val left: Int, val right: Int) {
        NORMAL("Normal (2,5 cm)", 1417, 1417, 1417, 1417),
        NARROW("Estrecho (1,27 cm)", 720, 720, 720, 720),
        MODERATE("Moderado", 1440, 1440, 1080, 1080),
        WIDE("Ancho", 1440, 1440, 2880, 2880),
    }

    private fun allSections(): List<Element> = body.descendantsW("sectPr")

    val isLandscape: Boolean get() = body.childW("sectPr")?.childW("pgSz")?.wAttr("orient") == "landscape"

    /** Cambia la orientación de todas las secciones (intercambia ancho y alto de la página). */
    fun setOrientation(landscape: Boolean) {
        for (sect in allSections()) {
            val pg = ensureOrdered(sect, "pgSz", SchemaOrder.SECTPR)
            val w = pg.wAttr("w")?.toIntOrNull() ?: 11906
            val h = pg.wAttr("h")?.toIntOrNull() ?: 16838
            val isLand = w > h
            if (isLand != landscape) { pg.setW("w", h.toString()); pg.setW("h", w.toString()) }
            if (landscape) pg.setW("orient", "landscape") else pg.removeW("orient")
        }
    }

    fun setMargins(preset: MarginPreset) {
        for (sect in allSections()) {
            val m = ensureOrdered(sect, "pgMar", SchemaOrder.SECTPR)
            m.setW("top", preset.top.toString()); m.setW("bottom", preset.bottom.toString())
            m.setW("left", preset.left.toString()); m.setW("right", preset.right.toString())
            if (m.wAttr("header") == null) m.setW("header", "708")
            if (m.wAttr("footer") == null) m.setW("footer", "708")
            if (m.wAttr("gutter") == null) m.setW("gutter", "0")
        }
    }

    /** Configuración de página de la última sección (la que se aplica al final del documento). */
    data class PageSetup(val widthTwips: Int, val heightTwips: Int, val top: Int, val bottom: Int, val left: Int, val right: Int) {
        val landscape get() = widthTwips > heightTwips
        val sizeName: String get() = PageSize.entries.firstOrNull { p ->
            (abs(p.w - widthTwips) < 40 && abs(p.h - heightTwips) < 40) || (abs(p.h - widthTwips) < 40 && abs(p.w - heightTwips) < 40)
        }?.label ?: "Personalizado"
    }

    enum class PageSize(val label: String, val w: Int, val h: Int) {
        A4("A4 (21 × 29,7 cm)", 11906, 16838),
        LETTER("Carta (21,6 × 27,9 cm)", 12240, 15840),
        LEGAL("Oficio (21,6 × 35,6 cm)", 12240, 20160),
        A5("A5 (14,8 × 21 cm)", 8391, 11906),
    }

    fun pageSetup(): PageSetup {
        val sect = body.childW("sectPr")
        val pg = sect?.childW("pgSz"); val m = sect?.childW("pgMar")
        return PageSetup(
            pg?.wAttr("w")?.toIntOrNull() ?: 11906, pg?.wAttr("h")?.toIntOrNull() ?: 16838,
            m?.wAttr("top")?.toIntOrNull() ?: 1440, m?.wAttr("bottom")?.toIntOrNull() ?: 1440,
            (m?.wAttr("left") ?: m?.wAttr("start"))?.toIntOrNull() ?: 1440, (m?.wAttr("right") ?: m?.wAttr("end"))?.toIntOrNull() ?: 1440,
        )
    }

    fun setPageSize(size: PageSize) {
        for (sect in allSections()) {
            val pg = ensureOrdered(sect, "pgSz", SchemaOrder.SECTPR)
            val land = (pg.wAttr("w")?.toIntOrNull() ?: 0) > (pg.wAttr("h")?.toIntOrNull() ?: 1)
            pg.setW("w", (if (land) size.h else size.w).toString())
            pg.setW("h", (if (land) size.w else size.h).toString())
        }
    }

    /** Márgenes a medida (en twips: 567 = 1 cm). */
    fun setMarginsCustom(top: Int, bottom: Int, left: Int, right: Int) {
        for (sect in allSections()) {
            val m = ensureOrdered(sect, "pgMar", SchemaOrder.SECTPR)
            m.setW("top", top.coerceIn(0, 31680).toString()); m.setW("bottom", bottom.coerceIn(0, 31680).toString())
            m.removeW("start"); m.removeW("end")
            m.setW("left", left.coerceIn(0, 31680).toString()); m.setW("right", right.coerceIn(0, 31680).toString())
            if (m.wAttr("header") == null) m.setW("header", "708")
            if (m.wAttr("footer") == null) m.setW("footer", "708")
            if (m.wAttr("gutter") == null) m.setW("gutter", "0")
        }
    }

    /** Espacio antes del párrafo, en puntos. */
    fun setSpaceBefore(p: Element, pt: Int) {
        val sp = ensureOrdered(ensurePPr(p), "spacing", SchemaOrder.PPR)
        sp.removeW("beforeAutospacing")
        sp.setW("before", (pt * 20).toString())
    }

    /** Interlineado del párrafo: 1.0, 1.15, 1.5, 2.0… */
    fun setLineSpacing(p: Element, multiple: Float) {
        val sp = ensureOrdered(ensurePPr(p), "spacing", SchemaOrder.PPR)
        sp.setW("line", (240 * multiple).roundToInt().toString())
        sp.setW("lineRule", "auto")
    }

    /** Espacio después del párrafo, en puntos. */
    fun setSpaceAfter(p: Element, pt: Int) {
        val sp = ensureOrdered(ensurePPr(p), "spacing", SchemaOrder.PPR)
        sp.removeW("afterAutospacing")
        sp.setW("after", (pt * 20).toString())
    }

    // ------------------------------------------------------------------ insertar

    /** Convierte el texto [start, end) en un enlace a [url] (azul y subrayado, como en Word). */
    fun insertHyperlink(p: Element, start: Int, end: Int, url: String) {
        val target = if (url.contains("://") || url.startsWith("mailto:")) url else "https://$url"
        val runs = ParagraphText.runsInRange(p, start, end, split = true)
        if (runs.isEmpty()) return
        val rid = pkg.rels(mainPart).add("http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink", target, external = true)
        val link = p.wNew("hyperlink")
        link.setAttributeNS(Ns.R, "r:id", rid)
        link.setW("history", "1")
        val first = runs.first()
        (first.parentNode as Element).insertBefore(link, first)
        val hyperlinkStyle = styles.findStyleByName("hyperlink")
        for (r in runs) {
            link.appendChild(r)
            val rPr = ensureRPr(r)
            if (hyperlinkStyle != null) {
                val rs = r.wNew("rStyle"); rs.setW("val", hyperlinkStyle); setOrdered(rPr, rs, SchemaOrder.RPR)
            } else {
                val c = r.wNew("color"); c.setW("val", "0563C1"); setOrdered(rPr, c, SchemaOrder.RPR)
                val u = r.wNew("u"); u.setW("val", "single"); setOrdered(rPr, u, SchemaOrder.RPR)
            }
        }
    }

    /** Inserta texto en la posición del cursor (p. ej. la fecha de hoy). */
    fun insertText(p: Element, pos: Int, text: String) = ParagraphText.insert(p, pos, text)

    // ------------------------------------------------------------------ buscar y reemplazar

    fun find(query: String, matchCase: Boolean): List<Match> {
        if (query.isEmpty()) return emptyList()
        val out = ArrayList<Match>()
        for (p in allParagraphs()) {
            val t = text(p)
            var i = t.indexOf(query, 0, ignoreCase = !matchCase)
            while (i >= 0) {
                out.add(Match(p, i, i + query.length))
                i = t.indexOf(query, i + query.length, ignoreCase = !matchCase)
            }
        }
        return out
    }

    /** Reemplaza todas las apariciones conservando el formato de cada una. Devuelve cuántas. */
    fun replaceAll(query: String, replacement: String, matchCase: Boolean): Int {
        val matches = find(query, matchCase)
        if (matches.isEmpty()) return 0
        for ((p, list) in matches.groupBy { it.paragraph }) {
            for (m in list.sortedByDescending { it.start }) ParagraphText.replace(p, m.start, m.end, replacement)
        }
        return matches.size
    }

    // ------------------------------------------------------------------ guardar


    // ------------------------------------------------------------------ encabezado y pie de página

    /** Dónde va el número de página y con qué texto. */
    enum class PageNumberStyle(val label: String) { NONE("Sin número"), NUMBER("1, 2, 3…"), PAGE_OF("Página 1 de 3") }

    /** Una línea de encabezado o pie: [PAGE] y [PAGES] marcan el número de página y el total. */
    data class HfLine(val text: String, val align: Alignment, val sizePt: Float, val bold: Boolean)

    data class HeaderFooterInfo(
        val header: List<HfLine>, val footer: List<HfLine>,
        /** Hay imágenes u otros objetos que no se ven en el texto. */
        val headerHasObjects: Boolean, val footerHasObjects: Boolean,
        val differentFirst: Boolean,
        val headerDistTwips: Int, val footerDistTwips: Int,
        val pageNumbers: PageNumberStyle, val pageNumberAlign: Alignment,
        /** Encabezado/pie de la primera página cuando es diferente. */
        val firstHeader: List<HfLine> = emptyList(), val firstFooter: List<HfLine> = emptyList(),
    ) {
        /** Texto editable (sin la línea del número de página). */
        val headerText: String get() = header.joinToString("\n") { it.text.replace(PAGE, "").replace(PAGES, "") }.trim()
        val footerText: String get() = footer.filter { PAGE !in it.text }.joinToString("\n") { it.text }.trim()
        val headerAlign: Alignment get() = header.firstOrNull()?.align ?: Alignment.LEFT
        val footerAlign: Alignment get() = footer.firstOrNull { PAGE !in it.text }?.align ?: Alignment.LEFT
    }

    private val sectionProps: Element get() = body.childW("sectPr") ?: doc.w("sectPr").also { body.appendChild(it) }

    private fun hfPart(sect: Element, kind: String, type: String): String? {
        val ref = sect.childrenW("${kind}Reference").firstOrNull { (it.wAttr("type") ?: "default") == type } ?: return null
        val id = ref.getAttributeNS(Ns.R, "id").ifEmpty { return null }
        val rel = pkg.rels(mainPart).byId(id) ?: return null
        return pkg.resolve(rel.targetPart)
    }

    private fun hfLines(part: String?): Pair<List<HfLine>, Boolean> {
        if (part == null) return emptyList<HfLine>() to false
        val root = runCatching { pkg.xml(part).documentElement }.getOrNull() ?: return emptyList<HfLine>() to false
        val lines = ArrayList<HfLine>()
        var objects = false
        for (p in root.descendantsW("p")) {
            if (generateSequence(p.parentNode) { it.parentNode }.any { (it as? Element)?.localName == "txbxContent" }) continue
            val sb = StringBuilder()
            var field: StringBuilder? = null   // código del campo que se está leyendo
            var inResult = false
            var fieldDepth = 0
            fun visit(e: Element) {
                for (c in e.childElements()) {
                    if (c.namespaceURI != Ns.W) {
                        if (c.localName == "AlternateContent") objects = true
                        continue
                    }
                    when (c.localName) {
                        "fldSimple" -> {
                            val instr = c.wAttr("instr").orEmpty().trim().uppercase()
                            when {
                                instr.startsWith("PAGE") -> sb.append(PAGE)
                                instr.startsWith("NUMPAGES") || instr.startsWith("SECTIONPAGES") -> sb.append(PAGES)
                                else -> visit(c)
                            }
                        }
                        "fldChar" -> when (c.wAttr("fldCharType")) {
                            "begin" -> { fieldDepth++; if (fieldDepth == 1) { field = StringBuilder(); inResult = false } }
                            "separate" -> if (fieldDepth == 1) {
                                inResult = true
                                val code = field.toString().trim().uppercase()
                                when {
                                    code.startsWith("PAGE") -> sb.append(PAGE)
                                    code.startsWith("NUMPAGES") || code.startsWith("SECTIONPAGES") -> sb.append(PAGES)
                                    else -> inResult = false.also { field = StringBuilder("·") }   // se muestra su resultado
                                }
                            }
                            "end" -> { fieldDepth = (fieldDepth - 1).coerceAtLeast(0); if (fieldDepth == 0) { field = null; inResult = false } }
                        }
                        "instrText" -> if (fieldDepth == 1 && !inResult) field?.append(c.textContentOrEmpty())
                        "t" -> {
                            // Dentro de un campo de página, su resultado ya se cambió por la marca
                            val pageField = fieldDepth > 0 && inResult
                            if (!pageField) sb.append(c.textContentOrEmpty())
                        }
                        "tab", "ptab" -> sb.append('\t')
                        "br", "cr" -> sb.append(' ')
                        "drawing", "pict", "object" -> objects = true
                        "r", "hyperlink", "smartTag", "ins", "customXml", "sdtContent" -> visit(c)
                        "sdt" -> c.childW("sdtContent")?.let { visit(it) }
                    }
                }
            }
            visit(p)
            val look = styles.paragraphLook(p)
            val firstRun = p.descendantsW("r").firstOrNull { r -> r.childW("t") != null }
            val rl = styles.runLook(p, firstRun)
            val text = sb.toString().replace(Regex("\t+"), "   ").trim()
            lines += HfLine(text, look.alignment, rl.sizePt, rl.bold)
        }
        while (lines.isNotEmpty() && lines.last().text.isBlank()) lines.removeAt(lines.size - 1)
        while (lines.isNotEmpty() && lines.first().text.isBlank()) lines.removeAt(0)
        return lines to objects
    }

    fun headerFooter(): HeaderFooterInfo {
        val sect = body.childW("sectPr")
        val (h, hObj) = hfLines(sect?.let { hfPart(it, "header", "default") })
        val (f, fObj) = hfLines(sect?.let { hfPart(it, "footer", "default") })
        val first = sect?.childW("titlePg")?.let { it.wAttr("val") != "0" && it.wAttr("val") != "false" } == true
        val m = sect?.childW("pgMar")
        val numLine = f.firstOrNull { PAGE in it.text }
        val numStyle = when {
            numLine == null -> PageNumberStyle.NONE
            PAGES in numLine.text -> PageNumberStyle.PAGE_OF
            else -> PageNumberStyle.NUMBER
        }
        return HeaderFooterInfo(h, f, hObj, fObj, first,
            m?.wAttr("header")?.toIntOrNull() ?: 708, m?.wAttr("footer")?.toIntOrNull() ?: 708,
            numStyle, numLine?.align ?: Alignment.CENTER,
            if (first && sect != null) hfLines(hfPart(sect, "header", "first")).first else emptyList(),
            if (first && sect != null) hfLines(hfPart(sect, "footer", "first")).first else emptyList())
    }

    private fun jcOf(a: Alignment) = when (a) { Alignment.CENTER -> "center"; Alignment.RIGHT -> "right"; Alignment.JUSTIFY -> "both"; else -> "left" }

    /** Crea el XML de un encabezado ("hdr") o pie ("ftr") con [text] y, si se pide, el número de página. */
    private fun hfXml(root: String, text: String, align: Alignment, number: PageNumberStyle, numberAlign: Alignment): org.w3c.dom.Document {
        val d = Xml.parse(("<w:$root xmlns:w=\"${Ns.W}\" xmlns:r=\"${Ns.R}\"/>").toByteArray())
        val top = d.documentElement
        fun para(a: Alignment): Element {
            val p = d.w("p"); val pPr = d.w("pPr")
            val jc = d.w("jc"); jc.setW("val", jcOf(a)); pPr.appendChild(jc)
            val sp = d.w("spacing"); sp.setW("after", "0"); sp.setW("line", "240"); sp.setW("lineRule", "auto")
            pPr.insertBefore(sp, jc)
            p.appendChild(pPr); top.appendChild(p); return p
        }
        fun run(p: Element, t: String) {
            val r = d.w("r"); val te = d.w("t"); te.setAttributeNS(Ns.XML, "xml:space", "preserve"); te.textContent = Xml.sanitize(t)
            r.appendChild(te); p.appendChild(r)
        }
        fun field(p: Element, code: String, shown: String) {
            fun fc(type: String) { val r = d.w("r"); val f = d.w("fldChar"); f.setW("fldCharType", type); r.appendChild(f); p.appendChild(r) }
            fc("begin")
            val r = d.w("r"); val it = d.w("instrText"); it.setAttributeNS(Ns.XML, "xml:space", "preserve"); it.textContent = " $code "
            r.appendChild(it); p.appendChild(r)
            fc("separate"); run(p, shown); fc("end")
        }
        if (text.isNotBlank()) for (line in text.trimEnd().split('\n')) run(para(align), line)
        when (number) {
            PageNumberStyle.NONE -> {}
            PageNumberStyle.NUMBER -> field(para(numberAlign), "PAGE", "1")
            PageNumberStyle.PAGE_OF -> {
                val p = para(numberAlign)
                run(p, "Página "); field(p, "PAGE", "1"); run(p, " de "); field(p, "NUMPAGES", "1")
            }
        }
        if (top.childElements().isEmpty()) para(align)
        return d
    }

    /** Pone (o quita, si queda vacío) el encabezado o pie [kind] de tipo [type] en todas las secciones. */
    private fun setHf(kind: String, type: String, xml: org.w3c.dom.Document?) {
        val sections = allSections().ifEmpty { listOf(sectionProps) }
        val rels = pkg.rels(mainPart)
        // Las partes anteriores se conservan (sin referencias): así "Deshacer" nunca deja un enlace roto
        sections.forEach { s -> s.childrenW("${kind}Reference").filter { (it.wAttr("type") ?: "default") == type }.forEach { it.remove() } }
        if (xml == null) return
        val name = pkg.uniqueName("word/${kind}_docums${if (type == "default") "" else "_$type"}.xml")
        pkg.putXml(name, xml)
        pkg.registerContentType(name, "application/vnd.openxmlformats-officedocument.wordprocessingml.$kind+xml")
        val id = rels.addToPart(if (kind == "header") RelType.HEADER else RelType.FOOTER, name)
        for (s in sections) {
            val ref = doc.w("${kind}Reference"); ref.setW("type", type)
            ref.setAttributeNS(Ns.R, "r:id", id)
            // Las referencias van al principio de sectPr
            val firstOther = s.childElements().firstOrNull { !it.isW("headerReference") && !it.isW("footerReference") }
            if (firstOther != null) s.insertBefore(ref, firstOther) else s.appendChild(ref)
        }
    }

    /** Cambia el encabezado (texto vacío lo quita). */
    fun setHeader(text: String, align: Alignment) {
        setHf("header", "default", if (text.isBlank()) null else hfXml("hdr", text, align, PageNumberStyle.NONE, align))
    }

    /** Cambia el pie de página: texto y número de página. */
    fun setFooter(text: String, align: Alignment, number: PageNumberStyle, numberAlign: Alignment) {
        setHf("footer", "default",
            if (text.isBlank() && number == PageNumberStyle.NONE) null else hfXml("ftr", text, align, number, numberAlign))
    }

    /** Primera página sin encabezado ni pie (portada). */
    fun setDifferentFirst(on: Boolean) {
        for (s in allSections().ifEmpty { listOf(sectionProps) }) {
            s.childW("titlePg")?.remove()
            if (on) setOrdered(s, doc.w("titlePg"), SchemaOrder.SECTPR)
        }
        if (on) {
            setHf("header", "first", hfXml("hdr", "", Alignment.LEFT, PageNumberStyle.NONE, Alignment.LEFT))
            setHf("footer", "first", hfXml("ftr", "", Alignment.LEFT, PageNumberStyle.NONE, Alignment.LEFT))
        } else { setHf("header", "first", null); setHf("footer", "first", null) }
    }

    /** Distancia del encabezado al borde superior y del pie al inferior (twips). */
    fun setHeaderFooterDistance(headerTwips: Int, footerTwips: Int) {
        for (s in allSections().ifEmpty { listOf(sectionProps) }) {
            val m = ensureOrdered(s, "pgMar", SchemaOrder.SECTPR)
            m.setW("header", headerTwips.coerceIn(0, 7200).toString()); m.setW("footer", footerTwips.coerceIn(0, 7200).toString())
            if (m.wAttr("top") == null) m.setW("top", "1440"); if (m.wAttr("bottom") == null) m.setW("bottom", "1440")
            if (m.wAttr("left") == null) m.setW("left", "1440"); if (m.wAttr("right") == null) m.setW("right", "1440")
            if (m.wAttr("gutter") == null) m.setW("gutter", "0")
        }
    }


    // ------------------------------------------------------------------ copiar y pegar varios bloques

    /** Lo copiado: párrafos y tablas (con imágenes, enlaces y formato) y su texto plano. */
    class RichClip internal constructor(
        internal val blocks: List<Element>,
        internal val rels: Map<String, ClipRel>,
        val plain: String,
        internal val source: DocxDocument,
        val hasObjects: Boolean,
    ) { val count get() = blocks.size }

    internal class ClipRel(val type: String, val target: String?, val bytes: ByteArray?, val ext: String?)

    private val relAttrs = listOf("embed", "id", "link", "pict")

    private fun relIdsIn(e: Element): Set<String> = e.allDescendants(includeSelf = true).flatMap { d ->
        relAttrs.mapNotNull { a -> d.getAttributeNS(Ns.R, a).ifEmpty { null } }
    }.toSet()

    /** Copia los bloques [els] (en orden del documento), con todo lo que necesitan para pegarlos en otro documento. */
    fun copyBlocks(els: List<Element>): RichClip {
        val clones = els.map { e -> (e.cloneNode(true) as Element).also { c -> c.allDescendants(includeSelf = true).filter { it.isW("sectPr") }.forEach { it.remove() } } }
        val rels = pkg.rels(mainPart)
        val clipRels = HashMap<String, ClipRel>()
        for (id in clones.flatMap { relIdsIn(it) }.toSet()) {
            val r = rels.byId(id) ?: continue
            clipRels[id] = if (r.external) ClipRel(r.type, r.target, null, null)
            else {
                val part = pkg.resolve(r.targetPart)
                val bytes = part?.let { runCatching { pkg.bytes(it) }.getOrNull() }
                ClipRel(r.type, null, bytes, part?.substringAfterLast('.', "png"))
            }
        }
        val plain = clones.joinToString("\n") { e ->
            when {
                e.isW("tbl") -> e.childrenW("tr").joinToString("\n") { tr -> tr.childrenW("tc").joinToString("\t") { tc -> tc.descendantsW("p").joinToString(" ") { text(it) } } }
                else -> text(e)
            }.replace(ParagraphText.OBJECT.toString(), "")
        }
        val objects = clones.any { c -> c.descendants(Ns.WP, "inline").isNotEmpty() || c.descendants(Ns.WP, "anchor").isNotEmpty() || c.isW("tbl") }
        return RichClip(clones, clipRels, plain, this, objects)
    }

    /** Pega lo copiado después de [after] (en el mismo documento o en otro). Devuelve los bloques pegados. */
    fun pasteBlocks(clip: RichClip, after: Element): List<Element> {
        val same = clip.source === this
        val rels = pkg.rels(mainPart)
        val idMap = HashMap<String, String>()
        if (!same) for ((old, r) in clip.rels) {
            idMap[old] = when {
                r.target != null -> rels.add(r.type, r.target, external = true)
                r.bytes != null -> {
                    val ext = (r.ext ?: "png").lowercase()
                    val name = pkg.uniqueName("word/media/pegada_${System.currentTimeMillis()}.$ext")
                    pkg.putBytes(name, r.bytes)
                    if (RelType.short(r.type) == "image") pkg.ensureDefault(ext, ContentTypes.forImageExtension(ext))
                    rels.addToPart(r.type, name)
                }
                else -> continue
            }
        }
        var ref = after
        val out = ArrayList<Element>()
        for (b in clip.blocks) {
            val e = doc.importNode(b, true) as Element
            if (!same) {
                for (d in e.allDescendants(includeSelf = true)) for (a in relAttrs) {
                    val v = d.getAttributeNS(Ns.R, a)
                    if (v.isNotEmpty()) idMap[v]?.let { d.setAttributeNS(Ns.R, "r:$a", it) } ?: d.removeAttributeNS(Ns.R, a)
                }
                // Las listas y comentarios del otro documento no existen aquí
                e.descendantsW("numPr").forEach { it.remove() }
                e.allDescendants(includeSelf = true).filter { it.isW("commentRangeStart") || it.isW("commentRangeEnd") || it.isW("commentReference") }.forEach { it.remove() }
            }
            stripW14(e)
            renumberDrawings(e)
            (ref.parentNode as Element).insertAfter(e, ref)
            out += e; ref = e
        }
        ensureParagraphAfterTables()
        return out
    }

    /** Borra varios bloques seguidos (el documento siempre conserva al menos un párrafo). */
    fun deleteBlocks(els: List<Element>) {
        for (e in els) deleteBlock(e)
    }

    fun save(out: OutputStream) = pkg.save(out)

    override fun close() = pkg.close()
}

/** Lectura y creación de definiciones de listas (numbering.xml). */
internal class Numbering private constructor(private val root: Element) {

    class Level(val format: String, val text: String, val start: Int)

    inner class Definition(val abstractId: String, private val abstract: Element, val startOverrides: Map<Int, Int>) {
        fun level(i: Int): Level {
            val lvl = abstract.childrenW("lvl").firstOrNull { it.wAttr("ilvl") == i.toString() }
                ?: return Level("decimal", "%${i + 1}.", 1)
            return Level(
                lvl.childW("numFmt")?.wAttr("val") ?: "decimal",
                lvl.childW("lvlText")?.wAttr("val") ?: "",
                lvl.childW("start")?.wAttr("val")?.toIntOrNull() ?: 1,
            )
        }

        fun label(lvl: Int, counters: IntArray): String {
            val l = level(lvl)
            if (l.format == "bullet") {
                val ch = l.text.firstOrNull() ?: '•'
                return when {
                    ch.code in 0xF000..0xF0FF || ch == '·' -> "•"
                    ch == 'o' -> "◦"
                    ch == '§' -> "▪"
                    else -> ch.toString()
                }
            }
            if (l.format == "none") return ""
            var s = l.text
            for (k in 0..lvl) s = s.replace("%${k + 1}", format(level(k).format, counters[k].coerceAtLeast(1)))
            return s
        }
    }

    fun definition(numId: String): Definition? {
        val num = root.childrenW("num").firstOrNull { it.wAttr("numId") == numId } ?: return null
        val absId = num.childW("abstractNumId")?.wAttr("val") ?: return null
        val abs = root.childrenW("abstractNum").firstOrNull { it.wAttr("abstractNumId") == absId } ?: return null
        val overrides = num.childrenW("lvlOverride").mapNotNull { o ->
            val l = o.wAttr("ilvl")?.toIntOrNull() ?: return@mapNotNull null
            val s = o.childW("startOverride")?.wAttr("val")?.toIntOrNull() ?: return@mapNotNull null
            l to s
        }.toMap()
        return Definition(absId, abs, overrides)
    }

    companion object {
        fun read(pkg: OoxmlPackage, mainPart: String): Numbering? {
            val part = pkg.relatedPart(mainPart, RelType.NUMBERING) ?: return null
            return Numbering(pkg.xml(part).documentElement)
        }

        fun format(fmt: String, n: Int): String = when (fmt) {
            "lowerLetter" -> letters(n).lowercase()
            "upperLetter" -> letters(n)
            "lowerRoman" -> roman(n).lowercase()
            "upperRoman" -> roman(n)
            "decimalZero" -> if (n < 10) "0$n" else "$n"
            else -> n.toString()
        }

        private fun letters(n: Int): String {
            val c = ('A' + (n - 1) % 26)
            return c.toString().repeat((n - 1) / 26 + 1)
        }

        private fun roman(n: Int): String {
            val vals = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
            val syms = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
            var x = n; val sb = StringBuilder()
            for (i in vals.indices) while (x >= vals[i]) { sb.append(syms[i]); x -= vals[i] }
            return sb.toString()
        }

        /** Devuelve (creándola si hace falta) una lista simple con viñetas o numerada. */
        fun ensureSimpleList(pkg: OoxmlPackage, mainPart: String, numbered: Boolean): String {
            val part = pkg.relatedPart(mainPart, RelType.NUMBERING) ?: run {
                val name = pkg.uniqueName("word/numbering.xml")
                val d = Xml.newDocument()
                d.appendChild(d.createElementNS(Ns.W, "w:numbering"))
                pkg.putXml(name, d)
                pkg.setOverride(name, ContentTypes.NUMBERING)
                pkg.rels(mainPart).addToPart(RelType.NUMBERING, name)
                name
            }
            val d = pkg.xml(part)
            val root = d.documentElement
            val marker = if (numbered) "DocumsNumbered" else "DocumsBullets"
            root.childrenW("abstractNum").firstOrNull { it.childW("name")?.wAttr("val") == marker }?.let { abs ->
                val absId = abs.wAttr("abstractNumId")
                root.childrenW("num").firstOrNull { it.childW("abstractNumId")?.wAttr("val") == absId }
                    ?.wAttr("numId")?.let { return it }
            }
            val absId = (root.childrenW("abstractNum").mapNotNull { it.wAttr("abstractNumId")?.toIntOrNull() }.maxOrNull() ?: -1) + 1
            val numId = (root.childrenW("num").mapNotNull { it.wAttr("numId")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
            val sb = StringBuilder()
            sb.append("""<w:abstractNum xmlns:w="${Ns.W}" w:abstractNumId="$absId">""")
            sb.append("""<w:nsid w:val="${"%08X".format(Random.nextInt())}"/><w:multiLevelType w:val="hybridMultilevel"/>""")
            sb.append("""<w:name w:val="$marker"/>""")
            val bullets = listOf("•", "◦", "▪")
            val fmts = listOf("decimal", "lowerLetter", "lowerRoman")
            for (i in 0..8) {
                val left = 720 * (i + 1)
                sb.append("""<w:lvl w:ilvl="$i"><w:start w:val="1"/>""")
                if (numbered) {
                    val fmt = fmts[i % 3]
                    sb.append("""<w:numFmt w:val="$fmt"/><w:lvlText w:val="%${i + 1}${if (fmt == "decimal") "." else ")"}"/>""")
                } else {
                    sb.append("""<w:numFmt w:val="bullet"/><w:lvlText w:val="${bullets[i % 3]}"/>""")
                }
                sb.append("""<w:lvlJc w:val="left"/><w:pPr><w:ind w:left="$left" w:hanging="360"/></w:pPr></w:lvl>""")
            }
            sb.append("</w:abstractNum>")
            val abs = d.importNode(Xml.parse(sb.toString().toByteArray()).documentElement, true) as Element
            val firstNum = root.childrenW("num").firstOrNull() ?: root.childW("numIdMacAtCleanup")
            if (firstNum != null) root.insertBefore(abs, firstNum) else root.appendChild(abs)
            val num = d.w("num"); num.setW("numId", numId.toString())
            val an = d.w("abstractNumId"); an.setW("val", absId.toString()); num.appendChild(an)
            val cleanup = root.childW("numIdMacAtCleanup")
            if (cleanup != null) root.insertBefore(num, cleanup) else root.appendChild(num)
            return numId.toString()
        }
    }
}
