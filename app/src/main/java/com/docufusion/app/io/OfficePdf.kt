package com.docufusion.app.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.docufusion.app.ui.editor.DocPaginator
import com.docufusion.app.ui.editor.DocSnapshotter
import com.docufusion.core.docx.DocxDocument
import com.docufusion.core.office.ChartInfo
import com.docufusion.core.office.ChartKind
import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.SheetData
import com.docufusion.core.office.SlideItem
import com.docufusion.core.office.XlsxBook
import java.io.File
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Convierte documentos de Escribe, Calcula y Presenta (y los formatos que se abren con ellos) a PDF,
 * dibujándolos página a página como se imprimirían.
 */
object OfficePdf {

    /** Convierte cualquier documento compatible; devuelve el PDF creado. */
    fun convert(context: Context, files: FileStore, src: LocalFile): File {
        val doc = if (src.type == DocType.LEGACY_OFFICE) Converter.convert(context, files, src.copy(sourceUri = null)) else src
        val out = files.newExportFile(src.name.substringBeforeLast('.').ifBlank { "Documento" } + ".pdf")
        out.outputStream().buffered().use { o ->
            when (doc.type) {
                DocType.DOCX -> docx(doc.file, o)
                DocType.PPTX -> PptxDeck.open(doc.file).use { slides(it, o) }
                DocType.XLSX -> XlsxBook.open(doc.file).use { sheets(it, o) }
                DocType.PDF -> doc.file.inputStream().use { it.copyTo(o) }
                else -> throw java.io.IOException("\"${src.name}\" no se puede convertir a PDF")
            }
        }
        return out
    }

    fun docx(file: File, out: OutputStream) = DocxDocument.open(file).use { d ->
        val snap = DocSnapshotter.take(d, d.blocks(), d.listLabels())
        DocPaginator(snap).writePdf(out) { part -> runCatching { d.readPart(part) }.getOrNull() }
    }

    private fun color(hex: String?, def: Int): Int =
        hex?.takeIf { it.length == 6 }?.let { runCatching { (0xFF000000 or it.toLong(16)).toInt() }.getOrNull() } ?: def

    private fun isDark(c: Int): Boolean {
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b < 128
    }

    private fun decode(bytes: ByteArray, maxSide: Int = 2000): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (max(o.outWidth, o.outHeight) / s > maxSide) s *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()

    // ================================================================== Presenta

