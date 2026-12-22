package com.docufusion.app.ui.pdf

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.docufusion.core.pdf.PdfEdit
import com.docufusion.core.pdf.PdfPiece
import com.docufusion.core.pdf.PdfRun
import com.docufusion.core.pdf.PdfSpan
import com.docufusion.core.pdf.PdfTextLine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Escritura directa sobre el PDF, como en Word: se toca un párrafo y se escribe en el mismo sitio,
 * con su letra, tamaño y color; el texto se reparte solo en las líneas del párrafo (y en líneas
 * nuevas debajo si hace falta). Sin cuadros de diálogo.
 */

enum class ParaAlign { LEFT, CENTER, RIGHT }

/** Formato dentro de un párrafo: de qué línea y trozo del PDF sale. */
class ParaStyle(val line: Int, val span: Int, val look: PdfSpan) {
    private val paint = phonePaint(MEASURE_SIZE, look.serif, look.bold, look.italic)
    /** Ancho de la letra del PDF / ancho de la letra del teléfono. */
    val ratio: Float = run {
        var real = 0f; var phone = 0f
        for ((c, w) in look.widths) if (c.isLetterOrDigit()) { real += w; phone += paint.measureText(c.toString()) / MEASURE_SIZE }
        if (real <= 0f || phone <= 0f) 1f else (real / phone).coerceIn(0.5f, 1.8f)
    }
    private val cache = HashMap<Char, Float>()
    /** Ancho de una letra en puntos: el real del PDF si se conoce; si no, el del teléfono ajustado. */
    fun width(c: Char): Float = cache.getOrPut(c) {
        ((look.widths[c] ?: (paint.measureText(c.toString()) / MEASURE_SIZE * ratio)) + look.tracking) * look.sizePt
    }
}

/**
 * Párrafo de una página: líneas seguidas de la misma columna, aunque lleven palabras en negrita o de
 * otro color. Medidas en fracciones de la página.
 */
