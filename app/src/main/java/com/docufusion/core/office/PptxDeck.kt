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
               val shapeId: String?, val hint: String? = null, val wordArt: WordArtInfo? = null) : SlideItem(frame) {
        val plainText: String get() = paragraphs.joinToString("\n") { p -> p.runs.joinToString("") { it.text } }
    }
    class Picture(frame: Frac, val part: String, val shapeId: String? = null) : SlideItem(frame)
    /** Vídeo o audio incrustado: [poster] es la imagen que se ve, [media] el archivo. */
    class Media(frame: Frac, val poster: String?, val media: String, val video: Boolean, val shapeId: String?) : SlideItem(frame)
    class Table(frame: Frac, val rows: List<List<String>>) : SlideItem(frame)
    class Placeholder(frame: Frac, val label: String) : SlideItem(frame)
}

class Slide(val index: Int, val items: List<SlideItem>, val backgroundHex: String?, val notes: String, val transition: Transition? = null,
            val animations: List<Animation> = emptyList())

/** Efectos de animación de PowerPoint (los más usados de cada grupo). */
enum class AnimEffect(val label: String, val cls: String, val presetId: Int, val subtype: Int) {
    APPEAR("Aparecer", "entr", 1, 0),
    FADE("Desvanecer", "entr", 10, 0),
    FLY_IN("Desplazar hacia dentro", "entr", 2, 4),
    ZOOM("Zoom", "entr", 53, 16),
    WIPE("Barrido", "entr", 22, 4),
    SPLIT("Dividir", "entr", 16, 21),
    PULSE("Pulso", "emph", 26, 0),
    SPIN("Girar", "emph", 8, 0),
    GROW("Aumentar y reducir", "emph", 6, 0),
    FADE_OUT("Desvanecer (salida)", "exit", 10, 0),
    FLY_OUT("Desplazar hacia fuera", "exit", 2, 4),
    DISAPPEAR("Desaparecer", "exit", 1, 0),
    ;
    val group get() = when (cls) { "entr" -> "Entrada"; "emph" -> "Énfasis"; else -> "Salida" }
    companion object {
        fun of(cls: String, preset: Int): AnimEffect? = entries.firstOrNull { it.cls == cls && it.presetId == preset }
    }
}

enum class AnimTrigger(val label: String) { ON_CLICK("Al hacer clic"), WITH_PREVIOUS("Con la anterior"), AFTER_PREVIOUS("Después de la anterior") }

/** Una animación de la diapositiva. [effect] null = un efecto de PowerPoint que la app no conoce (se conserva). */
data class Animation(val shapeId: String, val effect: AnimEffect?, val trigger: AnimTrigger, val durationMs: Int = 500,
                     val delayMs: Int = 0, internal val raw: org.w3c.dom.Element? = null)

/** Transiciones de PowerPoint (las clásicas, compatibles con todas las versiones). */
enum class TransitionType(val xml: String, val label: String, val hasDirection: Boolean) {
    FADE("fade", "Desvanecer", false),
    PUSH("push", "Empujar", true),
    WIPE("wipe", "Barrido", true),
    COVER("cover", "Cubrir", true),
    PULL("pull", "Descubrir", true),
    SPLIT("split", "Dividir", false),
    ZOOM("zoom", "Zoom", false),
    DISSOLVE("dissolve", "Disolver", false),
    CIRCLE("circle", "Círculo", false),
    RANDOM_BARS("randomBar", "Barras aleatorias", false),
    CUT("cut", "Corte", false),
}

/** dir: "l", "r", "u", "d" (de dónde viene la nueva diapositiva). speed: "fast", "med", "slow". */
data class Transition(val type: TransitionType, val dir: String = "l", val speed: String = "med")

/** Diseños para una diapositiva nueva. */
enum class NewSlideLayout(val label: String, val layoutType: String) {
    TITLE_AND_CONTENT("Título y contenido", "obj"),
    TITLE("Diapositiva de título", "title"),
    TITLE_ONLY("Solo el título", "titleOnly"),
    BLANK("En blanco", "blank"),
}

/**
 * Lector de presentaciones (.pptx) para mostrarlas dentro de la app: posiciones, textos con su
 * tamaño/color/negrita, imágenes, tablas, fondos y colores del tema, heredando de la
 * diapositiva patrón y el diseño cuando la diapositiva no los indica.
 */
