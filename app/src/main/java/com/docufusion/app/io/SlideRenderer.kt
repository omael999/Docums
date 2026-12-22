package com.docufusion.app.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.DashPathEffect
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StrikethroughSpan
import android.text.style.SuperscriptSpan
import android.text.style.SubscriptSpan
import android.text.style.UnderlineSpan
import android.os.Build
import com.docufusion.core.office.Geometry
import com.docufusion.core.office.PCell
import com.docufusion.core.office.PFill
import com.docufusion.core.office.PPara
import com.docufusion.core.office.PathOp
import com.docufusion.core.office.ShapeLook
import com.docufusion.core.office.Slide
import com.docufusion.core.office.SlideItem
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Dibuja las diapositivas como PowerPoint: fondos (color, degradado o imagen), formas con su geometría,
 * relleno, borde y giro, imágenes recortadas y texto con su letra, sangrías, espacios y ajuste automático.
 * Lo usan la vista de Presenta, la presentación, la miniatura y la conversión a PDF.
 *
 * Las medidas de la diapositiva están en puntos; [scale] son los píxeles por punto del lienzo.
 */
object SlideRenderer {

    /** Imágenes de la presentación por nombre de parte. */
    fun interface Images { fun get(part: String): Bitmap? }

    /** Partes de imagen que necesita una diapositiva (para cargarlas antes de dibujar). */
    fun parts(slide: Slide): Set<String> {
        val out = LinkedHashSet<String>()
        (slide.background as? PFill.Picture)?.let { out += it.part }
        for (i in slide.items) parts(i, out)
        return out
    }

    fun parts(item: SlideItem, out: MutableSet<String> = LinkedHashSet()): Set<String> {
        when (item) {
            is SlideItem.Picture -> { out += item.part; (item.look.fill as? PFill.Picture)?.let { out += it.part } }
            is SlideItem.Text -> (item.look.fill as? PFill.Picture)?.let { out += it.part }
            is SlideItem.Media -> item.poster?.let { out += it }
            else -> {}
        }
        return out
    }

    /** Diapositiva completa en un lienzo de [wPx] × [hPx]. */
    fun drawSlide(c: Canvas, slide: Slide, slideWPt: Float, slideHPt: Float, wPx: Float, hPx: Float, images: Images) {
        val scale = wPx / slideWPt
        drawBackground(c, slide, RectF(0f, 0f, wPx, hPx), images)
        for (item in slide.items) {
            val f = item.frame
            val r = RectF(f.x * wPx, f.y * hPx, (f.x + f.w) * wPx, (f.y + f.h) * hPx)
            runCatching { drawItem(c, item, r, scale, images) }
        }
    }

    fun drawBackground(c: Canvas, slide: Slide, r: RectF, images: Images) {
        val fill = slide.background ?: slide.backgroundHex?.let { h -> h.toLongOrNull(16)?.let { PFill.Solid((0xFF000000 or it).toInt()) } }
        c.drawRect(r, Paint().apply { color = 0xFFFFFFFF.toInt() })
        if (fill != null) {
            val p = Path().apply { addRect(r, Path.Direction.CW) }
            paintFill(c, p, r, fill, images)
        }
    }

