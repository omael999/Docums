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
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(w.toInt(), h.toInt(), i + 1).create())
                val c = page.canvas
                val bg = color(slide.backgroundHex, 0xFFFFFFFF.toInt())
                c.drawColor(bg)
                for (item in slide.items) {
                    val r = RectF(item.frame.x * w, item.frame.y * h, (item.frame.x + item.frame.w) * w, (item.frame.y + item.frame.h) * h)
                    runCatching { drawSlideItem(c, item, r, bg, deck) }
                }
                pdf.finishPage(page)
            }
            pdf.writeTo(out)
        } finally { pdf.close() }
    }

    private fun drawSlideItem(c: Canvas, item: SlideItem, r: RectF, bg: Int, deck: PptxDeck) {
        when (item) {
            is SlideItem.Picture -> decode(deck.readPart(item.part))?.let { b ->
                c.drawBitmap(b, null, r, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); b.recycle()
            }
            is SlideItem.Media -> {
                val poster = item.poster?.let { runCatching { decode(deck.readPart(it)) }.getOrNull() }
                if (poster != null) { c.drawBitmap(poster, null, r, Paint(Paint.FILTER_BITMAP_FLAG)); poster.recycle() }
                else c.drawRect(r, Paint().apply { color = 0xFF263238.toInt() })
                // Símbolo de reproducir
                val s = min(r.width(), r.height()) * 0.18f
                val p = Path().apply { moveTo(r.centerX() - s / 2, r.centerY() - s * 0.6f); lineTo(r.centerX() + s * 0.6f, r.centerY()); lineTo(r.centerX() - s / 2, r.centerY() + s * 0.6f); close() }
                c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDDFFFFFF.toInt() })
            }
            is SlideItem.Table -> {
                val rows = item.rows.size.coerceAtLeast(1); val cols = item.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                val cw = r.width() / cols; val rh = r.height() / rows
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.75f; color = 0xFF7F7F7F.toInt() }
                val head = Paint().apply { color = 0xFFDDE5F1.toInt() }
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = (rh * 0.45f).coerceIn(6f, 18f); color = 0xFF000000.toInt() }
                item.rows.forEachIndexed { ri, row ->
                    for (ci in 0 until cols) {
                        val cell = RectF(r.left + ci * cw, r.top + ri * rh, r.left + (ci + 1) * cw, r.top + (ri + 1) * rh)
                        if (ri == 0) c.drawRect(cell, head)
                        c.drawRect(cell, line)
                        val t = row.getOrNull(ci).orEmpty()
                        if (t.isNotEmpty()) {
                            tp.typeface = if (ri == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                            val l = DocPaginator.staticLayout(t, tp, (cw - 6).toInt().coerceAtLeast(4), Layout.Alignment.ALIGN_NORMAL, 1f, false)
                            c.save(); c.clipRect(cell); c.translate(cell.left + 3, cell.top + (rh - l.height) / 2); l.draw(c); c.restore()
                        }
                    }
                }
            }
            is SlideItem.Text -> {
                item.fillHex?.let { c.drawRect(r, Paint().apply { color = color(it, 0) }) }
                item.lineHex?.let { c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = color(it, 0xFF000000.toInt()) }) }
                val boxBg = item.fillHex?.let { color(it, bg) } ?: bg
                val defColor = if (isDark(boxBg)) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                val art = item.wordArt
                val sb = SpannableStringBuilder()
                if (art != null) {
                    sb.append(art.text)
                    sb.setSpan(AbsoluteSizeSpan(art.sizePt.toInt().coerceIn(4, 400)), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(StyleSpan(Typeface.BOLD), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(color(art.fillHex, 0xFF2B579A.toInt())), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else for ((pi, p) in item.paragraphs.withIndex()) {
                    if (pi > 0) sb.append('\n')
                    val start = sb.length
                    val bullet = p.bullet
                    if (bullet != null) sb.append(bullet).append("  ")
                    for (run in p.runs) {
                        val s = sb.length
                        sb.append(run.text)
                        val e = sb.length
                        if (e > s) {
                            sb.setSpan(AbsoluteSizeSpan(run.sizePt.toInt().coerceIn(4, 400)), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            if (run.bold && run.italic) sb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            else if (run.bold) sb.setSpan(StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            else if (run.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            if (run.underline) sb.setSpan(UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            sb.setSpan(ForegroundColorSpan(color(run.colorHex, defColor)), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                    if (sb.length == start) sb.append(' ')
                    val size = p.runs.firstOrNull()?.sizePt ?: 18f
                    if (bullet != null && p.runs.isEmpty()) sb.setSpan(AbsoluteSizeSpan(size.toInt()), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val align = when (p.align) { "ctr" -> Layout.Alignment.ALIGN_CENTER; "r" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
                    sb.setSpan(AlignmentSpan.Standard(align), start, sb.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                    if (p.level > 0) sb.setSpan(LeadingMarginSpan.Standard((p.level * size * 1.5f).toInt()), start, sb.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                }
                if (sb.isBlank()) return
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; color = defColor }
                val padX = 7.2f; val padY = 3.6f
                val layout = DocPaginator.staticLayout(sb, tp, (r.width() - 2 * padX).toInt().coerceAtLeast(8), Layout.Alignment.ALIGN_NORMAL, 0.95f, false)
                val free = r.height() - 2 * padY - layout.height
                val top = when (item.anchor) { "ctr" -> r.top + padY + free / 2; "b" -> r.top + padY + free; else -> r.top + padY }
                c.save(); c.translate(r.left + padX, top); layout.draw(c); c.restore()
            }
            is SlideItem.Placeholder -> {}   // los marcadores vacíos no se imprimen
        }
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
        val widths = (0..lastCol).map { colPt(s.columnWidths[it]) }
        val total = widths.sum()
        // Si no cabe a lo ancho, la hoja va en horizontal
        val landscape = total > PAGE_W - 2 * MARGIN
        val pw = if (landscape) PAGE_H else PAGE_W; val ph = if (landscape) PAGE_W else PAGE_H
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
        val fill = Paint()
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = 0xFF7F7F7F.toInt() }

        for (band in bands) for (chunk in rowChunks) {
            pageNo++
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pw.toInt(), ph.toInt(), pageNo).create())
            val c = page.canvas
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
                    if ((col to r) in covered) continue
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
                    if (cell == null || cell.text.isEmpty()) continue
                    text.typeface = if (cell.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    text.color = when { cell.isError -> 0xFFD32F2F.toInt(); else -> color(cell.fontHex, 0xFF000000.toInt()) }
                    // El texto puede invadir las celdas vacías de la derecha, como en Excel
                    var maxW = w
                    if (!cell.numeric && !cell.centered && m == null) {
                        var k = col + 1
                        while (k in band && (row?.cells?.get(k)?.text.isNullOrEmpty()) && (k to r) !in covered && text.measureText(cell.text) > maxW - 4) { maxW += widths[k]; k++ }
                    }
                    val tw = text.measureText(cell.text)
                    val tx = when {
                        cell.centered || m != null -> rect.left + (w - min(tw, w)) / 2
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

    /** Gráfico sencillo (columnas, barras, líneas, área o circular) con título y leyenda. */
    private fun drawChart(c: Canvas, ch: ChartInfo, box: RectF) {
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