class PdfPara(
    val page: Int, val key: String, val lines: List<PdfTextLine>,
    limit: Float? = null,
    /** Hasta dónde puede bajar el texto sin tocar lo que tiene debajo. */
    val floor: Float = 0.98f,
    /** Cuánto puede crecer hacia cada lado un texto centrado. */
    grow: Float = 0f,
) {
    val x = lines.minOf { it.x }
    val y = lines.minOf { it.y }
    val right = lines.maxOf { it.x + it.w }
    val bottom = lines.maxOf { it.y + it.h }
    val first get() = lines.first()
    /** Distancia entre líneas (fracción del alto de la página). */
    val pitch: Float = if (lines.size > 1) (lines.last().y - lines.first().y) / (lines.size - 1) else first.h * 1.18f
    val align: ParaAlign = alignOf(lines)
    val limit: Float = if (align == ParaAlign.CENTER) right + grow else maxOf(limit ?: right, right)
    /** Dónde empieza el espacio para escribir (más a la izquierda que el texto si está centrado). */
    val start: Float = if (align == ParaAlign.CENTER) x - grow else x
    val styles: List<ParaStyle>
    val original: String
    /** Formato de cada letra de [original] (posición en [styles]). */
    val originalStyles: List<Int>
    /** Dónde empieza cada línea dentro de [original]. */
    private val starts: List<Int>

    init {
        val st = ArrayList<ParaStyle>(); val keys = HashMap<String, Int>()
        val sb = StringBuilder(); val cs = ArrayList<Int>(); val begin = ArrayList<Int>()
        for ((i, l) in lines.withIndex()) {
            val spans = l.spans.ifEmpty { listOf(PdfSpan(0, l.text.length, l.fontName, l.sizePt, l.rgb, l.serif, l.bold, l.italic, 0f, emptyMap())) }
            val ids = spans.mapIndexed { si, sp -> keys.getOrPut(sp.key) { st += ParaStyle(l.id, si, sp); st.size - 1 } }
            if (i > 0) {
                when {
                    sb.endsWith("-") && sb.length > 1 && sb[sb.length - 2].isLetter() && l.text.firstOrNull()?.isLowerCase() == true -> {
                        sb.setLength(sb.length - 1); cs.removeAt(cs.size - 1)
                    }
                    // La primera palabra de esta línea cabía en la anterior: el salto es a propósito y se conserva
                    breakBefore(lines[i - 1], l) -> { sb.append('\n'); cs += cs.last() }
                    else -> { sb.append(' '); cs += cs.last() }
                }
            }
            begin += sb.length
            sb.append(l.text)
            for (k in l.text.indices) cs += ids[spans.indexOfFirst { k < it.end }.let { if (it < 0) spans.size - 1 else it }]
        }
        styles = st; original = sb.toString(); originalStyles = cs; starts = begin
    }

    private fun breakBefore(prev: PdfTextLine, l: PdfTextLine): Boolean {
        val word = l.text.substringBefore(' ')
        val w = l.w * (word.length + 1.6f) / l.text.length.coerceAtLeast(1)
        return if (align == ParaAlign.CENTER) prev.w + w < right - x - 0.004f || lines.size == 2 else prev.x + prev.w + w < right - 0.004f
    }

    /** Qué tan lejos queda un toque (0 = dentro; null = demasiado lejos). */
    fun distance(p: Offset): Float? {
        val dx = max(max(x - p.x, p.x - right), 0f); val dy = max(max(y - p.y, p.y - bottom), 0f)
        val near = max(first.h * 0.8f, 0.012f)
        return if (dx > 0.02f || dy > near) null else dx + dy
    }

    /** Posición del cursor más cercana al punto tocado. */
    fun caretAt(p: Offset, pageWidthPt: Float): Int {
        val li = lines.indices.minByOrNull { abs(p.y - (lines[it].y + lines[it].h / 2)) } ?: 0
        val l = lines[li]
        var at = l.x * pageWidthPt
        val target = p.x * pageWidthPt
        for (k in l.text.indices) {
            val w = styles[originalStyles.getOrElse(starts[li] + k) { 0 }].width(l.text[k])
            if (target < at + w / 2) return starts[li] + k
            at += w
        }
        return (starts[li] + l.text.length).coerceAtMost(original.length)
    }

    companion object {
        private fun alignOf(lines: List<PdfTextLine>): ParaAlign {
            if (lines.size < 2) return ParaAlign.LEFT
            fun spread(f: (PdfTextLine) -> Float) = lines.maxOf(f) - lines.minOf(f)
            val left = spread { it.x }; val right = spread { it.x + it.w }; val mid = spread { it.x + it.w / 2 }
            return when {
                left < 0.006f -> ParaAlign.LEFT
                mid < 0.004f && right > 0.006f -> ParaAlign.CENTER
                right < 0.003f -> ParaAlign.RIGHT
                else -> ParaAlign.LEFT
            }
        }
    }
}

private val LIST_START = Regex("""^\s*([•◦▪■●○·‣⁃–\-*]|\d{1,3}[.)]|[a-z][.)])\s""")

private fun looksOf(l: PdfTextLine): Set<String> =
    if (l.spans.isEmpty()) setOf("${l.fontName}|${l.rgb}") else l.spans.map { "${it.fontName}|${it.rgb}" }.toSet()

