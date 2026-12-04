package com.docufusion.core.office

import com.docufusion.core.docx.Ns
import com.docufusion.core.docx.OoxmlPackage
import com.docufusion.core.docx.childElements
import com.docufusion.core.docx.descendants
import com.docufusion.core.docx.DocxException
import com.docufusion.core.docx.PartPaths
import com.docufusion.core.docx.insertAfter
import com.docufusion.core.docx.allDescendants
import java.io.OutputStream
import org.w3c.dom.Element
import java.io.Closeable
import java.io.File

private const val PML = "http://schemas.openxmlformats.org/presentationml/2006/main"
private const val A = Ns.A

/** Rectángulo en fracciones del tamaño de la diapositiva (0..1). */
data class Frac(val x: Float, val y: Float, val w: Float, val h: Float)

data class PRun(val text: String, val sizePt: Float, val bold: Boolean, val italic: Boolean, val underline: Boolean, val colorHex: String?)
data class PPara(val runs: List<PRun>, val align: String, val bullet: String?, val level: Int)

sealed class SlideItem(val frame: Frac) {
    class Text(frame: Frac, val paragraphs: List<PPara>, val fillHex: String?, val lineHex: String?, val anchor: String,
               val shapeId: String?) : SlideItem(frame) {
        val plainText: String get() = paragraphs.joinToString("\n") { p -> p.runs.joinToString("") { it.text } }
    }
    class Picture(frame: Frac, val part: String) : SlideItem(frame)
    class Table(frame: Frac, val rows: List<List<String>>) : SlideItem(frame)
    class Placeholder(frame: Frac, val label: String) : SlideItem(frame)
}

class Slide(val index: Int, val items: List<SlideItem>, val backgroundHex: String?, val notes: String)

/**
 * Lector de presentaciones (.pptx) para mostrarlas dentro de la app: posiciones, textos con su
 * tamaño/color/negrita, imágenes, tablas, fondos y colores del tema, heredando de la
 * diapositiva patrón y el diseño cuando la diapositiva no los indica.
 */
class PptxDeck private constructor(private val pkg: OoxmlPackage) : Closeable {
    private val main = pkg.mainDocumentPart()
    var slideParts: List<String>; private set
    val widthEmu: Long
    val heightEmu: Long
    val aspect: Float get() = widthEmu.toFloat() / heightEmu

    companion object {
        fun open(file: File) = PptxDeck(OoxmlPackage.open(file))
    }

    init {
        val pres = pkg.xml(main).documentElement
        val size = pres.descendants(PML, "sldSz").firstOrNull()
        widthEmu = size?.getAttribute("cx")?.toLongOrNull() ?: 12192000L
        heightEmu = size?.getAttribute("cy")?.toLongOrNull() ?: 6858000L
        slideParts = emptyList()
        refreshSlides()
    }

    private fun sldIdList(): Element? = pkg.xml(main).documentElement.descendants(PML, "sldIdLst").firstOrNull()
    private fun sldIds(): List<Element> = sldIdList()?.childElements()?.filter { it.localName == "sldId" }.orEmpty()

    private fun refreshSlides() {
        val rels = pkg.rels(main)
        slideParts = sldIds().mapNotNull { s -> rels.byId(s.getAttributeNS(Ns.R, "id"))?.targetPart?.let { pkg.resolve(it) } }
    }

    val slideCount get() = slideParts.size
    val slideWidthPt get() = widthEmu / 12700f

    fun readPart(name: String): ByteArray = pkg.bytes(name)

    private fun related(part: String, suffix: String): String? =
        pkg.rels(part).all().firstOrNull { !it.external && it.type.endsWith("/$suffix") }?.let { pkg.resolve(it.targetPart) }

    // ------------------------------------------------------------------ tema

