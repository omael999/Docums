package com.docufusion.core.docx

import org.w3c.dom.Element

/** Aspecto efectivo de un fragmento de texto, para mostrarlo en el editor. */
data class RunLook(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val sizePt: Float = 11f,
    val colorHex: String? = null,
    val highlightHex: String? = null,
    val font: String? = null,
    val superscript: Boolean = false,
    val subscript: Boolean = false,
    val caps: Boolean = false,
)

enum class Alignment { LEFT, CENTER, RIGHT, JUSTIFY }

data class ParagraphLook(
    val styleId: String?,
    val styleName: String?,
    val alignment: Alignment,
    val outlineLevel: Int?,          // 0 = Título 1
    val indentLeftTwips: Int,
    val firstLineTwips: Int,
    val spaceBeforeTwips: Int,
    val spaceAfterTwips: Int,
    val numId: String?,
    val ilvl: Int,
    val markLook: RunLook,
    /** Interlineado múltiple (1.0 = sencillo) o null si es exacto/mínimo. */
    val lineSpacing: Float? = 1f,
    val lineExactPt: Float? = null,
)

data class StyleInfo(val id: String, val name: String, val type: String, val outlineLevel: Int?)

/**
 * Resuelve la herencia de estilos de Word (docDefaults → estilo de párrafo → estilo de carácter
 * → formato directo) de forma simplificada, suficiente para pintar el documento en pantalla.
 */
class StyleResolver(private val stylesRoot: Element?, private val theme: ThemeInfo?) {
    private val styles: Map<String, Element> =
        stylesRoot?.childrenW("style")?.associateBy { it.wAttr("styleId") ?: "" } ?: emptyMap()

    val defaultParagraphStyle: String? = stylesRoot?.childrenW("style")
        ?.firstOrNull { it.wAttr("type") == "paragraph" && it.wAttr("default").let { d -> d == "1" || d == "true" } }
        ?.wAttr("styleId")

    fun paragraphStyles(): List<StyleInfo> = styles.values
        .filter { it.wAttr("type") == "paragraph" && it.childW("hidden") == null && it.childW("semiHidden") == null }
        .map { s ->
            val id = s.wAttr("styleId")!!
            StyleInfo(id, displayName(id), "paragraph", outlineLevelOfStyle(id))
        }
        .sortedWith(compareBy({ it.outlineLevel ?: 99 }, { it.name.lowercase() }))

    fun hasStyle(id: String) = styles.containsKey(id)

    fun findStyleByName(vararg names: String): String? {
        val lower = names.map { it.lowercase() }
        return styles.values.firstOrNull { (it.childW("name")?.wAttr("val")?.lowercase() ?: "") in lower }?.wAttr("styleId")
    }

    fun displayName(id: String): String {
        val raw = styles[id]?.childW("name")?.wAttr("val") ?: id
        return BUILT_IN_NAMES[raw.lowercase()] ?: raw
    }