/** Agrupa las líneas de una página en párrafos (por columnas, formato y separación). */
fun groupParagraphs(page: Int, lines: List<PdfTextLine>): List<PdfPara> {
    val sorted = lines.sortedWith(compareBy<PdfTextLine> { it.y }.thenBy { it.x })
    val groups = ArrayList<MutableList<PdfTextLine>>()
    for (l in sorted) {
        val target = groups.lastOrNull { g ->
            val last = g.last()
            val left = g.minOf { it.x }; val right = g.maxOf { it.x + it.w }
            val gap = l.y - (last.y + last.h)
            val sameSize = abs(l.sizePt - last.sizePt) <= 0.12f * last.sizePt
            // Mismo párrafo si comparten algún formato, o si la frase sigue (minúscula) con otro
            val flows = l.text.firstOrNull()?.isLowerCase() == true && last.text.lastOrNull() !in listOf('.', ':', '!', '?') && l.rgb == last.rgb
            val sameLook = sameSize && (looksOf(l).any { it in looksOf(last) } || flows)
            val sameColumn = min(l.x + l.w, right) - max(l.x, left) > 0f && abs(l.x - left) < 0.25f
            // Un hueco claramente mayor que el de las líneas anteriores separa párrafos
            val usual = if (g.size > 1) g[1].y - (g[0].y + g[0].h) else null
            val evenGap = usual == null || gap < usual + 0.25f * last.h
            gap > -0.35f * last.h && gap < 0.95f * last.h && evenGap && sameLook && sameColumn && !LIST_START.containsMatchIn(l.text)
        }
        if (target != null) target += l else groups += mutableListOf(l)
    }
    val pageRight = lines.maxOfOrNull { it.x + it.w } ?: 1f
    return groups.map { g ->
        val left = g.minOf { it.x }; val right = g.maxOf { it.x + it.w }
        val top = g.minOf { it.y }; val bottom = g.maxOf { it.y + it.h }
        // Ancho de la columna: el de las líneas que empiezan en el mismo sitio. Una línea suelta sin
        // compañeras puede crecer hasta el margen.
        val mates = lines.filter { it !in g && abs(it.x - left) < 0.006f }
        var limit = when {
            g.size > 1 || mates.size > 1 -> max(right, mates.filter { it.sizePt < g[0].sizePt * 1.6f }.maxOfOrNull { it.x + it.w } ?: right)
            else -> pageRight
        }
        // …y nunca más allá del texto que tenga a su derecha ni de donde empieza otra columna
        for (o in lines) {
            if (o in g || o.x < right - 0.002f) continue
            val beside = o.y < bottom + 3 * g[0].h && o.y + o.h > top - 3 * g[0].h
            val column = lines.count { abs(it.x - o.x) < 0.003f } >= 3
            if (beside || column) limit = min(limit, o.x - 0.012f)
        }
        val under = lines.filter { it !in g && it.y > bottom - 0.3f * it.h && it.x < limit && it.x + it.w > left }.minOfOrNull { it.y }
        val row = lines.filter { it !in g && it.y < bottom && it.y + it.h > top }
        val roomR = (row.filter { it.x >= right }.minOfOrNull { it.x } ?: max(pageRight, right)) - right
        val roomL = left - (row.filter { it.x + it.w <= left }.maxOfOrNull { it.x + it.w } ?: 0.03f)
        val grow = (min(roomL, roomR) - 0.01f).coerceIn(0f, (right - left) * 0.5f)
        PdfPara(page, "p$page:${g.first().id}", g, limit, (under ?: 0.985f) - 0.002f, grow)
    }
}

