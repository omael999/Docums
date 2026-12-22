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

/** Trozo de texto. [argb]: color con transparencia (manda sobre [colorHex]); [font]: tipo de letra ya resuelto del tema. */
data class PRun(val text: String, val sizePt: Float, val bold: Boolean, val italic: Boolean, val underline: Boolean, val colorHex: String?,
                val font: String? = null, val argb: Int? = null, val strike: Boolean = false, val baseline: Int = 0)
/** Párrafo: sangrías y espacios en puntos; [lineSpacing] múltiplo (1 = sencillo) o [lineExactPt]. */
data class PPara(val runs: List<PRun>, val align: String, val bullet: String?, val level: Int,
                 val marLPt: Float? = null, val indentPt: Float? = null, val spcBefPt: Float? = null, val spcAftPt: Float? = null,
                 val lineSpacing: Float? = null, val lineExactPt: Float? = null, val bulletArgb: Int? = null, val bulletFont: String? = null)

/** Celda de una tabla de PowerPoint con su relleno y su letra. */
data class PCell(val text: String, val fill: Int?, val color: Int?, val bold: Boolean, val sizePt: Float, val align: String, val span: Int = 1, val merged: Boolean = false)

sealed class SlideItem(val frame: Frac) {
    /** Gráfico (con los valores guardados en el archivo). */
    class Chart(frame: Frac, val info: ChartInfo, val shapeId: String? = null) : SlideItem(frame)
    class Text(frame: Frac, val paragraphs: List<PPara>, val fillHex: String?, val lineHex: String?, val anchor: String,
               val shapeId: String?, val hint: String? = null, val wordArt: WordArtInfo? = null,
               val look: ShapeLook = ShapeLook()) : SlideItem(frame) {
        val plainText: String get() = paragraphs.joinToString("\n") { p -> p.runs.joinToString("") { it.text } }
        /** Texto para editar: un párrafo por línea; los saltos de línea dentro de un párrafo son \u000B (como en PowerPoint). */
        val editText: String get() = paragraphs.joinToString("\n") { p -> p.runs.joinToString("") { if (it.text == "\n") "\u000B" else it.text } }
    }
    class Picture(frame: Frac, val part: String, val shapeId: String? = null, val look: ShapeLook = ShapeLook(), val crop: FloatArray? = null,
                  /** 1 = opaca. */ val alpha: Float = 1f) : SlideItem(frame)
    /** Vídeo o audio incrustado: [poster] es la imagen que se ve, [media] el archivo. */
    class Media(frame: Frac, val poster: String?, val media: String, val video: Boolean, val shapeId: String?) : SlideItem(frame)
    class Table(frame: Frac, val rows: List<List<String>>, val cells: List<List<PCell>>? = null, val colWidths: List<Float>? = null,
                val shapeId: String? = null) : SlideItem(frame)
    class Placeholder(frame: Frac, val label: String) : SlideItem(frame)
}

class Slide(val index: Int, val items: List<SlideItem>, val backgroundHex: String?, val notes: String, val transition: Transition? = null,
            val animations: List<Animation> = emptyList(), val background: PFill? = null, val hidden: Boolean = false)

/** Cambios de formato del texto de una forma; lo que es null no se toca. */
data class TextFormat(
    val bold: Boolean? = null, val italic: Boolean? = null, val underline: Boolean? = null, val strike: Boolean? = null,
    val sizePt: Float? = null, val colorHex: String? = null, val font: String? = null,
    /** l, ctr, r, just */
    val align: String? = null,
    val bullets: BulletKind? = null,
    /** Cambia el tamaño en pasos (+1 agrandar, -1 reducir). */
    val grow: Int? = null,
)

enum class BulletKind(val label: String) { NONE("Sin viñetas"), BULLET("Viñetas"), NUMBER("Numeración") }

/** Formas de Insertar > Formas. */
enum class ShapeKind(val label: String, val prst: String) {
    RECT("Rectángulo", "rect"), ROUND_RECT("Rectángulo redondeado", "roundRect"), ELLIPSE("Elipse", "ellipse"),
    TRIANGLE("Triángulo", "triangle"), DIAMOND("Rombo", "diamond"), PENTAGON("Pentágono", "pentagon"), HEXAGON("Hexágono", "hexagon"),
    RIGHT_ARROW("Flecha derecha", "rightArrow"), LEFT_ARROW("Flecha izquierda", "leftArrow"), UP_ARROW("Flecha arriba", "upArrow"),
    DOWN_ARROW("Flecha abajo", "downArrow"), CHEVRON("Cheurón", "chevron"), HOME_PLATE("Pentágono (flecha)", "homePlate"),
    STAR5("Estrella", "star5"), PLUS("Más", "plus"), CALLOUT("Bocadillo", "wedgeRoundRectCallout"), LINE("Línea", "line"),
    ARROW("Flecha de línea", "straightConnector1"), DOUBLE_ARROW("Flecha doble de línea", "straightConnector1"),
    LEFT_RIGHT_ARROW("Flecha en ambos sentidos", "leftRightArrow"), CALLOUT_OVAL("Bocadillo ovalado", "wedgeEllipseCallout"), CLOUD("Nube", "cloud"),
    HEART("Corazón", "heart"), LIGHTNING("Rayo", "lightningBolt"), SUN("Sol", "sun"), MOON("Luna", "moon"),
    STAR4("Estrella de 4 puntas", "star4"), STAR8("Estrella de 8 puntas", "star8"), RT_TRIANGLE("Triángulo rectángulo", "rtTriangle"),
    PARALLELOGRAM("Paralelogramo", "parallelogram"), TRAPEZOID("Trapecio", "trapezoid"), OCTAGON("Octágono", "octagon"),
    DONUT("Anillo", "donut"), FRAME("Marco", "frame"), CAN("Cilindro", "can"), FOLDED("Hoja doblada", "foldedCorner"),
    FLOW_PROCESS("Diagrama: proceso", "flowChartProcess"), FLOW_DECISION("Diagrama: decisión", "flowChartDecision"),
    FLOW_START("Diagrama: inicio o fin", "flowChartTerminator"), FLOW_DATA("Diagrama: datos", "flowChartInputOutput"),
    FLOW_DOC("Diagrama: documento", "flowChartDocument"),
}

/** Temas de Diseño: colores (dk1, lt1, dk2, lt2, accent1..6) y letras (títulos, texto). */
enum class ThemePreset(val label: String, val colors: List<String>, val major: String, val minor: String) {
    OFFICE("Office", listOf("000000", "FFFFFF", "44546A", "E7E6E6", "4472C4", "ED7D31", "A5A5A5", "FFC000", "5B9BD5", "70AD47"), "Calibri Light", "Calibri"),
    AZUL("Azul", listOf("17406D", "FFFFFF", "0F6FC6", "DBEFF9", "0F6FC6", "009DD9", "0BD0D9", "10CF9B", "7CCA62", "A5C249"), "Calibri", "Calibri"),
    VERDE("Verde", listOf("1E3A1E", "FFFFFF", "455F51", "E3DED1", "549E39", "8AB833", "C0CF3A", "029676", "4AB5C4", "0989B1"), "Georgia", "Calibri"),
    NARANJA("Naranja", listOf("3B2A1E", "FFFFFF", "637052", "CCDDEA", "E48312", "BD582C", "865640", "9B8357", "C2BC80", "94A088"), "Gill Sans MT", "Gill Sans MT"),
    VIOLETA("Violeta", listOf("2E1A47", "FFFFFF", "373545", "DCD8DC", "AD84C6", "8784C7", "5D739A", "6997AF", "84ACB6", "6F8183"), "Century Gothic", "Century Gothic"),
    ROJO("Rojo", listOf("3A1E1E", "FFFFFF", "323232", "E3DED1", "C00000", "E46C0A", "FFC000", "7F7F7F", "1F497D", "4BACC6"), "Times New Roman", "Arial"),
    OSCURO("Oscuro", listOf("FFFFFF", "1E2229", "E7E6E6", "2B313A", "4FC3F7", "FFB74D", "81C784", "E57373", "BA68C8", "FFD54F"), "Segoe UI Light", "Segoe UI"),
    GRIS("Gris", listOf("000000", "FFFFFF", "262626", "EDEDED", "595959", "A5A5A5", "7F7F7F", "3F3F3F", "BFBFBF", "D9D9D9"), "Arial", "Arial"),
}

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
class PptxDeck private constructor(internal val pkg: OoxmlPackage) : Closeable {
    private val main = pkg.mainDocumentPart()
    var slideParts: List<String>; private set
    var widthEmu: Long; private set
    var heightEmu: Long; private set
    val aspect: Float get() = widthEmu.toFloat() / heightEmu

    companion object {
        fun open(file: File) = PptxDeck(OoxmlPackage.open(file))
    }

    // ------------------------------------------------------------------ deshacer
    val history = com.docufusion.core.docx.History(pkg)
    fun undo(): Boolean = history.undo().also { if (it) reload() }
    fun redo(): Boolean = history.redo().also { if (it) reload() }
    fun reload() { readSize(); refreshSlides(); modified = true }
    private fun readSize() {
        val size = pkg.xml(main).documentElement.descendants(PML, "sldSz").firstOrNull()
        widthEmu = size?.getAttribute("cx")?.toLongOrNull() ?: 12192000L
        heightEmu = size?.getAttribute("cy")?.toLongOrNull() ?: 6858000L
    }

    init {
        val pres = pkg.xml(main).documentElement
        val size = pres.descendants(PML, "sldSz").firstOrNull()
        widthEmu = size?.getAttribute("cx")?.toLongOrNull() ?: 12192000L
        heightEmu = size?.getAttribute("cy")?.toLongOrNull() ?: 6858000L
        slideParts = emptyList()
        refreshSlides()
        // Algunos programas repiten el número de una forma en la misma diapositiva: se corrige para poder editarla bien
        for (part in slideParts) runCatching { fixDuplicateIds(part) }
    }

    private fun fixDuplicateIds(part: String) {
        val root = pkg.xml(part).documentElement
        val ids = root.descendants(PML, "cNvPr")
        val seen = HashSet<String>()
        var next = (ids.mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 1) + 1
        for (c in ids) {
            val id = c.getAttribute("id")
            if (!seen.add(id)) { c.setAttribute("id", next.toString()); seen.add(next.toString()); next++ }
        }
    }

    // ------------------------------------------------------------------ animaciones: limpieza quirúrgica

