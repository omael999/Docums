package com.docufusion.core.office

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Aspecto de las formas de PowerPoint: rellenos, líneas, geometría (formas predefinidas y libres),
 * giro, márgenes del texto y ajuste automático. Lo usan la vista de la diapositiva, la presentación
 * y la conversión a PDF, para que todo se vea como en PowerPoint.
 */

/** Relleno de una forma o del fondo. Los colores son ARGB. */
sealed class PFill {
    data class Solid(val argb: Int) : PFill()
    /** [angleDeg]: dirección del degradado lineal (0 = de izquierda a derecha, 90 = de arriba abajo). */
    data class Gradient(val stops: List<Pair<Float, Int>>, val angleDeg: Float, val radial: Boolean) : PFill()
    /** Imagen (con recorte en fracciones l, t, r, b). */
    data class Picture(val part: String, val crop: FloatArray? = null, val tile: Boolean = false) : PFill()
}

data class PLine(val argb: Int, val widthPt: Float, val dash: Boolean = false, val dashKind: String? = null,
                 val startArrow: Boolean = false, val endArrow: Boolean = false)

/** Sombra exterior: desenfoque y distancia en puntos, dirección en grados. */
data class PShadow(val argb: Int, val blurPt: Float, val distPt: Float, val dirDeg: Float)

/** Operaciones de un trazado, en puntos dentro del recuadro de la forma. */
sealed class PathOp {
    data class Move(val x: Float, val y: Float) : PathOp()
    data class Line(val x: Float, val y: Float) : PathOp()
    data class Cubic(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : PathOp()
    data class Quad(val x1: Float, val y1: Float, val x: Float, val y: Float) : PathOp()
    object Close : PathOp()
}

/** Un trazado de una forma libre, en sus propias unidades ([w] × [h]); [fill]=false: solo contorno. */
class FreePath(val w: Float, val h: Float, val ops: List<PathOp>, val fill: Boolean = true, val stroke: Boolean = true)

data class ShapeLook(
    val geom: String = "rect",
    val adj: List<Float> = emptyList(),
    val custom: List<FreePath>? = null,
    val fill: PFill? = null,
    val line: PLine? = null,
    val rotation: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    /** Márgenes del texto en puntos: izquierda, arriba, derecha, abajo. */
    val insets: FloatArray = floatArrayOf(7.2f, 3.6f, 7.2f, 3.6f),
    /** Ajuste automático de PowerPoint: escala de la letra y reducción del interlineado. */
    val fontScale: Float = 1f,
    val lineReduce: Float = 0f,
    /** El texto se encoge para caber (aunque el archivo no diga cuánto). */
    val shrinkToFit: Boolean = false,
    val wrap: Boolean = true,
    val shadow: PShadow? = null,
) {
    val hasGeometryFill get() = fill != null || line != null
}

object Geometry {
    /** Trazado de la forma [look] en un recuadro de [w] × [h] (en cualquier unidad). */
    fun path(look: ShapeLook, w: Float, h: Float): List<List<PathOp>> {
        look.custom?.let { paths ->
            return paths.map { p ->
                val sx = if (p.w > 0f) w / p.w else 1f; val sy = if (p.h > 0f) h / p.h else 1f
                p.ops.map { op -> scale(op, sx, sy) }
            }
        }
        return listOf(preset(look.geom, look.adj, w, h))
    }

    private fun scale(op: PathOp, sx: Float, sy: Float): PathOp = when (op) {
        is PathOp.Move -> PathOp.Move(op.x * sx, op.y * sy)
        is PathOp.Line -> PathOp.Line(op.x * sx, op.y * sy)
        is PathOp.Cubic -> PathOp.Cubic(op.x1 * sx, op.y1 * sy, op.x2 * sx, op.y2 * sy, op.x * sx, op.y * sy)
        is PathOp.Quad -> PathOp.Quad(op.x1 * sx, op.y1 * sy, op.x * sx, op.y * sy)
        PathOp.Close -> PathOp.Close
    }

