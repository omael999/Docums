package com.docufusion.core.pdf

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColorN
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColorSpace
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceCMYKColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceGrayColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceRGBColor
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDSimpleFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.PDVectorFont
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDTransparencyGroup
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Una línea de texto de una página PDF que se puede editar.
 * Posición en fracciones de la página tal como se ve (origen arriba a la izquierda).
 */
data class PdfTextLine(
    val id: Int,
    val text: String,
    val x: Float, val y: Float, val w: Float, val h: Float,
    /** Tamaño de la letra en puntos de la página. */
    val sizePt: Float,
    val rgb: Int,
    val fontName: String,
    val serif: Boolean,
    val bold: Boolean,
    val italic: Boolean,
    /** Trozos con distinto formato (una palabra en negrita, otra de color…), en orden. */
    val spans: List<PdfSpan> = emptyList(),
)

/** Trozo de una línea con el mismo formato: de [start] a [end] dentro del texto de la línea. */
class PdfSpan(
    val start: Int, val end: Int, val fontName: String, val sizePt: Float, val rgb: Int,
    val serif: Boolean, val bold: Boolean, val italic: Boolean,
    /** Separación extra entre letras (en tamaños de letra), como la de los rótulos espaciados. */
    val tracking: Float,
    /** Ancho real de cada letra de esta fuente vista en la página (en tamaños de letra). */
    val widths: Map<Char, Float>,
) {
    /** Dos trozos con la misma clave se ven igual. */
    val key: String get() = "$fontName|${Math.round(sizePt * 4)}|$rgb|$bold|$italic"
}

/** Texto con el formato del trozo [span] de la línea [line] del PDF original. */
data class PdfRun(val text: String, val line: Int, val span: Int)

/** Un renglón que se escribe desplazado ([dx], [dy] en fracciones de la página) respecto a la línea original. */
data class PdfPiece(val runs: List<PdfRun>, val dx: Float = 0f, val dy: Float = 0f)

/** Cambio de una línea: [pieces] null = todo el [text] con el formato principal de la línea. */
class LineChange(val lineId: Int, val expected: String, val text: String, val pieces: List<PdfPiece>? = null, val scale: Float = 1f)

/**
 * Edición del texto de un PDF "como en Word": se quitan del contenido de la página los caracteres
 * originales de la línea (sin tocar el resto) y se escribe el texto nuevo en el mismo punto, con la
 * misma fuente si contiene las letras necesarias (si no, la estándar más parecida), el mismo tamaño
 * y el mismo color.
 */
object PdfTextEditor {

    /** Un carácter dibujado por el contenido principal de la página. */
    private class Glyph(
        val op: Int, val index: Int, val unicode: String, val trm: Matrix,
        val x0: Float, val x1: Float, val baseline: Float, val size: Float,
    )

    /** Estado del texto en el momento de un operador que dibuja texto (Tj, TJ, ' y "). */
    private class OpInfo(
        val name: String, val font: PDFont?, val fontSize: Float, val charSpacing: Float,
        val wordSpacing: Float, val rgb: Int, val alpha: Float,
    ) { var glyphs = 0 }

    /** Formato de un trozo: matriz (tamaño e inclinación), fuente, color, opacidad y separación de letras. */
    private class Style(val trm: Matrix, val font: PDFont?, val rgb: Int, val alpha: Float, val tracking: Float)

    private class Line(val info: PdfTextLine, val glyphs: List<Glyph>, val trm: Matrix, val main: Style, val styles: List<Style>) {
        val font get() = main.font
    }

    /**
     * Contenido que dibuja texto: la página o un grupo (Form XObject) dentro de ella. Los operadores
     * se numeran por contenido: (id << 20) + posición.
     */
    private class Ctx(val id: Int, val parent: Ctx?, val name: COSName?, val form: PDFormXObject?, val alpha: Float) {
        var opIndex = -1
        var nest = 0
        var curOp = -1
        /** Se dibuja más de una vez en la página: cambiar una copia cambiaría todas, así que no se edita. */
        var repeated = false
        val editable: Boolean get() = !repeated && (parent?.editable ?: true)
    }

    private class Analysis(val lines: List<Line>, val ops: Map<Int, OpInfo>, val ctxs: List<Ctx>, val visW: Float, val visH: Float)

    /** Recorre la página con el motor de PdfBox y anota cada carácter con el operador que lo dibuja. */
    private class Collector(private val page: PDPage) : PDFTextStripper() {
        val glyphs = ArrayList<Glyph>()
        val ops = HashMap<Int, OpInfo>()
        val ctxs = ArrayList<Ctx>()
        private var ctx = Ctx(0, null, null, null, 1f)
        private var doName: COSName? = null

        init {
            addOperator(SetNonStrokingColorSpace())
            addOperator(SetNonStrokingColor())
            addOperator(SetNonStrokingColorN())
            addOperator(SetNonStrokingDeviceRGBColor())
            addOperator(SetNonStrokingDeviceGrayColor())
            addOperator(SetNonStrokingDeviceCMYKColor())
        }

