package com.docufusion.app.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import com.docufusion.core.docx.Alignment
import com.docufusion.core.docx.Block
import com.docufusion.core.docx.DocxDocument
import com.docufusion.core.docx.ParagraphLook
import com.docufusion.core.docx.ParagraphText
import com.docufusion.core.docx.RunLook
import com.docufusion.core.docx.childElements
import com.docufusion.core.docx.childW
import com.docufusion.core.docx.childrenW
import com.docufusion.core.docx.descendantsW
import com.docufusion.core.docx.wAttr
import com.docufusion.core.office.WordArtInfo
import org.w3c.dom.Element
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

// ======================================================================= instantánea del documento

/**
 * Copia del contenido necesario para maquetar las páginas. Se toma en el hilo principal (el
 * documento no se puede leer mientras se edita) y luego se maqueta en segundo plano.
 */
class LRun(val start: Int, val end: Int, val look: RunLook)

class LImage(val part: String?, val wPt: Float, val hPt: Float, val align: Alignment, val wordArt: WordArtInfo?)

sealed class LBlock(val index: Int) {
    class Para(index: Int, val text: String, val runs: List<LRun>, val look: ParagraphLook, val label: String?,
               val images: List<LImage>, val breakBefore: Boolean, val breakAfter: Boolean) : LBlock(index)
    class Table(index: Int, val colsPt: List<Float>, val rows: List<List<LCell>>, val borders: Boolean) : LBlock(index)
    class Skip(index: Int) : LBlock(index)
}

class LCell(val span: Int, val fill: String?, val paras: List<LBlock.Para>, val hidden: Boolean)

class DocSnapshot(val blocks: List<LBlock>, val page: DocxDocument.PageSetup, val hf: DocxDocument.HeaderFooterInfo)

object DocSnapshotter {
    fun take(d: DocxDocument, blocks: List<Block>, labels: Map<Element, String>): DocSnapshot =
        DocSnapshot(blocks.mapIndexed { i, b ->
            when (b) {
                is Block.Para -> para(d, b.el, labels, i, top = true)
                is Block.Table -> table(d, b.el, labels, i)
                is Block.Other -> LBlock.Skip(i)
            }
        }, d.pageSetup(), d.headerFooter())

    private fun para(d: DocxDocument, p: Element, labels: Map<Element, String>, index: Int, top: Boolean): LBlock.Para {
        val text = d.text(p)
        val runs = d.spans(p).map { LRun(it.start, it.end, it.look) }
        val look = d.paragraphLook(p)
        val images = if (text.contains(ParagraphText.OBJECT)) runCatching {
            d.drawingsIn(p).map { dr ->
                LImage(dr.imagePart, dr.layout.widthEmu / 12700f, dr.layout.heightEmu / 12700f,
                    when (dr.layout.hAlign) {
                        DocxDocument.HAlign.CENTER -> Alignment.CENTER; DocxDocument.HAlign.RIGHT -> Alignment.RIGHT
                        else -> look.alignment.takeIf { dr.layout.wrap == DocxDocument.WrapMode.INLINE } ?: Alignment.LEFT
                    }, dr.wordArt)
            }
        }.getOrDefault(emptyList()) else emptyList()
        // Saltos de página: antes si el párrafo empieza por él (o lo pide su formato); si no, después
        val pageBr = p.descendantsW("br").firstOrNull { it.wAttr("type") == "page" }
        val before = p.childW("pPr")?.childW("pageBreakBefore")?.let { it.wAttr("val") != "0" && it.wAttr("val") != "false" } == true
        val brAtStart = pageBr != null && text.substringBefore('\n').isBlank()
        val sect = p.childW("pPr")?.childW("sectPr")?.let { s -> s.childW("type")?.wAttr("val") != "continuous" } == true
        return LBlock.Para(index, text, runs, look, labels[p], images,
            breakBefore = top && (before || brAtStart), breakAfter = top && ((pageBr != null && !brAtStart) || sect))
    }

