package com.docufusion.core.pdf

import android.graphics.Bitmap
import com.docufusion.core.convert.DocxWriter
import com.docufusion.core.convert.PageSpec
import com.docufusion.core.convert.RBlock
import com.docufusion.core.convert.RPara
import com.docufusion.core.convert.RRun
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Convierte un PDF en un documento de Escribe (.docx) para editarlo con texto que fluye:
 * párrafos (uniendo las líneas), títulos, listas, tablas sencillas, imágenes, el tamaño de la
 * página y los márgenes. Los encabezados, pies y números de página que se repiten se quitan del
 * texto y se devuelven aparte, para ponerlos como encabezado y pie del documento.
 */
object PdfToDocx {

    class Result(val pages: Int, val header: String?, val footer: String?, val pageNumbers: Boolean, val hasText: Boolean)

    /** Línea en puntos de la página (origen arriba a la izquierda). */
    private class L(val src: PdfTextLine, val x: Float, val top: Float, val right: Float, val bottom: Float) {
        val size get() = src.sizePt
        val text get() = src.text
        val cx get() = (x + right) / 2
    }

    private class Img(val bytes: ByteArray, val ext: String, val top: Float, val w: Float, val h: Float)

    fun convert(tools: PdfTools, input: File, password: String?, out: File): Result = tools.load(input, password).use { doc ->
        val n = doc.numberOfPages
        val pagesLines = ArrayList<List<L>>()
        val sizes = ArrayList<Pair<Float, Float>>()
        for (i in 0 until n) {
            val page = doc.getPage(i)
            val (w, h) = visualSize(page)
            sizes += w to h
            val lines = runCatching { PdfTextEditor.lines(doc, i) }.getOrDefault(emptyList())
                .map { L(it, it.x * w, it.y * h, (it.x + it.w) * w, (it.y + it.h) * h) }
            pagesLines += lines
        }
        // ---- Encabezados, pies y números de página repetidos
        val (hf, header, footer, numbers) = findHeaderFooter(pagesLines, sizes)
        val content = pagesLines.mapIndexed { i, ls -> ls.filter { it !in hf[i] } }
        val all = content.flatten()
        val hasText = all.isNotEmpty()
        val (pw, ph) = sizes.firstOrNull() ?: (595f to 842f)

        // ---- Márgenes: los del texto de todas las páginas
        fun pct(values: List<Float>, q: Float) = values.sorted().let { if (it.isEmpty()) null else it[((it.size - 1) * q).roundToInt()] }
        val left = pct(content.mapNotNull { ls -> ls.minOfOrNull { it.x } }, 0.25f) ?: 72f
        val right = pct(content.mapNotNull { ls -> ls.maxOfOrNull { it.right } }, 0.75f) ?: (pw - 72f)
        val top = pct(content.mapNotNull { ls -> ls.minOfOrNull { it.top } }, 0.25f) ?: 72f
        val bottom = pct(content.mapNotNull { ls -> ls.maxOfOrNull { it.bottom } }, 0.75f) ?: (ph - 72f)
        fun tw(pt: Float) = (pt * 20).roundToInt()
        val spec = PageSpec(tw(pw), tw(ph),
            tw(top.coerceIn(14f, 140f)), tw((ph - bottom).coerceIn(14f, 140f)),
            tw(left.coerceIn(14f, 140f)), tw((pw - right).coerceIn(14f, 140f)))
        // Tamaño de letra del texto normal (el más usado)
        val bodySize = all.groupBy { (it.size * 2).roundToInt() / 2f }.maxByOrNull { (_, v) -> v.sumOf { it.text.length } }?.key ?: 11f

        val blocks = ArrayList<RBlock>()
        for (i in 0 until n) {
            if (i > 0) blocks += RBlock.PageBreak
            val (w, h) = sizes[i]
            val images = runCatching { images(doc.getPage(i), w, h, content[i].isNotEmpty()) }.getOrDefault(emptyList())
            val placed = ArrayList<Pair<Float, RBlock>>()
            placed += pageBlocks(content[i], left, right, bodySize)
            for (img in images) placed += img.top to RBlock.Image(img.bytes, img.ext, (img.w * 12700).toLong(), (img.h * 12700).toLong())
            placed.sortBy { it.first }
            blocks += placed.map { it.second }
        }
        out.outputStream().buffered().use { DocxWriter.write(blocks, it, spec) }
        Result(n, header, footer, numbers, hasText)
    }

    private fun visualSize(page: PDPage): Pair<Float, Float> {
        val box = page.cropBox
        return if (page.rotation % 180 != 0) box.height to box.width else box.width to box.height
    }

