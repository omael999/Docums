package com.docufusion.app.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.docufusion.app.io.SlideRenderer
import com.docufusion.core.office.Geometry
import com.docufusion.core.office.PCell
import com.docufusion.core.office.PRun
import com.docufusion.core.office.SlideItem
import kotlin.math.roundToInt

private val EDIT_BLUE = Color(0xFF1A73E8)

/** Estilo de un fragmento de PowerPoint para el texto que se está escribiendo. */
private fun spanOf(r: PRun, scalePx: Float, fontScale: Float, density: Density): SpanStyle {
    fun sp(pt: Float): TextUnit = (pt * fontScale * scalePx / (density.density * density.fontScale)).sp
    return SpanStyle(
        color = r.argb?.let { Color(it) } ?: r.colorHex?.let { Color(0xFF000000 or it.toLong(16)) } ?: Color.Black,
        fontSize = sp(r.sizePt),
        fontWeight = if (r.bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (r.italic) FontStyle.Italic else FontStyle.Normal,
        fontFamily = FontFamily(SlideRenderer.fontFor(r.font, false, false)),
        textDecoration = when {
            r.underline && r.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            r.underline -> TextDecoration.Underline; r.strike -> TextDecoration.LineThrough; else -> null
        },
        baselineShift = when { r.baseline > 0 -> BaselineShift.Superscript; r.baseline < 0 -> BaselineShift.Subscript; else -> null },
    )
}

/**
 * Muestra el texto que se escribe con el mismo formato que tiene en la diapositiva: cada párrafo con su alineación
 * y cada fragmento con su letra, tamaño y color (lo que se añade toma el formato del carácter anterior, igual que
 * al guardar).
 */
private class SlideTextLook(val item: SlideItem.Text, val scalePx: Float, val density: Density) : VisualTransformation {
    // Texto original carácter a carácter: su fragmento (formato) y su párrafo
    private val oldText: String
    private val owner: List<PRun?>
    private val paraOf: IntArray
    init {
        val sb = StringBuilder(); val ow = ArrayList<PRun?>(); val pa = ArrayList<Int>()
        item.paragraphs.forEachIndexed { i, p ->
            if (i > 0) { sb.append('\n'); ow += null; pa += i }
            for (r in p.runs) { val t = if (r.text == "\n") "\u000B" else r.text; sb.append(t); repeat(t.length) { ow += r; pa += i } }
        }
        oldText = sb.toString(); owner = ow; paraOf = pa.toIntArray()
    }

    /** Párrafo original del que toma su formato cada línea del texto [t] (igual que al guardar). */
    fun lineParas(t: String): IntArray {
        val o = oldText
        var pre = 0
        while (pre < o.length && pre < t.length && o[pre] == t[pre]) pre++
        var suf = 0
        while (suf < o.length - pre && suf < t.length - pre && o[o.length - 1 - suf] == t[t.length - 1 - suf]) suf++
        val paraA = if (pre == 0) 0 else paraOf[pre - 1]
        val out = ArrayList<Int>()
        var ps = 0
        for (line in t.split('\n')) {
            out += when {
                ps == 0 -> 0
                ps <= pre -> paraOf[ps - 1]
                ps - 1 >= t.length - suf -> paraOf[o.length - (t.length - ps) - 1]
                else -> paraA
            }
            ps += line.length + 1
        }
        return out.toIntArray()
    }

    /** Sangrías del párrafo como en la diapositiva: x de la viñeta, inicio de la primera línea y de las demás (px). */
    fun indents(p: com.docufusion.core.office.PPara): Triple<Float, Float, Float> {
        val pt = p.runs.firstOrNull()?.sizePt ?: 18f
        val size = pt * scalePx * item.look.fontScale
        val defMar = if (p.bullet != null) (p.level * 0.5f + 0.375f) * 72f else p.level * 0.5f * 72f
        val marL = (p.marLPt ?: defMar) * scalePx
        val indent = (p.indentPt ?: if (p.bullet != null) -0.375f * 72f * minOf(1f, pt / 24f + 0.4f) else 0f) * scalePx
        val bx = maxOf(0f, marL + indent)
        val bl = p.bullet?.length ?: 0
        val first = if (bl > 0) maxOf(marL, bx + size * 0.6f * bl + size * 0.25f) else maxOf(0f, marL + indent)
        return Triple(bx, first, marL)
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val t = text.text
        val b = AnnotatedString.Builder(t.replace('\u000B', '\n'))
        val fs = item.look.fontScale
        // Lo igual al principio y al final conserva su formato; lo escrito toma el del carácter anterior
        val o = oldText
        var pre = 0
        while (pre < o.length && pre < t.length && o[pre] == t[pre]) pre++
        var suf = 0
        while (suf < o.length - pre && suf < t.length - pre && o[o.length - 1 - suf] == t[t.length - 1 - suf]) suf++
        val paraA = if (pre == 0) 0 else paraOf[pre - 1]
        val typed: PRun? = (pre - 1 downTo 0).firstOrNull { o[it] == '\n' || owner[it] != null }?.let { owner[it] }
            ?: item.paragraphs.getOrNull(paraA)?.runs?.firstOrNull() ?: item.paragraphs.flatMap { it.runs }.firstOrNull()
        for (k in t.indices) {
            if (t[k] == '\n') continue
            val r = when {
                k < pre -> owner[k]
                k >= t.length - suf -> owner[o.length - (t.length - k)]
                else -> typed
            } ?: typed ?: continue
            b.addStyle(spanOf(r, scalePx, fs, density), k, k + 1)
        }
        // Cada párrafo con su alineación y sus sangrías (sitio para la viñeta)
        val lp = lineParas(t)
        fun u(px: Float) = (px / (density.density * density.fontScale)).sp
        var ps = 0
        for ((li, line) in t.split('\n').withIndex()) {
            val para = item.paragraphs.getOrNull(lp[li])
            val end = (ps + line.length + 1).coerceAtMost(t.length)
            if (end > ps) {
                val ind = para?.let { indents(it) } ?: Triple(0f, 0f, 0f)
                b.addStyle(ParagraphStyle(textAlign = when (para?.align) {
                    "ctr" -> TextAlign.Center; "r" -> TextAlign.End; "just" -> TextAlign.Justify; else -> TextAlign.Start
                }, textIndent = androidx.compose.ui.text.style.TextIndent(u(ind.second), u(ind.third))), ps, end)
            }
            ps += line.length + 1
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is SlideTextLook && other.item === item && other.scalePx == scalePx
    override fun hashCode() = System.identityHashCode(item)
}

/** Texto de una forma que se escribe directamente sobre la diapositiva, en su sitio y con su formato. */
@Composable
internal fun InlineShapeEditor(vm: ViewerViewModel, item: SlideItem.Text, pxPerPt: Float, mod: Modifier) {
    val density = LocalDensity.current
    val fr = remember { FocusRequester() }
    val look = item.look
    val firstRun = item.paragraphs.flatMap { it.runs }.firstOrNull()
    val base = firstRun?.let { spanOf(it, pxPerPt, look.fontScale, density) }
    BoxWithConstraints(mod.border(1.5.dp, EDIT_BLUE).graphicsLayer { rotationZ = look.rotation }) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val tr = Geometry.textRect(look, w, h)
        val ins = look.insets
        val left = tr[0] + ins[0] * pxPerPt; val top = tr[1] + ins[1] * pxPerPt
        val iw = (tr[2] - tr[0] - (ins[0] + ins[2]) * pxPerPt).coerceAtLeast(24f)
        val ih = (tr[3] - tr[1] - (ins[1] + ins[3]) * pxPerPt).coerceAtLeast(12f)
        val looks = remember(item, pxPerPt) { SlideTextLook(item, pxPerPt, density) }
        var layout by remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
        Box(Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }.size(with(density) { iw.toDp() }, with(density) { ih.toDp() }),
            contentAlignment = when (item.anchor) { "ctr" -> Alignment.CenterStart; "b" -> Alignment.BottomStart; else -> Alignment.TopStart }) {
            BasicTextField(
                value = vm.inlineText,
                onValueChange = { vm.inlineText = it },
                modifier = Modifier.fillMaxWidth().focusRequester(fr).drawBehind {
                    // Viñetas y números de cada párrafo, donde los pone la diapositiva
                    val lay = layout ?: return@drawBehind
                    val t = vm.inlineText.text
                    val lp = looks.lineParas(t)
                    var ps = 0
                    for ((li, line) in t.split('\n').withIndex()) {
                        val para = item.paragraphs.getOrNull(lp[li])
                        val bullet = para?.bullet
                        if (bullet != null && line.isNotEmpty() && ps < lay.layoutInput.text.length) {
                            val ln = lay.getLineForOffset(ps)
                            val run = para.runs.firstOrNull()
                            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                textSize = (run?.sizePt ?: 18f) * pxPerPt * look.fontScale
                                color = para.bulletArgb ?: run?.argb ?: android.graphics.Color.BLACK
                            }
                            drawContext.canvas.nativeCanvas.drawText(bullet, looks.indents(para).first, lay.getLineBaseline(ln), paint)
                        }
                        ps += line.length + 1
                    }
                },
                onTextLayout = { layout = it },
                textStyle = TextStyle(color = base?.color ?: Color.Black, fontSize = base?.fontSize ?: 18.sp, fontFamily = base?.fontFamily,
                    fontWeight = base?.fontWeight, textAlign = when (item.paragraphs.firstOrNull()?.align) {
                        "ctr" -> TextAlign.Center; "r" -> TextAlign.End; else -> TextAlign.Start }),
                visualTransformation = looks,
                cursorBrush = SolidColor(EDIT_BLUE),
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}

/** Una celda de tabla que se escribe directamente en su sitio. */
@Composable
internal fun InlineCellEditor(vm: ViewerViewModel, table: SlideItem.Table, row: Int, col: Int, pxPerPt: Float) {
    val density = LocalDensity.current
    val fr = remember { FocusRequester() }
    val cell: PCell? = table.cells?.getOrNull(row)?.getOrNull(col)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val rows = tableRows(table); val cols = tableCols(table)
        val grid = table.colWidths?.takeIf { it.size >= cols && it.sum() > 0f }
        fun colX(c: Int) = if (grid != null) grid.take(c).sum() / grid.sum() * w else w * c / cols
        val x0 = colX(col); val x1 = colX(col + 1); val rh = h / rows
        Box(Modifier.offset { IntOffset(x0.roundToInt(), (row * rh).roundToInt()) }
            .size(with(density) { (x1 - x0).toDp() }, with(density) { rh.toDp() })
            .background(cell?.fill?.let { Color(it) } ?: Color.White).border(2.dp, EDIT_BLUE)) {
            val sz = ((cell?.sizePt ?: 14f) * pxPerPt / (density.density * density.fontScale)).sp
            BasicTextField(vm.inlineText, { vm.inlineText = it },
                Modifier.fillMaxWidth().focusRequester(fr).offset { IntOffset((7.2f * pxPerPt).roundToInt(), (3.6f * pxPerPt).roundToInt()) },
                textStyle = TextStyle(color = cell?.color?.let { Color(it) } ?: Color.Black, fontSize = sz,
                    fontWeight = if (cell?.bold == true) FontWeight.Bold else FontWeight.Normal,
                    textAlign = when (cell?.align) { "ctr" -> TextAlign.Center; "r" -> TextAlign.End; else -> TextAlign.Start }),
                cursorBrush = SolidColor(EDIT_BLUE))
        }
    }
    LaunchedEffect(row, col) { runCatching { fr.requestFocus() } }
}

/** Celda (fila, columna) de una tabla bajo un punto (en píxeles dentro de la tabla). */
internal fun tableCellAt(table: SlideItem.Table, x: Float, y: Float, w: Float, h: Float): Pair<Int, Int> {
    val rows = tableRows(table); val cols = tableCols(table)
    val grid = table.colWidths?.takeIf { it.size >= cols && it.sum() > 0f }
    val r = (y / (h / rows)).toInt().coerceIn(0, rows - 1)
    var c = cols - 1
    for (k in 0 until cols) {
        val right = if (grid != null) grid.take(k + 1).sum() / grid.sum() * w else w * (k + 1) / cols
        if (x < right) { c = k; break }
    }
    return r to c
}


private fun tableRows(t: SlideItem.Table) = (t.cells?.size ?: t.rows.size).coerceAtLeast(1)
private fun tableCols(t: SlideItem.Table) = (t.colWidths?.size?.takeIf { it > 0 } ?: t.cells?.maxOfOrNull { it.size } ?: t.rows.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