    private inner class Ctx(val slidePart: String) {
        val layoutPart = related(slidePart, "slideLayout")
        val masterPart = layoutPart?.let { related(it, "slideMaster") }
        val layout = layoutPart?.let { pkg.xml(it).documentElement }
        val master = masterPart?.let { pkg.xml(it).documentElement }
        val colors: Map<String, String> = masterPart?.let { related(it, "theme") }?.let { t ->
            val m = HashMap<String, String>()
            pkg.xml(t).documentElement.descendants(A, "clrScheme").firstOrNull()?.childElements()?.forEach { c ->
                val v = c.childElements().firstOrNull()?.let {
                    if (it.localName == "sysClr") it.getAttribute("lastClr").ifEmpty { if (it.getAttribute("val") == "window") "FFFFFF" else "000000" }
                    else it.getAttribute("val")
                }
                if (v != null && v.length == 6) m[c.localName] = v
            }
            m
        } ?: emptyMap()

        fun color(el: Element?): String? {
            if (el == null) return null
            val c = el.childElements().firstOrNull { it.namespaceURI == A } ?: return null
            return when (c.localName) {
                "srgbClr" -> c.getAttribute("val")
                "schemeClr" -> {
                    val key = when (val v = c.getAttribute("val")) { "tx1" -> "dk1"; "bg1" -> "lt1"; "tx2" -> "dk2"; "bg2" -> "lt2"; else -> v }
                    colors[key]
                }
                "sysClr" -> c.getAttribute("lastClr").ifEmpty { null }
                "prstClr" -> PRESET[c.getAttribute("val")]
                else -> null
            }?.takeIf { it.length == 6 }
        }
    }

    // ------------------------------------------------------------------ lectura de diapositivas