    // ------------------------------------------------------------------ encabezados y pies

    private data class HF(val lines: List<Set<L>>, val header: String?, val footer: String?, val numbers: Boolean)

    private val PAGE_NUM = Regex("""^\s*(p[áa]g(ina)?\.?\s*)?\d{1,4}(\s*(de|/|of)\s*\d{1,4})?\s*$""", RegexOption.IGNORE_CASE)

    private fun findHeaderFooter(pages: List<List<L>>, sizes: List<Pair<Float, Float>>): HF {
        val remove = pages.map { HashSet<L>() }
        fun norm(t: String) = t.replace(Regex("""\d+"""), "#").trim().lowercase()
        val band = { i: Int, l: L, topBand: Boolean -> val h = sizes[i].second; if (topBand) l.bottom < h * 0.09f else l.top > h * 0.91f }
        var header: String? = null; var footer: String? = null; var numbers = false
        for (topBand in listOf(true, false)) {
            val counts = HashMap<String, Int>()
            val first = HashMap<String, String>()
            pages.forEachIndexed { i, ls ->
                ls.filter { band(i, it, topBand) }.map { norm(it.text) }.distinct().forEach { k -> counts[k] = (counts[k] ?: 0) + 1 }
                ls.filter { band(i, it, topBand) }.forEach { first.putIfAbsent(norm(it.text), it.text) }
            }
            val repeated = counts.filter { (_, c) -> pages.size >= 2 && c >= max(2, (pages.size * 0.6f).roundToInt()) }.keys
            pages.forEachIndexed { i, ls ->
                for (l in ls) if (band(i, l, topBand)) {
                    val isNum = PAGE_NUM.matches(l.text)
                    if (norm(l.text) in repeated || isNum) {
                        remove[i] += l
                        if (isNum) numbers = true
                        else if ('#' !in norm(l.text)) {
                            if (topBand && header == null) header = first[norm(l.text)]
                            if (!topBand && footer == null) footer = first[norm(l.text)]
                        } else numbers = true
                    }
                }
            }
        }
        return HF(remove, header, footer, numbers)
    }

    // ------------------------------------------------------------------ párrafos y tablas

    private fun hex(rgb: Int) = "%06X".format(rgb and 0xFFFFFF)

    private fun fontName(raw: String, serif: Boolean): String {
        val n = raw.substringAfter('+').replace(Regex("""[-,](Bold|Italic|Oblique|Regular|Roman|Medium|Light|Semibold|Black|BoldItalic|BoldOblique)\w*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""(PS)?MT$|PSMT$|PS$"""), "")
        val l = n.lowercase()
        return when {
            "times" in l -> "Times New Roman"
            "arial" in l || "helvetica" in l -> "Arial"
            "courier" in l -> "Courier New"
            "calibri" in l -> "Calibri"
            "cambria" in l -> "Cambria"
            "georgia" in l -> "Georgia"
            "verdana" in l -> "Verdana"
            "garamond" in l -> "Garamond"
            "tahoma" in l -> "Tahoma"
            "segoe" in l -> "Segoe UI"
            "roboto" in l -> "Roboto"
            n.length in 3..40 && n.all { it.isLetterOrDigit() || it == ' ' } -> n.replace(Regex("""(?<=[a-z])(?=[A-Z])"""), " ")
            serif -> "Times New Roman"
            else -> "Arial"
        }
    }

    private fun runOf(l: L, text: String) = RRun(text, l.src.bold, l.src.italic, sizePt = (l.size * 2).roundToInt() / 2f,
        color = hex(l.src.rgb), font = fontName(l.src.fontName, l.src.serif))

    private val BULLET = Regex("""^([•◦▪▫■□●○·‣⁃–\-*])\s+""")
    private val NUMBERED = Regex("""^(\d{1,3}|[a-zA-Z])[.)]\s+""")