    /**
     * Quita de <p:timing> los efectos cuyo destino cumple [drop] (id de forma, párrafo o null), sin tocar el resto
     * de animaciones (así una forma borrada o un párrafo quitado no dejan referencias rotas, que PowerPoint repara).
     */
    internal fun pruneTiming(root: Element, drop: (String, Int?) -> Boolean) {
        val timing = root.childElements().firstOrNull { it.localName == "timing" } ?: return
        fun targets(e: Element) = e.descendants(PML, "spTgt").map { t ->
            t.getAttribute("spid") to t.descendants(PML, "pRg").firstOrNull()?.getAttribute("st")?.toIntOrNull()
        }
        fun hits(e: Element) = targets(e).any { (id, pr) -> drop(id, pr) }
        // Efectos (los que llevan presetClass), nodos de vídeo/audio y secuencias interactivas que dependen de la forma
        val effects = timing.descendants(PML, "par").filter { par ->
            par.childElements().firstOrNull { it.localName == "cTn" }?.hasAttribute("presetClass") == true && hits(par)
        }
        effects.forEach { it.parentNode?.removeChild(it) }
        timing.descendants(PML, "cMediaNode").filter { hits(it) }.forEach { n -> (n.parentNode as? Element)?.let { it.parentNode?.removeChild(it) } }
        timing.descendants(PML, "seq").filter { seq ->
            val cTn = seq.childElements().firstOrNull { it.localName == "cTn" }
            cTn?.getAttribute("nodeType") == "interactiveSeq" && cTn.childElements().firstOrNull { it.localName == "stCondLst" }?.let { hits(it) } == true
        }.forEach { it.parentNode?.removeChild(it) }
        // Contenedores que se han quedado vacíos
        var changed = true
        while (changed) {
            changed = false
            for (cTn in timing.descendants(PML, "cTn")) {
                val kids = cTn.childElements().firstOrNull { it.localName == "childTnLst" } ?: continue
                if (kids.childElements().isNotEmpty() || cTn.getAttribute("nodeType") == "tmRoot") continue
                val holder = cTn.parentNode as? Element ?: continue
                if (holder.localName == "par" || holder.localName == "seq") { holder.parentNode?.removeChild(holder); changed = true }
            }
        }
        val root2 = timing.descendants(PML, "cTn").firstOrNull { it.getAttribute("nodeType") == "tmRoot" }
        val left = root2?.childElements()?.firstOrNull { it.localName == "childTnLst" }?.childElements().orEmpty()
        if (root2 == null || left.isEmpty()) { timing.parentNode.removeChild(timing); return }
        // Lista de "builds": solo formas que siguen animadas
        val still = timing.descendants(PML, "spTgt").map { it.getAttribute("spid") }.toSet()
        timing.childElements().firstOrNull { it.localName == "bldLst" }?.let { bl ->
            bl.childElements().filter { it.getAttribute("spid") !in still }.forEach { bl.removeChild(it) }
            if (bl.childElements().isEmpty()) timing.removeChild(bl)
        }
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

    internal fun related(part: String, suffix: String): String? =
        pkg.rels(part).all().firstOrNull { !it.external && it.type.endsWith("/$suffix") }?.let { pkg.resolve(it.targetPart) }

    // ------------------------------------------------------------------ tema

    private inner class Ctx(val slidePart: String) {
        val layoutPart = related(slidePart, "slideLayout")
        val masterPart = layoutPart?.let { related(it, "slideMaster") }
        val layout = layoutPart?.let { pkg.xml(it).documentElement }
        val master = masterPart?.let { pkg.xml(it).documentElement }
        val theme = masterPart?.let { related(it, "theme") }?.let { pkg.xml(it).documentElement }
        val colors: Map<String, String> = theme?.let { t ->
            val m = HashMap<String, String>()
            t.descendants(A, "clrScheme").firstOrNull()?.childElements()?.forEach { c ->
                val v = c.childElements().firstOrNull()?.let {
                    if (it.localName == "sysClr") it.getAttribute("lastClr").ifEmpty { if (it.getAttribute("val") == "window") "FFFFFF" else "000000" }
                    else it.getAttribute("val")
                }
                if (v != null && v.length == 6) m[c.localName] = v
            }
            m
        } ?: emptyMap()
        /** Mapa de colores del patrón (tx1 → dk1 o lt1 en los temas oscuros), con el de la diapositiva o el diseño si lo cambian. */
        val clrMap: Map<String, String> = run {
            val m = HashMap<String, String>()
            master?.childElements()?.firstOrNull { it.localName == "clrMap" }?.let { cm ->
                for (i in 0 until cm.attributes.length) { val a = cm.attributes.item(i); m[a.nodeName] = a.nodeValue }
            }
            for (root in listOfNotNull(layout, pkg.xml(slidePart).documentElement)) {
                root.childElements().firstOrNull { it.localName == "clrMapOvr" }?.childElements()?.firstOrNull { it.localName == "overrideClrMapping" }?.let { o ->
                    for (i in 0 until o.attributes.length) { val a = o.attributes.item(i); m[a.nodeName] = a.nodeValue }
                }
            }
            m
        }
        private val fontScheme = theme?.descendants(A, "fontScheme")?.firstOrNull()
        val majorFont = fontScheme?.childElements()?.firstOrNull { it.localName == "majorFont" }?.childElements()?.firstOrNull { it.localName == "latin" }?.getAttribute("typeface")?.ifEmpty { null } ?: "Calibri Light"
        val minorFont = fontScheme?.childElements()?.firstOrNull { it.localName == "minorFont" }?.childElements()?.firstOrNull { it.localName == "latin" }?.getAttribute("typeface")?.ifEmpty { null } ?: "Calibri"
        private val fmt = theme?.descendants(A, "fmtScheme")?.firstOrNull()
        fun themeStyle(list: String, idx: Int): Element? = fmt?.childElements()?.firstOrNull { it.localName == list }?.childElements()?.getOrNull(idx)

        fun font(name: String?): String? = when {
            name.isNullOrEmpty() -> null
            name.startsWith("+mj") -> majorFont
            name.startsWith("+mn") -> minorFont
            else -> name
        }

        /** Color (ARGB) de un elemento de color (srgbClr, schemeClr…) con sus modificadores. [ph]: color de "phClr". */
        fun argbOf(c: Element, ph: Int? = null): Int? {
            val base: Int = when (c.localName) {
                "srgbClr" -> c.getAttribute("val").toLongOrNull(16)?.toInt()
                "schemeClr" -> {
                    val v = c.getAttribute("val")
                    if (v == "phClr") ph?.and(0xFFFFFF)
                    else {
                        val key = when (v) { "tx1", "bg1", "tx2", "bg2" -> clrMap[v] ?: when (v) { "tx1" -> "dk1"; "bg1" -> "lt1"; "tx2" -> "dk2"; else -> "lt2" }; else -> v }
                        colors[key]?.toLongOrNull(16)?.toInt()
                    }
                }
                "sysClr" -> c.getAttribute("lastClr").ifEmpty { if (c.getAttribute("val") == "window") "FFFFFF" else "000000" }.toLongOrNull(16)?.toInt()
                "prstClr" -> PRESET[c.getAttribute("val")]?.toLongOrNull(16)?.toInt()
                "scrgbClr" -> {
                    fun ch(n: String) = ((c.getAttribute(n).toIntOrNull() ?: 0) / 100000f * 255).toInt().coerceIn(0, 255)
                    (ch("r") shl 16) or (ch("g") shl 8) or ch("b")
                }
                else -> null
            } ?: return null
            val mods = c.childElements().mapNotNull { m -> m.getAttribute("val").toFloatOrNull()?.let { m.localName to it } }
            return PColor.modify(base, mods)
        }

        /** Primer color dentro de un elemento (p. ej. solidFill). */
        fun colorIn(el: Element?, ph: Int? = null): Int? =
            el?.childElements()?.firstOrNull { it.namespaceURI == A && it.localName.endsWith("Clr") }?.let { argbOf(it, ph) }

        fun color(el: Element?): String? = colorIn(el)?.let { PColor.hex(it) }

        /**
         * Relleno indicado en [container] (spPr, bgPr…). Devuelve null si no indica ninguno; [NONE] si dice
         * "sin relleno". [part]: la parte donde está (para encontrar las imágenes).
         */
        fun fillIn(container: Element?, part: String, ph: Int? = null): PFill? {
            val f = container?.childElements()?.firstOrNull { it.localName in FILL_NAMES } ?: return null
            return fillOf(f, part, ph)
        }

        fun fillOf(f: Element, part: String, ph: Int? = null): PFill? = when (f.localName) {
            "noFill" -> NONE
            "solidFill" -> colorIn(f, ph)?.let { PFill.Solid(it) }
            "gradFill" -> {
                val stops = f.childElements().firstOrNull { it.localName == "gsLst" }?.childElements()?.mapNotNull { gs ->
                    colorIn(gs, ph)?.let { (gs.getAttribute("pos").toFloatOrNull() ?: 0f) / 100000f to it }
                }.orEmpty().sortedBy { it.first }
                val lin = f.childElements().firstOrNull { it.localName == "lin" }
                val path = f.childElements().firstOrNull { it.localName == "path" }
                when {
                    stops.isEmpty() -> null
                    stops.size == 1 -> PFill.Solid(stops[0].second)
                    else -> PFill.Gradient(stops, (lin?.getAttribute("ang")?.toFloatOrNull() ?: 5400000f) / 60000f, path != null)
                }
            }
            "blipFill" -> {
                val rid = f.descendants(A, "blip").firstOrNull()?.getAttributeNS(Ns.R, "embed")
                val img = rid?.let { pkg.rels(part).byId(it) }?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) }
                img?.let { PFill.Picture(it, cropOf(f), f.childElements().any { c -> c.localName == "tile" }) }
            }
            "pattFill" -> colorIn(f.childElements().firstOrNull { it.localName == "fgClr" }, ph)?.let { PFill.Solid(it) }
            "grpFill" -> null
            else -> null
        }
    }

    private fun cropOf(blipFill: Element): FloatArray? = blipFill.childElements().firstOrNull { it.localName == "srcRect" }?.let { r ->
        fun v(n: String) = (r.getAttribute(n).toFloatOrNull() ?: 0f) / 100000f
        floatArrayOf(v("l"), v("t"), v("r"), v("b")).takeIf { a -> a.any { it != 0f } }
    }

    // ------------------------------------------------------------------ lectura de diapositivas

    fun readSlide(index: Int): Slide {
        val part = slideParts[index]
        val ctx = Ctx(part)
        val root = pkg.xml(part).documentElement
        val items = ArrayList<SlideItem>()
        // Formas fijas del patrón y del diseño (logotipos, franjas, dibujos), detrás del contenido
        val showMaster = root.getAttribute("showMasterSp") != "0"
        if (showMaster) {
            if (ctx.layout?.getAttribute("showMasterSp") != "0") ctx.master?.descendants(PML, "spTree")?.firstOrNull()?.let { t ->
                runCatching { collect(t, ctx, ctx.masterPart!!, Transform.IDENTITY, items, decor = true) }
            }
            ctx.layout?.descendants(PML, "spTree")?.firstOrNull()?.let { t ->
                runCatching { collect(t, ctx, ctx.layoutPart!!, Transform.IDENTITY, items, decor = true) }
            }
        }
        val tree = root.descendants(PML, "spTree").firstOrNull()
        if (tree != null) collect(tree, ctx, part, Transform.IDENTITY, items)
        // Fondo: el de la diapositiva, el del diseño o el del patrón (color, degradado o imagen)
        var background: PFill? = null
        for ((r, rp) in listOf(root to part, ctx.layout to ctx.layoutPart, ctx.master to ctx.masterPart)) {
            if (r == null || rp == null) continue
            val bg = r.childElements().firstOrNull { it.localName == "cSld" }?.childElements()?.firstOrNull { it.localName == "bg" } ?: continue
            val bgPr = bg.childElements().firstOrNull { it.localName == "bgPr" }
            val bgRef = bg.childElements().firstOrNull { it.localName == "bgRef" }
            background = when {
                bgPr != null -> ctx.fillIn(bgPr, rp)
                bgRef != null -> {
                    val idx = bgRef.getAttribute("idx").toIntOrNull() ?: 0
                    val ph = ctx.colorIn(bgRef)
                    val st = if (idx >= 1001) ctx.themeStyle("bgFillStyleLst", idx - 1001) else if (idx > 0) ctx.themeStyle("fillStyleLst", idx - 1) else null
                    st?.let { ctx.fillOf(it, ctx.masterPart ?: rp, ph) } ?: ph?.let { PFill.Solid(it) }
                }
                else -> null
            }
            if (background != null) break
        }
        if (background === NONE) background = null
        val bg = (background as? PFill.Solid)?.let { PColor.hex(it.argb) }
        val notes = related(part, "notesSlide")?.let { n ->
            pkg.xml(n).documentElement.descendants(PML, "sp").filter { sp ->
                sp.descendants(PML, "ph").firstOrNull()?.getAttribute("type") == "body"
            }.joinToString("\n") { sp -> sp.descendants(A, "p").joinToString("\n") { p -> p.descendants(A, "t").joinToString("") { it.textContent ?: "" } } }
        } ?: ""
        return Slide(index, items, bg, notes.trim(), readTransition(root), runCatching { readAnimations(root) }.getOrDefault(emptyList()), background,
            root.getAttribute("show") == "0" || root.getAttribute("show") == "false")
    }

    /** Texto de la primera diapositiva (para vistas previas). */
    fun firstTitle(): String? = slideParts.firstOrNull()?.let { p ->
        pkg.xml(p).documentElement.descendants(A, "t").map { it.textContent ?: "" }.firstOrNull { it.isNotBlank() }
    }

    private data class Transform(val sx: Double, val sy: Double, val dx: Double, val dy: Double) {
        fun apply(x: Long, y: Long, w: Long, h: Long) = doubleArrayOf(x * sx + dx, y * sy + dy, w * sx, h * sy)
        companion object { val IDENTITY = Transform(1.0, 1.0, 0.0, 0.0) }
    }

    internal fun xfrmOf(spPr: Element?): LongArray? {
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

    /** [decor]: formas del patrón o del diseño (sin marcadores de posición; no se editan desde la diapositiva). */
    private fun collect(container: Element, ctx: Ctx, part: String, t: Transform, out: MutableList<SlideItem>, decor: Boolean = false) {
        for (c in container.childElements()) {
            if (c.namespaceURI != PML) {
                if (c.localName == "AlternateContent") {
                    c.childElements().firstOrNull { it.localName == "Fallback" }?.let { collect(it, ctx, part, t, out, decor) }
                }
                continue
            }
            if (decor && c.descendants(PML, "ph").isNotEmpty() && c.localName != "grpSp") continue
            when (c.localName) {
                "sp", "cxnSp" -> shape(c, ctx, part, t, decor)?.let { out.add(it) }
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
                    val spPr = c.childElements().firstOrNull { it.localName == "spPr" }
                    val blipFill = c.childElements().firstOrNull { it.localName == "blipFill" }
                    out.add(SlideItem.Picture(frac(t, box), img, if (container.localName == "spTree" && !decor) pid else null,
                        geometryLook(spPr, ctx, part, null), blipFill?.let { cropOf(it) },
                        (c.descendants(A, "alphaModFix").firstOrNull()?.getAttribute("amt")?.toFloatOrNull() ?: 100000f) / 100000f))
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
                        val fid = if (container.localName == "spTree" && !decor) c.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id") else null
                        out.add(SlideItem.Table(frac(t, box), rows, runCatching { tableCells(tbl, ctx) }.getOrNull(),
                            tbl.childElements().firstOrNull { it.localName == "tblGrid" }?.childElements()?.map { (it.getAttribute("w").toFloatOrNull() ?: 0f) / 12700f }, fid))
                    } else {
                        val uri = c.descendants(A, "graphicData").firstOrNull()?.getAttribute("uri") ?: ""
                        val drawn = when {
                            "chart" in uri -> runCatching { slideChart(c, part) }.getOrNull()?.let {
                                val fid = if (container.localName == "spTree" && !decor) c.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id") else null
                                out.add(SlideItem.Chart(frac(t, box), it, fid)); true
                            } ?: false
                            // SmartArt: PowerPoint guarda también su dibujo (formas ya colocadas), que se dibuja tal cual
                            "diagram" in uri -> runCatching { smartArt(c, ctx, part, Transform(t.sx, t.sy, t.dx + t.sx * box[0], t.dy + t.sy * box[1]), out) }.getOrDefault(false)
                            else -> false
                        }
                        if (!drawn) out.add(SlideItem.Placeholder(frac(t, box), if ("chart" in uri) "Gráfico" else if ("diagram" in uri) "SmartArt" else "Objeto"))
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
                    collect(c, ctx, part, inner, out, decor)
                }
            }
        }
    }

    /** Gráfico de una diapositiva, con los valores que guarda el propio gráfico. */
    private fun slideChart(frame: Element, part: String): ChartInfo? {
        val rid = frame.descendants(CHART, "chart").firstOrNull()?.getAttributeNS(Ns.R, "id") ?: return null
        val chartPart = pkg.rels(part).byId(rid)?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) } ?: return null
        val cs = pkg.xml(chartPart).documentElement
        val plot = cs.descendants(CHART, "plotArea").firstOrNull() ?: return null
        val group = plot.childElements().firstOrNull { it.localName.endsWith("Chart") } ?: return null
        val kind = when (group.localName) {
            "barChart", "bar3DChart" -> if (group.descendants(CHART, "barDir").firstOrNull()?.getAttribute("val") == "bar") ChartKind.BAR else ChartKind.COLUMN
            "lineChart", "line3DChart", "scatterChart", "stockChart", "radarChart" -> ChartKind.LINE
            "pieChart", "pie3DChart", "doughnutChart", "ofPieChart" -> ChartKind.PIE
            else -> ChartKind.AREA
        }
        fun cache(el: Element?, name: String): List<String> = el?.childElements()?.firstOrNull { it.localName == name }
            ?.descendants(CHART, "pt")?.map { it.textContent.trim() }.orEmpty()
        val sers = group.childElements().filter { it.localName == "ser" }
        val series = sers.map { s -> ChartSeries(cache(s, "tx").firstOrNull() ?: "", cache(s, "val").map { it.toDoubleOrNull() }) }
        val cats = cache(sers.firstOrNull(), "cat")
        val title = cs.descendants(CHART, "title").firstOrNull()?.descendants(A, "t")?.joinToString("") { it.textContent } ?: ""
        return ChartInfo(chartPart, kind, title, cats, series, 0, 0)
    }

    /** Dibujo de un SmartArt (ppt/diagrams/drawingN.xml): sus formas, colocadas respecto al marco. */
    private fun smartArt(frame: Element, ctx: Ctx, part: String, t: Transform, out: MutableList<SlideItem>): Boolean {
        val rels = pkg.rels(part)
        val dmId = frame.descendants(DGM, "relIds").firstOrNull()?.getAttributeNS(Ns.R, "dm")
        // El modelo de datos indica qué dibujo le corresponde; si no, el único dibujo de la diapositiva
        val drawingId = dmId?.let { rels.byId(it) }?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) }?.let { dm ->
            runCatching { pkg.xml(dm).documentElement.descendants(DSP, "dataModelExt").firstOrNull()?.getAttribute("relId") }.getOrNull()
        }
        val drawingPart = (drawingId?.let { rels.byId(it) } ?: rels.all().singleOrNull { it.type.endsWith("/diagramDrawing") })
            ?.takeIf { !it.external }?.let { pkg.resolve(it.targetPart) } ?: return false
        val tree = pkg.xml(drawingPart).documentElement.descendants(DSP, "spTree").firstOrNull() ?: return false
        val before = out.size
        fun walk(el: Element, tr: Transform) {
            for (c in el.childElements()) when (c.localName) {
                "sp" -> runCatching { shape(c, ctx, drawingPart, tr, decor = true) }.getOrNull()?.let { out.add(it) }
                "grpSp" -> walk(c, tr)
            }
        }
        walk(tree, t)
        return out.size > before
    }

    private fun shape(sp: Element, ctx: Ctx, part: String, t: Transform, decor: Boolean = false): SlideItem? {
        val spPr = sp.childElements().firstOrNull { it.localName == "spPr" }
        val inherited = if (decor) emptyList() else inheritedPlaceholders(sp, ctx)
        val inhSpPr = inherited.mapNotNull { it.childElements().firstOrNull { e -> e.localName == "spPr" } }
        val box = xfrmOf(spPr) ?: inhSpPr.firstNotNullOfOrNull { xfrmOf(it) } ?: return null
        val style = sp.childElements().firstOrNull { it.localName == "style" }
        val look0 = geometryLook(spPr, ctx, part, style, inhSpPr)
        val txBody = sp.childElements().firstOrNull { it.localName == "txBody" }
        // Márgenes, anclaje y ajuste automático del texto (de la forma o de su marcador heredado)
        val bodyPrs = (listOfNotNull(txBody) + inherited.mapNotNull { it.childElements().firstOrNull { e -> e.localName == "txBody" } })
            .mapNotNull { it.childElements().firstOrNull { e -> e.localName == "bodyPr" } }
        fun bp(name: String) = bodyPrs.firstNotNullOfOrNull { it.getAttribute(name).ifEmpty { null } }
        val autofit = bodyPrs.firstNotNullOfOrNull { b -> b.childElements().firstOrNull { it.localName in setOf("normAutofit", "spAutoFit", "noAutofit") } }
        val look = look0.copy(
            insets = floatArrayOf((bp("lIns")?.toFloatOrNull() ?: 91440f) / 12700f, (bp("tIns")?.toFloatOrNull() ?: 45720f) / 12700f,
                (bp("rIns")?.toFloatOrNull() ?: 91440f) / 12700f, (bp("bIns")?.toFloatOrNull() ?: 45720f) / 12700f),
            fontScale = if (autofit?.localName == "normAutofit") (autofit.getAttribute("fontScale").toFloatOrNull() ?: 100000f) / 100000f else 1f,
            lineReduce = if (autofit?.localName == "normAutofit") (autofit.getAttribute("lnSpcReduction").toFloatOrNull() ?: 0f) / 100000f else 0f,
            shrinkToFit = autofit?.localName == "normAutofit",
            wrap = bp("wrap") != "none",
        )
        val fill = (look.fill as? PFill.Solid)?.let { PColor.hex(it.argb) }
        val line = look.line?.let { PColor.hex(it.argb) }
        val fontRefColor = style?.childElements()?.firstOrNull { it.localName == "fontRef" }?.let { ctx.colorIn(it) }
        val ph = sp.descendants(PML, "ph").firstOrNull()?.getAttribute("type")?.ifEmpty { "body" }
            ?: if (sp.descendants(PML, "ph").isNotEmpty()) "body" else null
        val isTitle = ph == "title" || ph == "ctrTitle"
        val anchor = (listOfNotNull(txBody) + inherited.mapNotNull { it.childElements().firstOrNull { e -> e.localName == "txBody" } })
            .firstNotNullOfOrNull { it.childElements().firstOrNull { e -> e.localName == "bodyPr" }?.getAttribute("anchor")?.ifEmpty { null } }
            ?: if (isTitle) "ctr" else "t"
        val lst = txBody?.childElements()?.firstOrNull { it.localName == "lstStyle" }
        val paragraphs = txBody?.childElements()?.filter { it.localName == "p" }?.map { p -> paragraph(p, ph, isTitle, listOfNotNull(lst) + inherited, ctx, fontRefColor) }.orEmpty()
        val id = sp.descendants(PML, "cNvPr").firstOrNull()?.getAttribute("id")
        val empty = paragraphs.all { p -> p.runs.all { it.text.isBlank() } }
        if (empty && look.fill == null && look.line == null && look.custom == null) {
            // Marcador de posición vacío: en edición se muestra "Toca para agregar…", al presentar no se ve.
            if (decor || ph == null || ph in setOf("dt", "ftr", "sldNum", "hdr")) return null
            val hint = when (ph) { "title", "ctrTitle" -> "Toca para agregar un título"; "subTitle" -> "Toca para agregar un subtítulo"; else -> "Toca para agregar texto" }
            return SlideItem.Text(frac(t, box), emptyList(), null, null, anchor, id, hint, look = look)
        }
        return SlideItem.Text(frac(t, box), paragraphs, fill, line, anchor, if (decor) null else id,
            wordArt = txBody?.let { readWordArt(it, paragraphs) }, look = look)
    }

    /** Geometría, relleno, línea y giro de una forma (con el estilo del tema si no los indica). */
    private fun geometryLook(spPr: Element?, ctx: Ctx, part: String, style: Element?, inherited: List<Element> = emptyList()): ShapeLook {
        val xfrm = spPr?.childElements()?.firstOrNull { it.localName == "xfrm" }
        val prst = spPr?.childElements()?.firstOrNull { it.localName == "prstGeom" }
        val cust = spPr?.childElements()?.firstOrNull { it.localName == "custGeom" }
        val adj = prst?.descendants(A, "gd")?.mapNotNull { g -> g.getAttribute("fmla").removePrefix("val ").trim().toFloatOrNull() }.orEmpty()
        // Relleno: el de la forma, el de su marcador heredado o el del estilo del tema
        var fill: PFill? = ctx.fillIn(spPr, part) ?: inherited.firstNotNullOfOrNull { ctx.fillIn(it, part) }
        if (fill == null) style?.childElements()?.firstOrNull { it.localName == "fillRef" }?.let { ref ->
            val idx = ref.getAttribute("idx").toIntOrNull() ?: 0
            val ph = ctx.colorIn(ref)
            if (idx > 0) fill = ctx.themeStyle("fillStyleLst", idx - 1)?.let { ctx.fillOf(it, part, ph) } ?: ph?.let { PFill.Solid(it) }
        }
        if (fill === NONE) fill = null
        // Línea
        val ln = spPr?.childElements()?.firstOrNull { it.localName == "ln" } ?: inherited.firstNotNullOfOrNull { s -> s.childElements().firstOrNull { it.localName == "ln" } }
        val lnRef = style?.childElements()?.firstOrNull { it.localName == "lnRef" }
        val refIdx = lnRef?.getAttribute("idx")?.toIntOrNull() ?: 0
        val themeLn = if (refIdx > 0) ctx.themeStyle("lnStyleLst", refIdx - 1) else null
        val lnFill = ln?.childElements()?.firstOrNull { it.localName in FILL_NAMES }
        val lineColor: Int? = when {
            lnFill?.localName == "noFill" -> null
            lnFill != null -> (ctx.fillOf(lnFill, part) as? PFill.Solid)?.argb ?: (ctx.fillOf(lnFill, part) as? PFill.Gradient)?.stops?.first()?.second
            lnRef != null && refIdx > 0 -> ctx.colorIn(lnRef) ?: themeLn?.let { ctx.colorIn(it.childElements().firstOrNull { c -> c.localName == "solidFill" }) }
            else -> null
        }
        val widthEmu = ln?.getAttribute("w")?.toFloatOrNull() ?: themeLn?.getAttribute("w")?.toFloatOrNull() ?: 9525f
        val dash = (ln ?: themeLn)?.childElements()?.firstOrNull { it.localName == "prstDash" }?.getAttribute("val")?.takeIf { it.isNotEmpty() && it != "solid" }
        fun end(name: String) = ln?.childElements()?.firstOrNull { it.localName == name }?.getAttribute("type").let { !it.isNullOrEmpty() && it != "none" }
        val shadow = spPr?.childElements()?.firstOrNull { it.localName == "effectLst" }?.childElements()?.firstOrNull { it.localName == "outerShdw" }?.let { s ->
            fun n(a: String) = s.getAttribute(a).toFloatOrNull() ?: 0f
            PShadow(ctx.colorIn(s) ?: 0x66000000, n("blurRad") / 12700f, n("dist") / 12700f, n("dir") / 60000f)
        }
        return ShapeLook(
            geom = prst?.getAttribute("prst")?.ifEmpty { null } ?: "rect", adj = adj,
            custom = cust?.let { runCatching { customPaths(it) }.getOrNull() },
            fill = fill, line = lineColor?.let { PLine(it, widthEmu / 12700f, dash != null, dash, end("headEnd"), end("tailEnd")) },
            rotation = (xfrm?.getAttribute("rot")?.toFloatOrNull() ?: 0f) / 60000f,
            flipH = xfrm?.getAttribute("flipH") == "1", flipV = xfrm?.getAttribute("flipV") == "1", shadow = shadow,
        )
    }

    /** Formas libres (custGeom): sus trazados con líneas, curvas y arcos. */
    private fun customPaths(cust: Element): List<FreePath> {
        val list = cust.childElements().firstOrNull { it.localName == "pathLst" } ?: return emptyList()
        return list.childElements().filter { it.localName == "path" }.map { p ->
            val w = p.getAttribute("w").toFloatOrNull() ?: 0f; val h = p.getAttribute("h").toFloatOrNull() ?: 0f
            val ops = ArrayList<PathOp>()
            var cx = 0f; var cy = 0f
            fun pts(e: Element) = e.childElements().filter { it.localName == "pt" }.map { (it.getAttribute("x").toFloatOrNull() ?: 0f) to (it.getAttribute("y").toFloatOrNull() ?: 0f) }
            for (c in p.childElements()) when (c.localName) {
                "moveTo" -> pts(c).firstOrNull()?.let { ops += PathOp.Move(it.first, it.second); cx = it.first; cy = it.second }
                "lnTo" -> pts(c).firstOrNull()?.let { ops += PathOp.Line(it.first, it.second); cx = it.first; cy = it.second }
                "cubicBezTo" -> pts(c).takeIf { it.size == 3 }?.let { q -> ops += PathOp.Cubic(q[0].first, q[0].second, q[1].first, q[1].second, q[2].first, q[2].second); cx = q[2].first; cy = q[2].second }
                "quadBezTo" -> pts(c).takeIf { it.size == 2 }?.let { q -> ops += PathOp.Quad(q[0].first, q[0].second, q[1].first, q[1].second); cx = q[1].first; cy = q[1].second }
                "arcTo" -> {
                    val (arc, end) = Geometry.arc(cx, cy, c.getAttribute("wR").toFloatOrNull() ?: 0f, c.getAttribute("hR").toFloatOrNull() ?: 0f,
                        (c.getAttribute("stAng").toFloatOrNull() ?: 0f) / 60000f, (c.getAttribute("swAng").toFloatOrNull() ?: 0f) / 60000f)
                    ops += arc; cx = end.first; cy = end.second
                }
                "close" -> ops += PathOp.Close
            }
            FreePath(w, h, ops, p.getAttribute("fill") != "none", p.getAttribute("stroke") != "0" && p.getAttribute("stroke") != "false")
        }
    }

    /** Celdas de una tabla con su relleno y letra; si no indican color se usa el estilo de tabla habitual de Office. */
    private fun tableCells(tbl: Element, ctx: Ctx): List<List<PCell>> {
        val tblPr = tbl.childElements().firstOrNull { it.localName == "tblPr" }
        val firstRow = tblPr?.getAttribute("firstRow") == "1"
        val band = tblPr?.getAttribute("bandRow") == "1"
        val styled = tblPr?.childElements()?.any { it.localName == "tableStyleId" } == true || firstRow || band
        val accent = ctx.colors["accent1"]?.toLongOrNull(16)?.toInt() ?: 0x4472C4
        val rows = tbl.childElements().filter { it.localName == "tr" }
        return rows.mapIndexed { ri, tr ->
            tr.childElements().filter { it.localName == "tc" }.map { tc ->
                val tcPr = tc.childElements().firstOrNull { it.localName == "tcPr" }
                val explicit = ctx.fillIn(tcPr, "")
                val rPr = tc.descendants(A, "rPr").firstOrNull()
                val header = styled && firstRow && ri == 0
                val fill = when {
                    explicit === NONE -> null
                    explicit is PFill.Solid -> explicit.argb
                    header -> PColor.modify(accent, emptyList())
                    styled && band -> PColor.modify(accent, listOf("tint" to if ((ri - if (firstRow) 1 else 0) % 2 == 0) 40000f else 20000f))
                    else -> null
                }
                val color = rPr?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.colorIn(it) }
                    ?: if (header) 0xFFFFFFFF.toInt() else null
                PCell(
                    tc.descendants(A, "p").joinToString("\n") { p -> p.descendants(A, "t").joinToString("") { it.textContent ?: "" } },
                    fill, color, rPr?.getAttribute("b") == "1" || header, (rPr?.getAttribute("sz")?.toFloatOrNull() ?: 1800f) / 100f,
                    tc.descendants(A, "pPr").firstOrNull()?.getAttribute("algn")?.ifEmpty { null } ?: "l",
                    tc.getAttribute("gridSpan").toIntOrNull() ?: 1, tc.getAttribute("hMerge") == "1" || tc.getAttribute("vMerge") == "1",
                )
            }
        }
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

    private fun paragraph(p: Element, ph: String?, isTitle: Boolean, inherited: List<Element>, ctx: Ctx, fontRefColor: Int? = null): PPara {
        val pPr = p.childElements().firstOrNull { it.localName == "pPr" }
        val lvl = pPr?.getAttribute("lvl")?.toIntOrNull() ?: 0
        val lvlName = "lvl${lvl + 1}pPr"
        // Cadena de propiedades por defecto: lstStyle heredados y estilos de texto del patrón.
        val defaults = ArrayList<Element>()
        for (e in inherited) e.descendants(A, lvlName).firstOrNull()?.let { defaults.add(it) }
        val txStyles = ctx.master?.descendants(PML, "txStyles")?.firstOrNull()
        val styleName = when { isTitle -> "titleStyle"; ph != null -> "bodyStyle"; else -> "otherStyle" }
        val masterLvl = txStyles?.childElements()?.firstOrNull { it.localName == styleName }?.childElements()?.firstOrNull { it.localName == lvlName }
        masterLvl?.let { defaults.add(it) }
        val defRPr = defaults.mapNotNull { d -> d.childElements().firstOrNull { it.localName == "defRPr" } }

        fun size(r: Element?): Float {
            val v = r?.getAttribute("sz")?.toIntOrNull() ?: defRPr.firstNotNullOfOrNull { it.getAttribute("sz").toIntOrNull() }
            return v?.div(100f) ?: if (isTitle) 40f else 18f
        }
        fun flag(r: Element?, name: String): Boolean =
            (r?.getAttribute(name)?.ifEmpty { null } ?: defRPr.firstNotNullOfOrNull { it.getAttribute(name).ifEmpty { null } }).let { it == "1" || it == "true" }
        // Color: el del trozo, el de los estilos heredados, el del estilo de la forma o el del texto del tema
        val inheritedDefs = defaults.filter { it !== masterLvl }.mapNotNull { d -> d.childElements().firstOrNull { it.localName == "defRPr" } }
        val masterDef = masterLvl?.childElements()?.firstOrNull { it.localName == "defRPr" }
        fun argbOf(r: Element?): Int =
            r?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.colorIn(it) }
                ?: inheritedDefs.firstNotNullOfOrNull { d -> d.childElements().firstOrNull { it.localName == "solidFill" }?.let { ctx.colorIn(it) } }
                ?: fontRefColor
                ?: masterDef?.childElements()?.firstOrNull { it.localName == "solidFill" }?.let { ctx.colorIn(it) }
                ?: ctx.argbOf(p.ownerDocument.createElementNS(A, "a:schemeClr").apply { setAttribute("val", "tx1") })
                ?: 0xFF000000.toInt()
        fun fontOf(r: Element?): String =
            ctx.font(r?.childElements()?.firstOrNull { it.localName == "latin" }?.getAttribute("typeface"))
                ?: defRPr.firstNotNullOfOrNull { d -> ctx.font(d.childElements().firstOrNull { it.localName == "latin" }?.getAttribute("typeface")) }
                ?: if (isTitle) ctx.majorFont else ctx.minorFont

        val runs = p.childElements().filter { it.localName == "r" || it.localName == "fld" || it.localName == "br" }.map { r ->
            if (r.localName == "br") PRun("\n", size(null), false, false, false, null)
            else {
                val rPr = r.childElements().firstOrNull { it.localName == "rPr" }
                val c = argbOf(rPr)
                PRun(r.childElements().firstOrNull { it.localName == "t" }?.textContent ?: "", size(rPr), flag(rPr, "b"), flag(rPr, "i"),
                    (rPr?.getAttribute("u") ?: "").let { it.isNotEmpty() && it != "none" }, PColor.hex(c),
                    fontOf(rPr), c, (rPr?.getAttribute("strike") ?: "").let { it.isNotEmpty() && it != "noStrike" },
                    (rPr?.getAttribute("baseline")?.toIntOrNull() ?: 0) / 1000)
            }
        }
        // Espacios, interlineado y sangrías (del párrafo o heredados)
        val chain = listOfNotNull(pPr) + defaults
        fun spc(name: String): Pair<Float?, Float?> {
            val e = chain.firstNotNullOfOrNull { c -> c.childElements().firstOrNull { it.localName == name } } ?: return null to null
            val pts = e.childElements().firstOrNull { it.localName == "spcPts" }?.getAttribute("val")?.toFloatOrNull()?.div(100f)
            val pct = e.childElements().firstOrNull { it.localName == "spcPct" }?.getAttribute("val")?.toFloatOrNull()?.div(100000f)
            return pts to pct
        }
        val firstSize = runs.firstOrNull()?.sizePt ?: size(null)
        val (befPts, befPct) = spc("spcBef"); val (aftPts, aftPct) = spc("spcAft"); val (lnPts, lnPct) = spc("lnSpc")
        fun emuAttr(name: String) = chain.firstNotNullOfOrNull { it.getAttribute(name).toFloatOrNull() }?.div(12700f)
        val buClr = chain.firstNotNullOfOrNull { c -> c.childElements().firstOrNull { it.localName == "buClr" } }?.let { ctx.colorIn(it) }
        val buFont = chain.firstNotNullOfOrNull { c -> c.childElements().firstOrNull { it.localName == "buFont" }?.getAttribute("typeface")?.ifEmpty { null } }
        val algn = pPr?.getAttribute("algn")?.ifEmpty { null } ?: defaults.firstNotNullOfOrNull { it.getAttribute("algn").ifEmpty { null } }
            ?: "l"
        val noBullet = pPr?.childElements()?.any { it.localName == "buNone" } == true
        val bulletChar = pPr?.childElements()?.firstOrNull { it.localName == "buChar" }?.getAttribute("char")
            ?: if (pPr?.childElements()?.any { it.localName == "buAutoNum" } == true) "•"
            else defaults.firstNotNullOfOrNull { d -> d.childElements().firstOrNull { it.localName == "buChar" }?.getAttribute("char") }
        val bullet = if (noBullet || isTitle || runs.isEmpty() || ph == "ctrTitle" || ph == "subTitle") null else bulletChar?.let { mapBullet(it) }
        return PPara(runs, algn, bullet, lvl,
            marLPt = emuAttr("marL"), indentPt = emuAttr("indent"),
            spcBefPt = befPts ?: befPct?.let { it * firstSize * 1.2f }, spcAftPt = aftPts ?: aftPct?.let { it * firstSize * 1.2f },
            lineSpacing = lnPct, lineExactPt = lnPts, bulletArgb = buClr, bulletFont = buFont)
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

    var modified = false; internal set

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
        val r = editTextBody(txBody, text) ?: return
        // Animaciones por párrafo: las de párrafos unidos a otro se quitan; las de debajo se mueven con su párrafo
        val (first, last, count) = r
        if (last > first) pruneTiming(root) { id, para -> id == shapeId && para != null && para in first + 1..last }
        shiftParagraphTargets(root, shapeId, last + 1, count - (last - first + 1))
        modified = true
    }

    /**
     * Cambia el texto de un cuadro como lo haría PowerPoint al escribir: solo se rehacen los párrafos donde está el
     * cambio, cada carácter que se queda conserva su formato y lo que se escribe toma el del carácter anterior. Al
     * pulsar Intro el párrafo se parte en dos con el mismo formato; al borrar un salto, los dos párrafos se unen con el
     * formato de párrafo del primero. Devuelve (primer párrafo, último párrafo viejo, párrafos nuevos) o null si no cambió.
     */
    private fun editTextBody(txBody: Element, text: String): Triple<Int, Int, Int>? {
        val doc = txBody.ownerDocument
        var paras = txBody.childElements().filter { it.localName == "p" }
        if (paras.isEmpty()) { val p = doc.createElementNS(A, "a:p"); txBody.appendChild(p); paras = listOf(p) }
        fun pieces(p: Element) = p.childElements().filter { it.localName == "r" || it.localName == "fld" || it.localName == "br" }
        fun tOf(r: Element) = r.childElements().firstOrNull { it.localName == "t" }
        fun pieceText(r: Element) = if (r.localName == "br") "\u000B" else tOf(r)?.textContent ?: ""
        val pTexts = paras.map { p -> pieces(p).joinToString("") { pieceText(it) } }
        val old = pTexts.joinToString("\n")
        if (old == text) return null
        val starts = IntArray(paras.size); run { var acc = 0; for (i in paras.indices) { starts[i] = acc; acc += pTexts[i].length + 1 } }
        fun paraAt(pos: Int) = paras.indices.last { starts[it] <= pos }
        var pre = 0
        while (pre < old.length && pre < text.length && old[pre] == text[pre]) pre++
        var suf = 0
        while (suf < old.length - pre && suf < text.length - pre && old[old.length - 1 - suf] == text[text.length - 1 - suf]) suf++
        val oldEnd = old.length - suf
        val a = paraAt(pre); val b = paraAt(oldEnd)
        // Formato de cada carácter de los párrafos afectados
        class Ch(val c: Char, val owner: Element)
        fun chars(p: Element): MutableList<Ch> {
            val out = ArrayList<Ch>()
            for (r in pieces(p)) { val t = pieceText(r); for (c in t) out += Ch(c, r) }
            return out
        }
        // Formato para escribir en un párrafo vacío: el de su final (endParaRPr)
        fun emptyOwner(p: Element): Element = doc.createElementNS(A, "a:r").also { r ->
            p.childElements().firstOrNull { it.localName == "endParaRPr" }?.let { e ->
                r.appendChild(doc.createElementNS(A, "a:rPr").also { n ->
                    for (k in 0 until e.attributes.length) { val at = e.attributes.item(k); n.setAttribute(at.nodeName, at.nodeValue) }
                    e.childElements().forEach { c -> n.appendChild(c.cloneNode(true)) }
                })
            }
        }
        val headChars = chars(paras[a]).subList(0, pre - starts[a]).toList()
        val tailAll = chars(paras[b])
        val tailChars = tailAll.subList((oldEnd - starts[b]).coerceAtMost(tailAll.size), tailAll.size).toList()
        val typedOwner: Element = headChars.lastOrNull()?.owner?.takeIf { it.localName != "br" }
            ?: headChars.lastOrNull { it.owner.localName != "br" }?.owner
            ?: chars(paras[a]).firstOrNull { it.owner.localName != "br" }?.owner
            ?: tailChars.firstOrNull { it.owner.localName != "br" }?.owner
            ?: emptyOwner(paras[a])
        val insert = text.substring(pre, text.length - suf)
        // Líneas resultantes (cada una lista de caracteres con su formato)
        val lines = ArrayList<MutableList<Ch>>(); lines.add(headChars.toMutableList())
        for (c in insert) if (c == '\n') lines.add(ArrayList()) else lines.last().add(Ch(c, typedOwner))
        lines.last().addAll(tailChars)
        // Párrafos nuevos: copia de la estructura del primero (pPr) y su final (endParaRPr)
        val pPrA = paras[a].childElements().firstOrNull { it.localName == "pPr" }
        val endA = paras[a].childElements().firstOrNull { it.localName == "endParaRPr" }
        val endB = paras[b].childElements().firstOrNull { it.localName == "endParaRPr" }
        val built = lines.mapIndexed { li, line ->
            val p = doc.createElementNS(A, "a:p")
            pPrA?.let { p.appendChild(it.cloneNode(true)) }
            var k = 0
            while (k < line.size) {
                val owner = line[k].owner
                var e = k
                while (e < line.size && line[e].owner === owner && owner.localName != "br") e++
                if (owner.localName == "br") {
                    p.appendChild(owner.cloneNode(true)); k++; continue
                }
                val seg = line.subList(k, e).joinToString("") { it.c.toString() }
                // Saltos de línea escritos dentro del texto
                val parts = seg.split('\u000B')
                parts.forEachIndexed { pi, part ->
                    if (pi > 0) p.appendChild(doc.createElementNS(A, "a:br").also { br ->
                        owner.childElements().firstOrNull { it.localName == "rPr" }?.let { br.appendChild(it.cloneNode(true)) } })
                    if (part.isEmpty()) return@forEachIndexed
                    val keepField = owner.localName == "fld" && part == pieceText(owner) && parts.size == 1
                    val r = if (keepField) owner.cloneNode(true) as Element else doc.createElementNS(A, "a:r").also { r ->
                        owner.childElements().firstOrNull { it.localName == "rPr" }?.let { r.appendChild(it.cloneNode(true)) }
                        r.appendChild(doc.createElementNS(A, "a:t").also { it.textContent = part })
                    }
                    p.appendChild(r)
                }
                k = e
            }
            // Final del párrafo: el último toma el del párrafo de abajo; si queda vacío, guarda el formato con el que se escribía
            val end = (if (li == lines.size - 1) endB ?: endA else endA)?.cloneNode(true) as Element?
                ?: if (line.isEmpty()) doc.createElementNS(A, "a:endParaRPr").also { e ->
                    typedOwner.childElements().firstOrNull { it.localName == "rPr" }?.let { r ->
                        for (q in 0 until r.attributes.length) { val at = r.attributes.item(q); e.setAttribute(at.nodeName, at.nodeValue) }
                        r.childElements().forEach { c -> e.appendChild(c.cloneNode(true)) }
                    }
                } else null
            end?.let { p.appendChild(it) }
            p
        }
        // Se sustituyen los párrafos [a, b] por los nuevos, en su sitio
        val ref = paras[b].nextSibling
        for (i in a..b) txBody.removeChild(paras[i])
        for (p in built) if (ref != null) txBody.insertBefore(p, ref) else txBody.appendChild(p)
        return Triple(a, b, built.size)
    }

    /** Desplaza en [delta] los destinos de animación por párrafo (pRg) de [shapeId] desde el párrafo [from]. */
    private fun shiftParagraphTargets(root: Element, shapeId: String, from: Int, delta: Int) {
        if (delta == 0) return
        for (sp in root.descendants(PML, "spTgt")) {
            if (sp.getAttribute("spid") != shapeId) continue
            for (rg in sp.descendants(PML, "pRg")) {
                val st = rg.getAttribute("st").toIntOrNull() ?: continue
                val end = rg.getAttribute("end").toIntOrNull() ?: st
                if (st >= from) { rg.setAttribute("st", (st + delta).toString()); rg.setAttribute("end", (end + delta).toString()) }
            }
        }
    }

    /**
     * Cambia el texto de un párrafo tocando solo la parte que cambió: los fragmentos de antes y después conservan su
     * formato (negrita, color, tamaño…), como al escribir en PowerPoint.
     */
    private fun setParagraphText(p: Element, line: String) {
        val doc = p.ownerDocument
        val runs = p.childElements().filter { it.localName == "r" || it.localName == "fld" || it.localName == "br" }
        fun tOf(r: Element) = r.childElements().firstOrNull { it.localName == "t" }
        val texts = runs.map { r -> if (r.localName == "br") "\u000B" else tOf(r)?.textContent ?: "" }
        val old = texts.joinToString("")
        if (old == line) return
        val textRuns = runs.filter { it.localName == "r" }
        if (textRuns.isEmpty()) {
            // Párrafo vacío: un fragmento nuevo con el formato del final del párrafo
            runs.forEach { p.removeChild(it) }
            if (line.isEmpty()) return
            val r = doc.createElementNS(A, "a:r")
            p.childElements().firstOrNull { it.localName == "endParaRPr" }?.let { e ->
                r.appendChild(doc.createElementNS(A, "a:rPr").also { n -> for (k in 0 until e.attributes.length) { val at = e.attributes.item(k); n.setAttribute(at.nodeName, at.nodeValue) }
                    e.childElements().forEach { c -> n.appendChild(c.cloneNode(true)) } })
            }
            r.appendChild(doc.createElementNS(A, "a:t").also { it.textContent = line.replace('\u000B', ' ') })
            val end = p.childElements().firstOrNull { it.localName == "endParaRPr" }
            if (end != null) p.insertBefore(r, end) else p.appendChild(r)
            return
        }
        // Parte común al principio y al final
        var pre = 0
        while (pre < old.length && pre < line.length && old[pre] == line[pre]) pre++
        var suf = 0
        while (suf < old.length - pre && suf < line.length - pre && old[old.length - 1 - suf] == line[line.length - 1 - suf]) suf++
        val insert = line.substring(pre, line.length - suf).replace('\u000B', ' ')
        val delEnd = old.length - suf
        // Fragmento donde se escribe: el del carácter anterior al cambio (como el cursor de PowerPoint)
        val starts = IntArray(runs.size)
        run { var acc = 0; for (i in runs.indices) { starts[i] = acc; acc += texts[i].length } }
        val at = if (pre > 0) pre - 1 else 0
        var ti = runs.indices.firstOrNull { i -> runs[i].localName == "r" && at >= starts[i] && at < starts[i] + texts[i].length }
            ?: runs.indices.lastOrNull { i -> runs[i].localName == "r" && starts[i] <= pre }
            ?: runs.indexOf(textRuns.first())
        val target = runs[ti]; val targetStart = starts[ti]
        var pos: Int
        // Borra lo que cambió, fragmento a fragmento
        pos = 0
        val targetLenBefore = texts[ti].length
        for ((i, r) in runs.withIndex()) {
            val len = texts[i].length
            val s0 = maxOf(pre, pos); val e0 = minOf(delEnd, pos + len)
            if (e0 > s0) {
                if (r.localName == "br") p.removeChild(r)
                else tOf(r)?.let { t -> val tx = t.textContent; t.textContent = tx.substring(0, s0 - pos) + tx.substring(e0 - pos) }
            }
            pos += len
        }
        // Escribe lo nuevo en el fragmento elegido
        tOf(target)?.let { t ->
            // Posición dentro del fragmento después de borrar (lo borrado de este fragmento estaba a partir de "pre")
            val k = (pre - targetStart).coerceIn(0, minOf(targetLenBefore, t.textContent.length))
            t.textContent = t.textContent.substring(0, k) + insert + t.textContent.substring(k)
        }
        // Fragmentos que se quedaron vacíos (siempre queda al menos uno)
        val after = p.childElements().filter { it.localName == "r" }
        for (r in after) if ((tOf(r)?.textContent ?: "").isEmpty() && p.childElements().count { it.localName == "r" } > 1) p.removeChild(r)
        if (line.isEmpty()) p.childElements().filter { it.localName == "r" }.forEach { r ->
            // Se conserva el formato en endParaRPr para seguir escribiendo con él
            if (p.childElements().none { it.localName == "endParaRPr" }) {
                val rPr = r.childElements().firstOrNull { it.localName == "rPr" }
                val e = doc.createElementNS(A, "a:endParaRPr")
                rPr?.let { for (k in 0 until it.attributes.length) { val at = it.attributes.item(k); e.setAttribute(at.nodeName, at.nodeValue) } }
                p.appendChild(e)
            }
            p.removeChild(r)
        }
    }

    /** Mueve la diapositiva [from] al puesto [to]. */
    fun moveSlideTo(from: Int, to: Int) { if (to != from) moveSlide(from, to.coerceIn(0, slideCount - 1) - from) }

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
        // Presentaciones personalizadas que la usaban
        pkg.xml(main).documentElement.descendants(PML, "custShow").forEach { cs ->
            cs.descendants(PML, "sld").filter { it.getAttributeNS(Ns.R, "id") == rid }.forEach { it.parentNode.removeChild(it) }
        }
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
            else {
                // Gráficos, SmartArt e incrustados no se pueden compartir entre diapositivas: cada copia lleva los suyos
                val own = OWN_COPY.any { r.type.endsWith(it) }
                val target = if (own) clonePart(pkg.resolve(r.targetPart) ?: r.targetPart) else r.targetPart
                newRels.add(r.type, PartPaths.relativize(PartPaths.dirOf(newPart), target), id = r.id)
            }
        }
        // Identificador de PowerPoint 2010 único para la copia
        pkg.xml(newPart).documentElement.descendants(P14, "creationId").forEach {
            it.setAttribute("val", (kotlin.random.Random.nextLong(1L, 4294967295L)).toString())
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

    private val OWN_COPY = listOf("/chart", "/diagramData", "/diagramLayout", "/diagramQuickStyle", "/diagramColors", "/diagramDrawing",
        "/oleObject", "/package", "/chartUserShapes")

    /** Copia una parte (y las partes propias que cuelgan de ella) con otro nombre; devuelve el nombre nuevo. */
    internal fun clonePart(part: String): String {
        val name = part.substringAfterLast('/')
        val base = name.substringBeforeLast('.').trimEnd { it.isDigit() }
        val ext = name.substringAfterLast('.', "")
        val copy = pkg.uniqueName(part.substringBeforeLast('/') + "/" + base + "1" + (if (ext.isNotEmpty()) ".$ext" else ""))
        pkg.putBytes(copy, pkg.bytes(part))
        pkg.contentType(part)?.let { if (pkg.hasOverride(part)) pkg.setOverride(copy, it) }
        val rels = pkg.rels(copy)
        for (r in pkg.rels(part).all()) {
            if (r.external) rels.add(r.type, r.target, external = true, id = r.id)
            else {
                val t = pkg.resolve(r.targetPart) ?: r.targetPart
                val own = OWN_COPY.any { r.type.endsWith(it) } || r.type.endsWith("/chartStyle") || r.type.endsWith("/chartColorStyle")
                rels.add(r.type, PartPaths.relativize(PartPaths.dirOf(copy), if (own) clonePart(t) else t), id = r.id)
            }
        }
        return copy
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
            val spid = cTn.descendants(PML, "spTgt").firstOrNull()?.getAttribute("spid") ?: continue
            val trigger = when (cTn.getAttribute("nodeType")) {
                "withEffect" -> AnimTrigger.WITH_PREVIOUS; "afterEffect" -> AnimTrigger.AFTER_PREVIOUS; else -> AnimTrigger.ON_CLICK
            }
            // Reproducir audio/vídeo y animaciones por párrafos: la app las conserva tal cual (sin reescribirlas)
            val keepRaw = cTn.getAttribute("presetClass") == "mediacall" || cTn.descendants(PML, "txEl").isNotEmpty()
            val effect = if (keepRaw) null else AnimEffect.of(cTn.getAttribute("presetClass"), cTn.getAttribute("presetID").toIntOrNull() ?: -1)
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
                r.descendants(PML, "cTn").firstOrNull()?.setAttribute("nodeType", nodeType)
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
        // Las animaciones conservadas tal cual mantienen su entrada original en la lista de "builds"
        val oldBld = root.childElements().firstOrNull { it.localName == "timing" }?.childElements()?.firstOrNull { it.localName == "bldLst" }
            ?.childElements().orEmpty()
        val rawIds = raws.flatMap { r -> r.descendants(PML, "spTgt").map { it.getAttribute("spid") } }.toSet()
        val keptBld = oldBld.filter { it.getAttribute("spid") in rawIds }
        val newBld = bld.distinct().filter { (id, _) -> keptBld.none { it.getAttribute("spid") == id } }
        if (newBld.isNotEmpty() || keptBld.isNotEmpty()) {
            sb.append("<p:bldLst>")
            newBld.forEach { (id, g) -> sb.append("""<p:bldP spid="$id" grpId="$g" animBg="1"/>""") }
            sb.append("</p:bldLst>")
        }
        sb.append("</p:timing>")

        root.childElements().filter { it.localName == "timing" }.forEach { root.removeChild(it) }
        if (groups.isEmpty() && media.isEmpty()) return
        val timing = doc.importNode(com.docufusion.core.docx.Xml.parse(sb.toString().toByteArray()).documentElement, true) as Element
        timing.childElements().firstOrNull { it.localName == "bldLst" }?.let { bl -> keptBld.forEach { bl.appendChild(it.cloneNode(true)) } }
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

    internal fun spTree(slideIndex: Int): Element =
        pkg.xml(slideParts[slideIndex]).documentElement.descendants(PML, "spTree").first()

    internal fun nextShapeId(root: Element): Int =
        (root.descendants(PML, "cNvPr").mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 1) + 1

    /** Forma o imagen de primer nivel con ese id. */
    internal fun shapeById(slideIndex: Int, shapeId: String): Element? =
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
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        sh.parentNode.removeChild(sh)
        pruneTiming(root) { id, _ -> id == shapeId }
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

    // ================================================================== formato del texto y de las formas

    internal fun escapeXml(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** Aplica [f] a todo el texto de la forma (como seleccionar el cuadro y pulsar Negrita, tamaño, color…). */
    fun setTextFormat(slideIndex: Int, shapeId: String, f: TextFormat) {
        val sh = shapeById(slideIndex, shapeId) ?: throw DocxException("No se encontró la forma")
        val doc = sh.ownerDocument
        val txBody = sh.childElements().firstOrNull { it.localName == "txBody" } ?: return
        val current = readSlide(slideIndex).items.filterIsInstance<SlideItem.Text>().firstOrNull { it.shapeId == shapeId }
        val paras = txBody.childElements().filter { it.localName == "p" }
        paras.forEachIndexed { pi, p ->
            val pPr = p.childElements().firstOrNull { it.localName == "pPr" } ?: doc.createElementNS(A, "a:pPr").also { p.insertBefore(it, p.firstChild) }
            f.align?.let { pPr.setAttribute("algn", it) }
            f.bullets?.let { b ->
                pPr.childElements().filter { it.localName in setOf("buNone", "buChar", "buAutoNum", "buFont", "buClr", "buSzPct", "buBlip") }.forEach { pPr.removeChild(it) }
                // Los hijos de pPr tienen un orden: lnSpc, spcBef, spcAft, buClr…, buFont, buNone/buChar/buAutoNum, tabLst, defRPr
                val before = pPr.childElements().firstOrNull { it.localName in setOf("tabLst", "defRPr", "extLst") }
                fun add(e: Element) { if (before != null) pPr.insertBefore(e, before) else pPr.appendChild(e) }
                when (b) {
                    BulletKind.NONE -> { add(doc.createElementNS(A, "a:buNone")); pPr.setAttribute("marL", "0"); pPr.setAttribute("indent", "0") }
                    BulletKind.BULLET -> {
                        add(doc.createElementNS(A, "a:buFont").also { it.setAttribute("typeface", "Arial") })
                        add(doc.createElementNS(A, "a:buChar").also { it.setAttribute("char", "•") })
                        pPr.setAttribute("marL", "285750"); pPr.setAttribute("indent", "-285750")
                    }
                    BulletKind.NUMBER -> {
                        add(doc.createElementNS(A, "a:buFont").also { it.setAttribute("typeface", "+mj-lt") })
                        add(doc.createElementNS(A, "a:buAutoNum").also { it.setAttribute("type", "arabicPeriod") })
                        pPr.setAttribute("marL", "342900"); pPr.setAttribute("indent", "-342900")
                    }
                }
            }
            val runs = p.childElements().filter { it.localName == "r" || it.localName == "fld" }
            val endPr = p.childElements().firstOrNull { it.localName == "endParaRPr" }
            for ((ri, r) in (runs + listOfNotNull(endPr)).withIndex()) {
                val curSize = current?.paragraphs?.getOrNull(pi)?.runs?.getOrNull(ri)?.sizePt
                applyRunFormat(r, f, curSize)
            }
        }
        // Al cambiar el tamaño a mano, el texto deja de encogerse solo
        if (f.sizePt != null || f.grow != null) sh.descendants(A, "normAutofit").forEach { it.removeAttribute("fontScale"); it.removeAttribute("lnSpcReduction") }
        modified = true
    }

    /** Aplica [f] a un fragmento (a:r, a:fld) o al formato de fin de párrafo (a:endParaRPr). */
    internal fun applyRunFormat(r: Element, f: TextFormat, knownSize: Float?) {
        val doc = r.ownerDocument
        val rPr = if (r.localName == "endParaRPr") r else (r.childElements().firstOrNull { it.localName == "rPr" }
            ?: doc.createElementNS(A, "a:rPr").also { it.setAttribute("lang", "es-ES"); r.insertBefore(it, r.firstChild) })
        f.bold?.let { rPr.setAttribute("b", if (it) "1" else "0") }
        f.italic?.let { rPr.setAttribute("i", if (it) "1" else "0") }
        f.underline?.let { rPr.setAttribute("u", if (it) "sng" else "none") }
        f.strike?.let { rPr.setAttribute("strike", if (it) "sngStrike" else "noStrike") }
        val curSize = knownSize ?: rPr.getAttribute("sz").toFloatOrNull()?.div(100f) ?: 18f
        val size = f.sizePt ?: f.grow?.let { g ->
            val steps = listOf(8f, 9f, 10f, 10.5f, 11f, 12f, 14f, 16f, 18f, 20f, 24f, 28f, 32f, 36f, 40f, 44f, 48f, 54f, 60f, 66f, 72f, 80f, 88f, 96f)
            if (g > 0) steps.firstOrNull { it > curSize + 0.01f } ?: (curSize + 8f) else steps.lastOrNull { it < curSize - 0.01f } ?: maxOf(1f, curSize - 1f)
        }
        size?.let { rPr.setAttribute("sz", (it * 100).toInt().toString()) }
        // Orden de los hijos de rPr: ln, relleno, efectos, highlight, uLnTx…, latin, ea, cs, sym, hlinkClick…
        if (f.colorHex != null) {
            rPr.childElements().filter { it.localName in setOf("solidFill", "gradFill", "noFill", "pattFill", "blipFill", "grpFill") }.forEach { rPr.removeChild(it) }
            if (f.colorHex.isNotEmpty()) {
                val fill = doc.createElementNS(A, "a:solidFill")
                fill.appendChild(doc.createElementNS(A, "a:srgbClr").also { it.setAttribute("val", f.colorHex.uppercase()) })
                val ln = rPr.childElements().firstOrNull { it.localName == "ln" }
                if (ln != null) rPr.insertBefore(fill, ln.nextSibling) else rPr.insertBefore(fill, rPr.firstChild)
            }
        }
        if (f.font != null) {
            rPr.childElements().filter { it.localName in setOf("latin", "ea", "cs") }.forEach { rPr.removeChild(it) }
            val latin = doc.createElementNS(A, "a:latin").also { it.setAttribute("typeface", f.font) }
            val after = rPr.childElements().firstOrNull { it.localName in setOf("sym", "hlinkClick", "hlinkMouseOver", "rtl", "extLst") }
            if (after != null) rPr.insertBefore(latin, after) else rPr.appendChild(latin)
        }
    }

    /**
     * Formato solo del texto seleccionado ([start], [end]: posiciones en el texto del cuadro, con un salto de línea
     * entre párrafos), partiendo los fragmentos si hace falta, como al seleccionar con el dedo en PowerPoint.
     * La alineación y las viñetas se aplican a los párrafos tocados.
     */
    fun setTextFormatRange(slideIndex: Int, shapeId: String, start: Int, end: Int, f: TextFormat) {
        if (end <= start) { setTextFormat(slideIndex, shapeId, f); return }
        val sh = shapeById(slideIndex, shapeId) ?: throw DocxException("No se encontró la forma")
        val txBody = sh.childElements().firstOrNull { it.localName == "txBody" } ?: return
        val paraFormat = f.copy(bold = null, italic = null, underline = null, strike = null, sizePt = null, colorHex = null, font = null, grow = null)
        val runFormat = f.copy(align = null, bullets = null)
        var pos = 0
        for (p in txBody.childElements().filter { it.localName == "p" }) {
            val runs = p.childElements().filter { it.localName == "r" || it.localName == "fld" || it.localName == "br" }
            val pStart = pos
            val pLen = runs.sumOf { r -> if (r.localName == "br") 1 else r.childElements().firstOrNull { it.localName == "t" }?.textContent?.length ?: 0 }
            val pEnd = pStart + pLen
            if (pEnd >= start && pStart < end && (paraFormat.align != null || paraFormat.bullets != null)) applyParagraphFormat(p, paraFormat)
            var rp = pStart
            for (r in runs) {
                val len = if (r.localName == "br") 1 else r.childElements().firstOrNull { it.localName == "t" }?.textContent?.length ?: 0
                val a = maxOf(start, rp); val b = minOf(end, rp + len)
                if (b > a && r.localName != "br") {
                    if (r.localName == "fld") applyRunFormat(r, runFormat, null)
                    else {
                        // Parte el fragmento en antes / seleccionado / después
                        val t = r.childElements().first { it.localName == "t" }
                        val text = t.textContent
                        val i0 = a - rp; val i1 = b - rp
                        if (i1 < text.length) { val tail = r.cloneNode(true) as Element; tail.childElements().first { it.localName == "t" }.textContent = text.substring(i1); p.insertBefore(tail, r.nextSibling) }
                        if (i0 > 0) { val head = r.cloneNode(true) as Element; head.childElements().first { it.localName == "t" }.textContent = text.substring(0, i0); p.insertBefore(head, r) }
                        t.textContent = text.substring(i0, i1)
                        applyRunFormat(r, runFormat, null)
                    }
                }
                rp += len
            }
            pos = pEnd + 1
        }
        if (f.sizePt != null || f.grow != null) sh.descendants(A, "normAutofit").forEach { it.removeAttribute("fontScale"); it.removeAttribute("lnSpcReduction") }
        modified = true
    }

    private fun applyParagraphFormat(p: Element, f: TextFormat) {
        val doc = p.ownerDocument
        val pPr = p.childElements().firstOrNull { it.localName == "pPr" } ?: doc.createElementNS(A, "a:pPr").also { p.insertBefore(it, p.firstChild) }
        f.align?.let { pPr.setAttribute("algn", it) }
        f.bullets?.let { b ->
            pPr.childElements().filter { it.localName in setOf("buNone", "buChar", "buAutoNum", "buFont", "buClr", "buSzPct", "buBlip") }.forEach { pPr.removeChild(it) }
            val before = pPr.childElements().firstOrNull { it.localName in setOf("tabLst", "defRPr", "extLst") }
            fun add(e: Element) { if (before != null) pPr.insertBefore(e, before) else pPr.appendChild(e) }
            when (b) {
                BulletKind.NONE -> { add(doc.createElementNS(A, "a:buNone")); pPr.setAttribute("marL", "0"); pPr.setAttribute("indent", "0") }
                BulletKind.BULLET -> {
                    add(doc.createElementNS(A, "a:buFont").also { it.setAttribute("typeface", "Arial") })
                    add(doc.createElementNS(A, "a:buChar").also { it.setAttribute("char", "•") })
                    pPr.setAttribute("marL", "285750"); pPr.setAttribute("indent", "-285750")
                }
                BulletKind.NUMBER -> {
                    add(doc.createElementNS(A, "a:buFont").also { it.setAttribute("typeface", "+mj-lt") })
                    add(doc.createElementNS(A, "a:buAutoNum").also { it.setAttribute("type", "arabicPeriod") })
                    pPr.setAttribute("marL", "342900"); pPr.setAttribute("indent", "-342900")
                }
            }
        }
    }

    /** Texto de una celda de una tabla (fila y columna desde 0). */
    fun setTableCell(slideIndex: Int, shapeId: String, row: Int, col: Int, text: String) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val tc = sh.descendants(A, "tr").getOrNull(row)?.childElements()?.filter { it.localName == "tc" }?.getOrNull(col) ?: return
        val txBody = tc.childElements().firstOrNull { it.localName == "txBody" } ?: return
        editTextBody(txBody, text)
        modified = true
    }

    internal fun spPrOf(sh: Element): Element = sh.childElements().firstOrNull { it.localName == "spPr" }
        ?: throw DocxException("Este objeto no tiene formato de forma")

    /** Relleno de la forma: color RRGGBB, "" sin relleno. */
    fun setShapeFill(slideIndex: Int, shapeId: String, hex: String) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val spPr = spPrOf(sh); val doc = sh.ownerDocument
        spPr.childElements().filter { it.localName in setOf("noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill") }.forEach { spPr.removeChild(it) }
        val fill = if (hex.isEmpty()) doc.createElementNS(A, "a:noFill") else doc.createElementNS(A, "a:solidFill").also { f ->
            f.appendChild(doc.createElementNS(A, "a:srgbClr").also { it.setAttribute("val", hex.uppercase()) })
        }
        // Después de la geometría y antes de la línea
        val after = spPr.childElements().lastOrNull { it.localName in setOf("xfrm", "custGeom", "prstGeom") }
        if (after != null) spPr.insertBefore(fill, after.nextSibling) else spPr.insertBefore(fill, spPr.firstChild)
        modified = true
    }

    /** Contorno: color RRGGBB ("" sin contorno) y grosor en puntos. */
    fun setShapeLine(slideIndex: Int, shapeId: String, hex: String, widthPt: Float? = null) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val spPr = spPrOf(sh); val doc = sh.ownerDocument
        val old = spPr.childElements().firstOrNull { it.localName == "ln" }
        old?.let { spPr.removeChild(it) }
        val ln = doc.createElementNS(A, "a:ln")
        if (hex.isEmpty()) ln.appendChild(doc.createElementNS(A, "a:noFill")) else {
            ln.setAttribute("w", old?.getAttribute("w")?.takeIf { it.isNotEmpty() && widthPt == null } ?: ((widthPt ?: 1.5f) * 12700).toInt().toString())
            ln.appendChild(doc.createElementNS(A, "a:solidFill").also { f -> f.appendChild(doc.createElementNS(A, "a:srgbClr").also { it.setAttribute("val", hex.uppercase()) }) })
            old?.childElements()?.filter { it.localName in setOf("prstDash", "custDash", "round", "bevel", "miter", "headEnd", "tailEnd") }?.forEach { ln.appendChild(it) }
        }
        val after = spPr.childElements().firstOrNull { it.localName in setOf("effectLst", "effectDag", "scene3d", "sp3d", "extLst") }
        if (after != null) spPr.insertBefore(ln, after) else spPr.appendChild(ln)
        modified = true
    }

    /** Gira la forma (grados en el sentido de las agujas del reloj, sumados al giro que tenga). */
    fun rotateShape(slideIndex: Int, shapeId: String, deltaDeg: Float) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val xfrm = (if (sh.localName == "graphicFrame") sh else spPrOf(sh)).childElements().firstOrNull { it.localName == "xfrm" } ?: return
        val cur = (xfrm.getAttribute("rot").toFloatOrNull() ?: 0f) / 60000f
        val n = (((cur + deltaDeg) % 360f) + 360f) % 360f
        if (n == 0f) xfrm.removeAttribute("rot") else xfrm.setAttribute("rot", (n * 60000).toInt().toString())
        modified = true
    }

    /** Traer al frente (true) o enviar al fondo (false). */
    fun arrange(slideIndex: Int, shapeId: String, toFront: Boolean) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val tree = sh.parentNode as Element
        tree.removeChild(sh)
        if (toFront) tree.appendChild(sh)
        else {
            // Después de las propiedades del grupo (nvGrpSpPr, grpSpPr), que deben ir primero
            val first = tree.childElements().firstOrNull { it.localName !in setOf("nvGrpSpPr", "grpSpPr") }
            if (first != null) tree.insertBefore(sh, first) else tree.appendChild(sh)
        }
        modified = true
    }

    /** Copia de la forma, un poco desplazada; devuelve su id. */
    fun duplicateShape(slideIndex: Int, shapeId: String): String {
        val sh = shapeById(slideIndex, shapeId) ?: throw DocxException("No se encontró la forma")
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val copy = sh.cloneNode(true) as Element
        val id = nextShapeId(root)
        copy.descendants(PML, "cNvPr").firstOrNull()?.let { it.setAttribute("id", id.toString()); it.setAttribute("name", it.getAttribute("name") + " (copia)") }
        // Un marcador de posición duplicado pasa a ser una forma normal
        copy.descendants(PML, "ph").forEach { it.parentNode.removeChild(it) }
        val off = copy.descendants(A, "off").firstOrNull()
        off?.let { o ->
            o.setAttribute("x", ((o.getAttribute("x").toLongOrNull() ?: 0) + widthEmu / 40).toString())
            o.setAttribute("y", ((o.getAttribute("y").toLongOrNull() ?: 0) + heightEmu / 40).toString())
        }
        if (off == null) {
            // Hereda la posición: se copia la del diseño para poder desplazarla
            readSlide(slideIndex).items.firstOrNull { (it as? SlideItem.Text)?.shapeId == shapeId }?.frame?.let { f ->
                val spPr = spPrOf(copy); val doc = copy.ownerDocument
                val xfrm = doc.createElementNS(A, "a:xfrm")
                xfrm.appendChild(doc.createElementNS(A, "a:off").also { it.setAttribute("x", ((f.x + 0.025f) * widthEmu).toLong().toString()); it.setAttribute("y", ((f.y + 0.025f) * heightEmu).toLong().toString()) })
                xfrm.appendChild(doc.createElementNS(A, "a:ext").also { it.setAttribute("cx", (f.w * widthEmu).toLong().toString()); it.setAttribute("cy", (f.h * heightEmu).toLong().toString()) })
                spPr.insertBefore(xfrm, spPr.firstChild)
            }
        }
        sh.parentNode.insertBefore(copy, sh.nextSibling)
        modified = true
        return id.toString()
    }

    /** Insertar > Formas: forma con el estilo del tema (relleno de color de énfasis y texto blanco, como PowerPoint). */
    fun addShape(slideIndex: Int, kind: ShapeKind): String {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val id = nextShapeId(root)
        val line = kind == ShapeKind.LINE || kind == ShapeKind.ARROW || kind == ShapeKind.DOUBLE_ARROW
        val ends = (if (kind == ShapeKind.DOUBLE_ARROW) """<a:headEnd type="triangle"/>""" else "") + (if (line && kind != ShapeKind.LINE) """<a:tailEnd type="triangle"/>""" else "")
        val cx = if (line) widthEmu / 3 else widthEmu / 4; val cy = if (line) 0L else if (kind in setOf(ShapeKind.RIGHT_ARROW, ShapeKind.LEFT_ARROW, ShapeKind.LEFT_RIGHT_ARROW, ShapeKind.FLOW_START)) heightEmu / 6 else heightEmu / 4
        val x = (widthEmu - cx) / 2; val y = (heightEmu - cy) / 2
        val xml = if (line) """<p:cxnSp xmlns:a="$A" xmlns:p="$PML"><p:nvCxnSpPr><p:cNvPr id="$id" name="Conector $id"/><p:cNvCxnSpPr/><p:nvPr/></p:nvCxnSpPr>""" +
            """<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="0"/></a:xfrm><a:prstGeom prst="${kind.prst}"><a:avLst/></a:prstGeom><a:ln w="28575"><a:solidFill><a:schemeClr val="accent1"/></a:solidFill>$ends</a:ln></p:spPr>""" +
            """<p:style><a:lnRef idx="1"><a:schemeClr val="accent1"/></a:lnRef><a:fillRef idx="0"><a:schemeClr val="accent1"/></a:fillRef><a:effectRef idx="0"><a:schemeClr val="accent1"/></a:effectRef><a:fontRef idx="minor"><a:schemeClr val="tx1"/></a:fontRef></p:style></p:cxnSp>"""
        else """<p:sp xmlns:a="$A" xmlns:p="$PML"><p:nvSpPr><p:cNvPr id="$id" name="${escapeXml(kind.label)} $id"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>""" +
            """<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="${kind.prst}"><a:avLst/></a:prstGeom></p:spPr>""" +
            """<p:style><a:lnRef idx="2"><a:schemeClr val="accent1"><a:shade val="15000"/></a:schemeClr></a:lnRef><a:fillRef idx="1"><a:schemeClr val="accent1"/></a:fillRef>""" +
            """<a:effectRef idx="0"><a:schemeClr val="accent1"/></a:effectRef><a:fontRef idx="minor"><a:schemeClr val="lt1"/></a:fontRef></p:style>""" +
            """<p:txBody><a:bodyPr rtlCol="0" anchor="ctr"/><a:lstStyle/><a:p><a:pPr algn="ctr"/><a:endParaRPr lang="es-ES" dirty="0"/></a:p></p:txBody></p:sp>"""
        val el = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true) as Element
        spTree(slideIndex).appendChild(el)
        modified = true
        return id.toString()
    }

    /** Insertar > Tabla: con el estilo de tabla habitual de PowerPoint (encabezado de color y filas alternas). */
    fun addTable(slideIndex: Int, rows: Int, cols: Int): String {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val id = nextShapeId(root)
        val cx = widthEmu * 8 / 10; val rowH = 370840L; val cy = rowH * rows
        val colW = cx / cols
        val sb = StringBuilder()
        sb.append("""<p:graphicFrame xmlns:a="$A" xmlns:p="$PML"><p:nvGraphicFramePr><p:cNvPr id="$id" name="Tabla $id"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>""")
        sb.append("""<p:xfrm><a:off x="${(widthEmu - cx) / 2}" y="${(heightEmu - cy) / 2}"/><a:ext cx="$cx" cy="$cy"/></p:xfrm>""")
        sb.append("""<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr firstRow="1" bandRow="1"><a:tableStyleId>{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}</a:tableStyleId></a:tblPr><a:tblGrid>""")
        repeat(cols) { sb.append("""<a:gridCol w="$colW"/>""") }
        sb.append("</a:tblGrid>")
        repeat(rows) { r ->
            sb.append("""<a:tr h="$rowH">""")
            repeat(cols) { c ->
                val t = if (r == 0) "Columna ${c + 1}" else ""
                sb.append("""<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p>""" + (if (t.isNotEmpty()) """<a:r><a:rPr lang="es-ES" dirty="0"/><a:t>$t</a:t></a:r>""" else "") +
                    """<a:endParaRPr lang="es-ES" dirty="0"/></a:p></a:txBody><a:tcPr/></a:tc>""")
            }
            sb.append("</a:tr>")
        }
        sb.append("</a:tbl></a:graphicData></a:graphic></p:graphicFrame>")
        val el = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(sb.toString().toByteArray()).documentElement, true) as Element
        spTree(slideIndex).appendChild(el)
        modified = true
        return id.toString()
    }

    /** Texto de las celdas de una tabla (filas separadas por saltos de línea y columnas por tabuladores). */
    fun tableText(slideIndex: Int, shapeId: String): String {
        val sh = shapeById(slideIndex, shapeId) ?: return ""
        return sh.descendants(A, "tr").joinToString("\n") { tr -> tr.childElements().filter { it.localName == "tc" }
            .joinToString("\t") { tc -> tc.descendants(A, "t").joinToString("") { it.textContent ?: "" } } }
    }

    fun setTableText(slideIndex: Int, shapeId: String, text: String) {
        val sh = shapeById(slideIndex, shapeId) ?: return
        val rows = text.split('\n').map { it.split('\t') }
        sh.descendants(A, "tr").forEachIndexed { ri, tr ->
            tr.childElements().filter { it.localName == "tc" }.forEachIndexed { ci, tc ->
                val p = tc.descendants(A, "p").firstOrNull() ?: return@forEachIndexed
                tc.descendants(A, "p").drop(1).forEach { it.parentNode.removeChild(it) }
                setParagraphText(p, rows.getOrNull(ri)?.getOrNull(ci) ?: "")
            }
        }
        modified = true
    }

    /** Insertar > Gráfico: con los datos escritos en el propio gráfico. */
    fun addChart(slideIndex: Int, kind: ChartKind, title: String, categories: List<String>, series: List<ChartSeries>): String {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        val id = nextShapeId(root)
        val chartPart = pkg.uniqueName("ppt/charts/chart1.xml")
        pkg.putXml(chartPart, com.docufusion.core.docx.Xml.parse(chartXml(kind, title, categories, series).toByteArray()))
        pkg.setOverride(chartPart, "application/vnd.openxmlformats-officedocument.drawingml.chart+xml")
        val rid = pkg.rels(slideParts[slideIndex]).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart", chartPart)
        val cx = widthEmu * 7 / 10; val cy = heightEmu * 6 / 10
        val xml = """<p:graphicFrame xmlns:a="$A" xmlns:p="$PML" xmlns:r="${Ns.R}"><p:nvGraphicFramePr><p:cNvPr id="$id" name="Gráfico $id"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>""" +
            """<p:xfrm><a:off x="${(widthEmu - cx) / 2}" y="${(heightEmu - cy) * 2 / 3}"/><a:ext cx="$cx" cy="$cy"/></p:xfrm>""" +
            """<a:graphic><a:graphicData uri="$CHART"><c:chart xmlns:c="$CHART" r:id="$rid"/></a:graphicData></a:graphic></p:graphicFrame>"""
        val el = root.ownerDocument.importNode(com.docufusion.core.docx.Xml.parse(xml.toByteArray()).documentElement, true) as Element
        spTree(slideIndex).appendChild(el)
        modified = true
        return id.toString()
    }

    private fun chartXml(kind: ChartKind, title: String, cats: List<String>, series: List<ChartSeries>): String {
        val colors = listOf("4472C4", "ED7D31", "A5A5A5", "FFC000", "5B9BD5", "70AD47")
        val sb = StringBuilder()
        sb.append("""<c:chartSpace xmlns:c="$CHART" xmlns:a="$A" xmlns:r="${Ns.R}"><c:roundedCorners val="0"/><c:chart>""")
        if (title.isNotBlank()) sb.append("""<c:title><c:tx><c:rich><a:bodyPr/><a:p><a:r><a:t>${escapeXml(title)}</a:t></a:r></a:p></c:rich></c:tx><c:overlay val="0"/></c:title>""")
        sb.append("""<c:autoTitleDeleted val="${if (title.isBlank()) 1 else 0}"/><c:plotArea><c:layout/>""")
        val group = when (kind) { ChartKind.LINE -> "lineChart"; ChartKind.PIE -> "pieChart"; ChartKind.AREA -> "areaChart"; else -> "barChart" }
        sb.append("<c:$group>")
        if (group == "barChart") sb.append("""<c:barDir val="${if (kind == ChartKind.BAR) "bar" else "col"}"/><c:grouping val="clustered"/>""")
        if (group == "lineChart" || group == "areaChart") sb.append("""<c:grouping val="standard"/>""")
        sb.append("""<c:varyColors val="${if (kind == ChartKind.PIE) 1 else 0}"/>""")
        series.forEachIndexed { i, s ->
            sb.append("""<c:ser><c:idx val="$i"/><c:order val="$i"/><c:tx><c:v>${escapeXml(s.name)}</c:v></c:tx>""")
            if (kind != ChartKind.PIE) {
                val col = colors[i % colors.size]
                sb.append(if (kind == ChartKind.LINE) """<c:spPr><a:ln w="28575"><a:solidFill><a:srgbClr val="$col"/></a:solidFill></a:ln></c:spPr><c:marker><c:symbol val="none"/></c:marker>"""
                    else """<c:spPr><a:solidFill><a:srgbClr val="$col"/></a:solidFill></c:spPr>""")
            }
            if (group == "barChart") sb.append("""<c:invertIfNegative val="0"/>""")
            sb.append("""<c:cat><c:strLit><c:ptCount val="${cats.size}"/>""")
            cats.forEachIndexed { k, c -> sb.append("""<c:pt idx="$k"><c:v>${escapeXml(c)}</c:v></c:pt>""") }
            sb.append("""</c:strLit></c:cat><c:val><c:numLit><c:formatCode>General</c:formatCode><c:ptCount val="${s.values.size}"/>""")
            s.values.forEachIndexed { k, v -> if (v != null) sb.append("""<c:pt idx="$k"><c:v>$v</c:v></c:pt>""") }
            sb.append("</c:numLit></c:val>")
            if (group == "lineChart") sb.append("""<c:smooth val="0"/>""")
            sb.append("</c:ser>")
        }
        if (group == "barChart") sb.append("""<c:gapWidth val="150"/>""")
        if (group == "lineChart") sb.append("""<c:marker val="1"/>""")
        if (kind == ChartKind.PIE) sb.append("""<c:firstSliceAng val="0"/></c:$group>""")
        else sb.append("""<c:axId val="111"/><c:axId val="222"/></c:$group>""" +
            """<c:catAx><c:axId val="111"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="${if (kind == ChartKind.BAR) "l" else "b"}"/><c:numFmt formatCode="General" sourceLinked="0"/><c:tickLblPos val="nextTo"/><c:crossAx val="222"/><c:crosses val="autoZero"/><c:auto val="1"/><c:lblAlgn val="ctr"/><c:lblOffset val="100"/><c:noMultiLvlLbl val="0"/></c:catAx>""" +
            """<c:valAx><c:axId val="222"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="${if (kind == ChartKind.BAR) "b" else "l"}"/><c:majorGridlines/><c:numFmt formatCode="General" sourceLinked="0"/><c:tickLblPos val="nextTo"/><c:crossAx val="111"/><c:crosses val="autoZero"/><c:crossBetween val="between"/></c:valAx>""")
        sb.append("""</c:plotArea><c:legend><c:legendPos val="b"/><c:overlay val="0"/></c:legend><c:plotVisOnly val="1"/><c:dispBlanksAs val="gap"/></c:chart></c:chartSpace>""")
        return sb.toString()
    }

    // ================================================================== diapositivas: ocultar, notas, pie y tema

    fun setHidden(slideIndex: Int, hidden: Boolean) {
        val root = pkg.xml(slideParts[slideIndex]).documentElement
        if (hidden) root.setAttribute("show", "0") else root.removeAttribute("show")
        modified = true
    }

    /** Notas del orador: crea la página de notas (y el patrón de notas) si la diapositiva no tiene. */
    fun setNotes(slideIndex: Int, text: String) {
        val part = slideParts[slideIndex]
        val notesPart = related(part, "notesSlide") ?: createNotesSlide(slideIndex)
        val root = pkg.xml(notesPart).documentElement
        val body = root.descendants(PML, "sp").firstOrNull { sp -> sp.descendants(PML, "ph").firstOrNull()?.getAttribute("type") == "body" }
            ?: throw DocxException("La página de notas no tiene cuadro de texto")
        val doc = root.ownerDocument
        val txBody = body.childElements().firstOrNull { it.localName == "txBody" } ?: doc.createElementNS(PML, "p:txBody").also { tb ->
            tb.appendChild(doc.createElementNS(A, "a:bodyPr")); tb.appendChild(doc.createElementNS(A, "a:lstStyle")); body.appendChild(tb)
        }
        txBody.childElements().filter { it.localName == "p" }.forEach { txBody.removeChild(it) }
        for (line in text.split('\n')) {
            val p = doc.createElementNS(A, "a:p")
            if (line.isNotEmpty()) {
                val r = doc.createElementNS(A, "a:r")
                r.appendChild(doc.createElementNS(A, "a:rPr").also { it.setAttribute("lang", "es-ES"); it.setAttribute("dirty", "0") })
                r.appendChild(doc.createElementNS(A, "a:t").also { it.textContent = line })
                p.appendChild(r)
            }
            txBody.appendChild(p)
        }
        modified = true
    }

    private fun createNotesSlide(slideIndex: Int): String {
        val pres = pkg.xml(main).documentElement
        val master = related(main, "notesMaster") ?: run {
            // Patrón de notas mínimo, con el mismo tema que las diapositivas
            val m = pkg.uniqueName("ppt/notesMasters/notesMaster1.xml")
            val xml = """<p:notesMaster xmlns:a="$A" xmlns:p="$PML" xmlns:r="${Ns.R}"><p:cSld><p:bg><p:bgRef idx="1001"><a:schemeClr val="bg1"/></p:bgRef></p:bg><p:spTree>""" +
                """<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>""" +
                """<p:sp><p:nvSpPr><p:cNvPr id="2" name="Imagen de diapositiva"/><p:cNvSpPr><a:spLocks noGrp="1" noRot="1" noChangeAspect="1"/></p:cNvSpPr><p:nvPr><p:ph type="sldImg" idx="2"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm><a:off x="685800" y="1143000"/><a:ext cx="5486400" cy="3086100"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/><a:ln w="12700"><a:solidFill><a:prstClr val="black"/></a:solidFill></a:ln></p:spPr></p:sp>""" +
                """<p:sp><p:nvSpPr><p:cNvPr id="3" name="Notas"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr><p:ph type="body" sz="quarter" idx="3"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm><a:off x="685800" y="4400550"/><a:ext cx="5486400" cy="3600450"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang="es-ES"/></a:p></p:txBody></p:sp>""" +
                """</p:spTree></p:cSld><p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>""" +
                """<p:notesStyle><a:lvl1pPr marL="0" algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1"><a:defRPr sz="1200" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill><a:latin typeface="+mn-lt"/><a:ea typeface="+mn-ea"/><a:cs typeface="+mn-cs"/></a:defRPr></a:lvl1pPr></p:notesStyle></p:notesMaster>"""
            pkg.putXml(m, com.docufusion.core.docx.Xml.parse(xml.toByteArray()))
            pkg.setOverride(m, "application/vnd.openxmlformats-officedocument.presentationml.notesMaster+xml")
            val theme = slideParts.firstOrNull()?.let { related(it, "slideLayout") }?.let { related(it, "slideMaster") }?.let { related(it, "theme") }
            if (theme != null) {
                // Cada patrón con su propio tema (copia del de las diapositivas)
                val t2 = pkg.uniqueName("ppt/theme/theme1.xml")
                pkg.putBytes(t2, pkg.bytes(theme))
                pkg.setOverride(t2, "application/vnd.openxmlformats-officedocument.theme+xml")
                pkg.rels(m).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme", t2)
            }
            val rid = pkg.rels(main).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster", m)
            // <p:notesMasterIdLst> va justo después de sldMasterIdLst
            val lst = pres.ownerDocument.createElementNS(PML, "p:notesMasterIdLst")
            lst.appendChild(pres.ownerDocument.createElementNS(PML, "p:notesMasterId").also { it.setAttributeNS(Ns.R, "r:id", rid) })
            val after = pres.childElements().firstOrNull { it.localName == "sldMasterIdLst" }
            if (after != null) pres.insertBefore(lst, after.nextSibling) else pres.insertBefore(lst, pres.firstChild)
            m
        }
        val n = pkg.uniqueName("ppt/notesSlides/notesSlide1.xml")
        val xml = """<p:notes xmlns:a="$A" xmlns:p="$PML" xmlns:r="${Ns.R}"><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>""" +
            """<p:sp><p:nvSpPr><p:cNvPr id="2" name="Imagen de diapositiva"/><p:cNvSpPr><a:spLocks noGrp="1" noRot="1" noChangeAspect="1"/></p:cNvSpPr><p:nvPr><p:ph type="sldImg"/></p:nvPr></p:nvSpPr><p:spPr/></p:sp>""" +
            """<p:sp><p:nvSpPr><p:cNvPr id="3" name="Notas"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr><p:ph type="body" idx="1"/></p:nvPr></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/><a:p/></p:txBody></p:sp>""" +
            """</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:notes>"""
        pkg.putXml(n, com.docufusion.core.docx.Xml.parse(xml.toByteArray()))
        pkg.setOverride(n, "application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml")
        pkg.rels(n).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster", master)
        pkg.rels(n).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide", slideParts[slideIndex])
        pkg.rels(slideParts[slideIndex]).addToPart("http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide", n)
        return n
    }

    /**
     * Insertar > Encabezado y pie de página: texto del pie, número de diapositiva y fecha en todas las diapositivas
     * (copiando los marcadores del diseño para que queden en su sitio y con su estilo).
     */
    fun setHeaderFooter(footer: String?, slideNumber: Boolean, date: Boolean) {
        val today = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        for ((i, part) in slideParts.withIndex()) {
            val root = pkg.xml(part).documentElement
            val tree = root.descendants(PML, "spTree").first()
            val layout = related(part, "slideLayout")?.let { pkg.xml(it).documentElement }
            val master = related(part, "slideLayout")?.let { related(it, "slideMaster") }?.let { pkg.xml(it).documentElement }
            for ((type, on, text) in listOf(Triple("ftr", footer != null, footer ?: ""), Triple("sldNum", slideNumber, (i + 1).toString()), Triple("dt", date, today))) {
                // Quita el que hubiera
                tree.childElements().filter { it.localName == "sp" && it.descendants(PML, "ph").firstOrNull()?.getAttribute("type") == type }.forEach { tree.removeChild(it) }
                if (!on) continue
                val src = listOfNotNull(layout, master).firstNotNullOfOrNull { l ->
                    l.descendants(PML, "sp").firstOrNull { it.descendants(PML, "ph").firstOrNull()?.getAttribute("type") == type }
                } ?: continue
                val sp = root.ownerDocument.importNode(src, true) as Element
                sp.descendants(PML, "cNvPr").firstOrNull()?.setAttribute("id", nextShapeId(root).toString())
                // Posición heredada del diseño (sin repetirla)
                sp.childElements().firstOrNull { it.localName == "spPr" }?.let { spPr -> spPr.childElements().toList().forEach { spPr.removeChild(it) } }
                val txBody = sp.childElements().firstOrNull { it.localName == "txBody" } ?: continue
                val doc = root.ownerDocument
                val paras = txBody.childElements().filter { it.localName == "p" }
                paras.drop(1).forEach { txBody.removeChild(it) }
                val p = paras.firstOrNull() ?: doc.createElementNS(A, "a:p").also { txBody.appendChild(it) }
                p.childElements().filter { it.localName in setOf("r", "fld", "br", "endParaRPr") }.forEach { p.removeChild(it) }
                if (type == "sldNum") {
                    val fld = doc.createElementNS(A, "a:fld")
                    fld.setAttribute("id", "{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}"); fld.setAttribute("type", "slidenum")
                    fld.appendChild(doc.createElementNS(A, "a:rPr").also { it.setAttribute("lang", "es-ES") })
                    fld.appendChild(doc.createElementNS(A, "a:t").also { it.textContent = text })
                    p.appendChild(fld)
                } else {
                    val r = doc.createElementNS(A, "a:r")
                    r.appendChild(doc.createElementNS(A, "a:rPr").also { it.setAttribute("lang", "es-ES") })
                    r.appendChild(doc.createElementNS(A, "a:t").also { it.textContent = text })
                    p.appendChild(r)
                }
                tree.appendChild(sp)
            }
        }
        modified = true
    }

    /** Diseño > Temas: cambia los colores y las letras del tema de toda la presentación. */
    fun applyTheme(preset: ThemePreset) {
        val themes = slideParts.mapNotNull { related(it, "slideLayout")?.let { l -> related(l, "slideMaster") }?.let { m -> related(m, "theme") } }.distinct()
        val names = listOf("dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6")
        for (t in themes) {
            val root = pkg.xml(t).documentElement
            val doc = root.ownerDocument
            root.descendants(A, "clrScheme").firstOrNull()?.let { cs ->
                cs.setAttribute("name", preset.label)
                names.forEachIndexed { i, n ->
                    val el = cs.childElements().firstOrNull { it.localName == n } ?: return@forEachIndexed
                    el.childElements().forEach { el.removeChild(it) }
                    el.appendChild(doc.createElementNS(A, "a:srgbClr").also { it.setAttribute("val", preset.colors[i]) })
                }
            }
            root.descendants(A, "fontScheme").firstOrNull()?.let { fs ->
                fs.setAttribute("name", preset.label)
                fs.childElements().firstOrNull { it.localName == "majorFont" }?.childElements()?.firstOrNull { it.localName == "latin" }?.setAttribute("typeface", preset.major)
                fs.childElements().firstOrNull { it.localName == "minorFont" }?.childElements()?.firstOrNull { it.localName == "latin" }?.setAttribute("typeface", preset.minor)
            }
        }
        modified = true
    }

    /** Diseño > Tamaño de diapositiva: cambia el tamaño y ajusta todas las formas a la nueva proporción. */
    fun resizeSlides(cx: Long, cy: Long) {
        val sx = cx.toDouble() / widthEmu; val sy = cy.toDouble() / heightEmu
        val parts = slideParts + slideParts.mapNotNull { related(it, "slideLayout") }.distinct() +
            slideParts.mapNotNull { related(it, "slideLayout")?.let { l -> related(l, "slideMaster") } }.distinct()
        for (part in parts.distinct()) {
            val root = pkg.xml(part).documentElement
            val tree = root.descendants(PML, "spTree").firstOrNull() ?: continue
            for (sh in tree.childElements()) {
                val xfrm = (if (sh.localName == "graphicFrame") sh.childElements().firstOrNull { it.localName == "xfrm" }
                    else sh.childElements().firstOrNull { it.localName in setOf("spPr", "grpSpPr") }?.childElements()?.firstOrNull { it.localName == "xfrm" }) ?: continue
                xfrm.childElements().firstOrNull { it.localName == "off" }?.let { o ->
                    o.setAttribute("x", ((o.getAttribute("x").toLongOrNull() ?: 0) * sx).toLong().toString())
                    o.setAttribute("y", ((o.getAttribute("y").toLongOrNull() ?: 0) * sy).toLong().toString())
                }
                xfrm.childElements().firstOrNull { it.localName == "ext" }?.let { e ->
                    e.setAttribute("cx", ((e.getAttribute("cx").toLongOrNull() ?: 0) * sx).toLong().toString())
                    e.setAttribute("cy", ((e.getAttribute("cy").toLongOrNull() ?: 0) * sy).toLong().toString())
                }
            }
        }
        setSlideSize(cx, cy)
    }

    fun save(out: OutputStream) { pkg.save(out); modified = false }

    override fun close() = pkg.close()
}

private const val CHART = "http://schemas.openxmlformats.org/drawingml/2006/chart"
private const val DGM = "http://schemas.openxmlformats.org/drawingml/2006/diagram"
private const val DSP = "http://schemas.microsoft.com/office/drawingml/2008/diagram"

/** "Sin relleno" indicado expresamente (distinto de no indicar nada). */
private val NONE = PFill.Solid(0)
private val FILL_NAMES = setOf("noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill")

private val PRESET = mapOf("black" to "000000", "white" to "FFFFFF", "red" to "FF0000", "blue" to "0000FF", "green" to "008000",
    "yellow" to "FFFF00", "gray" to "808080", "orange" to "FFA500")