/** Lo que se está escribiendo ahora mismo: un párrafo del PDF o un texto nuevo. */
data class ActiveText(
    val page: Int,
    val para: PdfPara?,
    val x: Float, val y: Float, val w: Float,
    val sizePt: Float, val rgb: Int,
    val serif: Boolean, val bold: Boolean, val italic: Boolean,
    val value: TextFieldValue,
    val group: String,
    /** Distancia entre líneas en fracción de la página (null = 1,2 veces la letra). */
    val pitch: Float?,
    val pageSize: Pair<Float, Float>,
    /** Formato de cada letra (posición en [PdfPara.styles]). */
    val styles: List<Int> = emptyList(),
) {
    fun contains(p: Offset, heightFrac: Float): Boolean =
        p.x >= x - 0.01f && p.x <= x + w + 0.01f && p.y >= y - 0.01f && p.y <= y + max(heightFrac, 0.02f) + 0.01f

    /** Nuevo contenido del cuadro: las letras nuevas toman el formato de la que tienen antes. */
    fun typed(v: TextFieldValue): ActiveText {
        if (v.text == value.text || para == null) return copy(value = v)
        val old = value.text; val new = v.text
        var pre = 0
        val maxPre = min(min(old.length, new.length), v.selection.start.coerceAtLeast(0))
        while (pre < maxPre && old[pre] == new[pre]) pre++
        var suf = 0
        while (suf < min(old.length, new.length) - pre && old[old.length - 1 - suf] == new[new.length - 1 - suf]) suf++
        // Un cambio lejos del cursor (corrector, reemplazo): se busca dónde empieza de verdad
        if (old.length - suf - pre > (old.length - new.length).coerceAtLeast(0)) {
            pre = 0; while (pre < min(old.length, new.length) && old[pre] == new[pre]) pre++
            suf = 0; while (suf < min(old.length, new.length) - pre && old[old.length - 1 - suf] == new[new.length - 1 - suf]) suf++
        }
        val look = styles.getOrNull(pre - 1) ?: styles.getOrNull(pre) ?: 0
        val st = ArrayList<Int>(new.length)
        st.addAll(styles.subList(0, pre)); repeat(new.length - pre - suf) { st += look }; st.addAll(styles.subList(old.length - suf, old.length))
        return copy(value = v, styles = st)
    }

    companion object {
        fun forPara(p: PdfPara, text: String, caret: Int, pageSize: Pair<Float, Float>, styles: List<Int>? = null): ActiveText {
            val base = ActiveText(p.page, p, p.start, p.y, (p.limit - p.start).coerceAtLeast(0.03f), p.first.sizePt, p.first.rgb,
                p.first.serif, p.first.bold, p.first.italic, TextFieldValue(p.original), p.key, p.pitch, pageSize, p.originalStyles)
            val sel = TextFieldValue(text, TextRange(caret.coerceIn(0, text.length)))
            return if (styles != null && styles.size == text.length) base.copy(value = sel, styles = styles)
            else base.typed(TextFieldValue(text, TextRange(text.length))).copy(value = sel)
        }

        fun newText(page: Int, pos: Offset, group: String, text: String, sizePt: Float, rgb: Int, pageSize: Pair<Float, Float>) = ActiveText(
            page, null, pos.x.coerceIn(0f, 0.9f), pos.y.coerceIn(0f, 0.97f), (0.94f - pos.x).coerceIn(0.15f, 0.9f), sizePt, rgb,
            false, false, false, TextFieldValue(text, TextRange(text.length)), group, null, pageSize)
    }
}

/** Tamaño al que se miden los textos (luego se escala al de la letra). */
private const val MEASURE_SIZE = 100f

/** Pincel con la letra del teléfono más parecida a la del PDF. */
fun phonePaint(sizePt: Float, serif: Boolean, bold: Boolean, italic: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
    textSize = sizePt
    typeface = Typeface.create(if (serif) Typeface.SERIF else Typeface.SANS_SERIF,
        when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL })
}

/** Grupo de un cambio (los cambios de un mismo párrafo comparten grupo). */
fun groupOf(e: PdfEdit): String? = when (e) {
    is PdfEdit.ReplaceText -> e.group
    is PdfEdit.Text -> e.group
    else -> null
}

/**
 * Convierte lo escrito en cambios del PDF: el texto se reparte en renglones del ancho de la columna,
 * cada uno en el sitio de su línea original y los que sobran debajo. Si no hay hueco debajo, la letra
 * se reduce un poco (como el autoajuste de PowerPoint) en vez de encimarse.
 */