    private fun table(d: DocxDocument, tbl: Element, labels: Map<Element, String>, index: Int): LBlock.Table {
        val grid = tbl.childW("tblGrid")?.childrenW("gridCol")?.map { (it.wAttr("w")?.toFloatOrNull() ?: 1500f) / 20f } ?: emptyList()
        val rows = tbl.childrenW("tr").map { tr ->
            tr.childrenW("tc").map { tc ->
                val tcPr = tc.childW("tcPr")
                val span = tcPr?.childW("gridSpan")?.wAttr("val")?.toIntOrNull()?.coerceIn(1, 60) ?: 1
                val fill = tcPr?.childW("shd")?.wAttr("fill")?.takeIf { it.length == 6 && !it.equals("auto", true) }
                val vm = tcPr?.childW("vMerge")
                val continued = vm != null && (vm.wAttr("val") == null || vm.wAttr("val") == "continue")
                // Párrafos de la celda (también los de tablas anidadas, uno tras otro)
                val paras = tc.descendantsW("p").map { para(d, it, labels, index, top = false) }
                LCell(span, fill, paras, continued)
            }
        }
        val borders = tbl.childW("tblPr")?.childW("tblBorders")?.childElements()?.let { list ->
            list.isEmpty() || list.any { it.wAttr("val") !in setOf("none", "nil") }
        } ?: true
        val cols = if (grid.isNotEmpty()) grid else List(rows.maxOfOrNull { r -> r.sumOf { it.span } } ?: 1) { 100f }
        return LBlock.Table(index, cols, rows, borders)
    }
}

// ======================================================================= maquetación

/**
 * Reparte el documento en páginas como al imprimirlo: medidas en puntos (1/72 de pulgada), los
 * márgenes y el tamaño de la página del documento, y el texto con su letra y tamaño reales.
 */
class DocPaginator(private val snap: DocSnapshot) {
    val pageW = snap.page.widthTwips / 20f
    val pageH = snap.page.heightTwips / 20f
    private val ml = snap.page.left / 20f
    private val mr = snap.page.right / 20f
    private val mt = snap.page.top / 20f
    private val mb = snap.page.bottom / 20f
    private val cw = (pageW - ml - mr).coerceAtLeast(72f)
    private val ch = (pageH - mt - mb).coerceAtLeast(72f)

    /** Algo que se dibuja en la zona de texto de una página, a la altura [y]. */
    class Op(val y: Float, val draw: (Canvas, (String) -> Bitmap?) -> Unit)

    /** [heightsPt]: alto de cada bloque en puntos; [breakBefore]/[breakAfter]: saltos de página obligados. */
    class Result(val pages: List<List<Op>>, val blockPage: IntArray, val heightsPt: FloatArray = FloatArray(0),
                 val breakBefore: BooleanArray = BooleanArray(0), val breakAfter: BooleanArray = BooleanArray(0))