        override fun processPage(page: PDPage) {
            ctx = Ctx(0, null, null, null, 1f)
            ctxs.clear(); ctxs += ctx
            super.processPage(page)
        }

        override fun showForm(form: PDFormXObject) = inside(form, 1f) { super.showForm(form) }

        override fun showTransparencyGroup(form: PDTransparencyGroup) =
            inside(form, runCatching { graphicsState.nonStrokeAlphaConstant.toFloat() }.getOrDefault(1f)) { super.showTransparencyGroup(form) }

        private inline fun inside(form: PDFormXObject, alpha: Float, block: () -> Unit) {
            val outer = ctx
            val seen = ctxs.firstOrNull { it.form?.cosObject === form.cosObject }
            if (seen != null) seen.repeated = true
            ctx = Ctx(ctxs.size, outer, doName, form, outer.alpha * alpha).also { it.repeated = seen != null; ctxs += it }
            try { block() } finally { ctx = outer }
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>?) {
            val c = ctx
            // T*, TD, ' y " llaman por dentro a otros operadores que no están en el contenido: no se cuentan
            if (c.nest == 0) {
                c.opIndex++
                val n = operator.name
                if (n == "Do") doName = operands?.firstOrNull() as? COSName
                c.curOp = if (c.opIndex < (1 shl 20) && c.id < 2000 && (n == "Tj" || n == "TJ" || n == "'" || n == "\"")) {
                    val gs = graphicsState
                    val ts = gs.textState
                    val rgb = runCatching { gs.nonStrokingColor.toRGB() }.getOrDefault(0)
                    var tc = ts.characterSpacing
                    var tw = ts.wordSpacing
                    if (n == "\"" && operands != null && operands.size >= 3) {
                        tw = (operands[0] as? COSNumber)?.floatValue() ?: tw
                        tc = (operands[1] as? COSNumber)?.floatValue() ?: tc
                    }
                    val alpha = runCatching { gs.nonStrokeAlphaConstant.toFloat() }.getOrDefault(1f) * c.alpha
                    val key = (c.id shl 20) + c.opIndex
                    ops[key] = OpInfo(n, ts.font, ts.fontSize, tc, tw, rgb and 0xFFFFFF, alpha.coerceIn(0f, 1f))
                    key
                } else -1
            }
            c.nest++
            try { super.processOperator(operator, operands) } finally { c.nest--; if (c.nest == 0) c.curOp = -1 }
        }

        override fun showGlyph(textRenderingMatrix: Matrix, font: PDFont, code: Int, displacement: Vector) {
            val curOp = ctx.curOp
            if (curOp < 0) return
            val info = ops[curOp] ?: return
            val idx = info.glyphs++
            if (info.alpha < 0.02f) return
            val mode = graphicsState.textState.renderingMode
            if (mode == RenderingMode.NEITHER || mode == RenderingMode.NEITHER_CLIP) return   // texto invisible (OCR)
            val trm = textRenderingMatrix.clone()
            val uni = runCatching { font.toUnicode(code) }.getOrNull()
                ?: if (font is PDSimpleFont && code in 32..255) code.toChar().toString() else "�"
            // Origen, final del avance y "arriba" del carácter, en coordenadas visuales.
            val o = toVisual(trm.transformPoint(0f, 0f))
            val e = toVisual(trm.transformPoint(if (font.isVertical) 0f else displacement.x, 0f))
            val u = toVisual(trm.transformPoint(0f, 1f))
            val size = u.second - o.second
            if (size <= 0.5f || abs(u.first - o.first) > size * 0.35f) return            // girado o del revés
            if (abs(e.second - o.second) > max(0.5f, abs(e.first - o.first) * 0.05f)) return
            glyphs += Glyph(curOp, idx, uni, trm, o.first, max(o.first, e.first), o.second, size)
        }

        // No hace falta el trabajo de PDFTextStripper: ya se recogió todo en showGlyph.
        override fun processTextPosition(text: TextPosition) {}

        /** Coordenadas de la página -> coordenadas visuales (x a la derecha, y hacia arriba desde abajo). */
        private fun toVisual(p: android.graphics.PointF): Pair<Float, Float> {
            val b = page.cropBox
            val llx = b.lowerLeftX; val lly = b.lowerLeftY; val w = b.width; val h = b.height
            return when (page.rotation) {
                90 -> (p.y - lly) to (llx + w - p.x)
                180 -> (llx + w - p.x) to (lly + h - p.y)
                270 -> (lly + h - p.y) to (p.x - llx)
                else -> (p.x - llx) to (p.y - lly)
            }
        }
    }

    private fun visualSize(page: PDPage): Pair<Float, Float> {
        val b = page.cropBox
        return if (page.rotation % 180 != 0) b.height to b.width else b.width to b.height
    }