    /** Un elemento en el rectángulo [r] (píxeles del lienzo). */
    fun drawItem(c: Canvas, item: SlideItem, r: RectF, scale: Float, images: Images, showHints: Boolean = false) {
        when (item) {
            is SlideItem.Text -> drawShape(c, item, r, scale, images)
            is SlideItem.Picture -> drawPicture(c, item, r, scale, images)
            is SlideItem.Table -> drawTable(c, item, r, scale)
            is SlideItem.Media -> {
                val poster = item.poster?.let { images.get(it) }
                if (poster != null) c.drawBitmap(poster, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
                else c.drawRect(r, Paint().apply { color = 0xFF263238.toInt() })
            }
            is SlideItem.Chart -> {
                // El gráfico se dibuja en puntos y se escala al tamaño de la vista
                c.save(); c.translate(r.left, r.top); c.scale(scale, scale)
                c.drawRect(0f, 0f, r.width() / scale, r.height() / scale, Paint().apply { color = 0xFFFFFFFF.toInt() })
                OfficePdf.drawChart(c, item.info, RectF(0f, 0f, r.width() / scale, r.height() / scale))
                c.restore()
            }
            is SlideItem.Placeholder -> if (showHints) {
                c.drawRect(r, Paint().apply { color = 0x11000000 })
            }
        }
    }

    // ------------------------------------------------------------------ geometría y rellenos

    private fun toPath(ops: List<PathOp>, ox: Float, oy: Float): Path {
        val p = Path()
        for (op in ops) when (op) {
            is PathOp.Move -> p.moveTo(ox + op.x, oy + op.y)
            is PathOp.Line -> p.lineTo(ox + op.x, oy + op.y)
            is PathOp.Cubic -> p.cubicTo(ox + op.x1, oy + op.y1, ox + op.x2, oy + op.y2, ox + op.x, oy + op.y)
            is PathOp.Quad -> p.quadTo(ox + op.x1, oy + op.y1, ox + op.x, oy + op.y)
            PathOp.Close -> p.close()
        }
        return p
    }

    /** Trazados de la forma (relleno y contorno) en el rectángulo [r]. */
    private fun shapePaths(look: ShapeLook, r: RectF): List<Pair<Path, Pair<Boolean, Boolean>>> {
        val geo = Geometry.path(look, r.width(), r.height())
        val flags = look.custom?.map { it.fill to it.stroke } ?: listOf(true to true)
        return geo.mapIndexed { i, ops ->
            val p = toPath(ops, r.left, r.top)
            if (look.geom == "frame" || look.geom == "donut") p.fillType = Path.FillType.EVEN_ODD
            p to (flags.getOrNull(i) ?: (true to true))
        }
    }

    private fun paintFill(c: Canvas, path: Path, r: RectF, fill: PFill, images: Images) {
        when (fill) {
            is PFill.Solid -> if ((fill.argb ushr 24) != 0) c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill.argb })
            is PFill.Gradient -> {
                val colors = fill.stops.map { it.second }.toIntArray()
                val pos = fill.stops.map { it.first.coerceIn(0f, 1f) }.toFloatArray()
                val shader: Shader = if (fill.radial) {
                    RadialGradient(r.centerX(), r.centerY(), max(r.width(), r.height()) * 0.71f, colors, pos, Shader.TileMode.CLAMP)
                } else {
                    val a = Math.toRadians(fill.angleDeg.toDouble())
                    val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
                    val half = (abs(r.width() * dx) + abs(r.height() * dy)) / 2
                    LinearGradient(r.centerX() - dx * half, r.centerY() - dy * half, r.centerX() + dx * half, r.centerY() + dy * half,
                        colors, pos, Shader.TileMode.CLAMP)
                }
                c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader })
            }
            is PFill.Picture -> {
                val b = images.get(fill.part) ?: return
                c.save(); c.clipPath(path)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                if (fill.tile) {
                    paint.shader = android.graphics.BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                        setLocalMatrix(Matrix().apply { setTranslate(r.left, r.top) })
                    }
                    c.drawRect(r, paint)
                } else c.drawBitmap(b, cropRect(b, fill.crop), r, paint)
                c.restore()
            }
        }
    }

    private fun cropRect(b: Bitmap, crop: FloatArray?): Rect? = crop?.let { k ->
        val l = (k[0] * b.width).toInt(); val t = (k[1] * b.height).toInt()
        val rr = b.width - (k[2] * b.width).toInt(); val bb = b.height - (k[3] * b.height).toInt()
        Rect(l.coerceIn(0, b.width - 1), t.coerceIn(0, b.height - 1), rr.coerceIn(l + 1, b.width), bb.coerceIn(t + 1, b.height))
    }

    private fun linePaint(look: ShapeLook, scale: Float): Paint? = look.line?.let { l ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = l.argb; strokeWidth = max(0.5f, l.widthPt * scale)
            strokeJoin = Paint.Join.ROUND
            if (l.dash) pathEffect = DashPathEffect(when (l.dashKind) {
                "dot", "sysDot" -> { strokeCap = Paint.Cap.ROUND; floatArrayOf(0.1f, strokeWidth * 2) }
                "lgDash" -> floatArrayOf(strokeWidth * 8, strokeWidth * 3)
                "dashDot", "sysDashDot", "lgDashDot" -> floatArrayOf(strokeWidth * 4, strokeWidth * 3, strokeWidth, strokeWidth * 3)
                else -> floatArrayOf(strokeWidth * 4, strokeWidth * 3)
            }, 0f)
        }
    }

    /** Gira y voltea el lienzo alrededor del centro de [r] según la forma. */
    private inline fun rotated(c: Canvas, look: ShapeLook, r: RectF, flips: Boolean, block: () -> Unit) {
        c.save()
        if (look.rotation != 0f) c.rotate(look.rotation, r.centerX(), r.centerY())
        if (flips && (look.flipH || look.flipV)) c.scale(if (look.flipH) -1f else 1f, if (look.flipV) -1f else 1f, r.centerX(), r.centerY())
        block()
        c.restore()
    }

    /** Sombra exterior: la silueta desplazada y con el borde suavizado (varias capas, vale en cualquier Android). */
    private fun drawShadow(c: Canvas, look: ShapeLook, r: RectF, scale: Float) {
        val s = look.shadow ?: return
        val a = Math.toRadians(s.dirDeg.toDouble()); val d = s.distPt * scale
        val dx = (d * cos(a)).toFloat(); val dy = (d * sin(a)).toFloat(); val blur = s.blurPt * scale
        val alpha = s.argb ushr 24; val rgb = s.argb and 0xFFFFFF
        val steps = 6
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL_AND_STROKE; strokeJoin = Paint.Join.ROUND; color = ((alpha / steps) shl 24) or rgb }
        c.save(); c.translate(dx, dy)
        for ((p, _) in shapePaths(look, r)) for (i in 0 until steps) { paint.strokeWidth = blur * 1.4f * i / steps; c.drawPath(p, paint) }
        c.restore()
    }

    /** Puntas de flecha en los extremos de una línea recta. */
    private fun drawArrows(c: Canvas, look: ShapeLook, r: RectF, scale: Float) {
        val l = look.line ?: return
        if ((!l.startArrow && !l.endArrow) || look.geom !in setOf("line", "straightConnector1")) return
        val size = max(l.widthPt * 3.2f, 7f) * scale
        val an = kotlin.math.atan2(r.height(), r.width())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.argb }
        fun head(x: Float, y: Float, dir: Float) {
            val p = Path(); p.moveTo(x + cos(dir) * size * 0.15f, y + sin(dir) * size * 0.15f)
            p.lineTo(x - cos(dir - 0.45f) * size, y - sin(dir - 0.45f) * size); p.lineTo(x - cos(dir + 0.45f) * size, y - sin(dir + 0.45f) * size); p.close()
            c.drawPath(p, paint)
        }
        if (l.endArrow) head(r.right, r.bottom, an)
        if (l.startArrow) head(r.left, r.top, an + Math.PI.toFloat())
    }

    private fun drawGeometry(c: Canvas, look: ShapeLook, r: RectF, scale: Float, images: Images) {
        if (look.fill == null && look.line == null) return
        rotated(c, look, r, true) {
            val lp = linePaint(look, scale)
            if (look.fill != null) drawShadow(c, look, r, scale)
            for ((p, fs) in shapePaths(look, r)) {
                if (fs.first) look.fill?.let { paintFill(c, p, r, it, images) }
                if (fs.second && lp != null) c.drawPath(p, lp)
            }
            drawArrows(c, look, r, scale)
        }
    }

    private fun drawPicture(c: Canvas, item: SlideItem.Picture, r: RectF, scale: Float, images: Images) {
        val b = images.get(item.part)
        val look = item.look
        rotated(c, look, r, true) {
            drawShadow(c, look, r, scale)
            val clip = if (look.geom != "rect" || look.custom != null) shapePaths(look, r).firstOrNull()?.first else null
            look.fill?.let { f -> paintFill(c, clip ?: Path().apply { addRect(r, Path.Direction.CW) }, r, f, images) }
            if (b != null) {
                c.save()
                clip?.let { c.clipPath(it) }
                c.drawBitmap(b, cropRect(b, item.crop), r, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = (item.alpha * 255).toInt().coerceIn(0, 255) })
                c.restore()
            }
            linePaint(look, scale)?.let { lp -> c.drawPath(clip ?: Path().apply { addRect(r, Path.Direction.CW) }, lp) }
        }
    }

    // ------------------------------------------------------------------ texto

    private val typefaces = HashMap<String, Typeface>()

    /** Letra del sistema más parecida a la de Office. */
    fun fontFor(name: String?, bold: Boolean, italic: Boolean): Typeface {
        val n = (name ?: "").lowercase()
        val family = when {
            listOf("times", "georgia", "cambria", "garamond", "book antiqua", "palatino", "constantia", "baskerville", "bodoni", "didot",
                "century schoolbook", "bookman", "rockwell", "serif", "minion", "goudy", "perpetua", "sylfaen", "big caslon").any { n.contains(it) } -> "serif"
            listOf("courier", "consolas", "mono", "lucida console", "menlo").any { n.contains(it) } -> "monospace"
            n.contains("narrow") || n.contains("condensed") || n.contains("bahnschrift") || n.contains("agency") || n.contains("impact") -> "sans-serif-condensed"
            n.contains("light") || n.contains("segoe ui light") || n.contains("thin") -> "sans-serif-light"
            n.contains("black") || n.contains("heavy") -> "sans-serif-black"
            n.contains("medium") || n.contains("semibold") || n.contains("demi") -> "sans-serif-medium"
            n.contains("script") || n.contains("brush") || n.contains("hand") || n.contains("comic") || n.contains("segoe print") -> "casual"
            else -> "sans-serif"
        }
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        val key = "$family/$style"
        return typefaces.getOrPut(key) { Typeface.create(family, style) }
    }

    /** Aplica una letra a un trozo (TypefaceSpan con Typeface solo existe desde Android 9). */
    private class FontSpan(val tf: Typeface) : MetricAffectingSpan() {
        override fun updateMeasureState(p: TextPaint) { p.typeface = tf }
        override fun updateDrawState(p: TextPaint) { p.typeface = tf }
    }

    private class Block(val layout: StaticLayout, val before: Float, val after: Float, val bullet: Bullet?)
    private class Bullet(val text: String, val x: Float, val paint: TextPaint)

    private fun layoutPara(p: PPara, widthPx: Float, scale: Float, fontScale: Float, lineReduce: Float, first: Boolean,
                           overrideColor: Int?): Block {
        val sb = SpannableStringBuilder()
        val baseSize = (p.runs.firstOrNull { it.text.isNotBlank() }?.sizePt ?: p.runs.firstOrNull()?.sizePt ?: 18f) * fontScale
        for (run in p.runs) {
            val s = sb.length
            sb.append(run.text.replace('\u000B', '\n'))
            val e = sb.length
            if (e <= s) continue
            val sz = run.sizePt * fontScale * scale
            sb.setSpan(AbsoluteSizeSpan(max(1, (sz + 0.5f).toInt())), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(FontSpan(fontFor(run.font, run.bold, run.italic)), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(overrideColor ?: run.argb ?: ((run.colorHex?.toLongOrNull(16) ?: 0L) or 0xFF000000).toInt()), s, e,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.underline) sb.setSpan(UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.strike) sb.setSpan(StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.baseline > 0) sb.setSpan(SuperscriptSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.baseline < 0) sb.setSpan(SubscriptSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseSize * scale
            typeface = fontFor(p.runs.firstOrNull()?.font, false, false)
            color = overrideColor ?: p.runs.firstOrNull()?.argb ?: 0xFF000000.toInt()
        }
        if (sb.isEmpty()) {
            sb.append(" ")
            sb.setSpan(AbsoluteSizeSpan(max(1, (baseSize * scale + 0.5f).toInt())), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // Sangrías: marL para el texto; la primera línea empieza en marL + indent (sangría francesa con viñeta)
        val defMar = if (p.bullet != null) (p.level * 0.5f + 0.375f) * 72f else p.level * 0.5f * 72f
        val marL = (p.marLPt ?: defMar) * scale
        val indent = (p.indentPt ?: if (p.bullet != null) -0.375f * 72f * min(1f, baseSize / 24f + 0.4f) else 0f) * scale
        val bullet = p.bullet?.takeIf { p.runs.any { it.text.isNotEmpty() } }?.let { b ->
            val bp = TextPaint(tp).apply {
                color = p.bulletArgb ?: tp.color
                typeface = if (p.bulletFont?.contains("Wingdings", true) == true || p.bulletFont?.contains("Symbol", true) == true)
                    Typeface.DEFAULT else fontFor(p.bulletFont ?: p.runs.firstOrNull()?.font, false, false)
            }
            Bullet(b, max(0f, marL + indent), bp)
        }
        val firstX = if (bullet != null) max(marL, bullet.x + bullet.paint.measureText(bullet.text) + tp.textSize * 0.25f).coerceAtLeast(marL) else max(0f, marL + indent)
        sb.setSpan(LeadingMarginSpan.Standard(firstX.toInt(), marL.toInt()), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        val align = when (p.align) { "ctr" -> Layout.Alignment.ALIGN_CENTER; "r" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
        // Interlineado: PowerPoint usa 1,2 × el tamaño de la letra como línea sencilla
        val metrics = tp.fontMetrics
        val natural = (metrics.descent - metrics.ascent).coerceAtLeast(1f)
        val single = baseSize * scale * 1.2f
        var mult = (p.lineSpacing ?: 1f) * single / natural
        p.lineExactPt?.let { mult = it * fontScale * scale / natural }
        mult *= (1f - lineReduce).coerceIn(0.5f, 1f)
        val w = max(1, widthPx.toInt())
        val layout = if (Build.VERSION.SDK_INT >= 23) StaticLayout.Builder.obtain(sb, 0, sb.length, tp, w)
            .setAlignment(align).setLineSpacing(0f, mult).setIncludePad(false)
            .apply { if (p.align == "just" && Build.VERSION.SDK_INT >= 26) setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD) }
            .build()
        else @Suppress("DEPRECATION") StaticLayout(sb, tp, w, align, mult, 0f, false)
        return Block(layout, if (first) 0f else (p.spcBefPt ?: 0f) * scale * fontScale, (p.spcAftPt ?: 0f) * scale * fontScale, bullet)
    }

    private fun layoutText(item: SlideItem.Text, widthPx: Float, scale: Float, fontScale: Float, lineReduce: Float): Pair<List<Block>, Float> {
        val override = item.wordArt?.fillHex?.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
        val blocks = item.paragraphs.mapIndexed { i, p -> layoutPara(p, widthPx, scale, fontScale, lineReduce, i == 0, override) }
        var h = 0f
        blocks.forEachIndexed { i, b -> h += b.before + b.layout.height + if (i < blocks.size - 1) b.after else 0f }
        return blocks to h
    }

    /** Solo la forma (relleno y borde), sin el texto. */
    fun drawGeometryOf(c: Canvas, item: SlideItem.Text, r: RectF, scale: Float, images: Images) = drawGeometry(c, item.look, r, scale, images)

    private fun drawShape(c: Canvas, item: SlideItem.Text, r: RectF, scale: Float, images: Images) {
        val look = item.look
        drawGeometry(c, look, r, scale, images)
        if (item.paragraphs.isEmpty() || item.paragraphs.all { p -> p.runs.all { it.text.isEmpty() } }) return
        val ins = look.insets
        // El texto va en el rectángulo de texto de la forma (sin las puntas) y con sus márgenes
        val tr = Geometry.textRect(look, r.width(), r.height())
        val inner = RectF(r.left + tr[0] + ins[0] * scale, r.top + tr[1] + ins[1] * scale,
            r.left + tr[2] - ins[2] * scale, r.top + tr[3] - ins[3] * scale)
        if (inner.width() < 4f) { val cx = inner.centerX(); inner.left = cx - 2f; inner.right = cx + 2f }
        val widthPx = if (look.wrap) max(inner.width(), 4f) else max(inner.width(), 4000f)
        var fs = look.fontScale; var lr = look.lineReduce
        var (blocks, h) = layoutText(item, widthPx, scale, fs, lr)
        // Ajuste automático: si el archivo pide encoger el texto y aún no cabe, se reduce hasta que quepa
        if (look.shrinkToFit) {
            var guard = 0
            while (h > inner.height() && fs > 0.3f && guard++ < 12) {
                fs *= 0.9f; lr = min(0.2f, lr + 0.05f)
                val res = layoutText(item, widthPx, scale, fs, lr); blocks = res.first; h = res.second
            }
        }
        val top = when (item.anchor) {
            "ctr" -> inner.top + (inner.height() - h) / 2
            "b" -> inner.bottom - h
            else -> inner.top
        }
        rotated(c, look, r, false) {
            var y = top
            for ((i, b) in blocks.withIndex()) {
                y += b.before
                c.save()
                c.translate(inner.left, y)
                if (!look.wrap && b.layout.width > inner.width()) {
                    // Sin ajuste de línea: el texto se centra o alinea respecto al cuadro
                    val lw = (0 until b.layout.lineCount).maxOfOrNull { b.layout.getLineWidth(it) } ?: 0f
                    when (item.paragraphs[i].align) { "ctr" -> c.translate((inner.width() - lw) / 2 - (b.layout.width - lw) / 2, 0f); "r" -> c.translate(inner.width() - b.layout.width.toFloat(), 0f) }
                }
                b.bullet?.let { bl ->
                    val base = b.layout.getLineBaseline(0).toFloat()
                    c.drawText(bl.text, bl.x, base, bl.paint)
                }
                b.layout.draw(c)
                c.restore()
                y += b.layout.height + b.after
            }
        }
    }

    // ------------------------------------------------------------------ tablas

    private fun drawTable(c: Canvas, item: SlideItem.Table, r: RectF, scale: Float) {
        val cells: List<List<PCell>> = item.cells ?: item.rows.mapIndexed { ri, row ->
            row.map { PCell(it, if (ri == 0) 0xFF4472C4.toInt() else null, if (ri == 0) -1 else null, ri == 0, 14f, "l") }
        }
        val rows = cells.size.coerceAtLeast(1)
        val cols = cells.maxOfOrNull { it.sumOf { c -> c.span.coerceAtLeast(1) } }?.coerceAtLeast(1) ?: 1
        val gridPt = item.colWidths?.takeIf { it.size >= cols && it.sum() > 0f }
        val colPx = (0 until cols).map { ci -> if (gridPt != null) gridPt[ci] / gridPt.sum() * r.width() else r.width() / cols }
        val rh = r.height() / rows
        val styled = cells.any { row -> row.any { it.fill != null } }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(0.5f, scale)
            color = if (styled) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }
        cells.forEachIndexed { ri, row ->
            var ci = 0
            for (cell in row) {
                val span = cell.span.coerceAtLeast(1)
                val x0 = r.left + colPx.take(ci).sum()
                val x1 = x0 + colPx.drop(ci).take(span).sum()
                ci += span
                if (cell.merged) continue
                val cr = RectF(x0, r.top + ri * rh, x1, r.top + (ri + 1) * rh)
                cell.fill?.let { c.drawRect(cr, Paint().apply { color = it }) }
                c.drawRect(cr, border)
                if (cell.text.isNotEmpty()) {
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = cell.sizePt * scale
                        typeface = fontFor(null, cell.bold, false)
                        color = cell.color ?: 0xFF000000.toInt()
                    }
                    val pad = 7.2f * scale
                    val align = when (cell.align) { "ctr" -> Layout.Alignment.ALIGN_CENTER; "r" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
                    val l = DocPaginator_staticLayout(cell.text, tp, (cr.width() - 2 * pad).toInt().coerceAtLeast(4), align)
                    c.save(); c.clipRect(cr); c.translate(cr.left + pad, cr.top + 3.6f * scale); l.draw(c); c.restore()
                }
            }
        }
    }

    @Suppress("DEPRECATION", "FunctionName")
    private fun DocPaginator_staticLayout(text: CharSequence, tp: TextPaint, w: Int, align: Layout.Alignment): StaticLayout =
        if (Build.VERSION.SDK_INT >= 23) StaticLayout.Builder.obtain(text, 0, text.length, tp, w).setAlignment(align).setIncludePad(false).build()
        else StaticLayout(text, tp, w, align, 1f, 0f, false)

    /** Imagen de la diapositiva (miniaturas). */
    fun bitmap(slide: Slide, slideWPt: Float, slideHPt: Float, widthPx: Int, images: Images): Bitmap {
        val hPx = (widthPx * slideHPt / slideWPt).toInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(widthPx, hPx, Bitmap.Config.ARGB_8888)
        drawSlide(Canvas(b), slide, slideWPt, slideHPt, widthPx.toFloat(), hPx.toFloat(), images)
        return b
    }
}