class PptxDeck private constructor(private val pkg: OoxmlPackage) : Closeable {
    private val main = pkg.mainDocumentPart()
    var slideParts: List<String>; private set
    var widthEmu: Long; private set
    var heightEmu: Long; private set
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
        return Slide(index, items, bg, notes.trim(), readTransition(root), runCatching { readAnimations(root) }.getOrDefault(emptyList()))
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
                    val mediaInfo = mediaOf(c, part)
                    if (mediaInfo != null) {
                        val pid = c.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id")
                        val poster = c.descendants(A, "blip").firstOrNull()?.getAttributeNS(Ns.R, "embed")
                            ?.let { pkg.rels(part).byId(it)?.takeIf { r -> !r.external }?.let { r -> pkg.resolve(r.targetPart) } }
                        out.add(SlideItem.Media(frac(t, box), poster, mediaInfo.first, mediaInfo.second, if (container.localName == "spTree") pid else null))
                        continue
                    }
                    val rid = c.descendants(A, "blip").firstOrNull()?.getAttributeNS(Ns.R, "embed") ?: continue
                    val img = pkg.rels(part).byId(rid)?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) } ?: continue
                    val pid = c.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id")
                    // Solo los objetos sueltos (no dentro de un grupo) se pueden mover desde la app
                    out.add(SlideItem.Picture(frac(t, box), img, if (container.localName == "spTree") pid else null))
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
        val id = sp.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id")
        val empty = paragraphs.all { p -> p.runs.all { it.text.isBlank() } }
        if (empty && fill == null && line == null) {
            // Marcador de posición vacío: en edición se muestra "Toca para agregar…", al presentar no se ve.
            if (ph == null || ph in setOf("dt", "ftr", "sldNum", "hdr")) return null
            val hint = when (ph) { "title", "ctrTitle" -> "Toca para agregar un título"; "subTitle" -> "Toca para agregar un subtítulo"; else -> "Toca para agregar texto" }
            return SlideItem.Text(frac(t, box), emptyList(), null, null, anchor, id, hint)
        }
        return SlideItem.Text(frac(t, box), paragraphs, fill, line, anchor, id, wordArt = txBody?.let { readWordArt(it, paragraphs) })
    }

    /** Un cuadro de texto es WordArt si sus letras tienen degradado, contorno o sombra. */
    private fun readWordArt(txBody: Element, paragraphs: List<PPara>): WordArtInfo? {
        val rPr = txBody.descendants(A, "rPr").firstOrNull() ?: return null
        val kids = rPr.childElements()
        val grad = kids.firstOrNull { it.localName == "gradFill" }
        val ln = kids.firstOrNull { it.localName == "ln" }
        val outline = ln?.takeIf { l -> l.childElements().none { it.localName == "noFill" } }?.descendants(A, "srgbClr")?.firstOrNull()?.getAttribute("val")
        val shadow = kids.firstOrNull { it.localName == "effectLst" }?.childElements()?.any { it.localName == "outerShdw" } == true
        if (grad == null && outline == null && !shadow) return null
        val fills = (grad ?: kids.firstOrNull { it.localName == "solidFill" })?.descendants(A, "srgbClr")?.map { it.getAttribute("val") }.orEmpty()
        val f1 = fills.firstOrNull(); val f2 = fills.getOrNull(1)
        val style = WordArtStyle.entries.firstOrNull {
            it.fill.equals(f1, true) && (it.fill2 ?: "").equals(f2 ?: "", true) && (it.outline ?: "").equals(outline ?: "", true)
        }
        val text = paragraphs.joinToString("\n") { p -> p.runs.joinToString("") { it.text } }
        val size = paragraphs.firstOrNull()?.runs?.firstOrNull()?.sizePt ?: 54f
        return WordArtInfo(text, size, style, f1, f2, outline, shadow)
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

    // ------------------------------------------------------------------ transiciones, diapositivas nuevas, fondo

    private fun transitionElement(root: Element): Element? =
        root.childElements().firstOrNull { it.localName == "transition" && it.namespaceURI == PML }
            ?: root.childElements().firstOrNull { it.localName == "AlternateContent" }?.let { ac ->
                ac.childElements().firstOrNull { it.localName == "Fallback" }?.childElements()?.firstOrNull { it.localName == "transition" }
                    ?: ac.childElements().firstOrNull { it.localName == "Choice" }?.childElements()?.firstOrNull { it.localName == "transition" }
            }

    private fun readTransition(root: Element): Transition? {
        val t = transitionElement(root) ?: return null
        val effect = t.childElements().firstOrNull() ?: return Transition(TransitionType.CUT)
        val type = TransitionType.entries.firstOrNull { it.xml == effect.localName } ?: TransitionType.FADE
        val dir = effect.getAttribute("dir").ifEmpty { "l" }
        val spd = t.getAttribute("spd").ifEmpty { "med" }
        return Transition(type, dir, spd)
    }

    /** Aplica (o quita, con null) una transición a una diapositiva. */
    fun setTransition(slideIndex: Int, transition: Transition?) {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val doc = root.ownerDocument
        // Quita cualquier transición anterior (incluidas las de PowerPoint 2010+ envueltas en mc:AlternateContent)
        root.childElements().filter { it.localName == "transition" ||
            (it.localName == "AlternateContent" && it.descendants(PML, "transition").isNotEmpty()) }.forEach { root.removeChild(it) }
        if (transition != null) {
            val t = doc.createElementNS(PML, "p:transition")
            t.setAttribute("spd", transition.speed)
            val e = doc.createElementNS(PML, "p:" + transition.type.xml)
            if (transition.type.hasDirection) e.setAttribute("dir", transition.dir)
            if (transition.type == TransitionType.SPLIT) { e.setAttribute("orient", "vert"); e.setAttribute("dir", "out") }
            t.appendChild(e)
            // Orden del esquema: cSld, clrMapOvr, transition, timing, extLst
            val anchor = root.childElements().firstOrNull { it.localName == "timing" || it.localName == "extLst" }
            if (anchor != null) root.insertBefore(t, anchor) else root.appendChild(t)
        }
        modified = true
    }

    /** Añade una diapositiva nueva con el diseño indicado detrás de [afterIndex]. Devuelve su índice. */
    fun addSlide(afterIndex: Int, layout: NewSlideLayout): Int {
        val refPart = slideParts.getOrNull(afterIndex) ?: slideParts.first()
        val master = related(refPart, "slideLayout")?.let { related(it, "slideMaster") }
            ?: throw DocxException("La presentación no tiene patrón de diapositivas")
        val layouts = pkg.rels(master).all().filter { !it.external && it.type.endsWith("/slideLayout") }.mapNotNull { pkg.resolve(it.targetPart) }
        val layoutPart = layouts.firstOrNull { pkg.xml(it).documentElement.getAttribute("type") == layout.layoutType }
            ?: related(refPart, "slideLayout")!!
        val layoutRoot = pkg.xml(layoutPart).documentElement

        val sb = StringBuilder()
        sb.append("""<p:sld xmlns:a="$A" xmlns:r="${Ns.R}" xmlns:p="$PML"><p:cSld><p:spTree>""")
        sb.append("""<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>""")
        sb.append("""<p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>""")
        var id = 2
        for (sp in layoutRoot.descendants(PML, "sp")) {
            val ph = sp.descendants(PML, "ph").firstOrNull() ?: continue
            val type = ph.getAttribute("type")
            if (type in setOf("dt", "ftr", "sldNum", "hdr")) continue
            val attrs = buildString {
                if (type.isNotEmpty()) append(" type=\"$type\"")
                ph.getAttribute("idx").takeIf { it.isNotEmpty() }?.let { append(" idx=\"$it\"") }
            }
            val name = sp.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("name")?.replace("\"", "") ?: "Marcador $id"
            sb.append("""<p:sp><p:nvSpPr><p:cNvPr id="$id" name="$name"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr><p:ph$attrs/></p:nvPr></p:nvSpPr><p:spPr/>""")
            sb.append("""<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang="es-ES"/></a:p></p:txBody></p:sp>""")
            id++
        }
        sb.append("""</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>""")

        val ids = sldIds()
        val newPart = pkg.uniqueName(refPart.substringBeforeLast('/') + "/slide${ids.size + 1}.xml")
        pkg.putBytes(newPart, sb.toString().toByteArray())
        pkg.setOverride(newPart, "application/vnd.openxmlformats-officedocument.presentationml.slide+xml")
        pkg.rels(newPart).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout", layoutPart)
        val rid = pkg.rels(main).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide", newPart)
        val newNum = ((ids.mapNotNull { it.getAttribute("id").toLongOrNull() }.maxOrNull() ?: 255L) + 1).coerceAtLeast(256L)
        val el = pkg.xml(main).createElementNS(PML, "p:sldId")
        el.setAttribute("id", newNum.toString())
        el.setAttributeNS(Ns.R, "r:id", rid)
        val after = ids.getOrNull(afterIndex)
        if (after != null) sldIdList()!!.insertAfter(el, after) else sldIdList()!!.appendChild(el)
        // Secciones: la nueva diapositiva va en la misma sección que la anterior
        if (after != null) pkg.xml(main).documentElement.allSldIdRefs().filter { it.getAttribute("id") == after.getAttribute("id") }.forEach { ref ->
            val c = ref.cloneNode(false) as Element
            c.setAttribute("id", newNum.toString())
            (ref.parentNode as Element).insertAfter(c, ref)
        }
        refreshSlides(); modified = true
        return slideParts.indexOf(newPart)
    }

    /** Añade un cuadro de texto centrado y devuelve su id (para editarlo enseguida). */
    fun addTextBox(slideIndex: Int, text: String = "Texto"): String {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val tree = root.descendants(PML, "spTree").first()
        val id = (root.descendants(PML, "cNvPr").mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 1) + 1
        val x = widthEmu / 10; val y = heightEmu * 2 / 5; val cx = widthEmu * 8 / 10; val cy = heightEmu / 6
        val xml = """<p:sp xmlns:a="$A" xmlns:p="$PML"><p:nvSpPr><p:cNvPr id="$id" name="Cuadro de texto $id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>""" +
            """<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>""" +
            """<p:txBody><a:bodyPr wrap="square" rtlCol="0"><a:spAutoFit/></a:bodyPr><a:lstStyle/><a:p><a:pPr algn="ctr"/><a:r><a:rPr lang="es-ES" sz="2800" dirty="0"/><a:t></a:t></a:r></a:p></p:txBody></p:sp>"""
        val sp = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true) as Element
        sp.descendants(A, "t").first().textContent = text
        tree.appendChild(sp)
        modified = true
        return id.toString()
    }


    // ------------------------------------------------------------------ vídeo y audio

    private val P14 = "http://schemas.microsoft.com/office/powerpoint/2010/main"
    private val REL_MEDIA = "http://schemas.microsoft.com/office/2007/relationships/media"
    private val REL_VIDEO = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/video"
    private val REL_AUDIO = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/audio"

    /** Si la imagen es un vídeo o audio: (parte del archivo, es vídeo). */
    private fun mediaOf(pic: Element, part: String): Pair<String, Boolean>? {
        val nvPr = pic.descendants(PML, "nvPr").firstOrNull() ?: return null
        val file = nvPr.childElements().firstOrNull { it.localName == "videoFile" || it.localName == "audioFile" || it.localName == "quickTimeFile" } ?: return null
        val video = file.localName != "audioFile"
        val rels = pkg.rels(part)
        val rid = nvPr.descendants(P14, "media").firstOrNull()?.getAttributeNS(Ns.R, "embed")?.ifEmpty { null }
            ?: file.getAttributeNS(Ns.R, "link").ifEmpty { null } ?: return null
        val rel = rels.byId(rid)?.takeIf { !it.external } ?: return null
        return (pkg.resolve(rel.targetPart) ?: return null) to video
    }

    fun mediaBytes(part: String): ByteArray = pkg.bytes(part)

    private fun mediaContentType(ext: String, video: Boolean): String = when (ext) {
        "mp4", "m4v" -> if (video) "video/mp4" else "audio/mp4"
        "mov" -> "video/quicktime"; "3gp" -> "video/3gpp"; "webm" -> if (video) "video/webm" else "audio/webm"
        "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "wav" -> "audio/wav"; "ogg", "oga" -> "audio/ogg"
        else -> if (video) "video/mp4" else "audio/mpeg"
    }

    /**
     * Inserta un vídeo o un audio (incrustado en el archivo, como "Insertar > Vídeo > Este dispositivo").
     * [poster] es la imagen PNG que se ve antes de reproducir. Devuelve el id de la forma.
     */
    fun addMedia(slideIndex: Int, bytes: ByteArray, extension: String, video: Boolean, poster: ByteArray, posterW: Int, posterH: Int,
                 fileName: String): String {
        val part = slideParts[slideIndex]
        val ext = extension.lowercase().removePrefix(".")
        val media = pkg.uniqueName("ppt/media/media_${System.currentTimeMillis()}.$ext")
        pkg.putBytes(media, bytes)
        pkg.ensureDefault(ext, mediaContentType(ext, video))
        val posterPart = pkg.uniqueName("ppt/media/poster_${System.currentTimeMillis()}.png")
        pkg.putBytes(posterPart, poster)
        pkg.ensureDefault("png", "image/png")
        val rels = pkg.rels(part)
        val ridLink = rels.addToPart(if (video) REL_VIDEO else REL_AUDIO, media)
        val ridMedia = rels.addToPart(REL_MEDIA, media)
        val ridPoster = rels.addToPart(com.docufusion.core.docx.RelType.IMAGE, posterPart)
        val root = pkg.xml(part).documentElement
        val id = nextShapeId(root)
        val (cx, cy) = if (video) {
            val maxW = widthEmu * 7 / 10; val maxH = heightEmu * 7 / 10
            var w = posterW.coerceAtLeast(1).toLong() * 9525L; var h = posterH.coerceAtLeast(1).toLong() * 9525L
            val k = minOf(maxW.toDouble() / w, maxH.toDouble() / h)
            w = (w * k).toLong(); h = (h * k).toLong(); w to h
        } else 609600L to 609600L
        val x = if (video) (widthEmu - cx) / 2 else widthEmu - cx - 457200L
        val y = if (video) (heightEmu - cy) / 2 else heightEmu - cy - 457200L
        val name = fileName.replace("&", "").replace("<", "").replace(">", "").replace("\"", "").take(60).ifBlank { if (video) "Vídeo" else "Audio" }
        val xml = """<p:pic xmlns:a="$A" xmlns:p="$PML" xmlns:r="${Ns.R}"><p:nvPicPr><p:cNvPr id="$id" name="$name"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr>""" +
            """<p:nvPr><a:${if (video) "videoFile" else "audioFile"} r:link="$ridLink"/><p:extLst><p:ext uri="{DAA4B4D4-6D2D-4B10-9C6B-6CDC69B2C7E0}"><p14:media xmlns:p14="$P14" r:embed="$ridMedia"/></p:ext></p:extLst></p:nvPr></p:nvPicPr>""" +
            """<p:blipFill><a:blip r:embed="$ridPoster"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>""" +
            """<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>"""
        spTree(slideIndex).appendChild(root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true))
        writeTiming(slideIndex, readAnimations(root))
        modified = true
        return id.toString()
    }

    // ------------------------------------------------------------------ animaciones

    fun animations(slideIndex: Int): List<Animation> = readAnimations(pkg.xml(slideParts[slideIndex]).documentElement)

    /** Lee la secuencia principal de animaciones (en orden de reproducción). */
    private fun readAnimations(root: Element): List<Animation> {
        val main = root.descendants(PML, "cTn").firstOrNull { it.getAttribute("nodeType") == "mainSeq" } ?: return emptyList()
        val out = ArrayList<Animation>()
        val effects = main.descendants(PML, "cTn").filter { it.hasAttribute("presetClass") }
        for (cTn in effects) {
            if (cTn.getAttribute("presetClass") == "mediacall") continue
            val spid = cTn.descendants(PML, "spTgt").firstOrNull()?.getAttribute("spid") ?: continue
            val trigger = when (cTn.getAttribute("nodeType")) {
                "withEffect" -> AnimTrigger.WITH_PREVIOUS; "afterEffect" -> AnimTrigger.AFTER_PREVIOUS; else -> AnimTrigger.ON_CLICK
            }
            val effect = AnimEffect.of(cTn.getAttribute("presetClass"), cTn.getAttribute("presetID").toIntOrNull() ?: -1)
            val dur = cTn.descendants(PML, "cTn").mapNotNull { c ->
                c.getAttribute("dur").toIntOrNull()?.let { if (c.getAttribute("autoRev") == "1" || c.getAttribute("autoRev") == "true") it * 2 else it }
            }.filter { it > 1 }.maxOrNull() ?: 500
            val delay = cTn.childElements().firstOrNull { it.localName == "stCondLst" }?.childElements()?.firstOrNull()
                ?.getAttribute("delay")?.toIntOrNull() ?: 0
            out += Animation(spid, effect, trigger, dur, delay, raw = if (effect == null) cTn.parentNode as Element else null)
        }
        return out
    }

    /** Sustituye las animaciones de la diapositiva por [list] (en orden). */
    fun setAnimations(slideIndex: Int, list: List<Animation>) {
        writeTiming(slideIndex, list)
        modified = true
    }

    private fun tgt(spid: String) = """<p:tgtEl><p:spTgt spid="$spid"/></p:tgtEl>"""

    private fun setVis(spid: String, visible: Boolean, delay: Int = 0) =
        """<p:set><p:cBhvr><p:cTn id="0" dur="1" fill="hold"><p:stCondLst><p:cond delay="$delay"/></p:stCondLst></p:cTn>${tgt(spid)}<p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr><p:to><p:strVal val="${if (visible) "visible" else "hidden"}"/></p:to></p:set>"""

    private fun animProp(spid: String, attr: String, from: String, to: String, dur: Int) =
        """<p:anim calcmode="lin" valueType="num"><p:cBhvr additive="base"><p:cTn id="0" dur="$dur" fill="hold"/>${tgt(spid)}<p:attrNameLst><p:attrName>$attr</p:attrName></p:attrNameLst></p:cBhvr><p:tavLst><p:tav tm="0"><p:val><p:strVal val="$from"/></p:val></p:tav><p:tav tm="100000"><p:val><p:strVal val="$to"/></p:val></p:tav></p:tavLst></p:anim>"""

    private fun animEffect(spid: String, inOut: String, filter: String, dur: Int) =
        """<p:animEffect transition="$inOut" filter="$filter"><p:cBhvr><p:cTn id="0" dur="$dur"/>${tgt(spid)}</p:cBhvr></p:animEffect>"""

    private fun behaviors(a: Animation): String {
        val s = a.shapeId; val d = a.durationMs.coerceIn(100, 20000)
        return when (a.effect!!) {
            AnimEffect.APPEAR -> setVis(s, true)
            AnimEffect.FADE -> setVis(s, true) + animEffect(s, "in", "fade", d)
            AnimEffect.FLY_IN -> setVis(s, true) + animProp(s, "ppt_x", "#ppt_x", "#ppt_x", d) + animProp(s, "ppt_y", "1+#ppt_h/2", "#ppt_y", d)
            AnimEffect.ZOOM -> setVis(s, true) + animProp(s, "ppt_w", "0", "#ppt_w", d) + animProp(s, "ppt_h", "0", "#ppt_h", d) + animEffect(s, "in", "fade", d)
            AnimEffect.WIPE -> setVis(s, true) + animEffect(s, "in", "wipe(up)", d)
            AnimEffect.SPLIT -> setVis(s, true) + animEffect(s, "in", "barn(inVertical)", d)
            AnimEffect.PULSE -> """<p:animScale><p:cBhvr><p:cTn id="0" dur="${d / 2}" autoRev="1" fill="hold"/>${tgt(s)}</p:cBhvr><p:by x="110000" y="110000"/></p:animScale>"""
            AnimEffect.GROW -> """<p:animScale><p:cBhvr><p:cTn id="0" dur="${d / 2}" autoRev="1" fill="hold"/>${tgt(s)}</p:cBhvr><p:by x="150000" y="150000"/></p:animScale>"""
            AnimEffect.SPIN -> """<p:animRot by="21600000"><p:cBhvr><p:cTn id="0" dur="$d" fill="hold"/>${tgt(s)}<p:attrNameLst><p:attrName>r</p:attrName></p:attrNameLst></p:cBhvr></p:animRot>"""
            AnimEffect.FADE_OUT -> animEffect(s, "out", "fade", d) + setVis(s, false, d - 1)
            AnimEffect.FLY_OUT -> animProp(s, "ppt_x", "#ppt_x", "#ppt_x", d) + animProp(s, "ppt_y", "#ppt_y", "1+#ppt_h/2", d) + setVis(s, false, d - 1)
            AnimEffect.DISAPPEAR -> setVis(s, false)
        }
    }

    private fun mediaNodes(root: Element, part: String): String {
        val sb = StringBuilder()
        for (pic in root.descendants(PML, "spTree").firstOrNull()?.childElements()?.filter { it.localName == "pic" }.orEmpty()) {
            val (_, video) = mediaOf(pic, part) ?: continue
            val id = pic.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id") ?: continue
            // Tocar el vídeo/audio en la presentación lo reproduce o lo pausa
            sb.append("""<p:seq concurrent="1" nextAc="seek"><p:cTn id="0" restart="whenNotActive" fill="hold" evtFilter="cancelBubble" nodeType="interactiveSeq"><p:stCondLst><p:cond evt="onClick" delay="0">${tgt(id)}</p:cond></p:stCondLst><p:endSync evt="end" delay="0"><p:rtn val="all"/></p:endSync><p:childTnLst><p:par><p:cTn id="0" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst><p:par><p:cTn id="0" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst><p:par><p:cTn id="0" presetID="2" presetClass="mediacall" presetSubtype="0" fill="hold" nodeType="clickEffect"><p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst><p:cmd type="call" cmd="togglePause"><p:cBhvr><p:cTn id="0" dur="1" fill="hold"/>${tgt(id)}</p:cBhvr></p:cmd></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn><p:nextCondLst><p:cond evt="onNext" delay="0">${tgt(id)}</p:cond></p:nextCondLst></p:seq>""")
            val tag = if (video) "video" else "audio"
            sb.append("""<p:$tag><p:cMediaNode vol="80000"><p:cTn id="0" fill="hold" display="0"><p:stCondLst><p:cond delay="indefinite"/></p:stCondLst></p:cTn>${tgt(id)}</p:cMediaNode></p:$tag>""")
        }
        return sb.toString()
    }

    /** Escribe <p:timing> completo: secuencia principal de animaciones y vídeos/audios. */
    private fun writeTiming(slideIndex: Int, anims: List<Animation>) {
        val part = slideParts[slideIndex]
        val root = pkg.xml(part).documentElement
        val doc = root.ownerDocument
        // Solo animaciones de formas que existen
        val ids = root.descendants(PML, "cNvPr").map { it.getAttribute("id") }.toSet()
        val list = anims.filter { it.shapeId in ids }
        val textShapes = root.descendants(PML, "sp").filter { sp -> sp.childElements().any { it.localName == "txBody" } }
            .mapNotNull { it.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id") }.toSet()

        // Agrupa: cada "Al hacer clic" abre un grupo; dentro, "Después de la anterior" abre un tramo nuevo.
        class Step(val delay: Int, val items: MutableList<Pair<Animation, String>>)
        val raws = ArrayList<Element>()
        val groups = ArrayList<MutableList<Step>>()
        val grp = HashMap<String, Int>()
        val bld = ArrayList<Pair<String, Int>>()
        for (a in list) {
            val nodeType = when (a.trigger) { AnimTrigger.ON_CLICK -> "clickEffect"; AnimTrigger.WITH_PREVIOUS -> "withEffect"; AnimTrigger.AFTER_PREVIOUS -> "afterEffect" }
            val g = grp.getOrDefault(a.shapeId, 0).also { grp[a.shapeId] = it + 1 }
            if (a.shapeId in textShapes && a.effect != null) bld += a.shapeId to g
            val effectXml = if (a.effect != null) {
                val e = a.effect
                """<p:par><p:cTn id="0" presetID="${e.presetId}" presetClass="${e.cls}" presetSubtype="${e.subtype}" fill="hold" grpId="$g" nodeType="$nodeType"><p:stCondLst><p:cond delay="${a.delayMs}"/></p:stCondLst><p:childTnLst>${behaviors(a)}</p:childTnLst></p:cTn></p:par>"""
            } else {
                // Efecto que la app no conoce: se deja un hueco y luego se pone el original tal cual
                val r = (a.raw?.cloneNode(true) as? Element) ?: continue
                r.descendants(PML, "cTn").firstOrNull()?.let { it.setAttribute("nodeType", nodeType); it.removeAttribute("grpId") }
                raws += r
                """<p:par><p:cTn id="0" nodeType="clickEffect" presetClass="__raw${raws.size - 1}"/></p:par>"""
            }
            when {
                a.trigger == AnimTrigger.ON_CLICK || groups.isEmpty() -> groups += mutableListOf(Step(0, mutableListOf(a to effectXml)))
                a.trigger == AnimTrigger.WITH_PREVIOUS -> groups.last().last().items += a to effectXml
                else -> {
                    val last = groups.last().last()
                    val end = last.delay + last.items.maxOf { it.first.delayMs + it.first.durationMs }
                    groups.last() += Step(end, mutableListOf(a to effectXml))
                }
            }
        }
        val sb = StringBuilder()
        sb.append("""<p:timing xmlns:p="$PML" xmlns:a="$A" xmlns:r="${Ns.R}"><p:tnLst><p:par><p:cTn id="0" dur="indefinite" restart="never" nodeType="tmRoot"><p:childTnLst>""")
        if (groups.isNotEmpty()) {
            sb.append("""<p:seq concurrent="1" nextAc="seek"><p:cTn id="0" dur="indefinite" nodeType="mainSeq"><p:childTnLst>""")
            groups.forEachIndexed { gi, steps ->
                val auto = gi == 0 && list.first().trigger != AnimTrigger.ON_CLICK
                sb.append("""<p:par><p:cTn id="0" fill="hold"><p:stCondLst><p:cond delay="indefinite"/>""")
                if (auto) sb.append("""<p:cond evt="onBegin" delay="0"><p:tn val="2"/></p:cond>""")
                sb.append("</p:stCondLst><p:childTnLst>")
                for (st in steps) {
                    sb.append("""<p:par><p:cTn id="0" fill="hold"><p:stCondLst><p:cond delay="${st.delay}"/></p:stCondLst><p:childTnLst>""")
                    st.items.forEach { sb.append(it.second) }
                    sb.append("</p:childTnLst></p:cTn></p:par>")
                }
                sb.append("</p:childTnLst></p:cTn></p:par>")
            }
            sb.append("""</p:childTnLst></p:cTn><p:prevCondLst><p:cond evt="onPrev" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:prevCondLst><p:nextCondLst><p:cond evt="onNext" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:nextCondLst></p:seq>""")
        }
        val media = mediaNodes(root, part)
        sb.append(media)
        sb.append("</p:childTnLst></p:cTn></p:par></p:tnLst>")
        if (bld.isNotEmpty()) {
            sb.append("<p:bldLst>")
            bld.distinct().forEach { (id, g) -> sb.append("""<p:bldP spid="$id" grpId="$g" animBg="1"/>""") }
            sb.append("</p:bldLst>")
        }
        sb.append("</p:timing>")

        root.childElements().filter { it.localName == "timing" }.forEach { root.removeChild(it) }
        if (groups.isEmpty() && media.isEmpty()) return
        val timing = doc.importNode(com.docufusion.core.docx.Xml.parse(sb.toString().toByteArray()).documentElement, true) as Element
        for (ph in timing.descendants(PML, "cTn").filter { it.getAttribute("presetClass").startsWith("__raw") }) {
            val r = raws[ph.getAttribute("presetClass").removePrefix("__raw").toInt()]
            val par = ph.parentNode as Element
            par.parentNode.replaceChild(r, par)
        }
        // Numera los nodos de tiempo (tmRoot = 1, mainSeq = 2, …)
        var n = 1
        for (c in listOf(timing) + timing.descendants(PML, "cTn")) if (c.localName == "cTn") c.setAttribute("id", (n++).toString())
        // El <p:tn val="2"/> del arranque automático apunta a la secuencia principal
        timing.descendants(PML, "tn").forEach { tn ->
            timing.descendants(PML, "cTn").firstOrNull { it.getAttribute("nodeType") == "mainSeq" }?.getAttribute("id")?.let { tn.setAttribute("val", it) }
        }
        // Orden del esquema: cSld, clrMapOvr, transition, timing, extLst
        val anchor = root.childElements().firstOrNull { it.localName == "extLst" }
        if (anchor != null) root.insertBefore(timing, anchor) else root.appendChild(timing)
    }

    // ------------------------------------------------------------------ imágenes, WordArt, posición y tamaño

    private fun spTree(slideIndex: Int): Element =
        pkg.xml(slideParts[slideIndex]).documentElement.descendants(PML, "spTree").first()

    private fun nextShapeId(root: Element): Int =
        (root.descendants(PML, "cNvPr").mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 1) + 1

    /** Forma o imagen de primer nivel con ese id. */
    private fun shapeById(slideIndex: Int, shapeId: String): Element? =
        spTree(slideIndex).childElements().firstOrNull { e ->
            (e.localName == "sp" || e.localName == "pic" || e.localName == "graphicFrame" || e.localName == "cxnSp") &&
                e.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id") == shapeId
        }

    /** Inserta una imagen centrada (como mucho el 60 % de la diapositiva) y devuelve su id. */
    fun addPicture(slideIndex: Int, bytes: ByteArray, extension: String, widthPx: Int, heightPx: Int): String {
        val ext = extension.lowercase().removePrefix(".").let { if (it == "jpeg") "jpg" else it }
        val media = pkg.uniqueName("ppt/media/imagen_${System.currentTimeMillis()}.$ext")
        pkg.putBytes(media, bytes)
        pkg.ensureDefault(ext, com.docufusion.core.docx.ContentTypes.forImageExtension(ext))
        val rid = pkg.rels(slideParts[slideIndex]).addToPart(com.docufusion.core.docx.RelType.IMAGE, media)
        val maxW = widthEmu * 6 / 10; val maxH = heightEmu * 6 / 10
        var cx = widthPx.coerceAtLeast(1).toLong() * 9525L; var cy = heightPx.coerceAtLeast(1).toLong() * 9525L
        val k = minOf(maxW.toDouble() / cx, maxH.toDouble() / cy, 1.0)
        cx = (cx * k).toLong(); cy = (cy * k).toLong()
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val id = nextShapeId(root)
        val xml = """<p:pic xmlns:a="$A" xmlns:p="$PML" xmlns:r="${Ns.R}"><p:nvPicPr><p:cNvPr id="$id" name="Imagen $id"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>""" +
            """<p:blipFill><a:blip r:embed="$rid"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>""" +
            """<p:spPr><a:xfrm><a:off x="${(widthEmu - cx) / 2}" y="${(heightEmu - cy) / 2}"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>"""
        val pic = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true) as Element
        spTree(slideIndex).appendChild(pic)
        modified = true
        return id.toString()
    }

    /** Posición y tamaño de un objeto, en fracciones de la diapositiva. */
    fun setFrame(slideIndex: Int, shapeId: String, f: Frac) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val xfrm: Element = if (sh.localName == "graphicFrame") {
            sh.childElements().firstOrNull { it.localName == "xfrm" } ?: return
        } else {
            val spPr = sh.childElements().firstOrNull { it.localName == "spPr" } ?: return
            spPr.childElements().firstOrNull { it.localName == "xfrm" } ?: run {
                val x = sh.ownerDocument.createElementNS(A, "a:xfrm")
                spPr.insertBefore(x, spPr.firstChild); x
            }
        }
        fun child(local: String): Element = xfrm.childElements().firstOrNull { it.localName == local }
            ?: sh.ownerDocument.createElementNS(A, "a:$local").also {
                if (local == "off") xfrm.insertBefore(it, xfrm.firstChild) else xfrm.appendChild(it)
            }
        val off = child("off"); val ext = child("ext")
        off.setAttribute("x", (f.x * widthEmu).toLong().toString()); off.setAttribute("y", (f.y * heightEmu).toLong().toString())
        ext.setAttribute("cx", (f.w * widthEmu).toLong().coerceAtLeast(12700).toString())
        ext.setAttribute("cy", (f.h * heightEmu).toLong().coerceAtLeast(12700).toString())
        // Un cuadro que se ajusta solo al texto volvería a su alto: se respeta el tamaño elegido
        sh.descendants(A, "spAutoFit").forEach { it.parentNode.removeChild(it) }
        modified = true
    }

    fun deleteShape(slideIndex: Int, shapeId: String) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val anims = animations(slideIndex).filter { it.shapeId != shapeId }
        sh.parentNode.removeChild(sh)
        writeTiming(slideIndex, anims)
        modified = true
    }

    private fun wordArtRun(line: String, style: WordArtStyle, sizePt: Float): String {
        val fill = if (style.fill2 != null)
            """<a:gradFill><a:gsLst><a:gs pos="0"><a:srgbClr val="${style.fill}"/></a:gs><a:gs pos="100000"><a:srgbClr val="${style.fill2}"/></a:gs></a:gsLst><a:lin ang="5400000" scaled="0"/></a:gradFill>"""
        else """<a:solidFill><a:srgbClr val="${style.fill}"/></a:solidFill>"""
        val ln = if (style.outline != null) """<a:ln w="${(style.outlineWidthPt * 12700).toInt()}"><a:solidFill><a:srgbClr val="${style.outline}"/></a:solidFill></a:ln>""" else ""
        val fx = if (style.shadow) """<a:effectLst><a:outerShdw blurRad="38100" dist="38100" dir="2700000" algn="tl" rotWithShape="0"><a:srgbClr val="000000"><a:alpha val="45000"/></a:srgbClr></a:outerShdw></a:effectLst>""" else ""
        val t = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<a:p><a:pPr algn="ctr"/><a:r><a:rPr lang="es-ES" sz="${(sizePt * 100).toInt()}" b="1" dirty="0">$ln$fill$fx<a:latin typeface="${WordArtStyle.FONT}"/><a:cs typeface="${WordArtStyle.FONT}"/></a:rPr><a:t>$t</a:t></a:r></a:p>"""
    }

    /** Añade un WordArt centrado y devuelve su id. */
    fun addWordArt(slideIndex: Int, text: String, style: WordArtStyle, sizePt: Float = 54f): String {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val id = nextShapeId(root)
        val lines = text.split('\n')
        val cx = minOf(widthEmu * 9 / 10, ((lines.maxOf { it.length }.coerceAtLeast(1) * sizePt * 0.78f + 14f) * 12700f).toLong())
        val cy = ((lines.size * sizePt * 1.3f + 10f) * 12700f).toLong()
        val xml = """<p:sp xmlns:a="$A" xmlns:p="$PML"><p:nvSpPr><p:cNvPr id="$id" name="ArteLetra $id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>""" +
            """<p:spPr><a:xfrm><a:off x="${(widthEmu - cx) / 2}" y="${(heightEmu - cy) / 2}"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>""" +
            """<p:txBody><a:bodyPr wrap="none" rtlCol="0"><a:spAutoFit/></a:bodyPr><a:lstStyle/>""" +
            lines.joinToString("") { wordArtRun(it, style, sizePt) } + """</p:txBody></p:sp>"""
        val sp = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true) as Element
        spTree(slideIndex).appendChild(sp)
        modified = true
        return id.toString()
    }

    /** Cambia texto, estilo y tamaño de un WordArt manteniendo su posición. */
    fun setWordArt(slideIndex: Int, shapeId: String, text: String, style: WordArtStyle, sizePt: Float) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val txBody = sh.childElements().firstOrNull { it.localName == "txBody" } ?: return
        txBody.childElements().filter { it.localName == "p" }.forEach { txBody.removeChild(it) }
        val wrapper = com.docufusion.core.docx.Xml.parse(("""<p:txBody xmlns:a="$A" xmlns:p="$PML">""" +
            text.split('\n').joinToString("") { wordArtRun(it, style, sizePt) } + "</p:txBody>").toByteArray()).documentElement
        for (p in wrapper.childElements()) txBody.appendChild(sh.ownerDocument.importNode(p, true))
        // El cuadro vuelve a ajustarse al texto nuevo
        val bodyPr = txBody.childElements().firstOrNull { it.localName == "bodyPr" }
        if (bodyPr != null && bodyPr.childElements().none { it.localName == "spAutoFit" }) {
            bodyPr.childElements().filter { it.localName == "normAutofit" || it.localName == "noAutofit" }.forEach { bodyPr.removeChild(it) }
            bodyPr.appendChild(sh.ownerDocument.createElementNS(A, "a:spAutoFit"))
        }
        val lines = text.split('\n')
        val xfrm = sh.descendants(A, "xfrm").firstOrNull()
        val off = xfrm?.childElements()?.firstOrNull { it.localName == "off" }
        val ext = xfrm?.childElements()?.firstOrNull { it.localName == "ext" }
        if (off != null && ext != null) {
            val oldCx = ext.getAttribute("cx").toLongOrNull() ?: 0L
            val cx = minOf(widthEmu, ((lines.maxOf { it.length }.coerceAtLeast(1) * sizePt * 0.78f + 14f) * 12700f).toLong())
            val cy = ((lines.size * sizePt * 1.3f + 10f) * 12700f).toLong()
            val x = (off.getAttribute("x").toLongOrNull() ?: 0L) + (oldCx - cx) / 2      // mantiene el centro
            off.setAttribute("x", x.coerceAtLeast(0).toString())
            ext.setAttribute("cx", cx.toString()); ext.setAttribute("cy", cy.toString())
        }
        modified = true
    }

    /** Cambia el tamaño de las diapositivas (para presentaciones convertidas de otros formatos). */
    fun setSlideSize(cx: Long, cy: Long) {
        val size = pkg.xml(main).documentElement.descendants(PML, "sldSz").firstOrNull() ?: return
        size.setAttribute("cx", cx.toString()); size.setAttribute("cy", cy.toString()); size.removeAttribute("type")
        widthEmu = cx; heightEmu = cy
        modified = true
    }

    /** Cuadro de texto con párrafos con formato (negrita, tamaño, color, alineación, viñetas). Devuelve su id. */
    fun addRichText(slideIndex: Int, f: Frac, paras: List<com.docufusion.core.convert.RPara>, fillHex: String? = null): String {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val id = nextShapeId(root)
        fun e(t: String) = com.docufusion.core.convert.esc(t)
        val sb = StringBuilder()
        sb.append("""<p:sp xmlns:a="$A" xmlns:p="$PML"><p:nvSpPr><p:cNvPr id="$id" name="Texto $id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>""")
        sb.append("""<p:spPr><a:xfrm><a:off x="${(f.x * widthEmu).toLong()}" y="${(f.y * heightEmu).toLong()}"/><a:ext cx="${(f.w * widthEmu).toLong().coerceAtLeast(12700)}" cy="${(f.h * heightEmu).toLong().coerceAtLeast(12700)}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom>""")
        sb.append(if (fillHex != null) """<a:solidFill><a:srgbClr val="$fillHex"/></a:solidFill>""" else "<a:noFill/>")
        sb.append("""</p:spPr><p:txBody><a:bodyPr wrap="square" rtlCol="0"><a:normAutofit/></a:bodyPr><a:lstStyle/>""")
        for (p in paras.ifEmpty { listOf(com.docufusion.core.convert.RPara(emptyList())) }) {
            val algn = when (p.align) { "center" -> "ctr"; "right" -> "r"; "both" -> "just"; else -> null }
            val bullet = when (p.list) { null -> ""; '1' -> """<a:buFont typeface="+mj-lt"/><a:buAutoNum type="arabicPeriod"/>"""; else -> """<a:buFont typeface="Arial"/><a:buChar char="•"/>""" }
            val indent = if (p.list != null) """ marL="${342900 + p.level * 457200}" indent="-342900"""" else if (p.level > 0) """ lvl="${p.level.coerceAtMost(8)}"""" else ""
            sb.append("<a:p>")
            if (algn != null || bullet.isNotEmpty() || indent.isNotEmpty()) sb.append("<a:pPr${indent}${algn?.let { " algn=\"$it\"" } ?: ""}>$bullet</a:pPr>")
            for (r in p.runs.filter { it.text.isNotEmpty() }) {
                for ((k, piece) in r.text.split('\n').withIndex()) {
                    if (k > 0) sb.append("<a:br/>")
                    if (piece.isEmpty()) continue
                    sb.append("""<a:r><a:rPr lang="es-ES"""")
                    r.sizePt?.let { sb.append(""" sz="${(it * 100).toInt().coerceIn(100, 400000)}"""") }
                    if (r.bold) sb.append(""" b="1""""); if (r.italic) sb.append(""" i="1"""")
                    if (r.underline) sb.append(""" u="sng""""); if (r.strike) sb.append(""" strike="sngStrike"""")
                    sb.append(""" dirty="0">""")
                    r.color?.let { sb.append("""<a:solidFill><a:srgbClr val="$it"/></a:solidFill>""") }
                    r.font?.let { sb.append("""<a:latin typeface="${e(it)}"/>""") }
                    sb.append("""</a:rPr><a:t>${e(piece)}</a:t></a:r>""")
                }
            }
            sb.append("</a:p>")
        }
        sb.append("</p:txBody></p:sp>")
        val sp = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(sb.toString().toByteArray()).documentElement, true) as Element
        spTree(slideIndex).appendChild(sp)
        modified = true
        return id.toString()
    }

    /** Color de fondo sólido de una diapositiva (null = el del diseño). */
    fun setBackground(slideIndex: Int, hex: String?) {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val cSld = root.descendants(PML, "cSld").first()
        cSld.childElements().filter { it.localName == "bg" }.forEach { cSld.removeChild(it) }
        if (hex != null) {
            val xml = """<p:bg xmlns:a="$A" xmlns:p="$PML"><p:bgPr><a:solidFill><a:srgbClr val="${hex.uppercase()}"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>"""
            val bg = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true)
            cSld.insertBefore(bg, cSld.firstChild)
        }
        modified = true
    }

    fun save(out: OutputStream) { pkg.save(out); modified = false }

    override fun close() = pkg.close()
}

private val PRESET = mapOf("black" to "000000", "white" to "FFFFFF", "red" to "FF0000", "blue" to "0000FF", "green" to "008000",
    "yellow" to "FFFF00", "gray" to "808080", "orange" to "FFA500")