    private fun chain(id: String?): List<Element> {
        val out = ArrayList<Element>()
        var cur = id
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur)) {
            val s = styles[cur] ?: break
            out.add(0, s)
            cur = s.childW("basedOn")?.wAttr("val")
        }
        return out
    }

    private fun outlineLevelOfStyle(id: String): Int? =
        chain(id).mapNotNull { it.childW("pPr")?.childW("outlineLvl")?.wAttr("val")?.toIntOrNull() }.lastOrNull()
            ?.takeIf { it in 0..8 }

    private fun docDefaultsRPr(): Element? = stylesRoot?.childW("docDefaults")?.childW("rPrDefault")?.childW("rPr")
    private fun docDefaultsPPr(): Element? = stylesRoot?.childW("docDefaults")?.childW("pPrDefault")?.childW("pPr")

    fun paragraphLook(p: Element): ParagraphLook {
        val pPr = p.childW("pPr")
        val styleId = pPr?.childW("pStyle")?.wAttr("val") ?: defaultParagraphStyle
        val layers = ArrayList<Element>()
        docDefaultsPPr()?.let { layers.add(it) }
        chain(styleId).forEach { s -> s.childW("pPr")?.let { layers.add(it) } }
        pPr?.let { layers.add(it) }

        var align = Alignment.LEFT
        var outline: Int? = null
        var indLeft = 0; var firstLine = 0; var before = 0; var after = 0
        var numId: String? = null; var ilvl = 0
        var lineMult: Float? = 1f; var lineExact: Float? = null
        for (l in layers) {
            l.childW("jc")?.wAttr("val")?.let {
                align = when (it) {
                    "center" -> Alignment.CENTER
                    "right", "end" -> Alignment.RIGHT
                    "both", "distribute", "lowKashida", "mediumKashida", "highKashida" -> Alignment.JUSTIFY
                    else -> Alignment.LEFT
                }
            }
            l.childW("outlineLvl")?.wAttr("val")?.toIntOrNull()?.let { outline = it.takeIf { v -> v in 0..8 } }
            l.childW("ind")?.let { ind ->
                (ind.wAttr("left") ?: ind.wAttr("start"))?.toIntOrNull()?.let { indLeft = it }
                ind.wAttr("firstLine")?.toIntOrNull()?.let { firstLine = it }
                ind.wAttr("hanging")?.toIntOrNull()?.let { firstLine = -it }
            }
            l.childW("spacing")?.let { sp ->
                sp.wAttr("before")?.toIntOrNull()?.let { before = it }
                sp.wAttr("after")?.toIntOrNull()?.let { after = it }
                sp.wAttr("line")?.toIntOrNull()?.let { line ->
                    when (sp.wAttr("lineRule") ?: "auto") {
                        "auto" -> { lineMult = line / 240f; lineExact = null }
                        else -> { lineMult = null; lineExact = line / 20f }
                    }
                }
            }
            l.childW("numPr")?.let { np ->
                np.childW("numId")?.wAttr("val")?.let { numId = it.takeIf { v -> v != "0" } }
                np.childW("ilvl")?.wAttr("val")?.toIntOrNull()?.let { ilvl = it }
            }
        }
        val mark = runLook(p, null)
        return ParagraphLook(styleId, styleId?.let { displayName(it) }, align, outline, indLeft, firstLine,
            before, after, numId, ilvl, mark, lineMult, lineExact)
    }

    /** Aspecto efectivo de un run dentro del párrafo [p]. */
    fun runLook(p: Element, run: Element?): RunLook {
        val pStyle = p.childW("pPr")?.childW("pStyle")?.wAttr("val") ?: defaultParagraphStyle
        val layers = ArrayList<Element>()
        docDefaultsRPr()?.let { layers.add(it) }
        chain(pStyle).forEach { s -> s.childW("rPr")?.let { layers.add(it) } }
        val rPr = run?.childW("rPr")
        rPr?.childW("rStyle")?.wAttr("val")?.let { rs -> chain(rs).forEach { s -> s.childW("rPr")?.let { layers.add(it) } } }
        rPr?.let { layers.add(it) }

        var look = RunLook(sizePt = 10f)
        for (l in layers) {
            for (c in l.childElements()) {
                if (c.namespaceURI != Ns.W) continue
                look = when (c.localName) {
                    "b" -> look.copy(bold = on(c))
                    "i" -> look.copy(italic = on(c))
                    "u" -> look.copy(underline = (c.wAttr("val") ?: "single") != "none")
                    "strike", "dstrike" -> look.copy(strike = on(c))
                    "caps" -> look.copy(caps = on(c))
                    "sz" -> c.wAttr("val")?.toFloatOrNull()?.let { look.copy(sizePt = it / 2f) } ?: look
                    "color" -> {
                        val v = c.wAttr("val")
                        look.copy(colorHex = if (v == null || v == "auto") null else v)
                    }
                    "highlight" -> look.copy(highlightHex = HIGHLIGHTS[c.wAttr("val") ?: ""])
                    "shd" -> c.wAttr("fill")?.takeIf { it != "auto" && it.length == 6 }?.let { look.copy(highlightHex = it) } ?: look
                    "vertAlign" -> when (c.wAttr("val")) {
                        "superscript" -> look.copy(superscript = true, subscript = false)
                        "subscript" -> look.copy(subscript = true, superscript = false)
                        else -> look.copy(superscript = false, subscript = false)
                    }
                    "rFonts" -> {
                        val f = c.wAttr("ascii") ?: c.wAttr("hAnsi")
                            ?: c.wAttr("asciiTheme")?.let { theme?.resolve(it) }
                            ?: c.wAttr("hAnsiTheme")?.let { theme?.resolve(it) }
                        if (f != null) look.copy(font = f) else look
                    }
                    else -> look
                }
            }
        }
        return look
    }

    private fun on(e: Element): Boolean = when (e.wAttr("val")) {
        null, "1", "true", "on" -> true
        else -> false
    }

    companion object {
        val HIGHLIGHTS = mapOf(
            "yellow" to "FFFF00", "green" to "00FF00", "cyan" to "00FFFF", "magenta" to "FF00FF",
            "blue" to "0000FF", "red" to "FF0000", "darkBlue" to "000080", "darkCyan" to "008080",
            "darkGreen" to "008000", "darkMagenta" to "800080", "darkRed" to "800000",
            "darkYellow" to "808000", "darkGray" to "808080", "lightGray" to "C0C0C0", "black" to "000000",
        )
        private val BUILT_IN_NAMES = mapOf(
            "normal" to "Normal", "title" to "Título", "subtitle" to "Subtítulo",
            "heading 1" to "Título 1", "heading 2" to "Título 2", "heading 3" to "Título 3",
            "heading 4" to "Título 4", "heading 5" to "Título 5", "heading 6" to "Título 6",
            "list paragraph" to "Párrafo de lista", "quote" to "Cita", "intense quote" to "Cita destacada",
            "no spacing" to "Sin espaciado", "caption" to "Descripción",
        )
    }
}