    private fun pageBlocks(lines: List<L>, left: Float, right: Float, body: Float): List<Pair<Float, RBlock>> {
        if (lines.isEmpty()) return emptyList()
        val textW = (right - left).coerceAtLeast(100f)
        // Filas: líneas a la misma altura (columnas o celdas de una tabla)
        val sorted = lines.sortedWith(compareBy<L> { it.top }.thenBy { it.x })
        val rows = ArrayList<MutableList<L>>()
        for (l in sorted) {
            val r = rows.lastOrNull()
            val ref = r?.first()
            if (ref != null && abs((ref.top + ref.bottom) / 2 - (l.top + l.bottom) / 2) < 0.45f * max(ref.size, l.size)) r += l
            else rows += mutableListOf(l)
        }
        rows.forEach { r -> r.sortBy { it.x } }

        val out = ArrayList<Pair<Float, RBlock>>()
        var prevBottom: Float? = null

        // ---- Tablas: dos o más filas seguidas con varias columnas
        val groups = ArrayList<Pair<Boolean, MutableList<MutableList<L>>>>()
        for (r in rows) {
            val multi = r.size >= 2
            val g = groups.lastOrNull()
            if (g != null && g.first == multi) g.second.add(r) else groups += multi to mutableListOf(r)
        }
        for ((multi, rs) in groups) {
            if (multi && rs.size >= 2) {
                val (tb, bottom) = table(rs, left, right)
                out += rs.first().minOf { it.top } to tb
                prevBottom = bottom
                continue
            }
            // ---- Párrafos
            var cur = ArrayList<L>()
            fun flush() {
                if (cur.isEmpty()) return
                val p = paragraph(cur, left, right, textW, body, prevBottom)
                out += cur.first().top to RBlock.P(p)
                prevBottom = cur.maxOf { it.bottom }
                cur = ArrayList()
            }
            for (r in rs) {
                // Una fila con varias partes (y sin formar tabla): se une con tabuladores
                val l = if (r.size == 1) r[0] else joinRow(r)
                val last = cur.lastOrNull()
                val continues = last != null && kotlin.run {
                    val s = last.size
                    val sameLook = abs(l.size - s) <= 0.12f * s && l.src.bold == last.src.bold && l.src.italic == last.src.italic
                    val gap = l.top - last.bottom
                    val nearGap = gap < 0.8f * s && gap > -0.5f * s
                    val firstLeft = cur.first().x
                    val centered = abs(l.cx - last.cx) < 1.2f * s && last.x - left > 2 * s && l.x - left > 2 * s
                    val wrapsFromFull = last.right > right - max(5f * s, 0.18f * textW) && abs(l.x - (if (cur.size == 1) left.coerceAtMost(firstLeft) else cur[1].x)) < 1.6f * s
                    val startsList = BULLET.containsMatchIn(l.text) || NUMBERED.containsMatchIn(l.text)
                    sameLook && nearGap && !startsList && (wrapsFromFull || centered)
                }
                if (!continues) flush()
                cur += l
            }
            flush()
        }
        return out
    }

    /** Une las partes de una fila en una sola línea separada por tabuladores. */
    private fun joinRow(r: List<L>): L {
        val f = r.first()
        val text = r.joinToString("\t") { it.text }
        val src = f.src.copy(text = text)
        return L(src, f.x, r.minOf { it.top }, r.maxOf { it.right }, r.maxOf { it.bottom })
    }

    private fun paragraph(ls: List<L>, left: Float, right: Float, textW: Float, body: Float, prevBottom: Float?): RPara {
        val first = ls.first()
        val size = first.size
        // Texto: las líneas se unen con espacio (o sin el guion de partir palabras)
        val runs = ArrayList<RRun>()
        var listChar: Char? = null
        ls.forEachIndexed { i, l ->
            var t = l.text
            if (i == 0) {
                BULLET.find(t)?.let { listChar = '•'; t = t.substring(it.range.last + 1) }
                    ?: NUMBERED.find(t)?.takeIf { ls.size <= 6 || t.length < 200 }?.let { m ->
                        if (m.groupValues[1].all { it.isDigit() }) { listChar = '1'; t = t.substring(m.range.last + 1) }
                    }
            }
            val prev = runs.lastOrNull()
            if (prev != null) {
                if (prev.text.endsWith("-") && t.firstOrNull()?.isLowerCase() == true) runs[runs.size - 1] = prev.copy(text = prev.text.dropLast(1))
                else t = " $t"
            }
            runs += runOf(l, t)
        }
        // Une trozos seguidos con el mismo formato
        val merged = ArrayList<RRun>()
        for (r in runs) { val l = merged.lastOrNull(); if (l != null && l.copy(text = "") == r.copy(text = "")) merged[merged.size - 1] = l.copy(text = l.text + r.text) else merged += r }

        val lefts = ls.map { it.x }
        val centered = ls.all { abs(it.cx - (left + right) / 2) < max(1.5f * size, 0.04f * textW) } && ls.all { it.x - left > 2 * size }
        val rightAligned = !centered && ls.all { abs(it.right - right) < 1.5f * size } && ls.all { it.x - left > 0.3f * textW }
        val justified = !centered && !rightAligned && ls.size >= 3 && ls.dropLast(1).all { abs(it.right - right) < 1.2f * size }
        val align = when { centered -> "center"; rightAligned -> "right"; justified -> "both"; else -> null }
        val restLeft = if (ls.size >= 2) lefts.drop(1).minOrNull()!! else first.x
        val indent = if (align == null || align == "both") (restLeft - left).takeIf { it > 0.6f * size } ?: 0f else 0f
        val firstLine = if (align == null || align == "both") (first.x - left - indent).takeIf { abs(it) > 0.6f * size } ?: 0f else 0f
        val spaceBefore = prevBottom?.let { (first.top - it - 0.25f * size).coerceIn(0f, 72f) } ?: 0f
        val lineSpacing = if (ls.size >= 2) {
            val step = (ls.last().top - first.top) / (ls.size - 1)
            (step / (size * 1.17f)).coerceIn(0.8f, 3f).let { (it * 20).roundToInt() / 20f }
        } else null
        val heading = when {
            first.text.length > 140 || ls.size > 3 -> 0
            size >= body * 1.8f -> 1
            size >= body * 1.45f -> 2
            size >= body * 1.25f && first.src.bold -> 3
            else -> 0
        }
        return RPara(merged, align, heading, listChar, 0,
            indentLeftPt = if (listChar != null) max(indent, 18f) else indent,
            firstLinePt = if (listChar != null) -14f else firstLine,
            spaceBeforePt = spaceBefore, spaceAfterPt = 0f, lineSpacing = lineSpacing)
    }