    private fun analyze(doc: PDDocument, pageIndex: Int): Analysis {
        val page = doc.getPage(pageIndex)
        val (visW, visH) = visualSize(page)
        val c = Collector(page)
        c.setStartPage(pageIndex + 1)
        c.setEndPage(pageIndex + 1)
        c.getText(doc)
        val usable = c.glyphs.filter { c.ctxs[it.op ushr 20].editable }
        return Analysis(groupLines(usable, c.ops, visW, visH), c.ops, c.ctxs, visW, visH)
    }

    /** Agrupa los caracteres en líneas: misma línea base y sin huecos grandes (columnas, celdas). */
    private fun groupLines(all: List<Glyph>, ops: Map<Int, OpInfo>, visW: Float, visH: Float): List<Line> {
        val byBaseline = all.sortedWith(compareByDescending<Glyph> { it.baseline }.thenBy { it.x0 })
        val rows = ArrayList<MutableList<Glyph>>()
        for (g in byBaseline) {
            val row = rows.lastOrNull()
            if (row != null && abs(row[0].baseline - g.baseline) <= 0.3f * max(row[0].size, g.size)) row += g
            else rows += mutableListOf(g)
        }
        val segments = ArrayList<List<Glyph>>()
        for (row in rows) {
            row.sortBy { it.x0 }
            var cur = ArrayList<Glyph>()
            for (g in row) {
                val prev = cur.lastOrNull()
                if (prev != null && g.x0 - prev.x1 > 1.5f * max(prev.size, g.size)) { segments += cur; cur = ArrayList() }
                cur += g
            }
            if (cur.isNotEmpty()) segments += cur
        }
        // Ancho real de cada letra, por fuente
        val widths = java.util.IdentityHashMap<Any, HashMap<Char, Float>>()
        for (g in all) if (g.unicode.length == 1) ops[g.op]?.font?.let { f ->
            widths.getOrPut(f.cosObject) { HashMap() }.getOrPut(g.unicode[0]) { (g.x1 - g.x0) / g.size }
        }
        val looks = java.util.IdentityHashMap<Any, Look>()
        val lines = ArrayList<Line>()
        for (seg in segments) {
            val track = trackingOf(seg)
            val text = StringBuilder()
            // Trozos: inicio, primera letra (con su operador) y tamaño
            class Part(val start: Int, val g: Glyph, var end: Int = start)
            val parts = ArrayList<Part>()
            fun sameLook(a: Glyph, b: Glyph): Boolean {
                val x = ops[a.op]; val y = ops[b.op]
                return x?.font?.cosObject === y?.font?.cosObject && x?.rgb == y?.rgb && x?.alpha == y?.alpha && abs(a.size - b.size) < 0.06f * a.size
            }
            var prev: Glyph? = null
            for (g in seg) {
                val blank = g.unicode.isBlank()
                if (text.isEmpty() && blank) continue                     // espacios sueltos al principio
                if (prev != null) {
                    // Negrita simulada (el mismo carácter dibujado dos veces casi en el mismo sitio)
                    if (g.unicode == prev.unicode && abs(g.x0 - prev.x0) < 0.2f * g.size) continue
                    val gap = g.x0 - prev.x1
                    if (gap > (0.18f + track) * g.size && !text.endsWith(" ") && !blank) text.append(' ')
                }
                val cur = parts.lastOrNull()
                if (cur == null || (!blank && !sameLook(cur.g, g))) { cur?.end = text.length; parts += Part(text.length, g) }
                text.append(if (blank) " " else g.unicode)
                parts.last().end = text.length
                prev = g
            }
            val clean = text.toString().trimEnd()
            if (clean.isBlank()) continue
            val first = seg.first { it.unicode.isNotBlank() }
            val solid = seg.filter { it.unicode.isNotBlank() }
            val left = solid.minOf { it.x0 }; val right = solid.maxOf { it.x1 }
            val top = seg.maxOf { it.baseline + it.size * 0.82f }; val bottom = seg.minOf { it.baseline - it.size * 0.24f }
            val spans = ArrayList<PdfSpan>(); val styles = ArrayList<Style>()
            for (pt in parts) {
                val end = min(pt.end, clean.length)
                if (pt.start >= end) continue
                val info = ops[pt.g.op]
                val font = info?.font
                val look = if (font == null) Look("", false, false, false) else looks.getOrPut(font.cosObject) { lookOf(font) }
                spans += PdfSpan(pt.start, end, look.name, pt.g.size, info?.rgb ?: 0, look.serif, look.bold, look.italic, track,
                    font?.let { widths[it.cosObject] } ?: emptyMap())
                styles += Style(pt.g.trm, font, info?.rgb ?: 0, info?.alpha ?: 1f, track)
            }
            if (spans.isEmpty()) continue
            // El formato principal de la línea es el del trozo más largo
            val mi = spans.indices.maxByOrNull { spans[it].end - spans[it].start }!!
            val m = spans[mi]
            lines += Line(
                PdfTextLine(0, clean, left / visW, (visH - top) / visH, (right - left).coerceAtLeast(1f) / visW,
                    (top - bottom) / visH, m.sizePt, m.rgb, m.fontName, m.serif, m.bold, m.italic, spans),
                seg, first.trm, styles[mi], styles,
            )
        }
        lines.sortWith(compareBy<Line> { it.info.y }.thenBy { it.info.x })
        return lines.mapIndexed { i, l -> Line(l.info.copy(id = i), l.glyphs, l.trm, l.main, l.styles) }
    }

