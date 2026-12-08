package com.docufusion.core.pdf

import android.graphics.Bitmap
import com.tom_roush.pdfbox.contentstream.PDContentStream
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Posición de una imagen en la página "tal como se ve", en puntos con el origen arriba a la izquierda:
 * centro ([cx], [cy]), ancho y alto, giro en grados (en el sentido de las agujas del reloj) y si está volteada.
 */
data class ImgGeom(val cx: Float, val cy: Float, val w: Float, val h: Float, val rot: Float = 0f, val flip: Boolean = false) {
    /** ¿El punto (en puntos) está dentro de la imagen girada? */
    fun contains(x: Float, y: Float, pad: Float = 0f): Boolean {
        val a = Math.toRadians(-rot.toDouble())
        val dx = x - cx; val dy = y - cy
        val lx = dx * cos(a) - dy * sin(a); val ly = dx * sin(a) + dy * cos(a)
        return kotlin.math.abs(lx) <= w / 2 + pad && kotlin.math.abs(ly) <= h / 2 + pad
    }

    /** Las cuatro esquinas (en puntos): arriba-izquierda, arriba-derecha, abajo-derecha, abajo-izquierda. */
    fun corners(): List<Pair<Float, Float>> {
        val a = Math.toRadians(rot.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        return listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (sx, sy) ->
            val lx = sx * w / 2; val ly = sy * h / 2
            (cx + lx * c - ly * s) to (cy + lx * s + ly * c)
        }
    }
}

/** Una imagen del propio PDF. [id]: su número en la página; [key]: comprobación de que sigue siendo la misma. */
data class PdfPageImage(val page: Int, val id: Int, val key: String, val geom: ImgGeom)

/**
 * Imágenes del contenido de una página: encontrarlas (también dentro de formularios XObject), quitarlas
 * del contenido y volver a dibujarlas movidas, escaladas o giradas.
 */
object PdfImages {

    /** Dónde está el "Do" de la imagen: en la página (form = null) o dentro de un formulario. */
    private class Found(val image: PDImageXObject, val name: String, val ctm: Matrix, val form: PDFormXObject?, val opIndex: Int)