    private fun poly(vararg pts: Float): List<PathOp> {
        val out = ArrayList<PathOp>()
        var i = 0
        while (i + 1 < pts.size) { out += if (i == 0) PathOp.Move(pts[i], pts[i + 1]) else PathOp.Line(pts[i], pts[i + 1]); i += 2 }
        out += PathOp.Close
        return out
    }

    /** Elipse con cuatro curvas de Bézier. */
    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): List<PathOp> {
        val k = 0.5522848f
        return listOf(
            PathOp.Move(cx + rx, cy),
            PathOp.Cubic(cx + rx, cy + ry * k, cx + rx * k, cy + ry, cx, cy + ry),
            PathOp.Cubic(cx - rx * k, cy + ry, cx - rx, cy + ry * k, cx - rx, cy),
            PathOp.Cubic(cx - rx, cy - ry * k, cx - rx * k, cy - ry, cx, cy - ry),
            PathOp.Cubic(cx + rx * k, cy - ry, cx + rx, cy - ry * k, cx + rx, cy),
            PathOp.Close,
        )
    }

    private fun roundRect(w: Float, h: Float, r: Float): List<PathOp> {
        val rr = r.coerceIn(0f, min(w, h) / 2); val k = 0.5522848f * rr
        if (rr <= 0f) return poly(0f, 0f, w, 0f, w, h, 0f, h)
        return listOf(
            PathOp.Move(rr, 0f), PathOp.Line(w - rr, 0f), PathOp.Cubic(w - rr + k, 0f, w, rr - k, w, rr),
            PathOp.Line(w, h - rr), PathOp.Cubic(w, h - rr + k, w - rr + k, h, w - rr, h),
            PathOp.Line(rr, h), PathOp.Cubic(rr - k, h, 0f, h - rr + k, 0f, h - rr),
            PathOp.Line(0f, rr), PathOp.Cubic(0f, rr - k, rr - k, 0f, rr, 0f), PathOp.Close,
        )
    }

    /** Bocadillo: rectángulo (redondeado o no) con el pico hacia ([tx], [ty]) por abajo o por arriba. */
    private fun callout(w: Float, h: Float, r: Float, tx: Float, ty: Float): List<PathOp> {
        val rr = r.coerceIn(0f, min(w, h) / 2); val k = 0.5522848f * rr
        val a = if (tx < w / 2) w / 6 else w * 7 / 12; val b = if (tx < w / 2) w * 5 / 12 else w * 5 / 6
        val o = ArrayList<PathOp>()
        o += PathOp.Move(rr, 0f)
        if (ty < 0f) { o += PathOp.Line(a, 0f); o += PathOp.Line(tx, ty); o += PathOp.Line(b, 0f) }
        o += PathOp.Line(w - rr, 0f); if (rr > 0) o += PathOp.Cubic(w - rr + k, 0f, w, rr - k, w, rr)
        o += PathOp.Line(w, h - rr); if (rr > 0) o += PathOp.Cubic(w, h - rr + k, w - rr + k, h, w - rr, h)
        if (ty > h) { o += PathOp.Line(b, h); o += PathOp.Line(tx, ty); o += PathOp.Line(a, h) }
        o += PathOp.Line(rr, h); if (rr > 0) o += PathOp.Cubic(rr - k, h, 0f, h - rr + k, 0f, h - rr)
        o += PathOp.Line(0f, rr); if (rr > 0) o += PathOp.Cubic(0f, rr - k, rr - k, 0f, rr, 0f)
        o += PathOp.Close
        return o
    }

