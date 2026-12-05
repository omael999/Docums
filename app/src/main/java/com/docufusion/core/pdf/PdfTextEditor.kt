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
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDSimpleFont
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
)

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
        val wordSpacing: Float, val rgb: Int,
    ) { var glyphs = 0 }

    private class Line(val info: PdfTextLine, val glyphs: List<Glyph>, val trm: Matrix, val font: PDFont?)

    private class Analysis(val lines: List<Line>, val ops: Map<Int, OpInfo>, val visW: Float, val visH: Float)

    /** Recorre la página con el motor de PdfBox y anota cada carácter con el operador que lo dibuja. */
    private class Collector(private val page: PDPage) : PDFTextStripper() {
        val glyphs = ArrayList<Glyph>()
        val ops = HashMap<Int, OpInfo>()
        private var depth = 0
        private var opIndex = -1
        private var curOp = -1

        init {
            addOperator(SetNonStrokingColorSpace())
            addOperator(SetNonStrokingColor())
            addOperator(SetNonStrokingColorN())
            addOperator(SetNonStrokingDeviceRGBColor())
            addOperator(SetNonStrokingDeviceGrayColor())
            addOperator(SetNonStrokingDeviceCMYKColor())
        }

        override fun processPage(page: PDPage) {
            opIndex = -1; depth = 0; curOp = -1
            super.processPage(page)
        }

        // El texto de formularios XObject no pertenece al contenido directo de la página: no se edita.
        override fun showForm(form: PDFormXObject) {
            depth++
            try { super.showForm(form) } finally { depth-- }
        }

        override fun showTransparencyGroup(form: PDTransparencyGroup) {
            depth++
            try { super.showTransparencyGroup(form) } finally { depth-- }
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            if (depth == 0) {
                opIndex++
                val n = operator.name
                curOp = if (n == "Tj" || n == "TJ" || n == "'" || n == "\"") {
                    val gs = graphicsState
                    val ts = gs.textState
                    val rgb = runCatching { gs.nonStrokingColor.toRGB() }.getOrDefault(0)
                    var tc = ts.characterSpacing
                    var tw = ts.wordSpacing
                    if (n == "\"" && operands.size >= 3) {
                        tw = (operands[0] as? COSNumber)?.floatValue() ?: tw
                        tc = (operands[1] as? COSNumber)?.floatValue() ?: tc
                    }
                    ops[opIndex] = OpInfo(n, ts.font, ts.fontSize, tc, tw, rgb and 0xFFFFFF)
                    opIndex
                } else -1
            }
            try { super.processOperator(operator, operands) } finally { if (depth == 0) curOp = -1 }
        }

        override fun showGlyph(textRenderingMatrix: Matrix, font: PDFont, code: Int, displacement: Vector) {
            if (depth != 0 || curOp < 0) return
            val info = ops[curOp] ?: return
            val idx = info.glyphs++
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
        return Analysis(groupLines(c.glyphs, c.ops, visW, visH), c.ops, visW, visH)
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
        val lines = ArrayList<Line>()
        for (seg in segments) {
            val text = StringBuilder()
            var prev: Glyph? = null
            for (g in seg) {
                if (prev != null) {
                    // Negrita simulada (el mismo carácter dibujado dos veces casi en el mismo sitio)
                    if (g.unicode == prev.unicode && abs(g.x0 - prev.x0) < 0.2f * g.size) continue
                    val gap = g.x0 - prev.x1
                    if (gap > 0.18f * g.size && !text.endsWith(" ") && g.unicode.isNotBlank()) text.append(' ')
                }
                text.append(g.unicode)
                prev = g
            }
            val clean = text.toString().replace(' ', ' ').trimEnd()
            if (clean.isBlank()) continue
            val first = seg.firstOrNull { it.unicode.isNotBlank() } ?: seg[0]
            val size = seg.maxOf { it.size }
            val left = seg.minOf { it.x0 }; val right = seg.maxOf { it.x1 }
            val top = seg.maxOf { it.baseline + it.size * 0.82f }; val bottom = seg.minOf { it.baseline - it.size * 0.24f }
            val info = ops[first.op]
            val font = info?.font
            val fname = font?.name.orEmpty().substringAfter('+')
            val desc = runCatching { font?.fontDescriptor }.getOrNull()
            val serif = desc?.isSerif == true || SERIF.containsMatchIn(fname)
            val bold = desc?.isForceBold == true || BOLD.containsMatchIn(fname) || (desc?.fontWeight ?: 0f) >= 600f
            val italic = desc?.isItalic == true || ITALIC.containsMatchIn(fname)
            lines += Line(
                PdfTextLine(0, clean, left / visW, (visH - top) / visH, (right - left).coerceAtLeast(1f) / visW,
                    (top - bottom) / visH, size, info?.rgb ?: 0, fname, serif, bold, italic),
                seg, first.trm, font,
            )
        }
        lines.sortWith(compareBy<Line> { it.info.y }.thenBy { it.info.x })
        return lines.mapIndexed { i, l -> Line(l.info.copy(id = i), l.glyphs, l.trm, l.font) }
    }

    private val SERIF = Regex("Times|Serif|Roman|Georgia|Garamond|Cambria|Book|Minion|Palatino|Caslon|Bodoni|Baskerville|Century|Bitter", RegexOption.IGNORE_CASE)
    private val BOLD = Regex("Bold|Black|Heavy|Semibold|SemiBold|Demi|Extrabold", RegexOption.IGNORE_CASE)
    private val ITALIC = Regex("Italic|Oblique|Kursiv|Cursiva", RegexOption.IGNORE_CASE)

    /** Líneas editables de una página. */
    fun lines(doc: PDDocument, pageIndex: Int): List<PdfTextLine> = analyze(doc, pageIndex).lines.map { it.info }

    /**
     * Sustituye el texto de las líneas indicadas ([lineId] -> texto nuevo; vacío borra la línea).
     * [expected] lleva el texto original de cada línea para comprobar que es la misma.
     */
    fun replace(doc: PDDocument, pageIndex: Int, changes: Map<Int, String>, expected: Map<Int, String>, fallbackFont: () -> PDFont) {
        if (changes.isEmpty()) return
        val page = doc.getPage(pageIndex)
        val a = analyze(doc, pageIndex)
        val targets = changes.keys.mapNotNull { id ->
            val l = a.lines.getOrNull(id) ?: return@mapNotNull null
            if (expected[id] != null && expected[id] != l.info.text) null else l
        }
        if (targets.isEmpty()) throw java.io.IOException("El PDF cambió y no se encontraron las líneas editadas.")

        // 1) Quitar del contenido los caracteres de las líneas editadas.
        val remove = HashMap<Int, MutableSet<Int>>()
        for (l in targets) for (g in l.glyphs) remove.getOrPut(g.op) { HashSet() } += g.index
        val removed = removeGlyphs(doc, page, a.ops, remove)
        // 2) Si no se pudo modificar el contenido (página rara), se tapa la línea original.
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for (l in targets) {
                if (!removed) {
                    cs.saveGraphicsState()
                    cs.setNonStrokingColor(1f, 1f, 1f)
                    val i = l.info
                    val (ux, uy, uw, uh) = visualRectToUser(page, a.visW, a.visH, i.x, i.y, i.w, i.h)
                    cs.addRect(ux, uy, uw, uh); cs.fill()
                    cs.restoreGraphicsState()
                }
                val text = changes[l.info.id] ?: continue
                if (text.isBlank()) continue
                drawLine(cs, doc, l, text, fallbackFont)
            }
        }
    }

    private fun drawLine(cs: PDPageContentStream, doc: PDDocument, l: Line, text: String, fallbackFont: () -> PDFont) {
        val rows = text.replace("\r", "").split('\n')
        val font = pickFont(l, rows.joinToString(""), fallbackFont)
        val rgb = l.info.rgb
        cs.saveGraphicsState()
        cs.setNonStrokingColor((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)
        cs.beginText()
        cs.setFont(font, 1f)          // el tamaño ya va en la matriz del texto original
        cs.setTextMatrix(l.trm)
        rows.forEachIndexed { i, row ->
            if (i > 0) cs.newLineAtOffset(0f, -1.2f)
            if (row.isNotEmpty()) cs.showText(row)
        }
        cs.endText()
        cs.restoreGraphicsState()
    }

    /** La fuente original si tiene todas las letras; si no, la estándar más parecida; si no, una Unicode. */
    private fun pickFont(l: Line, text: String, fallback: () -> PDFont): PDFont {
        l.font?.let { if (canDraw(it, text)) return it }
        val std = when {
            Regex("Courier|Mono|Consol", RegexOption.IGNORE_CASE).containsMatchIn(l.info.fontName) ->
                if (l.info.bold && l.info.italic) PDType1Font.COURIER_BOLD_OBLIQUE else if (l.info.bold) PDType1Font.COURIER_BOLD
                else if (l.info.italic) PDType1Font.COURIER_OBLIQUE else PDType1Font.COURIER
            l.info.serif ->
                if (l.info.bold && l.info.italic) PDType1Font.TIMES_BOLD_ITALIC else if (l.info.bold) PDType1Font.TIMES_BOLD
                else if (l.info.italic) PDType1Font.TIMES_ITALIC else PDType1Font.TIMES_ROMAN
            else ->
                if (l.info.bold && l.info.italic) PDType1Font.HELVETICA_BOLD_OBLIQUE else if (l.info.bold) PDType1Font.HELVETICA_BOLD
                else if (l.info.italic) PDType1Font.HELVETICA_OBLIQUE else PDType1Font.HELVETICA
        }
        if (runCatching { std.encode(text); true }.getOrDefault(false)) return std
        return fallback()
    }

    private fun canDraw(font: PDFont, text: String): Boolean = runCatching {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val s = String(Character.toChars(cp))
            i += s.length
            val bytes = font.encode(s)
            if (bytes.isEmpty()) return false
            if (cp == ' '.code) continue
            if (font.isEmbedded && font is PDVectorFont) {
                val code = font.readCode(ByteArrayInputStream(bytes))
                if (!font.hasGlyph(code)) return false
            }
            if (font.getWidth(font.readCode(ByteArrayInputStream(bytes))) <= 0f) return false
        }
        true
    }.getOrDefault(false)

    /**
     * Reescribe el contenido de la página sin los caracteres indicados. Cada carácter quitado se
     * sustituye por su avance (un número dentro de TJ) para que el resto del texto no se mueva.
     * Devuelve false si el contenido no coincide con el análisis (entonces no se toca nada).
     */
    private fun removeGlyphs(doc: PDDocument, page: PDPage, ops: Map<Int, OpInfo>, remove: Map<Int, Set<Int>>): Boolean = runCatching {
        val parser = PDFStreamParser(page)
        val tokens = ArrayList<Any>()
        while (true) tokens += parser.parseNextToken() ?: break
        // Posición de cada operador dentro de la lista de tokens
        val opPos = ArrayList<Int>()
        tokens.forEachIndexed { i, t -> if (t is Operator) opPos += i }
        val out = ArrayList<Any>(tokens.size + remove.size * 4)
        var last = 0
        for (opi in remove.keys.sorted()) {
            val pos = opPos.getOrNull(opi) ?: return false
            val op = tokens[pos] as Operator
            val info = ops[opi] ?: return false
            if (op.name != info.name) return false
            val font = info.font ?: return false
            if (font.isVertical || info.fontSize == 0f) return false
            // operandos: tokens entre el operador anterior y este
            var start = pos
            while (start > 0 && tokens[start - 1] !is Operator) start--
            val operands = tokens.subList(start, pos)
            val replacement = rebuild(op.name, operands, font, info, remove.getValue(opi)) ?: return false
            out.addAll(tokens.subList(last, start))
            out.addAll(replacement)
            last = pos + 1
        }
        out.addAll(tokens.subList(last, tokens.size))
        val stream = PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use { os -> ContentStreamWriter(os).writeTokens(out) }
        page.setContents(stream)
        true
    }.getOrDefault(false)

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