    private class Finder : PDFStreamEngine() {
        val found = ArrayList<Found>()
        private val counters = ArrayList<IntArray>().apply { add(IntArray(1)) }
        private val forms = ArrayList<PDFormXObject?>().apply { add(null) }
        init { addOperator(Concatenate()); addOperator(Save()); addOperator(Restore()) }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            val idx = counters.last()[0]++
            if (operator.name == "Do") {
                val name = operands.firstOrNull() as? COSName ?: return
                when (val x = runCatching { resources?.getXObject(name) }.getOrNull()) {
                    is PDImageXObject -> found += Found(x, name.name, graphicsState.currentTransformationMatrix.clone(), forms.last(), idx)
                    is PDFormXObject -> if (forms.size < 8) {
                        counters += IntArray(1); forms += x
                        try { runCatching { showForm(x) } } finally { counters.removeAt(counters.size - 1); forms.removeAt(forms.size - 1) }
                    }
                }
            } else super.processOperator(operator, operands)
        }
    }

    private fun find(page: PDPage): List<Found> = Finder().also { runCatching { it.processPage(page) } }.found

    private fun visualSize(page: PDPage): Pair<Float, Float> {
        val box = page.cropBox
        return if (page.rotation % 180 != 0) box.height to box.width else box.width to box.height
    }

    /** Punto del espacio de la página → coordenadas visuales (origen abajo a la izquierda, como se ve). */
    private fun toVisual(page: PDPage, ux: Float, uy: Float): Pair<Float, Float> {
        val b = page.cropBox
        return when (((page.rotation % 360) + 360) % 360) {
            90 -> (uy - b.lowerLeftY) to (b.lowerLeftX + b.width - ux)
            180 -> (b.lowerLeftX + b.width - ux) to (b.lowerLeftY + b.height - uy)
            270 -> (b.lowerLeftY + b.height - uy) to (ux - b.lowerLeftX)
            else -> (ux - b.lowerLeftX) to (uy - b.lowerLeftY)
        }
    }

    private fun geomOf(page: PDPage, m: Matrix): ImgGeom {
        val (_, h) = visualSize(page)
        val o = toVisual(page, m.transformPoint(0f, 0f).x, m.transformPoint(0f, 0f).y)
        val p1 = m.transformPoint(1f, 0f).let { toVisual(page, it.x, it.y) }
        val p2 = m.transformPoint(0f, 1f).let { toVisual(page, it.x, it.y) }
        val ex = (p1.first - o.first) to (p1.second - o.second)
        val ey = (p2.first - o.first) to (p2.second - o.second)
        val w = hypot(ex.first, ex.second); val hh = hypot(ey.first, ey.second)
        val theta = atan2(ex.second, ex.first)                    // sentido antihorario, con y hacia arriba
        val cross = ex.first * ey.second - ex.second * ey.first
        val cxUp = o.first + (ex.first + ey.first) / 2; val cyUp = o.second + (ex.second + ey.second) / 2
        return ImgGeom(cxUp, h - cyUp, w, hh, -Math.toDegrees(theta.toDouble()).toFloat(), cross < 0)
    }

    /** Imágenes de la página (las muy pequeñas se omiten: suelen ser adornos o rellenos). */
    fun list(doc: PDDocument, pageIndex: Int): List<PdfPageImage> {
        val page = doc.getPage(pageIndex)
        return find(page).mapIndexedNotNull { i, f ->
            val g = geomOf(page, f.ctm)
            if (g.w < 6f || g.h < 6f) null else PdfPageImage(pageIndex, i, keyOf(f), g)
        }
    }

    private fun keyOf(f: Found) = "${f.name}:${f.image.width}x${f.image.height}"

    /** La imagen para verla en pantalla, reducida a [maxSide] píxeles como mucho. */
    fun bitmap(doc: PDDocument, pageIndex: Int, id: Int, maxSide: Int = 1400): Bitmap? {
        val f = find(doc.getPage(pageIndex)).getOrNull(id) ?: return null
        var sub = 1
        while (max(f.image.width, f.image.height) / sub > maxSide) sub *= 2
        return runCatching { f.image.getImage(null, sub) }.getOrNull() ?: runCatching { f.image.image }.getOrNull()
    }

    /** Un cambio de una imagen del PDF: nueva posición o borrarla. */
    class Change(val id: Int, val key: String, val geom: ImgGeom?)

    /**
     * Quita del contenido las imágenes cambiadas y dibuja de nuevo las que se movieron, al final de la página
     * (encima del resto, como al arrastrar una imagen en Word).
     */
    fun apply(doc: PDDocument, pageIndex: Int, changes: List<Change>) {
        if (changes.isEmpty()) return
        val page = doc.getPage(pageIndex)
        val found = find(page)
        val targets = changes.mapNotNull { c -> found.getOrNull(c.id)?.takeIf { keyOf(it) == c.key }?.let { it to c } }
        if (targets.isEmpty()) throw java.io.IOException("El PDF cambió y no se encontraron las imágenes movidas.")
        // 1) Quitar cada "Do" de su contenido (la página o el formulario donde está)
        for ((form, list) in targets.groupBy { it.first.form }) {
            val idx = list.map { it.first.opIndex to it.first.name }
            if (form == null) {
                val tokens = removeDo(PDFStreamParser(page), idx) ?: throw java.io.IOException("No se pudo mover la imagen de este PDF.")
                val stream = PDStream(doc)
                stream.createOutputStream(COSName.FLATE_DECODE).use { os -> ContentStreamWriter(os).writeTokens(tokens) }
                page.setContents(stream)
            } else {
                val tokens = removeDo(PDFStreamParser(form as PDContentStream), idx) ?: throw java.io.IOException("No se pudo mover la imagen de este PDF.")
                form.contentStream.createOutputStream(COSName.FLATE_DECODE).use { os -> ContentStreamWriter(os).writeTokens(tokens) }
            }
        }
        // 2) Dibujarlas en su nuevo sitio
        val moved = targets.filter { it.second.geom != null }
        if (moved.isEmpty()) return
        val (_, h) = visualSize(page)
        com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, page, com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for ((f, c) in moved) {
                val g = c.geom!!
                cs.saveGraphicsState()
                cs.transform(visualMatrix(page))
                val t = Math.toRadians(-g.rot.toDouble())
                val exx = (g.w * cos(t)).toFloat(); val exy = (g.w * sin(t)).toFloat()
                val sgn = if (g.flip) -1f else 1f
                val eyx = (-g.h * sin(t)).toFloat() * sgn; val eyy = (g.h * cos(t)).toFloat() * sgn
                val cyUp = h - g.cy
                val ox = g.cx - (exx + eyx) / 2; val oy = cyUp - (exy + eyy) / 2
                cs.drawImage(f.image, Matrix(exx, exy, eyx, eyy, ox, oy))
                cs.restoreGraphicsState()
            }
        }
    }

    /** Matriz que pasa de coordenadas visuales a las de la página, según su rotación. */
    private fun visualMatrix(page: PDPage): Matrix {
        val b = page.cropBox
        return when (((page.rotation % 360) + 360) % 360) {
            90 -> Matrix(0f, 1f, -1f, 0f, b.lowerLeftX + b.width, b.lowerLeftY)
            180 -> Matrix(-1f, 0f, 0f, -1f, b.lowerLeftX + b.width, b.lowerLeftY + b.height)
            270 -> Matrix(0f, -1f, 1f, 0f, b.lowerLeftX, b.lowerLeftY + b.height)
            else -> Matrix(1f, 0f, 0f, 1f, b.lowerLeftX, b.lowerLeftY)
        }
    }

    /** Tokens del contenido sin los "Do" indicados (número de operador y nombre de la imagen). */
    private fun removeDo(parser: PDFStreamParser, ops: List<Pair<Int, String>>): List<Any>? {
        val tokens = ArrayList<Any>()
        while (true) tokens += parser.parseNextToken() ?: break
        val opPos = ArrayList<Int>()
        tokens.forEachIndexed { i, t -> if (t is Operator) opPos += i }
        val drop = HashSet<Int>()
        for ((opi, name) in ops) {
            val pos = opPos.getOrNull(opi) ?: return null
            val op = tokens[pos] as Operator
            val operand = tokens.getOrNull(pos - 1) as? COSName
            if (op.name != "Do" || operand?.name != name) return null
            drop += pos; drop += pos - 1
        }
        return tokens.filterIndexed { i, _ -> i !in drop }
    }
}