    /** Separación extra constante entre las letras (rótulos "E S P A C I A D O S"), en tamaños de letra. */
    private fun trackingOf(seg: List<Glyph>): Float {
        val gaps = ArrayList<Float>()
        for (i in 1 until seg.size) {
            val a = seg[i - 1]; val b = seg[i]
            if (a.unicode.isNotBlank() && b.unicode.isNotBlank()) gaps += (b.x0 - a.x1) / b.size
        }
        if (gaps.size < 3) return 0f
        gaps.sort()
        val mid = gaps[gaps.size / 2]
        return if (mid > 0.04f && gaps[gaps.size / 5] > mid * 0.6f) mid else 0f
    }

    private class Look(val name: String, val serif: Boolean, val bold: Boolean, val italic: Boolean)

    private fun lookOf(font: PDFont): Look {
        val fname = font.name.orEmpty().substringAfter('+')
        val desc = runCatching { font.fontDescriptor }.getOrNull()
        return Look(fname, desc?.isSerif == true || SERIF.containsMatchIn(fname) || panoseSerif(font) == true,
            desc?.isForceBold == true || BOLD.containsMatchIn(fname) || (desc?.fontWeight ?: 0f) >= 600f,
            desc?.isItalic == true || ITALIC.containsMatchIn(fname))
    }

    private val SERIF = Regex("Times|Serif|Roman|Georgia|Gelasio|Garamond|Cambria|Constantia|Book|Minion|Palatino|Caslon|Bodoni|Baskerville|Century|Bitter|Merriweather|Lora|Charter|Crimson|Playfair|Literata|Didot", RegexOption.IGNORE_CASE)

    /** Familia con remates según la clasificación PANOSE de la fuente incrustada. */
    private fun panoseSerif(font: PDFont?): Boolean? = runCatching {
        val ttf = when (font) {
            is com.tom_roush.pdfbox.pdmodel.font.PDTrueTypeFont -> font.getTrueTypeFont()
            is PDType0Font -> (font.getDescendantFont() as? com.tom_roush.pdfbox.pdmodel.font.PDCIDFontType2)?.getTrueTypeFont()
            else -> null
        } ?: return null
        val p = ttf.getOS2Windows()?.getPanose() ?: return null
        if (p.size < 2 || p[0].toInt() != 2) return null
        p[1].toInt() in 2..10
    }.getOrNull()
    private val BOLD = Regex("Bold|Black|Heavy|Semibold|SemiBold|Demi|Extrabold", RegexOption.IGNORE_CASE)
    private val ITALIC = Regex("Italic|Oblique|Kursiv|Cursiva", RegexOption.IGNORE_CASE)

    /**
     * La letra (TrueType) de un trozo de una línea, lista para escribir en pantalla con ella. Los PDF
     * suelen traerla sin la tabla que dice qué dibujo es cada letra: se rehace con la del propio PDF.
     */
    fun fontPrograms(doc: PDDocument, pageIndex: Int, wanted: List<Pair<Int, Int>>): List<ByteArray?> {
        val a = analyze(doc, pageIndex)
        return wanted.map { (line, span) -> fontProgram(a, line, span) }
    }

    private fun fontProgram(a: Analysis, lineId: Int, span: Int): ByteArray? = runCatching {
        val font = a.lines.getOrNull(lineId)?.styles?.getOrNull(span)?.font ?: return null
        val file = font.fontDescriptor?.fontFile2?.toByteArray() ?: return null
        val map = java.util.TreeMap<Int, Int>()
        when (font) {
            is PDType0Font -> for ((u, bytes) in reverseMap(font) ?: return null) {
                if (u.codePointCount(0, u.length) != 1 || bytes.size != 2) continue
                val code = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                map[u.codePointAt(0)] = font.codeToGID(code)
            }
            is com.tom_roush.pdfbox.pdmodel.font.PDTrueTypeFont -> for ((u, bytes) in reverseMap(font) ?: return null) {
                if (u.codePointCount(0, u.length) != 1) continue
                map[u.codePointAt(0)] = font.codeToGID(bytes[0].toInt() and 0xFF)
            }
            else -> return null
        }
        map.values.removeAll { it <= 0 }
        if (map.isEmpty()) null else TtfCmap.withCmap(file, map)
    }.getOrNull()

    /** Líneas editables de una página. */
    fun lines(doc: PDDocument, pageIndex: Int): List<PdfTextLine> = analyze(doc, pageIndex).lines.map { it.info }

    /** Texto listo para dibujar: con códigos ([codes]) o, si hace falta una letra de fuera, como [text]. */
    private class Draw(val font: PDFont, val codes: COSArray?, val text: String, val m: Matrix, val rgb: Int, val alpha: Float, val tracking: Float)