    private fun regular(n: Int, w: Float, h: Float, rot: Double = -PI / 2): List<PathOp> {
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = rot + 2 * PI * i / n
            pts[2 * i] = (w / 2 + w / 2 * cos(a)).toFloat(); pts[2 * i + 1] = (h / 2 + h / 2 * sin(a)).toFloat()
        }
        return poly(*pts)
    }

    private fun star(n: Int, w: Float, h: Float, inner: Float): List<PathOp> {
        val pts = FloatArray(n * 4)
        for (i in 0 until n * 2) {
            val a = -PI / 2 + PI * i / n
            val r = if (i % 2 == 0) 1f else inner
            pts[2 * i] = (w / 2 + w / 2 * r * cos(a)).toFloat(); pts[2 * i + 1] = (h / 2 + h / 2 * r * sin(a)).toFloat()
        }
        return poly(*pts)
    }

    /** Formas predefinidas más usadas; el resto se dibuja como rectángulo. [adj] en unidades de PowerPoint (100000 = 100 %). */
    fun preset(name: String, adj: List<Float>, w: Float, h: Float): List<PathOp> {
        val ss = min(w, h)
        fun a(i: Int, def: Float) = (adj.getOrNull(i) ?: def) / 100000f
        return when (name) {
            "ellipse", "flowChartConnector" -> ellipse(w / 2, h / 2, w / 2, h / 2)
            "roundRect", "flowChartAlternateProcess" -> roundRect(w, h, ss * a(0, 16667f))
            "round2SameRect" -> {
                val r = (ss * a(0, 16667f)).coerceAtMost(ss / 2); val k = 0.5522848f * r
                listOf(PathOp.Move(r, 0f), PathOp.Line(w - r, 0f), PathOp.Cubic(w - r + k, 0f, w, r - k, w, r), PathOp.Line(w, h), PathOp.Line(0f, h),
                    PathOp.Line(0f, r), PathOp.Cubic(0f, r - k, r - k, 0f, r, 0f), PathOp.Close)
            }
            "snip1Rect" -> { val s = ss * a(0, 16667f); poly(0f, 0f, w - s, 0f, w, s, w, h, 0f, h) }
            "snip2SameRect" -> { val s = ss * a(0, 16667f); poly(s, 0f, w - s, 0f, w, s, w, h, 0f, h, 0f, s) }
            "triangle", "flowChartExtract" -> { val x = w * a(0, 50000f); poly(x, 0f, w, h, 0f, h) }
            "rtTriangle" -> poly(0f, 0f, w, h, 0f, h)
            "diamond", "flowChartDecision" -> poly(w / 2, 0f, w, h / 2, w / 2, h, 0f, h / 2)
            "parallelogram", "flowChartInputOutput" -> { val o = ss * a(0, 25000f); poly(o, 0f, w, 0f, w - o, h, 0f, h) }
            "trapezoid" -> { val o = ss * a(0, 25000f); poly(o, 0f, w - o, 0f, w, h, 0f, h) }
            "pentagon" -> regular(5, w, h)
            "hexagon" -> { val o = ss * a(0, 25000f); poly(o, 0f, w - o, 0f, w, h / 2, w - o, h, o, h, 0f, h / 2) }
            "heptagon" -> regular(7, w, h)
            "octagon" -> { val o = ss * a(0, 29289f); poly(o, 0f, w - o, 0f, w, o, w, h - o, w - o, h, o, h, 0f, h - o, 0f, o) }
            "decagon" -> regular(10, w, h)
            "homePlate" -> { val o = ss * a(0, 50000f); poly(0f, 0f, w - o, 0f, w, h / 2, w - o, h, 0f, h) }
            "chevron" -> { val o = ss * a(0, 50000f); poly(0f, 0f, w - o, 0f, w, h / 2, w - o, h, 0f, h, o, h / 2) }
            "rightArrow" -> { val t = h * a(0, 50000f); val hd = ss * a(1, 50000f)
                poly(0f, (h - t) / 2, w - hd, (h - t) / 2, w - hd, 0f, w, h / 2, w - hd, h, w - hd, (h + t) / 2, 0f, (h + t) / 2) }
            "leftArrow" -> { val t = h * a(0, 50000f); val hd = ss * a(1, 50000f)
                poly(w, (h - t) / 2, hd, (h - t) / 2, hd, 0f, 0f, h / 2, hd, h, hd, (h + t) / 2, w, (h + t) / 2) }
            "upArrow" -> { val t = w * a(0, 50000f); val hd = ss * a(1, 50000f)
                poly((w - t) / 2, h, (w - t) / 2, hd, 0f, hd, w / 2, 0f, w, hd, (w + t) / 2, hd, (w + t) / 2, h) }
            "downArrow" -> { val t = w * a(0, 50000f); val hd = ss * a(1, 50000f)
                poly((w - t) / 2, 0f, (w + t) / 2, 0f, (w + t) / 2, h - hd, w, h - hd, w / 2, h, 0f, h - hd, (w - t) / 2, h - hd) }
            "star4" -> star(4, w, h, 0.38f)
            "star5" -> star(5, w, h, 0.38f)
            "star6" -> star(6, w, h, 0.5f)
            "star8" -> star(8, w, h, 0.6f)
            "plus", "mathPlus" -> { val o = ss * a(0, 25000f); poly(o, 0f, w - o, 0f, w - o, o, w, o, w, h - o, w - o, h - o, w - o, h, o, h, o, h - o, 0f, h - o, 0f, o, o, o) }
            "donut" -> { val o = (ss * a(0, 25000f)).coerceAtMost(ss / 2); ellipse(w / 2, h / 2, w / 2, h / 2) + ellipse(w / 2, h / 2, w / 2 - o, h / 2 - o) }
            "heart" -> { val x1 = w / 2 - w * 49 / 48; val x2 = w / 2 - w * 10 / 48; val x3 = w / 2 + w * 10 / 48; val x4 = w / 2 + w * 49 / 48; val y1 = -h / 3
                listOf(PathOp.Move(w / 2, h / 4), PathOp.Cubic(x3, y1, x4, h / 4, w / 2, h), PathOp.Cubic(x1, h / 4, x2, y1, w / 2, h / 4), PathOp.Close) }
            "lightningBolt" -> { val k = floatArrayOf(8472f, 0f, 12860f, 6080f, 11050f, 6797f, 16577f, 12007f, 14767f, 12877f, 21600f, 21600f, 10012f, 14915f, 12222f, 13987f, 5022f, 9705f, 7602f, 8382f, 0f, 3890f)
                poly(*FloatArray(k.size) { k[it] / 21600f * (if (it % 2 == 0) w else h) }) }
            "sun" -> { val out = ArrayList<PathOp>()
                for (i in 0 until 8) { val an = PI / 4 * i
                    fun px(r: Float, d: Double) = (w / 2 + w / 2 * r * cos(an + d)).toFloat()
                    fun py(r: Float, d: Double) = (h / 2 + h / 2 * r * sin(an + d)).toFloat()
                    out += poly(px(1f, 0.0), py(1f, 0.0), px(0.66f, 0.2), py(0.66f, 0.2), px(0.66f, -0.2), py(0.66f, -0.2)) }
                out + ellipse(w / 2, h / 2, w / 4, h / 4) }
            "moon" -> listOf(PathOp.Move(w, 0f), PathOp.Cubic(w * 0.45f, 0f, 0f, h * 0.22f, 0f, h / 2), PathOp.Cubic(0f, h * 0.78f, w * 0.45f, h, w, h),
                PathOp.Cubic(w * 0.7f, h * 0.85f, w / 2, h * 0.7f, w / 2, h / 2), PathOp.Cubic(w / 2, h * 0.3f, w * 0.7f, h * 0.15f, w, 0f), PathOp.Close)
            "can" -> { val o = (ss * a(0, 25000f) / 2).coerceAtMost(h / 2); val k = 0.5522848f
                listOf(PathOp.Move(0f, o), PathOp.Line(0f, h - o), PathOp.Cubic(0f, h - o + o * k, w / 2 - w / 2 * k, h, w / 2, h), PathOp.Cubic(w / 2 + w / 2 * k, h, w, h - o + o * k, w, h - o),
                    PathOp.Line(w, o), PathOp.Cubic(w, o - o * k, w / 2 + w / 2 * k, 0f, w / 2, 0f), PathOp.Cubic(w / 2 - w / 2 * k, 0f, 0f, o - o * k, 0f, o),
                    PathOp.Cubic(0f, o + o * k, w / 2 - w / 2 * k, 2 * o, w / 2, 2 * o), PathOp.Cubic(w / 2 + w / 2 * k, 2 * o, w, o + o * k, w, o)) }
            "foldedCorner" -> { val o = ss * a(0, 16667f)
                listOf(PathOp.Move(w - o, h), PathOp.Line(0f, h), PathOp.Line(0f, 0f), PathOp.Line(w, 0f), PathOp.Line(w, h - o), PathOp.Close,
                    PathOp.Move(w - o, h), PathOp.Line(w - o * 0.8f, h - o * 0.8f), PathOp.Line(w, h - o)) }
            "leftRightArrow" -> { val t = h * a(0, 50000f); val hd = (ss * a(1, 50000f)).coerceAtMost(w / 2)
                poly(0f, h / 2, hd, 0f, hd, (h - t) / 2, w - hd, (h - t) / 2, w - hd, 0f, w, h / 2, w - hd, h, w - hd, (h + t) / 2, hd, (h + t) / 2, hd, h) }
            "flowChartDocument" -> listOf(PathOp.Move(0f, 0f), PathOp.Line(w, 0f), PathOp.Line(w, h * 0.802f), PathOp.Cubic(w / 2, h * 0.802f, w / 2, h * 1.1f, 0f, h * 0.934f), PathOp.Close)
            "line", "straightConnector1" -> listOf(PathOp.Move(0f, 0f), PathOp.Line(w, h))
            "flowChartTerminator" -> roundRect(w, h, h / 2)
            "wedgeRectCallout", "wedgeRoundRectCallout" -> callout(w, h, if (name == "wedgeRectCallout") 0f else ss * a(2, 16667f), w / 2 + w * a(0, -20833f), h / 2 + h * a(1, 62500f))
            "wedgeEllipseCallout" -> {
                val tx = w / 2 + w * a(0, -20833f); val ty = h / 2 + h * a(1, 62500f)
                val an = kotlin.math.atan2(((ty - h / 2) / h).toDouble(), ((tx - w / 2) / w).toDouble())
                val n = 40; val gap = 0.19
                val pts = ArrayList<Float>(); pts += tx; pts += ty
                for (i in 0..n) { val t = an + gap + (2 * PI - 2 * gap) * i / n; pts += (w / 2 + w / 2 * cos(t)).toFloat(); pts += (h / 2 + h / 2 * sin(t)).toFloat() }
                poly(*pts.toFloatArray())
            }
            "cloud", "cloudCallout" -> {
                // Bultos alrededor de una elipse
                val n = 11; val out = ArrayList<PathOp>()
                fun p(i: Double, r: Float) = (w / 2 + w / 2 * r * cos(2 * PI * i / n - 0.4)).toFloat() to (h / 2 + h / 2 * r * sin(2 * PI * i / n - 0.4)).toFloat()
                p(0.0, 0.84f).let { out += PathOp.Move(it.first, it.second) }
                for (i in 0 until n) { val c1 = p(i + 0.12, 1.12f); val c2 = p(i + 0.88, 1.12f); val e = p(i + 1.0, 0.84f); out += PathOp.Cubic(c1.first, c1.second, c2.first, c2.second, e.first, e.second) }
                out + PathOp.Close
            }
            "frame" -> { val o = ss * a(0, 12500f); poly(0f, 0f, w, 0f, w, h, 0f, h) + poly(o, o, o, h - o, w - o, h - o, w - o, o) }
            else -> poly(0f, 0f, w, 0f, w, h, 0f, h)
        }
    }

    /**
     * Rectángulo del texto dentro de la forma (como define PowerPoint para cada forma: en una elipse,
     * un rombo o una flecha el texto no llega a las puntas). Devuelve izquierda, arriba, derecha, abajo.
     */
    fun textRect(look: ShapeLook, w: Float, h: Float): FloatArray {
        if (look.custom != null) return floatArrayOf(0f, 0f, w, h)
        val ss = min(w, h)
        fun a(i: Int, def: Float) = (look.adj.getOrNull(i) ?: def) / 100000f
        return when (look.geom) {
            "ellipse", "flowChartConnector", "donut", "cloud", "cloudCallout", "wedgeEllipseCallout" -> floatArrayOf(w * 0.1464f, h * 0.1464f, w * 0.8536f, h * 0.8536f)
            "roundRect", "flowChartAlternateProcess" -> { val i = ss * a(0, 16667f) * 0.29289f; floatArrayOf(i, i, w - i, h - i) }
            "diamond", "flowChartDecision" -> floatArrayOf(w / 4, h / 4, w * 3 / 4, h * 3 / 4)
            "triangle", "flowChartExtract" -> { val x1 = w * a(0, 50000f) / 2; floatArrayOf(x1, h / 2, x1 + w / 2, h) }
            "rtTriangle" -> floatArrayOf(w / 12, h * 7 / 12, w * 7 / 12, h * 11 / 12)
            "chevron" -> { val x1 = ss * a(0, 50000f); if (w - x1 > x1) floatArrayOf(x1, 0f, w - x1, h) else floatArrayOf(0f, 0f, w, h) }
            "homePlate" -> { val x1 = w - ss * a(0, 50000f); floatArrayOf(0f, 0f, (x1 + w) / 2, h) }
            "rightArrow" -> {
                val dy1 = h * a(0, 50000f) / 2; val y1 = h / 2 - dy1; val dx2 = ss * a(1, 50000f)
                floatArrayOf(0f, y1, w - dx2 + y1 * dx2 / (h / 2), h / 2 + dy1)
            }
            "leftArrow" -> {
                val dy1 = h * a(0, 50000f) / 2; val y1 = h / 2 - dy1; val dx2 = ss * a(1, 50000f)
                floatArrayOf(dx2 - y1 * dx2 / (h / 2), y1, w, h / 2 + dy1)
            }
            "upArrow", "downArrow" -> { val dx1 = w * a(0, 50000f) / 2; floatArrayOf(w / 2 - dx1, 0f, w / 2 + dx1, h) }
            "star5" -> floatArrayOf(w * 0.31f, h * 0.38f, w * 0.69f, h * 0.73f)
            "star4", "star6", "star8" -> floatArrayOf(w * 0.3f, h * 0.3f, w * 0.7f, h * 0.7f)
            "pentagon" -> floatArrayOf(w * 0.2f, h * 0.27f, w * 0.8f, h)
            "hexagon", "octagon" -> { val o = ss * a(0, if (look.geom == "hexagon") 25000f else 29289f) / 2; floatArrayOf(o, o * 0.6f, w - o, h - o * 0.6f) }
            "parallelogram", "flowChartInputOutput", "trapezoid" -> { val o = ss * a(0, 25000f) * 0.67f; floatArrayOf(o, 0f, w - o, h) }
            "plus", "mathPlus" -> { val o = ss * a(0, 25000f); floatArrayOf(0f, o, w, h - o) }
            "flowChartTerminator" -> floatArrayOf(w * 0.047f, h * 0.146f, w * 0.953f, h * 0.854f)
            "snip1Rect", "snip2SameRect", "round2SameRect" -> { val o = ss * a(0, 16667f) / 2; floatArrayOf(o, o, w - o, h) }
            "heart" -> floatArrayOf(w * 0.17f, h * 0.25f, w * 0.83f, h * 0.67f)
            "sun", "moon", "lightningBolt" -> floatArrayOf(w * 0.28f, h * 0.28f, w * 0.72f, h * 0.72f)
            "can" -> floatArrayOf(0f, (ss * a(0, 25000f)).coerceAtMost(h / 2), w, h)
            "frame" -> { val o = ss * a(0, 12500f); floatArrayOf(o, o, w - o, h - o) }
            "leftRightArrow" -> { val t = h * a(0, 50000f); val hd = ss * a(1, 50000f) / 2; floatArrayOf(hd, (h - t) / 2, w - hd, (h + t) / 2) }
            "flowChartDocument" -> floatArrayOf(0f, 0f, w, h * 0.8f)
            else -> floatArrayOf(0f, 0f, w, h)
        }
    }

    /** Arco de PowerPoint (arcTo) convertido en curvas: radio [wr]×[hr], ángulo inicial y barrido en grados. */
    fun arc(fromX: Float, fromY: Float, wr: Float, hr: Float, stDeg: Float, swDeg: Float): Pair<List<PathOp>, Pair<Float, Float>> {
        val st = stDeg * PI / 180; val sw = swDeg * PI / 180
        // Centro de la elipse a partir del punto actual
        val cx = fromX - wr * cos(st).toFloat(); val cy = fromY - hr * sin(st).toFloat()
        val n = max(1, ceil(abs(sw) / (PI / 2)).toInt())
        val step = sw / n
        val out = ArrayList<PathOp>()
        var a0 = st
        var ex = fromX; var ey = fromY
        for (i in 0 until n) {
            val a1 = a0 + step
            val k = (4.0 / 3.0 * tan((a1 - a0) / 4)).toFloat()
            val x0 = cx + wr * cos(a0).toFloat(); val y0 = cy + hr * sin(a0).toFloat()
            ex = cx + wr * cos(a1).toFloat(); ey = cy + hr * sin(a1).toFloat()
            out += PathOp.Cubic(
                x0 - k * wr * sin(a0).toFloat(), y0 + k * hr * cos(a0).toFloat(),
                ex + k * wr * sin(a1).toFloat(), ey - k * hr * cos(a1).toFloat(),
                ex, ey)
            a0 = a1
        }
        return out to (ex to ey)
    }
}

