package com.docufusion.app.ui.pdf

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.docufusion.core.pdf.PdfEdit
import com.docufusion.core.pdf.PdfTextLine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Escritura directa sobre el PDF, como en Word: se toca un párrafo y se escribe en el mismo sitio,
 * con su letra, tamaño y color; el texto se reparte solo en las líneas del párrafo (y en líneas
 * nuevas debajo si hace falta). Sin cuadros de diálogo.
 */

/** Párrafo de una página: líneas seguidas con el mismo formato. Medidas en fracciones de la página. */
class PdfPara(val page: Int, val key: String, val lines: List<PdfTextLine>, limit: Float? = null) {
    val x = lines.minOf { it.x }
    val y = lines.minOf { it.y }
    val right = lines.maxOf { it.x + it.w }
    /** Hasta dónde puede llegar el texto al escribir: el margen derecho o el texto vecino (como en Word). */
    val limit: Float = maxOf(limit ?: right, right)
    val bottom = lines.maxOf { it.y + it.h }
    val first get() = lines.first()
    /** Distancia entre líneas (fracción del alto de la página). */
    val pitch: Float = if (lines.size > 1) (lines.last().y - lines.first().y) / (lines.size - 1) else first.h * 1.18f
    val original: String = joinLines(lines.map { it.text })

    fun contains(p: Offset): Boolean {
        val padY = first.h * 0.4f
        return p.x >= x - 0.012f && p.x <= right + 0.012f && p.y >= y - padY && p.y <= bottom + padY
    }

    /** Posición del cursor más cercana al punto tocado. */
    fun caretAt(p: Offset): Int {
        val li = lines.indices.minByOrNull { abs(p.y - (lines[it].y + lines[it].h / 2)) } ?: 0
        var offset = 0
        for (i in 0 until li) offset += lines[i].text.length + 1
        val l = lines[li]
        val frac = if (l.w > 0f) ((p.x - l.x) / l.w).coerceIn(0f, 1f) else 1f
        return (offset + (frac * l.text.length).toInt()).coerceIn(0, original.length)
    }

    companion object {
        fun joinLines(texts: List<String>): String {
            val sb = StringBuilder()
            for (t in texts) {
                if (sb.isNotEmpty()) {
                    if (sb.endsWith("-") && t.firstOrNull()?.isLowerCase() == true) sb.setLength(sb.length - 1) else sb.append(' ')
                }
                sb.append(t)
            }
            return sb.toString()
        }
    }
}

private val LIST_START = Regex("""^\s*([•◦▪■●○·‣⁃–\-*]|\d{1,3}[.)]|[a-z][.)])\s""")