    /**
     * Cambia el texto de las líneas indicadas: quita sus caracteres del contenido (de la página o del
     * grupo donde estén) y escribe el nuevo con la letra, el tamaño y el color de cada trozo original.
     */
    fun replace(doc: PDDocument, pageIndex: Int, changes: List<LineChange>, fallbackFont: () -> PDFont) {
        if (changes.isEmpty()) return
        val page = doc.getPage(pageIndex)
        val a = analyze(doc, pageIndex)
        val targets = changes.mapNotNull { c -> a.lines.getOrNull(c.lineId)?.takeIf { it.info.text == c.expected }?.let { it to c } }
        if (targets.isEmpty()) throw java.io.IOException("El PDF cambió y no se encontraron las líneas editadas.")
        val sources = PageFonts(a.lines)

        // 1) Quitar los caracteres originales de cada contenido
        val remove = HashMap<Int, HashMap<Int, MutableSet<Int>>>()
        for ((l, _) in targets) for (g in l.glyphs)
            remove.getOrPut(g.op ushr 20) { HashMap() }.getOrPut(g.op) { HashSet() } += g.index
        val failed = HashSet<Int>()
        var wrapped = false
        val cloned = HashMap<Int, PDFormXObject>()
        for ((cid, byOp) in remove) {
            val ctx = a.ctxs[cid]
            val tokens = removeGlyphs(ctx.form ?: page, cid, a.ops, byOp)
            if (tokens == null) { failed += cid; continue }
            if (cid == 0) {
                val out = ArrayList<Any>(tokens.size + 2)
                out.add(Operator.getOperator("q")); out.addAll(tokens); out.add(Operator.getOperator("Q"))
                page.setContents(streamOf(doc, out))
                wrapped = true
            } else {
                val copy = runCatching { cloneForm(doc, page, ctx, cloned) }.getOrNull()
                if (copy == null) { failed += cid; continue }
                copy.cosObject.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
            }
        }
        // Si algún contenido no se pudo modificar, sus líneas se tapan (último recurso)
        val covered = targets.filter { (l, _) -> l.glyphs.any { it.op ushr 20 in failed } }
        if (!wrapped || covered.isNotEmpty()) PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for ((l, _) in covered) {
                cs.saveGraphicsState()
                cs.setNonStrokingColor(1f, 1f, 1f)
                val i = l.info
                val (ux, uy, uw, uh) = visualRectToUser(page, a.visW, a.visH, i.x, i.y, i.w, i.h)
                cs.addRect(ux, uy, uw, uh); cs.fill()
                cs.restoreGraphicsState()
            }
        }