    fun run(): Result {
        val pages = ArrayList<ArrayList<Op>>().apply { add(ArrayList()) }
        val blockPage = IntArray(snap.blocks.size)
        val heights = FloatArray(snap.blocks.size)
        val bBefore = BooleanArray(snap.blocks.size)
        val bAfter = BooleanArray(snap.blocks.size)
        var y = 0f
        var pendingBreak = false
        fun newPage() { pages.add(ArrayList()); y = 0f }
        fun cur() = pages.last()

        for (b in snap.blocks) {
            if (pendingBreak && y > 0f) newPage()
            pendingBreak = false
            when (b) {
                is LBlock.Skip -> blockPage[b.index] = pages.size - 1
                is LBlock.Para -> {
                    bBefore[b.index] = b.breakBefore; bAfter[b.index] = b.breakAfter
                    if (b.breakBefore && y > 0f) newPage()
                    val pl = layoutPara(b, cw)
                    heights[b.index] = pl.before + pl.layout.height + pl.after +
                        b.images.sumOf { img -> (min(img.hPt * min(1f, cw / img.wPt.coerceAtLeast(1f)), ch) + 2f).toDouble() }.toFloat()
                    var first = true
                    // Espacio antes (no al principio de una página)
                    if (y > 0f) y += pl.before
                    var line = 0
                    val n = pl.layout.lineCount
                    while (line < n) {
                        val rem = ch - y
                        val top = pl.layout.getLineTop(line).toFloat()
                        var k = line
                        while (k < n && pl.layout.getLineBottom(k) - top <= rem) k++
                        if (k == line) {
                            if (y > 0f) { newPage(); continue }
                            k = line + 1   // una línea más alta que la página: se dibuja igual
                        }
                        if (first) { blockPage[b.index] = pages.size - 1; first = false }
                        val from = line; val to = k
                        val hgt = pl.layout.getLineBottom(to - 1) - top
                        val layout = pl.layout
                        cur() += Op(y) { c, _ ->
                            c.save()
                            c.clipRect(-pl.labelSpace - 2f, 0f, cw + 2f, hgt)
                            c.translate(0f, -top)
                            layout.draw(c)
                            c.restore()
                        }
                        y += hgt
                        line = k
                        if (line < n) newPage()
                    }
                    if (first) { blockPage[b.index] = pages.size - 1 }
                    // Imágenes y ArteLetra del párrafo, debajo del texto
                    for (img in b.images) {
                        var w = img.wPt.coerceAtLeast(8f); var h = img.hPt.coerceAtLeast(8f)
                        if (w > cw) { h *= cw / w; w = cw }
                        if (h > ch) { w *= ch / h; h = ch }
                        if (y + h > ch && y > 0f) newPage()
                        val x = when (img.align) { Alignment.CENTER -> (cw - w) / 2; Alignment.RIGHT -> cw - w; else -> 0f }
                        val iy = y
                        cur() += Op(iy) { c, bitmaps -> drawImage(c, img, x, w, h, bitmaps) }
                        y += h + 2f
                    }
                    y += pl.after
                    if (b.breakAfter) pendingBreak = true
                }
                is LBlock.Table -> {
                    val scale = snap.page.let { val total = b.colsPt.sum(); if (total > cw) cw / total else 1f }
                    val cols = b.colsPt.map { it * scale }
                    var firstRow = true
                    for (row in b.rows) {
                        // Ancho de cada celda según las columnas que ocupa
                        var ci = 0
                        val cells = row.map { cell ->
                            val x = cols.take(ci).sum()
                            val w = cols.drop(ci).take(cell.span).sum().takeIf { it > 0f } ?: (cw - x).coerceAtLeast(20f)
                            ci += cell.span
                            Triple(cell, x, w)
                        }
                        val pad = 4f
                        val laid = cells.map { (cell, x, w) ->
                            val ps = if (cell.hidden) emptyList() else cell.paras.map { layoutPara(it, (w - 2 * pad).coerceAtLeast(10f)) }
                            Triple(Triple(cell, x, w), ps, ps.sumOf { (it.before + it.layout.height + it.after).toDouble() }.toFloat())
                        }
                        val rowH = (laid.maxOfOrNull { it.third } ?: 0f) + 2 * pad
                        heights[b.index] += rowH
                        if (y + rowH > ch && y > 0f) newPage()
                        if (firstRow) { blockPage[b.index] = pages.size - 1; firstRow = false }
                        val ry = y
                        cur() += Op(ry) { c, _ ->
                            val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.5f; color = 0xFF7F7F7F.toInt(); isAntiAlias = true }
                            val fill = Paint().apply { style = Paint.Style.FILL }
                            for ((info, ps, _) in laid) {
                                val (cell, x, w) = info
                                cell.fill?.let { hex -> runCatching { fill.color = (0xFF000000 or hex.toLong(16)).toInt(); c.drawRect(x, 0f, x + w, rowH, fill) } }
                                if (b.borders) c.drawRect(x, 0f, x + w, rowH, line)
                                var py = pad
                                for (pl in ps) {
                                    py += pl.before
                                    c.save(); c.translate(x + pad, py); pl.layout.draw(c); c.restore()
                                    py += pl.layout.height + pl.after
                                }
                            }
                        }
                        y += rowH
                    }
                    if (firstRow) blockPage[b.index] = pages.size - 1
                    y += 6f
                }
            }
        }
        return Result(pages, blockPage, heights, bBefore, bAfter)
    }

    private fun drawImage(c: Canvas, img: LImage, x: Float, w: Float, h: Float, bitmaps: (String) -> Bitmap?) {
        val art = img.wordArt
        if (art != null) {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = art.sizePt; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                color = art.fillHex?.let { runCatching { (0xFF000000 or it.toLong(16)).toInt() }.getOrNull() } ?: 0xFF2B579A.toInt()
            }
            val l = staticLayout(art.text, p, w.toInt().coerceAtLeast(10), Layout.Alignment.ALIGN_CENTER, 1f, false)
            c.save(); c.translate(x, (h - l.height) / 2f); l.draw(c); c.restore()
            return
        }
        val bmp = img.part?.let { bitmaps(it) }
        if (bmp != null) c.drawBitmap(bmp, null, RectF(x, 0f, x + w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        else {
            val p = Paint().apply { color = 0x22000000; style = Paint.Style.FILL }
            c.drawRect(x, 0f, x + w, h, p)
        }
    }

    // ------------------------------------------------------------------ párrafos

    class ParaLayout(val layout: StaticLayout, val before: Float, val after: Float, val labelSpace: Float)

    fun layoutPara(b: LBlock.Para, width: Float): ParaLayout {
        val look = b.look
        val base = look.markLook.sizePt.coerceIn(4f, 200f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = base; color = 0xFF000000.toInt(); typeface = typefaceFor(look.markLook.font, false, false)
        }
        val sb = SpannableStringBuilder()
        val label = b.label?.let { "$it " } ?: ""
        sb.append(label)
        val body = b.text.replace(ParagraphText.OBJECT, ' ')
        sb.append(if (body.isEmpty()) " " else body)
        val off = label.length
        fun span(what: Any, s: Int, e: Int) { if (e > s) sb.setSpan(what, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        if (label.isNotEmpty()) applyLook(sb, look.markLook, base, 0, off, ::span)
        for (r in b.runs) {
            val s = (r.start + off).coerceIn(off, sb.length); val e = (r.end + off).coerceIn(s, sb.length)
            applyLook(sb, r.look, base, s, e, ::span)
        }
        // Sangrías: primera línea y resto (con sangría francesa en las listas)
        val left = look.indentLeftTwips / 20f
        val first = (look.indentLeftTwips + look.firstLineTwips) / 20f
        val firstPx = first.coerceIn(0f, width * 0.8f).toInt(); val restPx = left.coerceIn(0f, width * 0.8f).toInt()
        if (firstPx > 0 || restPx > 0) sb.setSpan(LeadingMarginSpan.Standard(firstPx, restPx), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        val align = when (look.alignment) {
            Alignment.CENTER -> Layout.Alignment.ALIGN_CENTER; Alignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL
        }
        val mult = look.lineSpacing ?: look.lineExactPt?.let { (it / (base * 1.17f)).coerceIn(0.6f, 4f) } ?: 1f
        val layout = staticLayout(sb, paint, width.toInt().coerceAtLeast(10), align, mult.coerceIn(0.6f, 4f), look.alignment == Alignment.JUSTIFY)
        return ParaLayout(layout, look.spaceBeforeTwips / 20f, look.spaceAfterTwips / 20f, 0f)
    }

    private fun applyLook(sb: SpannableStringBuilder, l: RunLook, base: Float, s: Int, e: Int, span: (Any, Int, Int) -> Unit) {
        if (e <= s) return
        if (l.bold && l.italic) span(StyleSpan(Typeface.BOLD_ITALIC), s, e)
        else if (l.bold) span(StyleSpan(Typeface.BOLD), s, e)
        else if (l.italic) span(StyleSpan(Typeface.ITALIC), s, e)
        if (l.underline) span(UnderlineSpan(), s, e)
        if (l.strike) span(StrikethroughSpan(), s, e)
        val size = l.sizePt * (if (l.superscript || l.subscript) 0.65f else 1f)
        if (size != base) span(RelativeSizeSpan(size / base), s, e)
        if (l.superscript) span(SuperscriptSpan(), s, e)
        if (l.subscript) span(SubscriptSpan(), s, e)
        l.colorHex?.let { hex -> runCatching { span(ForegroundColorSpan((0xFF000000 or hex.toLong(16)).toInt()), s, e) } }
        l.highlightHex?.let { hex -> runCatching { span(BackgroundColorSpan((0xFF000000 or hex.toLong(16)).toInt()), s, e) } }
        span(TypefaceSpan(familyFor(l.font)), s, e)
        if (l.caps) {
            val up = sb.substring(s, e).uppercase()
            if (up.length == e - s) sb.replace(s, e, up)
        }
    }

    // ------------------------------------------------------------------ encabezado y pie

    private fun hfLayouts(lines: List<DocxDocument.HfLine>, page: Int, total: Int): List<StaticLayout> = lines.map { l ->
        val t = l.text.replace(DocxDocument.PAGE, (page + 1).toString()).replace(DocxDocument.PAGES, total.toString())
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = l.sizePt.coerceIn(5f, 40f); color = 0xFF000000.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, if (l.bold) Typeface.BOLD else Typeface.NORMAL)
        }
        staticLayout(t.ifEmpty { " " }, p, cw.toInt(), when (l.align) {
            Alignment.CENTER -> Layout.Alignment.ALIGN_CENTER; Alignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL
        }, 1f, false)
    }

    /** Dibuja una página completa (encabezado, contenido y pie) en un lienzo en puntos. */
    fun drawPage(c: Canvas, index: Int, result: Result, bitmaps: (String) -> Bitmap?) {
        val total = result.pages.size
        val hf = snap.hf
        val firstSpecial = hf.differentFirst && index == 0
        val header = if (firstSpecial) hf.firstHeader else hf.header
        val footer = if (firstSpecial) hf.firstFooter else hf.footer
        var hy = hf.headerDistTwips / 20f
        for (l in hfLayouts(header, index, total)) { c.save(); c.translate(ml, hy); l.draw(c); c.restore(); hy += l.height }
        val fl = hfLayouts(footer, index, total)
        var fy = pageH - hf.footerDistTwips / 20f - fl.sumOf { it.height }
        for (l in fl) { c.save(); c.translate(ml, fy); l.draw(c); c.restore(); fy += l.height }
        c.save()
        c.translate(ml, mt)
        for (op in result.pages[index]) { c.save(); c.translate(0f, op.y); op.draw(c, bitmaps); c.restore() }
        c.restore()
    }

    /** Escribe el documento como PDF. [read] da los bytes de una imagen del documento. */
    fun writePdf(out: OutputStream, read: (String) -> ByteArray?) {
        val result = run()
        val cache = HashMap<String, Bitmap?>()
        val bitmaps: (String) -> Bitmap? = { part -> cache.getOrPut(part) { read(part)?.let { decode(it) } } }
        val pdf = PdfDocument()
        try {
            for (i in result.pages.indices) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), i + 1).create())
                drawPage(page.canvas, i, result, bitmaps)
                pdf.finishPage(page)
            }
            pdf.writeTo(out)
        } finally {
            pdf.close()
            cache.values.forEach { it?.recycle() }
        }
    }

    companion object {
        private val SERIF = listOf("times", "cambria", "georgia", "garamond", "book", "palatino", "serif", "century", "baskerville", "bodoni")
        private val MONO = listOf("courier", "consolas", "mono", "lucida console")

        fun familyFor(font: String?): String {
            val f = font?.lowercase() ?: return "sans-serif"
            return when {
                MONO.any { it in f } -> "monospace"
                SERIF.any { it in f } && "sans" !in f -> "serif"
                else -> "sans-serif"
            }
        }

        fun typefaceFor(font: String?, bold: Boolean, italic: Boolean): Typeface {
            val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
            return Typeface.create(familyFor(font), style)
        }

        @Suppress("DEPRECATION")
        fun staticLayout(text: CharSequence, paint: TextPaint, width: Int, align: Layout.Alignment, mult: Float, justify: Boolean): StaticLayout {
            val b = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(align).setLineSpacing(0f, mult).setIncludePad(false)
            if (justify && Build.VERSION.SDK_INT >= 26) b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            return b.build()
        }

        private fun decode(bytes: ByteArray): Bitmap? = runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1
            while (max(o.outWidth, o.outHeight) / s > 1800) s *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
        }.getOrNull()

    }
}