fun commitToEdits(a: ActiveText): List<PdfEdit> {
    val text = a.value.text
    val (pw, _) = a.pageSize
    val p = a.para
    if (p == null) {
        if (text.isBlank()) return emptyList()
        return listOf(PdfEdit.Text(a.page, a.x, a.y, text.trimEnd(), a.sizePt, a.rgb, a.group, a.bold, a.italic, a.serif))
    }
    if (text == p.original) return emptyList()
    fun w(i: Int) = if (text[i] == '\n') 0f else p.styles[a.styles[i]].width(text[i])
    val slack = a.sizePt * 0.3f
    fun widthOf(k: Float) = { i: Int ->
        val x0 = if (p.align == ParaAlign.LEFT) p.lines.getOrNull(i)?.x ?: p.lines.last().x else p.start
        (((p.limit - x0) * pw + slack) / k).coerceAtLeast(a.sizePt * 2)
    }
    var k = 1f
    var rows = wrap(text, widthOf(k), ::w)
    while (k > 0.7f && rows.size > p.lines.size && p.y + p.pitch * k * (rows.size - 1) + p.first.h * k > max(p.floor, p.bottom)) {
        k -= 0.02f
        rows = wrap(text, widthOf(k), ::w)
    }
    fun runs(r: IntRange): List<PdfRun> {
        val out = ArrayList<PdfRun>()
        var i = r.first
        while (i <= r.last) {
            var j = i
            while (j <= r.last && a.styles[j] == a.styles[i]) j++
            val st = p.styles[a.styles[i]]
            out += PdfRun(text.substring(i, j), st.line, st.span); i = j
        }
        return out
    }
    val out = ArrayList<PdfEdit>()
    for ((i, l) in p.lines.withIndex()) {
        // La última línea lleva también los renglones de más
        val mine = if (i == p.lines.lastIndex) rows.indices.filter { it >= i } else listOf(i).filter { it < rows.size }
        val pieces = mine.map { ri ->
            val r = rows[ri]
            val width = r.sumOf { w(it).toDouble() }.toFloat() * k / pw
            // Centrado o a la derecha: el renglón nuevo se vuelve a colocar respecto a la columna
            val x0 = when (p.align) {
                ParaAlign.LEFT -> l.x
                ParaAlign.CENTER -> p.lines[0].x + p.lines[0].w / 2 - width / 2
                ParaAlign.RIGHT -> p.right - width
            }
            // Con la letra reducida los renglones también se juntan
            val y = if (k < 1f) p.y + p.pitch * k * ri - (1 - k) * p.first.h * 0.77f else l.y + p.pitch * (ri - i)
            PdfPiece(runs(r), x0 - l.x, y - l.y)
        }
        val now = mine.joinToString("\n") { text.substring(rows[it].first, rows[it].last + 1) }
        val same = k == 1f && now == l.text && mine.size == 1 && pieces[0].runs.map { it.text } == l.spans.map { l.text.substring(it.start, it.end) }
        if (!same) out += PdfEdit.ReplaceText(a.page, l, now, a.group, pieces, k)
    }
    return out
}

/** Reparte el texto en renglones ([width] = ancho de cada uno en puntos). Devuelve el rango de letras de cada renglón. */
fun wrap(text: String, width: (Int) -> Float, w: (Int) -> Float): List<IntRange> {
    val out = ArrayList<IntRange>()
    var start = 0
    while (start <= text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        var from = start
        while (true) {
            val max = width(out.size)
            var i = from; var at = 0f; var space = -1
            while (i < end) {
                at += w(i)
                if (text[i] == ' ') space = i else if (at > max) break
                i++
            }
            if (i >= end) { out += from until end; break }
            // Corta en el último espacio; una palabra más larga que el renglón se parte
            if (space > from) { out += from until space; from = space + 1 }
            else { val cut = i.coerceAtLeast(from + 1); out += from until cut; from = cut }
        }
        start = end + 1
    }
    return out
}