        // 2) El texto nuevo
        val draws = ArrayList<Draw>()
        for ((l, c) in targets) {
            val pieces = c.pieces ?: c.text.replace("\r", "").split('\n').mapIndexed { i, row ->
                val main = l.styles.indexOf(l.main)
                PdfPiece(listOf(PdfRun(row, l.info.id, main)), 0f, i * 1.2f * l.info.sizePt / a.visH)
            }
            for (pc in pieces) {
                val off = visualVector(page, pc.dx * a.visW, -pc.dy * a.visH)
                var ox = l.trm.getValue(2, 0) + off.first; var oy = l.trm.getValue(2, 1) + off.second
                for (run in pc.runs) {
                    if (run.text.isEmpty()) continue
                    val st = a.lines.getOrNull(run.line)?.styles?.getOrNull(run.span) ?: l.main
                    val look = a.lines.getOrNull(run.line)?.info ?: l.info
                    for ((font, codes, text, w) in sources.layout(st, look, run.span, run.text, fallbackFont)) {
                        val m = Matrix(st.trm.getValue(0, 0) * c.scale, st.trm.getValue(0, 1) * c.scale,
                            st.trm.getValue(1, 0) * c.scale, st.trm.getValue(1, 1) * c.scale, ox, oy)
                        draws += Draw(font, codes, text, m, st.rgb, st.alpha, st.tracking)
                        val adv = w + st.tracking * text.length
                        ox += adv * m.getValue(0, 0); oy += adv * m.getValue(0, 1)
                    }
                }
            }
        }
        val coded = draws.filter { it.codes != null }
        if (coded.isNotEmpty()) {
            val out = ArrayList<Any>()
            for (d in coded) appendText(out, page, d)
            page.setContents(page.contentStreams.asSequence().toList() + streamOf(doc, out))
        }
        val plain = draws.filter { it.codes == null }
        if (plain.isNotEmpty()) PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for (d in plain) {
                cs.saveGraphicsState()
                cs.setNonStrokingColor((d.rgb shr 16 and 255) / 255f, (d.rgb shr 8 and 255) / 255f, (d.rgb and 255) / 255f)
                cs.beginText(); cs.setFont(d.font, 1f); cs.setTextMatrix(d.m)
                runCatching { cs.showText(d.text) }
                cs.endText(); cs.restoreGraphicsState()
            }
        }
    }

    private fun streamOf(doc: PDDocument, tokens: List<Any>): PDStream {
        val stream = PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
        return stream
    }

    /** Copia del grupo para esta página (otras páginas pueden usar el mismo) y de los que lo contienen. */
    private fun cloneForm(doc: PDDocument, page: PDPage, ctx: Ctx, done: HashMap<Int, PDFormXObject>): PDFormXObject = done.getOrPut(ctx.id) {
        val form = ctx.form!!; val name = ctx.name!!
        val parent = ctx.parent!!
        val res: PDResources = if (parent.id == 0) ownResources(page.resources) { page.resources = it }
            else cloneForm(doc, page, parent, done).let { p -> ownResources(p.resources ?: PDResources()) { p.resources = it } }
        val src = form.cosObject
        val copy = doc.document.createCOSStream()
        for (k in src.keySet()) if (k != COSName.LENGTH && k != COSName.FILTER && k != COSName.DECODE_PARMS) copy.setItem(k, src.getItem(k))
        copy.createOutputStream(COSName.FLATE_DECODE).use { o -> src.createInputStream().use { it.copyTo(o) } }
        (res.cosObject.getDictionaryObject(COSName.XOBJECT) as COSDictionary).setItem(name, copy)
        PDFormXObject(copy)
    }

    /** Recursos propios (sin compartir) con su lista de objetos también copiada. */
    private fun ownResources(r: PDResources, set: (PDResources) -> Unit): PDResources {
        val d = COSDictionary(r.cosObject)
        d.setItem(COSName.XOBJECT, COSDictionary(d.getDictionaryObject(COSName.XOBJECT) as? COSDictionary ?: COSDictionary()))
        return PDResources(d).also(set)
    }

    /** Desplazamiento visual (x derecha, y arriba) en las coordenadas de la página girada. */
    private fun visualVector(page: PDPage, vx: Float, vy: Float): Pair<Float, Float> = when (page.rotation) {
        90 -> -vy to vx
        180 -> -vx to -vy
        270 -> vy to -vx
        else -> vx to vy
    }

    private data class Laid(val font: PDFont, val codes: COSArray?, val text: String, val width: Float)

    /** Fuentes de la página, para completar las letras que falten en una con otra de la misma familia. */
    private class PageFonts(lines: List<Line>) {
        private class F(val font: PDFont, val look: Look)
        private val fonts = ArrayList<F>().apply {
            for (l in lines) for (st in l.styles) { val f = st.font ?: continue
                if (none { it.font.cosObject === f.cosObject }) add(F(f, lookOf(f))) }
        }
        private val maps = java.util.IdentityHashMap<Any, Map<String, ByteArray>?>()
        private fun map(f: PDFont) = maps.getOrPut(f.cosObject) { reverseMap(f) }

        /** Reparte [text] por palabras: con su fuente si tiene las letras; si no, una hermana; si no, una estándar. */
        fun layout(st: Style, line: PdfTextLine, span: Int, text: String, fallback: () -> PDFont): List<Laid> {
            val own = st.font
            if (own != null) encode(own, text)?.let { return listOf(it) }
            val sp = line.spans.getOrNull(span)
            val family = sp?.fontName?.substringBefore('-').orEmpty()
            val mine = own?.let { lookOf(it) }
            val sisters = fonts.filter { it.font !== own && it.look.name.substringBefore('-') == family }
                .sortedBy { (if (it.look.bold != mine?.bold) 2 else 0) + (if (it.look.italic != mine?.italic) 2 else 0) }
            val out = ArrayList<Laid>()
            for (word in Regex(" *[^ ]+| +").findAll(text).map { it.value }) {
                val laid = own?.let { encode(it, word) }
                    ?: sisters.firstNotNullOfOrNull { encode(it.font, word) }
                    ?: standard(sp ?: PdfSpan(0, 0, line.fontName, line.sizePt, line.rgb, line.serif, line.bold, line.italic, 0f, emptyMap()), word, fallback)
                val last = out.lastOrNull()
                if (last != null && last.codes != null && laid.codes != null && last.font === laid.font) {
                    for (e in laid.codes) last.codes.add(e)
                    out[out.size - 1] = Laid(last.font, last.codes, last.text + laid.text, last.width + laid.width)
                } else out += laid
            }
            return out
        }

        private fun encode(font: PDFont, text: String): Laid? = runCatching {
            val m = map(font) ?: return null
            val arr = COSArray(); val buf = ByteArrayOutputStream(); var w = 0f
            fun flush() { if (buf.size() > 0) { arr.add(COSString(buf.toByteArray())); buf.reset() } }
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i); val ch = String(Character.toChars(cp)); i += ch.length
                val bytes = m[ch] ?: m[java.text.Normalizer.normalize(ch, java.text.Normalizer.Form.NFC)]
                if (bytes == null) {
                    if (cp == ' '.code || cp == 0xA0) { flush(); arr.add(COSFloat(-250f)); w += 0.25f; continue }   // espacio sin dibujo
                    return null
                }
                buf.write(bytes)
                w += font.getDisplacement(font.readCode(ByteArrayInputStream(bytes))).x
            }
            flush()
            Laid(font, arr, text, w)
        }.getOrNull()

        private fun standard(sp: PdfSpan, text: String, fallback: () -> PDFont): Laid {
            val std = standardFont(sp)
            runCatching { std.encode(text) }.getOrNull()?.let { return Laid(std, COSArray().apply { add(COSString(it)) }, text, std.getStringWidth(text) / 1000f) }
            val f = fallback()
            return Laid(f, null, text, runCatching { f.getStringWidth(text) / 1000f }.getOrDefault(text.length * 0.5f))
        }
    }

    /** Añade un texto con sus códigos, matriz, color y opacidad. */
    private fun appendText(out: MutableList<Any>, page: PDPage, d: Draw) {
        val res = page.resources ?: PDResources().also { page.resources = it }
        val name = res.fontNames.firstOrNull { n -> runCatching { res.getFont(n)?.cosObject === d.font.cosObject }.getOrDefault(false) }
            ?: res.add(d.font)
        fun op(n: String) { out.add(Operator.getOperator(n)) }
        fun num(v: Float) { out.add(COSFloat(v)) }
        op("q")
        if (d.alpha < 0.995f) {
            out.add(res.add(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = d.alpha })); op("gs")
        }
        num((d.rgb shr 16 and 255) / 255f); num((d.rgb shr 8 and 255) / 255f); num((d.rgb and 255) / 255f); op("rg")
        op("BT")
        out.add(name); num(1f); op("Tf")
        num(d.tracking); op("Tc")
        for (r in 0..2) for (c in 0..1) num(d.m.getValue(r, c))
        op("Tm")
        out.add(d.codes!!); op("TJ")
        op("ET"); op("Q")
    }

    private fun usable(font: PDFont, code: Int): Boolean =
        runCatching { (font !is PDVectorFont || !font.isEmbedded || font.hasGlyph(code)) && font.getWidth(code) > 0f }.getOrDefault(false)

    /** Texto -> bytes del código, según la fuente. */
    private val maps = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Map<String, ByteArray>>())
    private fun reverseMap(font: PDFont): Map<String, ByteArray>? = maps[font.cosObject] ?: readMap(font)?.also { maps[font.cosObject] = it }

    private fun readMap(font: PDFont): Map<String, ByteArray>? {
        val m = HashMap<String, ByteArray>()
        when {
            font is PDSimpleFont -> for (code in 0..255) {
                val u = runCatching { font.toUnicode(code) }.getOrNull() ?: continue
                if (u.isEmpty() || m.containsKey(u) || !usable(font, code)) continue
                m[u] = byteArrayOf(code.toByte())
            }
            font is PDType0Font && font.cMap?.name?.startsWith("Identity") == true -> {
                // La tabla de letras del PDF, leída directamente: preguntar a PdfBox por los 65536 códigos escribe un aviso
                // en el registro del teléfono por cada uno que no existe y tardaba segundos
                val table = runCatching { (font.cosObject.getDictionaryObject(com.tom_roush.pdfbox.cos.COSName.TO_UNICODE) as? com.tom_roush.pdfbox.cos.COSStream)
                    ?.createInputStream()?.use { com.tom_roush.fontbox.cmap.CMapParser().parse(it) } }.getOrNull()
                for (code in 0..0xFFFF) {
                val u = (if (table != null) table.toUnicode(code) else if (usable(font, code)) runCatching { font.toUnicode(code) }.getOrNull() else null) ?: continue
                if (u.isEmpty() || m.containsKey(u) || !usable(font, code)) continue
                m[u] = byteArrayOf((code shr 8).toByte(), code.toByte())
                }
            }
            else -> return null
        }
        return m
    }

    /** La fuente estándar más parecida. */
    private fun standardFont(l: PdfSpan): PDFont = when {
        Regex("Courier|Mono|Consol", RegexOption.IGNORE_CASE).containsMatchIn(l.fontName) ->
            if (l.bold && l.italic) PDType1Font.COURIER_BOLD_OBLIQUE else if (l.bold) PDType1Font.COURIER_BOLD
            else if (l.italic) PDType1Font.COURIER_OBLIQUE else PDType1Font.COURIER
        l.serif ->
            if (l.bold && l.italic) PDType1Font.TIMES_BOLD_ITALIC else if (l.bold) PDType1Font.TIMES_BOLD
            else if (l.italic) PDType1Font.TIMES_ITALIC else PDType1Font.TIMES_ROMAN
        else ->
            if (l.bold && l.italic) PDType1Font.HELVETICA_BOLD_OBLIQUE else if (l.bold) PDType1Font.HELVETICA_BOLD
            else if (l.italic) PDType1Font.HELVETICA_OBLIQUE else PDType1Font.HELVETICA
    }

    /**
     * Reescribe el contenido de la página sin los caracteres indicados. Cada carácter quitado se
     * sustituye por su avance (un número dentro de TJ) para que el resto del texto no se mueva.
     * Devuelve null si el contenido no coincide con el análisis (entonces no se toca nada).
     */
    private fun removeGlyphs(content: com.tom_roush.pdfbox.contentstream.PDContentStream, ctx: Int, ops: Map<Int, OpInfo>, remove: Map<Int, Set<Int>>): List<Any>? = runCatching {
        val parser = PDFStreamParser(content)
        val tokens = ArrayList<Any>()
        while (true) tokens += parser.parseNextToken() ?: break
        // Posición de cada operador dentro de la lista de tokens
        val opPos = ArrayList<Int>()
        tokens.forEachIndexed { i, t -> if (t is Operator) opPos += i }
        val out = ArrayList<Any>(tokens.size + remove.size * 4)
        var last = 0
        for (opi in remove.keys.sorted()) {
            val pos = opPos.getOrNull(opi - (ctx shl 20)) ?: return null
            val op = tokens[pos] as Operator
            val info = ops[opi] ?: return null
            if (op.name != info.name) return null
            val font = info.font ?: return null
            if (font.isVertical || info.fontSize == 0f) return null
            // operandos: tokens entre el operador anterior y este
            var start = pos
            while (start > 0 && tokens[start - 1] !is Operator) start--
            val operands = tokens.subList(start, pos)
            val replacement = rebuild(op.name, operands, font, info, remove.getValue(opi)) ?: return null
            out.addAll(tokens.subList(last, start))
            out.addAll(replacement)
            last = pos + 1
        }
        out.addAll(tokens.subList(last, tokens.size))
        out
    }.getOrNull()

    private fun rebuild(name: String, operands: List<Any>, font: PDFont, info: OpInfo, drop: Set<Int>): List<Any>? {
        val elements: List<Any> = when (name) {
            "TJ" -> (operands.lastOrNull() as? COSArray)?.toList() ?: return null
            else -> listOf(operands.lastOrNull() as? COSString ?: return null)
        }
        val arr = COSArray()
        val buf = ByteArrayOutputStream()
        var pending = 0f
        fun flushBuf() { if (buf.size() > 0) { if (pending != 0f) { arr.add(COSFloat(pending)); pending = 0f }; arr.add(COSString(buf.toByteArray())); buf.reset() } }
        var g = 0
        for (el in elements) {
            when (el) {
                is COSString -> {
                    val bytes = el.bytes
                    val input = ByteArrayInputStream(bytes)
                    while (input.available() > 0) {
                        val before = bytes.size - input.available()
                        val code = font.readCode(input)
                        val after = bytes.size - input.available()
                        if (g in drop) {
                            flushBuf()
                            val wx = font.getDisplacement(code).x
                            val ws = if (after - before == 1 && code == 32) info.wordSpacing else 0f
                            val adv = wx * info.fontSize + info.charSpacing + ws
                            pending -= adv * 1000f / info.fontSize
                        } else {
                            if (pending != 0f && buf.size() == 0) { arr.add(COSFloat(pending)); pending = 0f }
                            buf.write(bytes, before, after - before)
                        }
                        g++
                    }
                }
                is COSNumber -> { flushBuf(); pending += el.floatValue() }
                else -> return null
            }
        }
        if (g != info.glyphs) return null       // el análisis no coincide: mejor no tocar
        flushBuf()
        if (pending != 0f) arr.add(COSFloat(pending))
        return when (name) {
            "'" -> listOf(Operator.getOperator("T*"), arr, Operator.getOperator("TJ"))
            "\"" -> listOf(operands[0], Operator.getOperator("Tw"), operands[1], Operator.getOperator("Tc"),
                Operator.getOperator("T*"), arr, Operator.getOperator("TJ"))
            else -> listOf(arr, Operator.getOperator("TJ"))
        }
    }

    private data class Rect4(val x: Float, val y: Float, val w: Float, val h: Float)

    private fun visualRectToUser(page: PDPage, visW: Float, visH: Float, fx: Float, fy: Float, fw: Float, fh: Float): Rect4 {
        val b = page.cropBox
        val vx0 = fx * visW; val vx1 = (fx + fw) * visW
        val vy1 = visH - fy * visH; val vy0 = visH - (fy + fh) * visH
        fun user(vx: Float, vy: Float): Pair<Float, Float> = when (page.rotation) {
            90 -> (b.lowerLeftX + b.width - vy) to (b.lowerLeftY + vx)
            180 -> (b.lowerLeftX + b.width - vx) to (b.lowerLeftY + b.height - vy)
            270 -> (b.lowerLeftX + vy) to (b.lowerLeftY + b.height - vx)
            else -> (b.lowerLeftX + vx) to (b.lowerLeftY + vy)
        }
        val p = user(vx0, vy0); val q = user(vx1, vy1)
        return Rect4(min(p.first, q.first), min(p.second, q.second), abs(q.first - p.first), abs(q.second - p.second))
    }
}