    fun readSlide(index: Int): Slide {
        val part = slideParts[index]
        val ctx = Ctx(part)
        val root = pkg.xml(part).documentElement
        val items = ArrayList<SlideItem>()
        val tree = root.descendants(PML, "spTree").firstOrNull()
        if (tree != null) collect(tree, ctx, part, Transform.IDENTITY, items)
        val bg = listOfNotNull(root, ctx.layout, ctx.master).firstNotNullOfOrNull { r ->
            r.descendants(PML, "bgPr").firstOrNull()?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.color(it) }
        }
        val notes = related(part, "notesSlide")?.let { n ->
            pkg.xml(n).documentElement.descendants(PML, "sp").filter { sp ->
                sp.descendants(PML, "ph").firstOrNull()?.getAttribute("type") == "body"
            }.joinToString("\n") { sp -> sp.descendants(A, "p").joinToString("\n") { p -> p.descendants(A, "t").joinToString("") { it.textContent ?: "" } } }
        } ?: ""
        return Slide(index, items, bg, notes.trim())
    }

    /** Texto de la primera diapositiva (para vistas previas). */
    fun firstTitle(): String? = slideParts.firstOrNull()?.let { p ->
        pkg.xml(p).documentElement.descendants(A, "t").map { it.textContent ?: "" }.firstOrNull { it.isNotBlank() }
    }

    private data class Transform(val sx: Double, val sy: Double, val dx: Double, val dy: Double) {
        fun apply(x: Long, y: Long, w: Long, h: Long) = doubleArrayOf(x * sx + dx, y * sy + dy, w * sx, h * sy)
        companion object { val IDENTITY = Transform(1.0, 1.0, 0.0, 0.0) }
    }

    private fun xfrmOf(spPr: Element?): LongArray? {
        val x = spPr?.childElements()?.firstOrNull { it.localName == "xfrm" } ?: return null
        val off = x.childElements().firstOrNull { it.localName == "off" } ?: return null
        val ext = x.childElements().firstOrNull { it.localName == "ext" } ?: return null
        return longArrayOf(off.getAttribute("x").toLongOrNull() ?: 0, off.getAttribute("y").toLongOrNull() ?: 0,
            ext.getAttribute("cx").toLongOrNull() ?: 0, ext.getAttribute("cy").toLongOrNull() ?: 0)
    }

    private fun frac(t: Transform, box: LongArray): Frac {
        val r = t.apply(box[0], box[1], box[2], box[3])
        return Frac((r[0] / widthEmu).toFloat(), (r[1] / heightEmu).toFloat(), (r[2] / widthEmu).toFloat(), (r[3] / heightEmu).toFloat())
    }

    /** Busca el placeholder equivalente en el diseño y en el patrón. */
    private fun inheritedPlaceholders(sp: Element, ctx: Ctx): List<Element> {
        val ph = sp.descendants(PML, "ph").firstOrNull() ?: return emptyList()
        val type = ph.getAttribute("type").ifEmpty { "body" }
        val idx = ph.getAttribute("idx")
        fun find(root: Element?): Element? {
            root ?: return null
            val cands = root.descendants(PML, "sp").filter { it.descendants(PML, "ph").isNotEmpty() }
            return cands.firstOrNull { c -> idx.isNotEmpty() && c.descendants(PML, "ph").first().getAttribute("idx") == idx }
                ?: cands.firstOrNull { c -> c.descendants(PML, "ph").first().getAttribute("type").ifEmpty { "body" } == type }
                ?: cands.firstOrNull { c ->
                    val t = c.descendants(PML, "ph").first().getAttribute("type")
                    (type == "ctrTitle" && t == "title") || (type == "subTitle" && t == "body")
                }
        }
        return listOfNotNull(find(ctx.layout), find(ctx.master))
    }

    private fun collect(container: Element, ctx: Ctx, part: String, t: Transform, out: MutableList<SlideItem>) {
        for (c in container.childElements()) {
            if (c.namespaceURI != PML) {
                if (c.localName == "AlternateContent") {
                    c.childElements().firstOrNull { it.localName == "Fallback" }?.let { collect(it, ctx, part, t, out) }
                }
                continue
            }
            when (c.localName) {
                "sp" -> shape(c, ctx, part, t)?.let { out.add(it) }
                "pic" -> {
                    val box = xfrmOf(c.childElements().firstOrNull { it.localName == "spPr" }) ?: continue
                    val rid = c.descendants(A, "blip").firstOrNull()?.getAttributeNS(Ns.R, "embed") ?: continue
                    val img = pkg.rels(part).byId(rid)?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) } ?: continue
                    out.add(SlideItem.Picture(frac(t, box), img))
                }
                "graphicFrame" -> {
                    val x = c.childElements().firstOrNull { it.localName == "xfrm" } ?: continue
                    val off = x.childElements().firstOrNull { it.localName == "off" }
                    val ext = x.childElements().firstOrNull { it.localName == "ext" }
                    val box = longArrayOf(off?.getAttribute("x")?.toLongOrNull() ?: 0, off?.getAttribute("y")?.toLongOrNull() ?: 0,
                        ext?.getAttribute("cx")?.toLongOrNull() ?: 0, ext?.getAttribute("cy")?.toLongOrNull() ?: 0)
                    val tbl = c.descendants(A, "tbl").firstOrNull()
                    if (tbl != null) {
                        val rows = tbl.childElements().filter { it.localName == "tr" }.map { tr ->
                            tr.childElements().filter { it.localName == "tc" }.map { tc ->
                                tc.descendants(A, "p").joinToString("\n") { p -> p.descendants(A, "t").joinToString("") { it.textContent ?: "" } }
                            }
                        }
                        out.add(SlideItem.Table(frac(t, box), rows))
                    } else {
                        val uri = c.descendants(A, "graphicData").firstOrNull()?.getAttribute("uri") ?: ""
                        out.add(SlideItem.Placeholder(frac(t, box), if ("chart" in uri) "Gráfico" else if ("diagram" in uri) "SmartArt" else "Objeto"))
                    }
                }
                "grpSp" -> {
                    val g = c.childElements().firstOrNull { it.localName == "grpSpPr" }
                    val x = g?.childElements()?.firstOrNull { it.localName == "xfrm" }
                    fun attr(name: String, a: String) = x?.childElements()?.firstOrNull { it.localName == name }?.getAttribute(a)?.toDoubleOrNull()
                    val ox = attr("off", "x"); val oy = attr("off", "y"); val ex = attr("ext", "cx"); val ey = attr("ext", "cy")
                    val cx = attr("chOff", "x"); val cy = attr("chOff", "y"); val cex = attr("chExt", "cx"); val cey = attr("chExt", "cy")
                    val inner = if (ox != null && oy != null && ex != null && ey != null && cx != null && cy != null && cex != null && cey != null && cex > 0 && cey > 0) {
                        val sx = ex / cex; val sy = ey / cey
                        // punto hijo p -> off + (p - chOff) * s, compuesto con la transformación padre
                        Transform(t.sx * sx, t.sy * sy, t.dx + t.sx * (ox - cx * sx), t.dy + t.sy * (oy - cy * sy))
                    } else t
                    collect(c, ctx, part, inner, out)
                }
            }
        }
    }

    private fun shape(sp: Element, ctx: Ctx, part: String, t: Transform): SlideItem? {
        val spPr = sp.childElements().firstOrNull { it.localName == "spPr" }
        val inherited = inheritedPlaceholders(sp, ctx)
        val box = xfrmOf(spPr) ?: inherited.firstNotNullOfOrNull { xfrmOf(it.childElements().firstOrNull { e -> e.localName == "spPr" }) } ?: return null
        val fill = spPr?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.color(it) }
        val line = spPr?.childElements()?.firstOrNull { it.localName == "ln" }?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.color(it) }
        val txBody = sp.childElements().firstOrNull { it.localName == "txBody" }
        val ph = sp.descendants(PML, "ph").firstOrNull()?.getAttribute("type")?.ifEmpty { "body" }
            ?: if (sp.descendants(PML, "ph").isNotEmpty()) "body" else null
        val isTitle = ph == "title" || ph == "ctrTitle"
        val anchor = (listOfNotNull(txBody) + inherited.mapNotNull { it.childElements().firstOrNull { e -> e.localName == "txBody" } })
            .firstNotNullOfOrNull { it.childElements().firstOrNull { e -> e.localName == "bodyPr" }?.getAttribute("anchor")?.ifEmpty { null } }
            ?: if (isTitle) "ctr" else "t"
        val paragraphs = txBody?.childElements()?.filter { it.localName == "p" }?.map { p -> paragraph(p, ph, isTitle, inherited, ctx) }.orEmpty()
        if (paragraphs.all { it.runs.isEmpty() } && fill == null && line == null) return null
        val id = sp.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id")
        return SlideItem.Text(frac(t, box), paragraphs, fill, line, anchor, id)
    }

    private fun paragraph(p: Element, ph: String?, isTitle: Boolean, inherited: List<Element>, ctx: Ctx): PPara {
        val pPr = p.childElements().firstOrNull { it.localName == "pPr" }
        val lvl = pPr?.getAttribute("lvl")?.toIntOrNull() ?: 0
        val lvlName = "lvl${lvl + 1}pPr"
        // Cadena de propiedades por defecto: lstStyle heredados y estilos de texto del patrón.
        val defaults = ArrayList<Element>()
        for (e in inherited) e.descendants(A, lvlName).firstOrNull()?.let { defaults.add(it) }
        val txStyles = ctx.master?.descendants(PML, "txStyles")?.firstOrNull()
        val styleName = when { isTitle -> "titleStyle"; ph != null -> "bodyStyle"; else -> "otherStyle" }
        txStyles?.childElements()?.firstOrNull { it.localName == styleName }?.childElements()?.firstOrNull { it.localName == lvlName }?.let { defaults.add(it) }
        val defRPr = defaults.mapNotNull { d -> d.childElements().firstOrNull { it.localName == "defRPr" } }

        fun size(r: Element?): Float {
            val v = r?.getAttribute("sz")?.toIntOrNull() ?: defRPr.firstNotNullOfOrNull { it.getAttribute("sz").toIntOrNull() }
            return v?.div(100f) ?: if (isTitle) 40f else 18f
        }
        fun flag(r: Element?, name: String): Boolean =
            (r?.getAttribute(name)?.ifEmpty { null } ?: defRPr.firstNotNullOfOrNull { it.getAttribute(name).ifEmpty { null } }).let { it == "1" || it == "true" }
        fun colorOf(r: Element?): String? =
            r?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.color(it) }
                ?: defRPr.firstNotNullOfOrNull { d -> d.childElements().firstOrNull { it.localName == "solidFill" }?.let { ctx.color(it) } }
                ?: ctx.colors["dk1"]

        val runs = p.childElements().filter { it.localName == "r" || it.localName == "fld" || it.localName == "br" }.map { r ->
            if (r.localName == "br") PRun("\n", size(null), false, false, false, null)
            else {
                val rPr = r.childElements().firstOrNull { it.localName == "rPr" }
                PRun(r.childElements().firstOrNull { it.localName == "t" }?.textContent ?: "", size(rPr), flag(rPr, "b"), flag(rPr, "i"),
                    (rPr?.getAttribute("u") ?: "").let { it.isNotEmpty() && it != "none" }, colorOf(rPr))
            }
        }
        val algn = pPr?.getAttribute("algn")?.ifEmpty { null } ?: defaults.firstNotNullOfOrNull { it.getAttribute("algn").ifEmpty { null } }
            ?: "l"
        val noBullet = pPr?.childElements()?.any { it.localName == "buNone" } == true
        val bulletChar = pPr?.childElements()?.firstOrNull { it.localName == "buChar" }?.getAttribute("char")
            ?: if (pPr?.childElements()?.any { it.localName == "buAutoNum" } == true) "•"
            else defaults.firstNotNullOfOrNull { d -> d.childElements().firstOrNull { it.localName == "buChar" }?.getAttribute("char") }
        val bullet = if (noBullet || isTitle || runs.isEmpty() || ph == "ctrTitle" || ph == "subTitle") null else bulletChar?.let { mapBullet(it) }
        return PPara(runs, algn, bullet, lvl)
    }

    private fun mapBullet(c: String): String = when {
        c.isEmpty() -> "•"
        c[0].code in 0xF000..0xF0FF -> "•"
        c == "§" -> "▪"
        c == "Ø" -> "➢"
        c == "ü" -> "✓"
        else -> c
    }

    // ------------------------------------------------------------------ edición

    var modified = false; private set

    /**
     * Cambia el texto de un cuadro (una línea = un párrafo). Cada párrafo conserva el formato de
     * su primer fragmento (tamaño, color, negrita…) y las viñetas/alineación del párrafo.
     */
    fun setShapeText(slideIndex: Int, shapeId: String, text: String) {
        val part = slideParts[slideIndex]
        val root = pkg.xml(part).documentElement
        val sp = root.descendants(PML, "sp").firstOrNull { it.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id") == shapeId }
            ?: throw DocxException("No se encontró el cuadro de texto")
        val doc = root.ownerDocument
        val txBody = sp.childElements().firstOrNull { it.localName == "txBody" } ?: doc.createElementNS(PML, "p:txBody").also { tb ->
            tb.appendChild(doc.createElementNS(A, "a:bodyPr")); tb.appendChild(doc.createElementNS(A, "a:lstStyle"))
            sp.appendChild(tb)
        }
        val lines = text.split('\n')
        var paras = txBody.childElements().filter { it.localName == "p" }
        if (paras.isEmpty()) { val p = doc.createElementNS(A, "a:p"); txBody.appendChild(p); paras = listOf(p) }
        for ((i, line) in lines.withIndex()) {
            val p = paras.getOrNull(i) ?: (paras.last().cloneNode(true) as Element).also { txBody.insertAfter(it, txBody.childElements().last { e -> e.localName == "p" }) }
            setParagraphText(p, line)
        }
        for (extra in paras.drop(lines.size)) txBody.removeChild(extra)
        modified = true
    }

    private fun setParagraphText(p: Element, line: String) {
        val current = p.childElements().filter { it.localName == "r" || it.localName == "fld" }
            .joinToString("") { r -> r.childElements().firstOrNull { it.localName == "t" }?.textContent ?: "" }
        if (current == line && p.childElements().none { it.localName == "br" }) return
        val doc = p.ownerDocument
        val runs = p.childElements().filter { it.localName == "r" || it.localName == "fld" || it.localName == "br" }
        val template = runs.firstOrNull { it.localName == "r" }
        runs.forEach { p.removeChild(it) }
        if (line.isEmpty()) return
        val r = doc.createElementNS(A, "a:r")
        val rPr = template?.childElements()?.firstOrNull { it.localName == "rPr" }?.cloneNode(true) as Element?
            ?: p.childElements().firstOrNull { it.localName == "endParaRPr" }?.let { e ->
                doc.createElementNS(A, "a:rPr").also { n -> for (k in 0 until e.attributes.length) { val a = e.attributes.item(k); n.setAttribute(a.nodeName, a.nodeValue) } }
            }
        rPr?.let { r.appendChild(it) }
        r.appendChild(doc.createElementNS(A, "a:t").also { it.textContent = line })
        val end = p.childElements().firstOrNull { it.localName == "endParaRPr" }
        if (end != null) p.insertBefore(r, end) else p.appendChild(r)
    }

    fun moveSlide(index: Int, delta: Int) {
        val ids = sldIds()
        val j = index + delta
        if (index !in ids.indices || j !in ids.indices) return
        val list = sldIdList()!!
        if (delta < 0) list.insertBefore(ids[index], ids[j]) else list.insertAfter(ids[index], ids[j])
        refreshSlides(); modified = true
    }

    fun deleteSlide(index: Int) {
        val ids = sldIds()
        if (ids.size <= 1) throw DocxException("La presentación debe conservar al menos una diapositiva")
        val el = ids.getOrNull(index) ?: return
        val rid = el.getAttributeNS(Ns.R, "id")
        val numId = el.getAttribute("id")
        val part = slideParts[index]
        el.parentNode.removeChild(el)
        pkg.rels(main).remove(rid)
        // Referencias en secciones (PowerPoint 2010+)
        pkg.xml(main).documentElement.allSldIdRefs().filter { it.getAttribute("id") == numId }.forEach { it.parentNode.removeChild(it) }
        val notes = related(part, "notesSlide")
        pkg.deletePart(part)
        notes?.let { pkg.deletePart(it) }
        refreshSlides(); modified = true
    }

    /** Duplica la diapositiva (sin sus notas) y la coloca justo después. */
    fun duplicateSlide(index: Int): Int {
        val ids = sldIds()
        val el = ids.getOrNull(index) ?: return index
        val part = slideParts[index]
        val newPart = pkg.uniqueName(part.substringBeforeLast('/') + "/slide${ids.size + 1}.xml")
        pkg.putBytes(newPart, pkg.bytes(part))
        pkg.contentType(part)?.let { pkg.setOverride(newPart, it) }
        val newRels = pkg.rels(newPart)
        for (r in pkg.rels(part).all()) {
            if (r.type.endsWith("/notesSlide")) continue
            if (r.external) newRels.add(r.type, r.target, external = true, id = r.id)
            else newRels.add(r.type, PartPaths.relativize(PartPaths.dirOf(newPart), r.targetPart), id = r.id)
        }
        val rid = pkg.rels(main).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide", newPart)
        val newNum = ((ids.mapNotNull { it.getAttribute("id").toLongOrNull() }.maxOrNull() ?: 255L) + 1).coerceAtLeast(256L)
        val copy = el.ownerDocument.createElementNS(PML, "p:sldId")
        copy.setAttribute("id", newNum.toString())
        copy.setAttributeNS(Ns.R, "r:id", rid)
        sldIdList()!!.insertAfter(copy, el)
        // Si hay secciones, la copia va en la misma sección que el original.
        pkg.xml(main).documentElement.allSldIdRefs().filter { it.getAttribute("id") == el.getAttribute("id") }.forEach { ref ->
            val c = ref.cloneNode(false) as Element
            c.setAttribute("id", newNum.toString())
            (ref.parentNode as Element).insertAfter(c, ref)
        }
        refreshSlides(); modified = true
        return index + 1
    }

    private fun Element.allSldIdRefs(): List<Element> =
        allDescendants().filter { it.localName == "sldId" && it.namespaceURI != PML }

    fun save(out: OutputStream) { pkg.save(out); modified = false }

    override fun close() = pkg.close()
}

private val PRESET = mapOf("black" to "000000", "white" to "FFFFFF", "red" to "FF0000", "blue" to "0000FF", "green" to "008000",
    "yellow" to "FFFF00", "gray" to "808080", "orange" to "FFA500")