    private fun table(rows: List<List<L>>, left: Float, right: Float): Pair<RBlock.Table, Float> {
        val size = rows.flatten().map { it.size }.average().toFloat()
        // Columnas: inicios de las celdas que se repiten
        val starts = rows.flatten().map { it.x }.sorted()
        val cols = ArrayList<Float>()
        for (x in starts) if (cols.isEmpty() || x - cols.last() > 2f * size) cols += x
        val cells = rows.map { r ->
            val row = MutableList(cols.size) { ArrayList<L>() }
            for (l in r) {
                val c = cols.indexOfLast { it <= l.x + size }.coerceAtLeast(0)
                row[c] += l
            }
            row.map { ls -> if (ls.isEmpty()) emptyList() else listOf(RPara(ls.map { runOf(it, it.text) }.let { rs ->
                rs.mapIndexed { i, r -> if (i > 0) r.copy(text = " " + r.text) else r }
            }, spaceAfterPt = 0f)) }
        }
        val edges = cols + max(right, rows.flatten().maxOf { it.right })
        val widths = (0 until cols.size).map { i -> ((edges[i + 1] - edges[i]) * 20).roundToInt().coerceAtLeast(400) }
        return RBlock.Table(cells, widths) to rows.last().maxOf { it.bottom }
    }

    // ------------------------------------------------------------------ imágenes

    /** Busca las imágenes dibujadas en la página con su posición. */
    private class ImageFinder : PDFStreamEngine() {
        val found = ArrayList<Pair<PDImageXObject, com.tom_roush.pdfbox.util.Matrix>>()
        init {
            addOperator(Concatenate()); addOperator(Save()); addOperator(Restore())
        }
        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            if (operator.name == "Do") {
                val name = operands.firstOrNull() as? COSName ?: return
                when (val x = runCatching { resources?.getXObject(name) }.getOrNull()) {
                    is PDImageXObject -> found += x to graphicsState.currentTransformationMatrix.clone()
                    is PDFormXObject -> runCatching { showForm(x) }
                }
            } else super.processOperator(operator, operands)
        }
    }

    private fun images(page: PDPage, w: Float, h: Float, pageHasText: Boolean): List<Img> {
        val f = ImageFinder()
        f.processPage(page)
        val crop = page.cropBox
        val out = ArrayList<Img>()
        for ((img, m) in f.found.take(40)) {
            val iw = abs(m.scalingFactorX); val ih = abs(m.scalingFactorY)
            if (iw < 12f || ih < 12f) continue
            // Fondos de página detrás del texto: se omiten
            if (pageHasText && iw * ih > 0.6f * w * h) continue
            val top = h - (m.translateY - crop.lowerLeftY + ih)
            val bytes = runCatching { encode(img) }.getOrNull() ?: continue
            out += Img(bytes.first, bytes.second, min(max(top, 0f), h), min(iw, w), min(ih, h))
        }
        return out
    }

    private fun encode(img: PDImageXObject): Pair<ByteArray, String>? {
        val bmp: Bitmap = img.image ?: return null
        return try {
            val jpg = img.suffix == "jpg"
            val o = ByteArrayOutputStream()
            bmp.compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 90, o)
            o.toByteArray() to (if (jpg) "jpg" else "png")
        } finally { bmp.recycle() }
    }

}