    /** Una página por diapositiva, del tamaño de la diapositiva. */
    fun slides(deck: PptxDeck, out: OutputStream) {
        val w = deck.widthEmu / 12700f; val h = deck.heightEmu / 12700f
        val pdf = PdfDocument()
        try {
            for (i in 0 until deck.slideCount) {
                val slide = deck.readSlide(i)
                if (slide.hidden) continue          // las ocultas no se imprimen (como en PowerPoint)
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(w.toInt(), h.toInt(), i + 1).create())
                val c = page.canvas
                // Mismo dibujo que en pantalla (fondos, formas, degradados, letras y sangrías de PowerPoint)
                val cache = HashMap<String, Bitmap?>()
                SlideRenderer.drawSlide(c, slide, w, h, w, h) { part -> cache.getOrPut(part) { runCatching { decode(deck.readPart(part)) }.getOrNull() } }
                cache.values.forEach { it?.recycle() }
                pdf.finishPage(page)
            }
            pdf.writeTo(out)
        } finally { pdf.close() }
    }

    // ================================================================== Calcula

    private const val PAGE_W = 595f
    private const val PAGE_H = 842f
    private const val MARGIN = 36f
    private const val ROW_H = 15f

    /** Ancho de columna de Excel ("caracteres") en puntos. */
    private fun colPt(chars: Float?) = (chars ?: 8.43f) * 5.25f + 3.75f

    /** Cada hoja con datos: celdas (con sus colores, negrita y alineación), en tantas páginas como haga falta, y sus gráficos. */
    fun sheets(book: XlsxBook, out: OutputStream) {
        val pdf = PdfDocument()
        var pageNo = 0
        try {
            for (si in book.sheets.indices) {
                val sheet = runCatching { book.readSheet(si, maxRows = 20000) }.getOrNull() ?: continue
                pageNo = sheetPages(pdf, sheet, pageNo)
            }
            if (pageNo == 0) {   // libro vacío: una página en blanco
                val p = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), 1).create()); pdf.finishPage(p)
            }
            pdf.writeTo(out)
        } finally { pdf.close() }
    }

    private fun sheetPages(pdf: PdfDocument, s: SheetData, startPage: Int): Int {
        var pageNo = startPage
        val rows = s.rows.filter { it.index !in s.hiddenRows && it.cells.values.any { c -> c.text.isNotEmpty() || c.fillHex != null } }
        if (rows.isEmpty() && s.charts.isEmpty()) return pageNo
        val byRow = s.rows.associateBy { it.index }
        val lastCol = (rows.flatMap { it.cells.keys } + s.merges.map { it.c2 }).maxOrNull() ?: 0
        val firstRow = 0
        val lastRow = rows.maxOfOrNull { it.index } ?: -1
        val widths = (0..lastCol).map { if (it in s.hiddenCols) 0f else colPt(s.columnWidths[it]) }
        val total = widths.sum()
        // Si no cabe a lo ancho, la hoja va en horizontal
        val landscape = total > PAGE_W - 2 * MARGIN
        // Si aun así no cabe, se reduce (hasta la mitad) para no partir la tabla en varias páginas
        val wide = (if (landscape) PAGE_H else PAGE_W) - 2 * MARGIN
        val shrink = if (total > wide) max(0.5f, wide / total) else 1f
        val pageW = if (landscape) PAGE_H else PAGE_W; val pageH = if (landscape) PAGE_W else PAGE_H
        val pw = pageW / shrink; val ph = pageH / shrink
        val cw = pw - 2 * MARGIN; val chH = ph - 2 * MARGIN - 16f
        // Columnas que caben en cada página (bandas)
        val bands = ArrayList<IntRange>()
        var b0 = 0; var acc = 0f
        for (c in 0..lastCol) {
            if (acc + widths[c] > cw && c > b0) { bands += b0 until c; b0 = c; acc = 0f }
            acc += widths[c]
        }
        bands += b0..lastCol
        val visibleRows = (firstRow..lastRow).filter { it !in s.hiddenRows }
        val perPage = (chH / ROW_H).toInt().coerceAtLeast(1)
        val rowChunks = if (visibleRows.isEmpty()) emptyList() else visibleRows.chunked(perPage)
        val mergeStart = s.merges.associateBy { it.c1 to it.r1 }
        val covered = HashSet<Pair<Int, Int>>().apply {
            for (m in s.merges) for (c in m.c1..m.c2) for (r in m.r1..m.r2) if (c != m.c1 || r != m.r1) add(c to r)
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.4f; color = 0xFFBFBFBF.toInt() }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.9f; color = 0xFF000000.toInt() }
        val fill = Paint()
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = 0xFF7F7F7F.toInt() }

        for (band in bands) for (chunk in rowChunks) {
            pageNo++
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pageNo).create())
            val c = page.canvas
            c.scale(shrink, shrink)
            c.drawText(s.name, MARGIN, MARGIN - 8f, small)
            val label = "Página $pageNo"
            c.drawText(label, pw - MARGIN - small.measureText(label), ph - MARGIN + 18f, small)
            val x0 = MARGIN; val y0 = MARGIN + 4f
            val colX = HashMap<Int, Float>()
            var x = x0
            for (col in band) { colX[col] = x; x += widths[col] }
            val rowY = HashMap<Int, Float>()
            chunk.forEachIndexed { i, r -> rowY[r] = y0 + i * ROW_H }
            for (r in chunk) {
                val row = byRow[r]
                for (col in band) {
                    if ((col to r) in covered || widths[col] == 0f) continue
                    val m = mergeStart[col to r]
                    val cx = colX.getValue(col); val cy = rowY.getValue(r)
                    val w = if (m != null) (m.c1..m.c2).filter { it in band }.sumOf { widths[it].toDouble() }.toFloat() else widths[col]
                    val h = if (m != null) (m.r1..m.r2).count { it in chunk } * ROW_H else ROW_H
                    val rect = RectF(cx, cy, cx + w, cy + h)
                    val cell = row?.cells?.get(col)
                    cell?.fillHex?.let { fill.color = color(it, 0xFFFFFFFF.toInt()); c.drawRect(rect, fill) }
                    cell?.bar?.let { f ->
                        fill.color = (color(cell.barHex, 0xFF638EC6.toInt()) and 0x00FFFFFF) or 0x8C000000.toInt()
                        c.drawRect(RectF(rect.left + 1, rect.top + 2, rect.left + 1 + (w - 2) * f.coerceIn(0f, 1f), rect.bottom - 2), fill)
                    }
                    c.drawRect(rect, line)
                    s.sparks[col to r]?.let { drawSpark(c, it, RectF(rect.left + 3, rect.top + 3, rect.right - 3, rect.bottom - 3)) }
                    cell?.borders?.takeIf { it != 0 }?.let { b ->
                        if (b and 1 != 0) c.drawLine(rect.left, rect.top, rect.left, rect.bottom, edge); if (b and 2 != 0) c.drawLine(rect.left, rect.top, rect.right, rect.top, edge)
                        if (b and 4 != 0) c.drawLine(rect.right, rect.top, rect.right, rect.bottom, edge); if (b and 8 != 0) c.drawLine(rect.left, rect.bottom, rect.right, rect.bottom, edge)
                    }
                    if (cell == null || cell.text.isEmpty()) continue
                    text.typeface = Typeface.create(Typeface.DEFAULT, (if (cell.bold) Typeface.BOLD else 0) or (if (cell.italic) Typeface.ITALIC else 0))
                    text.isUnderlineText = cell.underline; text.isStrikeThruText = cell.strike
                    text.textSize = 10f * ((cell.sizePt ?: 11f) / 11f).coerceIn(0.6f, (ROW_H - 3f) / 10f)
                    text.color = when { cell.isError -> 0xFFD32F2F.toInt(); else -> color(cell.fontHex, 0xFF000000.toInt()) }
                    // El texto puede invadir las celdas vacías de la derecha, como en Excel
                    var maxW = w
                    if (!cell.numeric && !cell.centered && m == null) {
                        var k = col + 1
                        while (k in band && (row?.cells?.get(k)?.text.isNullOrEmpty()) && (k to r) !in covered && text.measureText(cell.text) > maxW - 4) { maxW += widths[k]; k++ }
                    }
                    val tw = text.measureText(cell.text)
                    val tx = when {
                        cell.align == "right" -> rect.right - 2f - min(tw, w - 4)
                        cell.align == "left" -> rect.left + 2f + cell.indent * 7f
                        cell.centered || cell.align == "center" || m != null -> rect.left + (w - min(tw, w)) / 2
                        cell.numeric -> rect.right - 2f - min(tw, w - 4)
                        else -> rect.left + 2f
                    }
                    c.save(); c.clipRect(rect.left, rect.top, rect.left + maxW, rect.bottom)
                    c.drawText(cell.text, tx, rect.top + (h + text.textSize * 0.72f) / 2, text)
                    c.restore()
                }
            }
            pdf.finishPage(page)
        }
        // Gráficos: dos por página
        for (pair in s.charts.chunked(2)) {
            pageNo++
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), pageNo).create())
            val c = page.canvas
            c.drawText(s.name, MARGIN, MARGIN - 8f, small)
            val slotH = (PAGE_H - 2 * MARGIN) / 2
            pair.forEachIndexed { i, ch -> drawChart(c, ch, RectF(MARGIN, MARGIN + i * slotH + 6, PAGE_W - MARGIN, MARGIN + (i + 1) * slotH - 10)) }
            pdf.finishPage(page)
        }
        return pageNo
    }

    private val PALETTE = intArrayOf(0xFF4472C4.toInt(), 0xFFED7D31.toInt(), 0xFFA5A5A5.toInt(), 0xFFFFC000.toInt(), 0xFF5B9BD5.toInt(), 0xFF70AD47.toInt())

    /** Minigráfico de una celda. */
    private fun drawSpark(c: Canvas, s: com.docufusion.core.office.Spark, r: RectF) {
        val nums = s.values.filterNotNull(); if (nums.isEmpty() || r.width() <= 0) return
        val line = s.kind == com.docufusion.core.office.SparkKind.LINE
        val hi = if (line) nums.max() else max(nums.max(), 0.0); val lo = if (line) nums.min() else min(nums.min(), 0.0)
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(v: Double) = (r.bottom - (v - lo) / span * r.height()).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(s.colorHex, 0xFF376092.toInt()) }
        if (line) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f
            val step = r.width() / (s.values.size - 1).coerceAtLeast(1); val path = Path(); var open = false
            s.values.forEachIndexed { i, v -> if (v == null) open = false else { if (open) path.lineTo(r.left + i * step, y(v)) else path.moveTo(r.left + i * step, y(v)); open = true } }
            c.drawPath(path, p)
        } else { val slot = r.width() / s.values.size
            s.values.forEachIndexed { i, v -> if (v != null) {
                p.color = if (v < 0) 0xFFD00000.toInt() else color(s.colorHex, 0xFF376092.toInt())
                val x = r.left + i * slot + slot * 0.12f
                if (s.kind == com.docufusion.core.office.SparkKind.WIN_LOSS) { if (v != 0.0) c.drawRect(x, if (v > 0) r.top else r.centerY(), x + slot * 0.76f, if (v > 0) r.centerY() else r.bottom, p) }
                else c.drawRect(x, min(y(v), y(0.0)), x + slot * 0.76f, max(y(v), y(0.0)) + 0.3f, p)
            } } }
    }

    /** Gráfico sencillo (columnas, barras, líneas, área o circular) con título y leyenda. */
    internal fun drawChart(c: Canvas, ch: ChartInfo, box: RectF) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF404040.toInt() }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = 0xFF595959.toInt() }
        c.drawRect(box, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.5f; color = 0xFFD9D9D9.toInt() })
        val title = ch.title.ifBlank { ch.kind.label }
        c.drawText(title, box.centerX() - tp.measureText(title) / 2, box.top + 20f, tp)
        // Leyenda
        var lx = box.left + 10f
        val ly = box.bottom - 10f
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        val names = if (ch.kind == ChartKind.PIE) ch.categories else ch.series.map { it.name }
        names.take(8).forEachIndexed { i, n ->
            dot.color = PALETTE[i % PALETTE.size]; c.drawRect(lx, ly - 7f, lx + 7f, ly, dot)
            c.drawText(n.take(18), lx + 10f, ly, small); lx += 22f + small.measureText(n.take(18))
        }
        val plot = RectF(box.left + 40f, box.top + 32f, box.right - 14f, box.bottom - 32f)
        val values = ch.series.flatMap { s -> s.values.filterNotNull() }
        if (values.isEmpty()) return
        if (ch.kind == ChartKind.PIE) {
            val vals = ch.series.firstOrNull()?.values?.map { (it ?: 0.0).coerceAtLeast(0.0) } ?: return
            val sum = vals.sum().takeIf { it > 0 } ?: return
            val d = min(plot.width(), plot.height())
            val oval = RectF(plot.centerX() - d / 2, plot.centerY() - d / 2, plot.centerX() + d / 2, plot.centerY() + d / 2)
            var a = -90f
            vals.forEachIndexed { i, v ->
                val sweep = (v / sum * 360).toFloat()
                dot.color = PALETTE[i % PALETTE.size]; c.drawArc(oval, a, sweep, true, dot); a += sweep
            }
            return
        }
        val maxV = max(values.maxOrNull() ?: 0.0, 0.0); val minV = min(values.minOrNull() ?: 0.0, 0.0)
        val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
        val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.5f; color = 0xFFBFBFBF.toInt() }
        for (k in 0..4) {
            val v = minV + span * k / 4
            val y = plot.bottom - (plot.height() * k / 4)
            c.drawLine(plot.left, y, plot.right, y, axis)
            val lbl = if (kotlin.math.abs(v) >= 1000) "%.0f".format(v) else "%.1f".format(v).removeSuffix(".0").removeSuffix(",0")
            c.drawText(lbl, plot.left - 4f - small.measureText(lbl), y + 3f, small)
        }
        val n = max(ch.categories.size, ch.series.maxOfOrNull { it.values.size } ?: 0).coerceAtLeast(1)
        val zeroY = plot.bottom - ((0.0 - minV) / span * plot.height()).toFloat()
        fun yOf(v: Double) = plot.bottom - ((v - minV) / span * plot.height()).toFloat()
        when (ch.kind) {
            ChartKind.COLUMN, ChartKind.BAR -> {
                val slot = plot.width() / n
                val bw = slot * 0.7f / ch.series.size.coerceAtLeast(1)
                ch.series.forEachIndexed { si, s ->
                    dot.color = PALETTE[si % PALETTE.size]
                    s.values.forEachIndexed { i, v -> if (v != null) {
                        val x = plot.left + i * slot + slot * 0.15f + si * bw
                        c.drawRect(x, min(yOf(v), zeroY), x + bw * 0.92f, max(yOf(v), zeroY), dot)
                    } }
                }
            }
            ChartKind.LINE, ChartKind.AREA -> {
                val step = if (n > 1) plot.width() / (n - 1) else plot.width()
                ch.series.forEachIndexed { si, s ->
                    val p = Path(); var started = false
                    s.values.forEachIndexed { i, v -> if (v != null) {
                        val px = plot.left + i * step; val py = yOf(v)
                        if (!started) { p.moveTo(px, py); started = true } else p.lineTo(px, py)
                    } }
                    if (!started) return@forEachIndexed
                    val col = PALETTE[si % PALETTE.size]
                    if (ch.kind == ChartKind.AREA) {
                        val area = Path(p); area.lineTo(plot.left + (s.values.size - 1) * step, zeroY); area.lineTo(plot.left, zeroY); area.close()
                        c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (col and 0x00FFFFFF) or 0x99000000.toInt() })
                    }
                    c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = col })
                }
            }
            ChartKind.PIE -> {}
        }
        // Categorías debajo del eje
        val slot = plot.width() / n
        ch.categories.take(30).forEachIndexed { i, cat ->
            val t = cat.take(10)
            val cx = if (ch.kind == ChartKind.LINE || ch.kind == ChartKind.AREA) plot.left + i * (if (n > 1) plot.width() / (n - 1) else 0f) else plot.left + i * slot + slot / 2
            c.drawText(t, cx - small.measureText(t) / 2, plot.bottom + 11f, small)
        }
    }
}