/** Agrupa las líneas de una página en párrafos (por columnas, formato y separación). */
fun groupParagraphs(page: Int, lines: List<PdfTextLine>): List<PdfPara> {
    val sorted = lines.sortedWith(compareBy<PdfTextLine> { it.y }.thenBy { it.x })
    val groups = ArrayList<MutableList<PdfTextLine>>()
    for (l in sorted) {
        val target = groups.lastOrNull { g ->
            val last = g.last()
            val left = g.minOf { it.x }; val right = g.maxOf { it.x + it.w }
            val gap = l.y - (last.y + last.h)
            val sameLook = abs(l.sizePt - last.sizePt) <= 0.15f * last.sizePt && l.bold == last.bold && l.italic == last.italic && l.rgb == last.rgb
            val sameColumn = min(l.x + l.w, right) - max(l.x, left) > 0f && abs(l.x - left) < 0.25f
            gap > -0.35f * last.h && gap < 0.75f * last.h && sameLook && sameColumn && !LIST_START.containsMatchIn(l.text)
        }
        if (target != null) target += l else groups += mutableListOf(l)
    }
    // Hasta dónde puede crecer cada párrafo: el margen derecho del texto de la página, o el texto que
    // tenga a su derecha en la misma altura (celdas de una tabla, columnas)
    val pageRight = lines.maxOfOrNull { it.x + it.w } ?: 1f
    return groups.map { g ->
        val right = g.maxOf { it.x + it.w }
        var limit = pageRight
        for (o in lines) {
            if (o in g || o.x < right - 0.002f) continue
            if (g.any { abs(it.y - o.y) < max(it.h, o.h) * 0.6f }) limit = min(limit, o.x - 0.012f)
        }
        PdfPara(page, "p$page:${g.first().id}", g, limit)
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
    /**
     * Ajuste del ancho de la letra del teléfono para que el texto ocupe lo mismo que con la letra del PDF
     * (así no se mueve al tocarlo ni se parte en más líneas de las que tenía).
     */
    val scale: Float = 1f,
) {
    fun contains(p: Offset, heightFrac: Float): Boolean =
        p.x >= x - 0.01f && p.x <= x + w + 0.01f && p.y >= y - 0.01f && p.y <= y + max(heightFrac, 0.02f) + 0.01f

    companion object {
        fun forPara(p: PdfPara, text: String, caret: Int, pageSize: Pair<Float, Float>) = ActiveText(
            p.page, p, p.x, p.y, (p.limit - p.x).coerceAtLeast(0.12f), p.first.sizePt, p.first.rgb,
            p.first.serif, p.first.bold, p.first.italic, TextFieldValue(text, TextRange(caret.coerceIn(0, text.length))),
            p.key, p.pitch, pageSize, widthScale(p, pageSize.first))

        /** Ancho real de las líneas del PDF / ancho con la letra del teléfono (al mismo tamaño). */
        fun widthScale(p: PdfPara, pageWidthPt: Float): Float {
            // Se mide a tamaño grande y se escala: a tamaños pequeños el teléfono redondea los anchos
            val paint = phonePaint(MEASURE_SIZE, p.first.serif, p.first.bold, p.first.italic)
            var real = 0f; var phone = 0f
            for (l in p.lines) {
                if (l.text.trim().length < 4) continue
                real += l.w * pageWidthPt; phone += paint.measureText(l.text) * p.first.sizePt / MEASURE_SIZE
            }
            if (real <= 0f || phone <= 0f) return 1f
            return (real / phone).coerceIn(0.6f, 1.6f)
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
 * Convierte lo escrito en cambios del PDF: cada línea original recibe su parte del texto (repartido
 * según el ancho de la línea), las que sobran se borran y lo que no cabe va en líneas nuevas debajo.
 */
fun commitToEdits(a: ActiveText): List<PdfEdit> {
    val text = a.value.text
    val (pw, ph) = a.pageSize
    // Letra del teléfono ajustada al ancho real de la del PDF; se mide a tamaño grande (anchos exactos)
    val paint = phonePaint(MEASURE_SIZE, a.serif, a.bold, a.italic)
    val toMeasure = MEASURE_SIZE / (a.sizePt * a.scale)
    val p = a.para
    if (p == null) {
        if (text.isBlank()) return emptyList()
        return listOf(PdfEdit.Text(a.page, a.x, a.y, text.trimEnd(), a.sizePt, a.rgb, a.group, a.bold, a.italic, a.serif))
    }
    if (text == p.original) return emptyList()
    // Ancho disponible de cada línea (en puntos), con un pequeño margen de seguridad
    val widthOf = { i: Int ->
        val startX = p.lines.getOrNull(i)?.x ?: p.lines.last().x.coerceAtMost(p.x + 0.001f)
        // (hasta el margen o el texto vecino; medido ya con el ancho real, con un poco de holgura)
        ((p.limit - startX) * pw + a.sizePt * 0.3f).coerceAtLeast(a.sizePt * 3) * toMeasure
    }
    val wrapped = wrap(text, widthOf, paint)
    val out = ArrayList<PdfEdit>()
    for ((i, l) in p.lines.withIndex()) out += PdfEdit.ReplaceText(a.page, l, wrapped.getOrElse(i) { "" }, a.group)
    if (wrapped.size > p.lines.size) {
        val last = p.lines.last()
        val step = p.pitch.takeIf { it > 0f } ?: (a.sizePt * 1.2f / ph)
        for (k in p.lines.size until wrapped.size) {
            val y = last.y + step * (k - p.lines.size + 1)
            if (wrapped[k].isNotBlank()) out += PdfEdit.Text(a.page, p.x, y.coerceAtMost(0.98f), wrapped[k], a.sizePt, a.rgb, a.group, a.bold, a.italic, a.serif)
        }
    }
    // Las líneas que no cambian no hace falta tocarlas
    return out.filterNot { it is PdfEdit.ReplaceText && it.text == it.line.text }
}

/** Reparte el texto en líneas que caben en el ancho de cada una ([width] por número de línea). */
fun wrap(text: String, width: (Int) -> Float, paint: Paint): List<String> {
    val out = ArrayList<String>()
    for (hard in text.split('\n')) {
        var line = ""
        for (word in hard.split(' ')) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(cand) <= width(out.size)) { line = cand; continue }
            if (line.isNotEmpty()) { out += line; line = "" }
            // Palabra más larga que la línea: se parte
            var rest = word
            while (rest.isNotEmpty() && paint.measureText(rest) > width(out.size)) {
                val k = paint.breakText(rest, true, width(out.size), null).coerceAtLeast(1)
                out += rest.substring(0, k); rest = rest.substring(k)
            }
            line = rest
        }
        out += line
    }
    return out
}