/** Colores de PowerPoint: tono, luminosidad, transparencia… */
object PColor {
    fun argb(rgbHex: String, alpha: Float = 1f): Int =
        ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24) or (rgbHex.toLong(16).toInt() and 0xFFFFFF)

    private fun toHsl(rgb: Int): FloatArray {
        val r = ((rgb shr 16) and 0xFF) / 255f; val g = ((rgb shr 8) and 0xFF) / 255f; val b = (rgb and 0xFF) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2
        if (mx == mn) return floatArrayOf(0f, 0f, l)
        val d = mx - mn
        val s = if (l > 0.5f) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6
        return floatArrayOf(h, s, l)
    }

    private fun fromHsl(h: Float, s: Float, l: Float): Int {
        fun hue(p: Float, q: Float, t0: Float): Float {
            var t = t0; if (t < 0) t += 1f; if (t > 1) t -= 1f
            return when { t < 1f / 6 -> p + (q - p) * 6 * t; t < 0.5f -> q; t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6; else -> p }
        }
        val (r, g, b) = if (s == 0f) Triple(l, l, l) else {
            val q = if (l < 0.5f) l * (1 + s) else l + s - l * s; val p = 2 * l - q
            Triple(hue(p, q, h + 1f / 3), hue(p, q, h), hue(p, q, h - 1f / 3))
        }
        return ((r.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
    }

    /** Aplica los modificadores de PowerPoint (lumMod, lumOff, tint, shade, satMod, alpha) a un color RGB. */
    fun modify(rgb: Int, mods: List<Pair<String, Float>>): Int {
        var c = rgb and 0xFFFFFF
        var alpha = 1f
        for ((name, v) in mods) {
            val f = v / 100000f
            when (name) {
                "lumMod" -> { val hsl = toHsl(c); c = fromHsl(hsl[0], hsl[1], (hsl[2] * f).coerceIn(0f, 1f)) }
                "lumOff" -> { val hsl = toHsl(c); c = fromHsl(hsl[0], hsl[1], (hsl[2] + f).coerceIn(0f, 1f)) }
                "satMod" -> { val hsl = toHsl(c); c = fromHsl(hsl[0], (hsl[1] * f).coerceIn(0f, 1f), hsl[2]) }
                "tint" -> c = mix(c, 0xFFFFFF, 1 - f)
                "shade" -> c = mix(c, 0x000000, 1 - f)
                "alpha" -> alpha = f
                "alphaMod" -> alpha *= f
            }
        }
        return ((alpha.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 24) or c
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t + 0.5f).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun hex(argb: Int) = "%06X".format(argb and 0xFFFFFF)
}
