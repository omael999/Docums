package com.docufusion.core.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFCloneUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.PageMode
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.cos
import kotlin.math.sin

/** Un PDF de entrada, con selección opcional de páginas (índices desde 0) y giro extra por página. */
data class PdfInput(
    val file: File,
    val title: String,
    val password: String? = null,
    val pages: List<Int>? = null,
    val extraRotation: Map<Int, Int> = emptyMap(), // posición en [pages] -> grados (90, 180, 270)
)

class PdfPasswordRequiredException(val file: File, val title: String) :
    IOException("\"$title\" está protegido con contraseña")

enum class StampPosition { BOTTOM_CENTER, BOTTOM_RIGHT, TOP_RIGHT, TOP_CENTER, CENTER }

/**
 * Ediciones "Rellenar y firmar" (como en Acrobat). Las posiciones son fracciones (0..1) de la página
 * tal como se ve en pantalla, medidas desde la esquina superior izquierda.
 */
sealed class PdfEdit(val page: Int) {
    /** [group]: cambios que se hicieron juntos (un párrafo escrito directamente), para deshacerlos a la vez. */
    class Text(page: Int, val x: Float, val y: Float, val text: String, val sizePt: Float = 12f, val rgb: Int = 0x1A1A1A,
               val group: String? = null, val bold: Boolean = false, val italic: Boolean = false, val serif: Boolean = false) : PdfEdit(page)
    /** Imagen: [w] y [h] en fracciones del ancho y alto de la página ([h] null = mantener la proporción). */
    class Image(page: Int, val x: Float, val y: Float, val w: Float, val file: File, val h: Float? = null, val rot: Float = 0f) : PdfEdit(page)
    /** Imagen del propio PDF movida, escalada o girada ([geom] en puntos; null = borrada). */
    class MoveImage(page: Int, val image: PdfPageImage, val geom: ImgGeom?) : PdfEdit(page)
    /** WordArt: texto decorado con el estilo de la galería, esquina superior izquierda en (x, y). */
    class WordArt(page: Int, val x: Float, val y: Float, val text: String, val style: com.docufusion.core.office.WordArtStyle,
                  val sizePt: Float) : PdfEdit(page)
    class Highlight(page: Int, val x: Float, val y: Float, val w: Float, val h: Float, val rgb: Int = 0xFFE34D) : PdfEdit(page)
    class Note(page: Int, val x: Float, val y: Float, val text: String) : PdfEdit(page)
    class Stamp(page: Int, val x: Float, val y: Float, val label: String, val rgb: Int = 0xC62828) : PdfEdit(page)
    /** Cambia el texto de una línea existente del PDF (vacío = borrarla). */
    class ReplaceText(page: Int, val line: PdfTextLine, val text: String, val group: String? = null,
                      /** Renglones con el formato de cada trozo (null = todo con el formato de la línea). */
                      val pieces: List<PdfPiece>? = null,
                      /** Tamaño de la letra respecto al original (menos de 1 = se redujo para que quepa). */
                      val scale: Float = 1f) : PdfEdit(page)
}

/**
 * Operaciones PDF sobre PdfBox-Android.
 *
 * Para que la app no se cierre con PDF grandes:
 *  - todo trabaja con archivos (nunca se cargan PDF completos en memoria),
 *  - PdfBox usa archivos temporales en [tempDir] en lugar de RAM,
 *  - al unir se abre un documento fuente cada vez y se cierra al terminar con él.
 * Llama siempre a estas funciones desde un hilo de fondo (Dispatchers.IO).
 */
class PdfTools(private val tempDir: File) {

    private fun mem(): MemoryUsageSetting = MemoryUsageSetting.setupTempFileOnly().setTempDir(tempDir)

    fun load(file: File, password: String?, title: String = file.name): PDDocument = try {
        PDDocument.load(file, password ?: "", mem())
    } catch (e: InvalidPasswordException) {
        throw PdfPasswordRequiredException(file, title)
    }

    fun pageCount(file: File, password: String? = null): Int = load(file, password).use { it.numberOfPages }

    fun isPasswordProtected(file: File): Boolean = try {
        PDDocument.load(file, "", mem()).use { false }
    } catch (e: InvalidPasswordException) { true }

    // ------------------------------------------------------------------ unir / organizar

    /**
     * Une los PDF en [output]. Las páginas se copian tal cual (contenido, fuentes incrustadas,
     * imágenes, enlaces y anotaciones), así que el resultado se ve idéntico a los originales.
     */
    fun merge(
        inputs: List<PdfInput>,
        output: File,
        addBookmarks: Boolean = true,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) {
        require(inputs.isNotEmpty())
        PDDocument(mem()).use { dest ->
            val cloner = PDFCloneUtility(dest)
            val outline = PDDocumentOutline()
            for ((i, input) in inputs.withIndex()) {
                load(input.file, input.password, input.title).use { src ->
                    if (src.isEncrypted) src.isAllSecurityToBeRemoved = true
                    val first = copyPages(src, dest, cloner, input)
                    if (addBookmarks && first != null) {
                        val item = PDOutlineItem()
                        item.title = input.title
                        item.setDestination(first)
                        outline.addLast(item)
                    }
                }
                onProgress(i + 1, inputs.size)
            }
            if (addBookmarks && inputs.size > 1) {
                dest.documentCatalog.documentOutline = outline
                dest.documentCatalog.pageMode = PageMode.USE_OUTLINES
            }
            dest.documentInformation.creator = "Docums"
            output.parentFile?.mkdirs()
            dest.save(output)
        }
    }

    /** Reordena, gira, duplica o elimina páginas: [order] son los índices originales en el nuevo orden. */
    fun organize(input: File, password: String?, order: List<Int>, rotations: Map<Int, Int>, output: File) {
        require(order.isNotEmpty()) { "El documento debe conservar al menos una página" }
        merge(listOf(PdfInput(input, input.name, password, order, rotations)), output, addBookmarks = false)
    }

    /** Extrae las páginas indicadas a un PDF nuevo. */
    fun extract(input: File, password: String?, pages: List<Int>, output: File) =
        merge(listOf(PdfInput(input, input.name, password, pages)), output, addBookmarks = false)

    /** Divide el PDF en un archivo por cada página. */
    fun splitEachPage(input: File, password: String?, outDir: File, baseName: String): List<File> {
        val n = pageCount(input, password)
        outDir.mkdirs()
        return (0 until n).map { i ->
            File(outDir, "$baseName - pagina ${i + 1}.pdf").also { extract(input, password, listOf(i), it) }
        }
    }

    private fun copyPages(src: PDDocument, dest: PDDocument, cloner: PDFCloneUtility, input: PdfInput): PDPage? {
        val indices = input.pages ?: (0 until src.numberOfPages).toList()
        val pageMap = IdentityHashMap<COSDictionary, COSDictionary>()
        val created = ArrayList<Pair<PDPage, PDPage>>()
        var first: PDPage? = null

        // 1) Páginas sin /Parent ni /Annots (si no, el clonado arrastraría el PDF entero).
        for ((pos, idx) in indices.withIndex()) {
            if (idx !in 0 until src.numberOfPages) continue
            val page = src.getPage(idx)
            val shallow = shallowCopy(page.cosObject, N_PARENT, N_ANNOTS, N_STRUCT_PARENTS)
            val newDict = cloner.cloneForNewDocument(shallow) as COSDictionary
            val newPage = PDPage(newDict)
            // Atributos heredables (pueden venir del árbol de páginas, no de la página).
            newPage.mediaBox = page.mediaBox
            newPage.cropBox = page.cropBox
            val extra = input.extraRotation[pos] ?: 0
            newPage.rotation = ((page.rotation + extra) % 360 + 360) % 360
            val res = page.resources
            newPage.resources = if (res != null) PDResources(cloner.cloneForNewDocument(res.cosObject) as COSDictionary) else PDResources()
            dest.addPage(newPage)
            if (!pageMap.containsKey(page.cosObject)) pageMap[page.cosObject] = newDict
            created.add(page to newPage)
            if (first == null) first = newPage
        }

        // 2) Anotaciones (enlaces, notas, firmas visibles…) apuntando a las páginas nuevas.
        for ((orig, copy) in created) {
            val annots = orig.cosObject.getDictionaryObject(N_ANNOTS) as? COSArray ?: continue
            val newAnnots = COSArray()
            for (k in 0 until annots.size()) {
                val a = annots.getObject(k) as? COSDictionary ?: continue
                if ((a.getDictionaryObject(N_SUBTYPE) as? COSName)?.name == "Popup") continue
                val ac = shallowCopy(a, N_P, N_PARENT, N_POPUP, N_IRT)
                // Destinos internos: se re-apuntan a la página copiada o se eliminan.
                if (ac.getItem(N_DEST) != null) {
                    val d = remapDestination(a.getDictionaryObject(N_DEST), pageMap)
                    if (d == null) ac.removeItem(N_DEST) else ac.setItem(N_DEST, d)
                }
                (a.getDictionaryObject(N_A) as? COSDictionary)?.let { action ->
                    if ((action.getDictionaryObject(N_S) as? COSName)?.name == "GoTo") {
                        val d = remapDestination(action.getDictionaryObject(N_D), pageMap)
                        if (d == null) ac.removeItem(N_A) else {
                            val na = shallowCopy(action, N_NEXT); na.setItem(N_D, d); ac.setItem(N_A, na)
                        }
                    }
                }
                val cloned = try { cloner.cloneForNewDocument(ac) as COSDictionary } catch (e: IOException) { continue }
                cloned.setItem(N_P, copy.cosObject)
                newAnnots.add(cloned)
            }
            if (newAnnots.size() > 0) copy.cosObject.setItem(N_ANNOTS, newAnnots)
        }
        return first
    }

    private fun shallowCopy(d: COSDictionary, vararg skip: COSName): COSDictionary {
        val c = COSDictionary()
        for (k in d.keySet()) if (skip.none { it == k }) c.setItem(k, d.getItem(k))
        return c
    }

    private fun remapDestination(dest: COSBase?, pageMap: Map<COSDictionary, COSDictionary>): COSBase? {
        val arr = (dest as? COSObject)?.`object` ?: dest
        if (arr is COSArray && arr.size() > 0) {
            val target = arr.getObject(0) as? COSDictionary ?: return arr
            val mapped = pageMap[target] ?: return null
            val n = COSArray()
            n.add(mapped)
            for (i in 1 until arr.size()) n.add(arr.get(i))
            return n
        }
        return null // destinos con nombre: el árbol de nombres no se copia
    }

    // ------------------------------------------------------------------ texto e imágenes sobre páginas

    /** Añade "Página X de Y" (o el formato indicado con {n} y {total}). */
    fun addPageNumbers(
        input: File, password: String?, output: File,
        format: String = "Página {n} de {total}",
        position: StampPosition = StampPosition.BOTTOM_CENTER,
        fontSize: Float = 10f,
        startAt: Int = 1,
    ) = editAndSave(input, password, output) { doc ->
        val font = loadFont(doc)
        val total = doc.numberOfPages
        for ((i, page) in doc.pages.withIndex()) {
            val text = safeText(font, format.replace("{n}", (i + startAt).toString()).replace("{total}", total.toString()))
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                val (w, h) = visualSize(page)
                val tw = font.getStringWidth(text) / 1000f * fontSize
                val margin = 24f
                val (x, y) = when (position) {
                    StampPosition.BOTTOM_CENTER -> (w - tw) / 2 to margin
                    StampPosition.BOTTOM_RIGHT -> (w - tw - margin) to margin
                    StampPosition.TOP_RIGHT -> (w - tw - margin) to (h - margin - fontSize)
                    StampPosition.TOP_CENTER -> (w - tw) / 2 to (h - margin - fontSize)
                    StampPosition.CENTER -> (w - tw) / 2 to (h / 2)
                }
                cs.setNonStrokingColor(0.25f, 0.25f, 0.25f)
                drawText(cs, page, font, fontSize, text, x, y, 0.0)
            }
        }
    }

    /** Marca de agua de texto en diagonal y semitransparente en todas las páginas. */
    fun addWatermark(
        input: File, password: String?, output: File, text: String,
        opacity: Float = 0.18f, angleDegrees: Double = 45.0, colorRgb: Int = 0xC00000,
    ) = editAndSave(input, password, output) { doc ->
        val font = loadFont(doc)
        val safe = safeText(font, text)
        val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = opacity }
        for (page in doc.pages) {
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                val (w, h) = visualSize(page)
                val size = (minOf(w, h) / 8f).coerceIn(24f, 96f)
                val tw = font.getStringWidth(safe) / 1000f * size
                val a = Math.toRadians(angleDegrees)
                val x = (w / 2 - cos(a) * tw / 2 + sin(a) * size / 3).toFloat()
                val y = (h / 2 - sin(a) * tw / 2 - cos(a) * size / 3).toFloat()
                cs.setGraphicsStateParameters(gs)
                cs.setNonStrokingColor((colorRgb shr 16 and 255) / 255f, (colorRgb shr 8 and 255) / 255f, (colorRgb and 255) / 255f)
                drawText(cs, page, font, size, safe, x, y, a)
            }
        }
    }

    /** Estampa una imagen (p. ej. una firma) en una página. [widthFraction] = ancho relativo a la página. */
    fun stampImage(
        input: File, password: String?, output: File, image: File, pageIndex: Int,
        position: StampPosition = StampPosition.BOTTOM_RIGHT, widthFraction: Float = 0.3f,
    ) = editAndSave(input, password, output) { doc ->
        val page = doc.getPage(pageIndex.coerceIn(0, doc.numberOfPages - 1))
        val bmp = decodeSampled(image, 1600) ?: throw IOException("No se pudo leer la imagen")
        val img = LosslessFactory.createFromImage(doc, bmp) // conserva transparencia (PNG)
        bmp.recycle()
        val (w, h) = visualSize(page)
        val iw = w * widthFraction
        val ih = iw * img.height / img.width
        val m = 36f
        val (x, y) = when (position) {
            StampPosition.BOTTOM_RIGHT -> (w - iw - m) to m
            StampPosition.BOTTOM_CENTER -> (w - iw) / 2 to m
            StampPosition.TOP_RIGHT -> (w - iw - m) to (h - ih - m)
            StampPosition.TOP_CENTER -> (w - iw) / 2 to (h - ih - m)
            StampPosition.CENTER -> (w - iw) / 2 to (h - ih) / 2
        }
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            applyVisualTransform(cs, page)
            cs.drawImage(img, x, y, iw, ih)
            cs.restoreGraphicsState()
        }
    }

    // ------------------------------------------------------------------ rellenar, firmar y editar texto

    /** WordArt en PDF: sombra, relleno (liso o degradado) y contorno, en letra gruesa. */
    private fun drawWordArt(cs: PDPageContentStream, doc: PDDocument, e: PdfEdit.WordArt, w: Float, h: Float, fallback: () -> PDFont) {
        val st = e.style
        val bold: PDFont = PDType1Font.HELVETICA_BOLD
        val lines = e.text.split('\n')
        val f: PDFont = if (lines.all { l -> runCatching { bold.encode(l); true }.getOrDefault(false) }) bold else fallback()
        val size = e.sizePt
        val leading = size * 1.15f
        val left = e.x * w
        fun widthOf(l: String) = runCatching { f.getStringWidth(l) / 1000f * size }.getOrDefault(l.length * size * 0.6f)
        val boxW = lines.maxOf { widthOf(it) }
        fun color(hex: String) = hex.toInt(16).let { floatArrayOf((it shr 16 and 255) / 255f, (it shr 8 and 255) / 255f, (it and 255) / 255f) }
        fun drawText(dx: Float, dy: Float, mode: com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode) {
            cs.beginText(); cs.setFont(f, size); cs.setRenderingMode(mode)
            var baseline = h - e.y * h - size * 0.9f
            for (l in lines) {
                val x = left + (boxW - widthOf(l)) / 2f
                cs.setTextMatrix(Matrix.getTranslateInstance(x + dx, baseline + dy))
                cs.showText(l)
                baseline -= leading
            }
            cs.endText()
        }
        val fill = color(st.fill)
        if (st.shadow) {
            cs.saveGraphicsState()
            cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.4f })
            cs.setNonStrokingColor(0f, 0f, 0f)
            drawText(size * 0.05f, -size * 0.05f, com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.FILL)
            cs.restoreGraphicsState()
        }
        cs.saveGraphicsState()
        if (st.fill2 != null) {
            // Degradado de arriba abajo: el texto recorta un sombreado lineal
            drawText(0f, 0f, com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER_CLIP)
            val top = h - e.y * h; val bottom = top - leading * lines.size
            val fn = COSDictionary().apply {
                setInt(COSName.FUNCTION_TYPE, 2)
                setItem(COSName.DOMAIN, COSArray().apply { add(com.tom_roush.pdfbox.cos.COSFloat(0f)); add(com.tom_roush.pdfbox.cos.COSFloat(1f)) })
                setItem(COSName.C0, COSArray().apply { fill.forEach { add(com.tom_roush.pdfbox.cos.COSFloat(it)) } })
                setItem(COSName.C1, COSArray().apply { color(st.fill2).forEach { add(com.tom_roush.pdfbox.cos.COSFloat(it)) } })
                setInt(COSName.N, 1)
            }
            val sh = com.tom_roush.pdfbox.pdmodel.graphics.shading.PDShadingType2(COSDictionary())
            sh.setShadingType(com.tom_roush.pdfbox.pdmodel.graphics.shading.PDShading.SHADING_TYPE2)
            sh.setColorSpace(PDDeviceRGB.INSTANCE)
            sh.setCoords(COSArray().apply { listOf(left, top, left, bottom).forEach { add(com.tom_roush.pdfbox.cos.COSFloat(it)) } })
            sh.setExtend(COSArray().apply { add(com.tom_roush.pdfbox.cos.COSBoolean.TRUE); add(com.tom_roush.pdfbox.cos.COSBoolean.TRUE) })
            sh.setFunction(com.tom_roush.pdfbox.pdmodel.common.function.PDFunctionType2(fn))
            cs.shadingFill(sh)
        } else {
            cs.setNonStrokingColor(fill[0], fill[1], fill[2])
            drawText(0f, 0f, com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.FILL)
        }
        cs.restoreGraphicsState()
        st.outline?.let { o ->
            cs.saveGraphicsState()
            val oc = color(o)
            cs.setStrokingColor(oc[0], oc[1], oc[2])
            cs.setLineWidth(st.outlineWidthPt.coerceAtLeast(0.5f) * size / 40f)
            drawText(0f, 0f, com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.STROKE)
            cs.restoreGraphicsState()
        }
    }

    /** Líneas de texto editables de una página. */
    fun textLines(input: File, password: String?, pageIndex: Int): List<PdfTextLine> =
        load(input, password).use { doc -> PdfTextEditor.lines(doc, pageIndex.coerceIn(0, doc.numberOfPages - 1)) }

    /** Imágenes del propio PDF en una página (para seleccionarlas, moverlas, escalarlas o girarlas). */
    fun pageImages(input: File, password: String?, pageIndex: Int): List<PdfPageImage> =
        load(input, password).use { doc -> PdfImages.list(doc, pageIndex.coerceIn(0, doc.numberOfPages - 1)) }

    fun imageBitmap(input: File, password: String?, pageIndex: Int, id: Int): Bitmap? =
        load(input, password).use { doc -> PdfImages.bitmap(doc, pageIndex.coerceIn(0, doc.numberOfPages - 1), id) }

    /** Aplica todas las ediciones en una sola pasada y guarda el resultado en [output]. */
    fun applyEdits(input: File, password: String?, output: File, edits: List<PdfEdit>) =
        editAndSave(input, password, output) { doc -> applyTo(doc, edits) }

    /**
     * Vista previa real de una página con sus cambios de texto: un PDF de una sola página en [output],
     * hecho igual que al guardar (el texto se cambia en el propio contenido, sin tapar nada).
     */
    fun previewPage(input: File, password: String?, pageIndex: Int, edits: List<PdfEdit>, output: File) =
        editAndSave(input, password, output) { doc ->
            val pi = pageIndex.coerceIn(0, doc.numberOfPages - 1)
            applyTo(doc, edits.filter { it.page == pageIndex })
            for (i in doc.numberOfPages - 1 downTo 0) if (i != pi) doc.removePage(i)
        }

    /** Programa de la letra de un trozo de una línea (para escribir con ella en la pantalla) o null si no sirve. */
    fun lineFont(input: File, password: String?, pageIndex: Int, lineId: Int, span: Int = 0): ByteArray? = lineFonts(input, password, pageIndex, listOf(lineId to span))[0]

    /** Lo mismo para varios trozos (línea, trozo) con una sola lectura del PDF. */
    fun lineFonts(input: File, password: String?, pageIndex: Int, wanted: List<Pair<Int, Int>>): List<ByteArray?> =
        runCatching { load(input, password).use { doc -> PdfTextEditor.fontPrograms(doc, pageIndex.coerceIn(0, doc.numberOfPages - 1), wanted) } }.getOrDefault(wanted.map { null })

    private fun applyTo(doc: PDDocument, edits: List<PdfEdit>) {
        val font by lazy { loadFont(doc) }
        for ((pageIndex, list) in edits.groupBy { it.page }) {
            val pi = pageIndex.coerceIn(0, doc.numberOfPages - 1)
            val page = doc.getPage(pi)
            val (w, h) = visualSize(page)
            // Primero el texto propio del PDF (necesita el contenido original de la página)
            val replaced = list.filterIsInstance<PdfEdit.ReplaceText>()
            if (replaced.isNotEmpty()) PdfTextEditor.replace(
                doc, pi, replaced.associateBy { it.line.id }.values.map { LineChange(it.line.id, it.line.text, it.text, it.pieces, it.scale) },
            ) { font }
            // Imágenes del PDF movidas o borradas (solo cuenta el último cambio de cada una)
            val moves = list.filterIsInstance<PdfEdit.MoveImage>().associateBy { it.image.id }.values
            if (moves.isNotEmpty()) PdfImages.apply(doc, pi, moves.map { PdfImages.Change(it.image.id, it.image.key, it.geom) })
            val notes = list.filterIsInstance<PdfEdit.Note>()
            val drawn = list.filter { it !is PdfEdit.Note && it !is PdfEdit.ReplaceText && it !is PdfEdit.MoveImage }
            if (drawn.isNotEmpty()) PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                for (e in drawn) {
                    cs.saveGraphicsState()
                    applyVisualTransform(cs, page)
                    when (e) {
                        is PdfEdit.Highlight -> {
                            cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.38f })
                            setFill(cs, e.rgb)
                            cs.addRect(e.x * w, h - (e.y + e.h) * h, e.w * w, e.h * h)
                            cs.fill()
                        }
                        is PdfEdit.Text -> {
                            setFill(cs, e.rgb)
                            var baseline = h - e.y * h - e.sizePt * 0.85f
                            // Con su estilo (negrita, cursiva, con o sin remates) si la fuente estándar tiene sus letras
                            val std = styledFont(e.serif, e.bold, e.italic)
                            val f = if (runCatching { std.encode(e.text.replace("\n", "")); true }.getOrDefault(false)) std else font
                            for (line in e.text.split('\n')) {
                                cs.beginText(); cs.setFont(f, e.sizePt)
                                cs.newLineAtOffset(e.x * w, baseline)
                                cs.showText(safeText(f, line)); cs.endText()
                                baseline -= e.sizePt * 1.25f
                            }
                        }
                        is PdfEdit.Image -> {
                            val bmp = decodeSampled(e.file, 1600) ?: continue
                            val jpg = e.file.extension.lowercase().let { it == "jpg" || it == "jpeg" }
                            val img = if (jpg) JPEGFactory.createFromImage(doc, bmp, 0.88f) else LosslessFactory.createFromImage(doc, bmp)
                            bmp.recycle()
                            val iw = e.w * w
                            val ih = e.h?.let { it * h } ?: (iw * img.height / img.width)
                            if (e.rot != 0f) {
                                // Girada alrededor de su centro (en el sentido de las agujas del reloj, como se ve)
                                val cx = e.x * w + iw / 2; val cy = h - e.y * h - ih / 2
                                cs.transform(Matrix.getTranslateInstance(cx, cy))
                                cs.transform(Matrix.getRotateInstance(Math.toRadians(-e.rot.toDouble()), 0f, 0f))
                                cs.drawImage(img, -iw / 2, -ih / 2, iw, ih)
                            } else cs.drawImage(img, e.x * w, h - e.y * h - ih, iw, ih)
                        }
                        is PdfEdit.WordArt -> drawWordArt(cs, doc, e, w, h) { font }
                        is PdfEdit.Stamp -> {
                            val size = 18f
                            val text = safeText(font, e.label)
                            val tw = font.getStringWidth(text) / 1000f * size
                            val bx = e.x * w; val top = h - e.y * h
                            cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.9f; strokingAlphaConstant = 0.9f })
                            setStroke(cs, e.rgb); cs.setLineWidth(2.5f)
                            cs.addRect(bx, top - size * 1.9f, tw + size * 1.2f, size * 1.9f); cs.stroke()
                            setFill(cs, e.rgb)
                            cs.beginText(); cs.setFont(font, size); cs.newLineAtOffset(bx + size * 0.6f, top - size * 1.32f)
                            cs.showText(text); cs.endText()
                        }
                        is PdfEdit.Note, is PdfEdit.ReplaceText, is PdfEdit.MoveImage -> {}
                    }
                    cs.restoreGraphicsState()
                }
            }
            // Notas: anotaciones de comentario estándar (se pueden abrir y leer en cualquier lector de PDF)
            for (n in notes) {
                val (ux, uy) = visualToUser(page, n.x * w, h - n.y * h)
                val a = PDAnnotationText()
                a.name = PDAnnotationText.NAME_COMMENT
                a.contents = n.text
                a.titlePopup = "Docums"
                a.rectangle = PDRectangle(ux, uy - 24f, 24f, 24f)
                a.color = PDColor(floatArrayOf(1f, 0.85f, 0.2f), PDDeviceRGB.INSTANCE)
                a.isPrinted = true
                a.setPage(page)
                runCatching { a.constructAppearances(doc) }
                page.annotations.add(a)
            }
        }
    }

    private fun setFill(cs: PDPageContentStream, rgb: Int) =
        cs.setNonStrokingColor((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)

    private fun setStroke(cs: PDPageContentStream, rgb: Int) =
        cs.setStrokingColor((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)

    /** Punto visual (origen abajo a la izquierda de la página tal como se ve) -> coordenadas de la página. */
    private fun visualToUser(page: PDPage, vx: Float, vy: Float): Pair<Float, Float> {
        val b = page.cropBox
        return when (page.rotation) {
            90 -> (b.lowerLeftX + b.width - vy) to (b.lowerLeftY + vx)
            180 -> (b.lowerLeftX + b.width - vx) to (b.lowerLeftY + b.height - vy)
            270 -> (b.lowerLeftX + vy) to (b.lowerLeftY + b.height - vx)
            else -> (b.lowerLeftX + vx) to (b.lowerLeftY + vy)
        }
    }

    // ------------------------------------------------------------------ seguridad

    fun protect(input: File, password: String?, output: File, userPassword: String, ownerPassword: String,
                allowPrint: Boolean = true, allowCopy: Boolean = false) =
        editAndSave(input, password, output) { doc ->
            val ap = AccessPermission().apply {
                setCanPrint(allowPrint)
                setCanExtractContent(allowCopy)
                setCanModify(false)
            }
            val policy = StandardProtectionPolicy(ownerPassword.ifEmpty { userPassword + "_owner" }, userPassword, ap)
            policy.setEncryptionKeyLength(128)
            policy.setPreferAES(true)
            doc.protect(policy)
        }

    fun removePassword(input: File, password: String, output: File) =
        editAndSave(input, password, output) { doc -> doc.isAllSecurityToBeRemoved = true }

    // ------------------------------------------------------------------ imágenes a PDF

    /** Crea un PDF A4 con una imagen por página (fotos de documentos, capturas…). */
    fun imagesToPdf(images: List<File>, output: File, onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        PDDocument(mem()).use { doc ->
            for ((i, f) in images.withIndex()) {
                val bmp = decodeSampled(f, 2480) ?: continue
                val landscape = bmp.width > bmp.height
                val box = if (landscape) PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width) else PDRectangle.A4
                val page = PDPage(box)
                doc.addPage(page)
                val img = JPEGFactory.createFromImage(doc, bmp, 0.85f)
                bmp.recycle()
                val m = 18f
                val scale = minOf((box.width - 2 * m) / img.width, (box.height - 2 * m) / img.height)
                val w = img.width * scale
                val h = img.height * scale
                PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, (box.width - w) / 2, (box.height - h) / 2, w, h) }
                onProgress(i + 1, images.size)
            }
            if (doc.numberOfPages == 0) throw IOException("Ninguna imagen se pudo leer")
            doc.save(output)
        }
    }

    // ------------------------------------------------------------------ comprimir

    /**
     * Reduce el peso del PDF volviendo a guardar sus fotos más pequeñas y en JPEG (el texto y los dibujos
     * no cambian). Las imágenes con transparencia o máscara se dejan igual. Nunca devuelve un archivo
     * más grande que el original.
     */
    fun compress(input: File, password: String?, output: File, level: CompressLevel, grayscale: Boolean = false,
                 onProgress: (Int, Int) -> Unit = { _, _ -> }): CompressResult {
        var count = 0
        editAndSave(input, password, output) { doc ->
            val done = IdentityHashMap<COSBase, com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject>()
            val seen = java.util.Collections.newSetFromMap(IdentityHashMap<COSBase, Boolean>())
            val n = doc.numberOfPages
            for ((i, page) in doc.pages.withIndex()) {
                page.resources?.let { count += shrinkImages(doc, it, level, grayscale, done, seen) }
                onProgress(i + 1, n)
            }
        }
        if (output.length() >= input.length() && password == null) input.copyTo(output, overwrite = true)
        return CompressResult(input.length(), output.length(), count)
    }

    private fun shrinkImages(doc: PDDocument, res: PDResources, level: CompressLevel, gray: Boolean,
                             done: IdentityHashMap<COSBase, com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject>,
                             seen: MutableSet<COSBase>): Int {
        var count = 0
        for (name in res.xObjectNames.toList()) {
            val x = runCatching { res.getXObject(name) }.getOrNull() ?: continue
            when (x) {
                is com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject ->
                    if (seen.add(x.cosObject)) x.resources?.let { count += shrinkImages(doc, it, level, gray, done, seen) }
                is com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject -> {
                    val prev = done[x.cosObject]
                    if (prev != null) { res.put(name, prev); continue }
                    val small = runCatching { shrinkOne(doc, x, level, gray) }.getOrNull() ?: continue
                    done[x.cosObject] = small
                    res.put(name, small)
                    count++
                }
            }
        }
        return count
    }

    private fun shrinkOne(doc: PDDocument, x: com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject,
                          level: CompressLevel, gray: Boolean): com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject? {
        val d = x.cosObject
        if (x.isStencil || x.bitsPerComponent <= 1) return null
        if (d.getDictionaryObject(COSName.MASK) != null) return null
        // Con transparencia solo se comprime si la máscara es del todo opaca (pasa mucho en PDF hechos en teléfonos)
        if (d.getDictionaryObject(COSName.SMASK) != null && !opaqueMask(x)) return null
        if (x.width.toLong() * x.height < 160L * 160L) return null
        val before = d.length
        val bmp = x.image ?: return null
        val k = minOf(1f, level.maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        var out = if (k < 1f) Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * k).toInt()), maxOf(1, (bmp.height * k).toInt()), true) else bmp
        if (gray) out = toGray(out)
        val img = JPEGFactory.createFromImage(doc, out, level.quality)
        if (out !== bmp) out.recycle()
        bmp.recycle()
        // Solo si de verdad pesa menos
        return img.takeIf { it.cosObject.length < before * 0.92 }
    }

    private fun opaqueMask(x: com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject): Boolean = runCatching {
        val m = x.softMask ?: return true
        val b = m.image ?: return false
        val w = b.width; val h = b.height
        val row = IntArray(w)
        var y = 0
        var opaque = true
        while (y < h && opaque) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            // Máscara en gris: blanco = opaco
            for (i in 0 until w step 3) {
                val v = if (b.config == Bitmap.Config.ALPHA_8) row[i] ushr 24 else row[i] and 0xFF
                if (v < 250) { opaque = false; break }
            }
            y += 3
        }
        b.recycle()
        opaque
    }.getOrDefault(false)

    private fun toGray(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint().apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        }
        c.drawBitmap(src, 0f, 0f, p)
        return out
    }

    // ------------------------------------------------------------------ texto reconocido (OCR)

    /**
     * Añade a cada página una capa de texto invisible con las líneas reconocidas, para que el PDF
     * escaneado se pueda buscar, seleccionar y copiar. El aspecto de las páginas no cambia.
     */
    fun addTextLayer(input: File, password: String?, output: File, pages: Map<Int, List<OcrLine>>) =
        editAndSave(input, password, output) { doc -> addTextLayer(doc, pages) }

    /** Lo mismo sobre un PDF ya abierto. */
    fun addTextLayer(doc: PDDocument, pages: Map<Int, List<OcrLine>>) {
        val font = loadFont(doc)
        for ((pi, lines) in pages) {
            val page = doc.pages.takeIf { pi in 0 until doc.numberOfPages }?.get(pi) ?: continue
            if (lines.isEmpty()) continue
            val (pw, ph) = visualSize(page)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                applyVisualTransform(cs, page)
                cs.beginText()
                cs.setRenderingMode(com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER)
                for (l in lines) {
                    val text = safeText(font, l.text.replace(Regex("\\s+"), " ").trim())
                    if (text.isBlank()) continue
                    val size = (l.h * ph * 0.82f).coerceIn(2f, 200f)
                    val natural = runCatching { font.getStringWidth(text) / 1000f * size }.getOrNull() ?: continue
                    if (natural <= 0f) continue
                    val scale = (l.w * pw / natural * 100f).coerceIn(10f, 1000f)
                    cs.setFont(font, size)
                    cs.setHorizontalScaling(scale)
                    cs.setTextMatrix(Matrix(1f, 0f, 0f, 1f, l.x * pw, ph - (l.y + l.h) * ph + l.h * ph * 0.2f))
                    runCatching { cs.showText(text) }
                }
                cs.endText()
            }
        }
    }

    // ------------------------------------------------------------------ utilidades

    private inline fun editAndSave(input: File, password: String?, output: File, block: (PDDocument) -> Unit) {
        load(input, password).use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            block(doc)
            output.parentFile?.mkdirs()
            doc.save(output)
        }
    }

    /** Fuente Unicode del sistema (Roboto) incrustada como subconjunto; si falla, Helvetica. */
    private fun styledFont(serif: Boolean, bold: Boolean, italic: Boolean): com.tom_roush.pdfbox.pdmodel.font.PDType1Font = when {
        serif && bold && italic -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.TIMES_BOLD_ITALIC
        serif && bold -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.TIMES_BOLD
        serif && italic -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.TIMES_ITALIC
        serif -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.TIMES_ROMAN
        bold && italic -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD_OBLIQUE
        bold -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD
        italic -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_OBLIQUE
        else -> com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA
    }

    private fun loadFont(doc: PDDocument): PDFont {
        for (path in listOf("/system/fonts/Roboto-Regular.ttf", "/system/fonts/NotoSans-Regular.ttf", "/system/fonts/DroidSans.ttf")) {
            val f = File(path)
            if (f.exists()) runCatching { return PDType0Font.load(doc, f) }
        }
        return PDType1Font.HELVETICA
    }

    /** Quita caracteres que la fuente no puede dibujar (evita excepciones). */
    private fun safeText(font: PDFont, text: String): String = buildString {
        for (ch in text) {
            val ok = runCatching { font.getStringWidth(ch.toString()); true }.getOrDefault(false)
            append(if (ok) ch else '?')
        }
    }

    /** Tamaño de la página tal como se ve en pantalla (teniendo en cuenta /Rotate). */
    private fun visualSize(page: PDPage): Pair<Float, Float> {
        val box = page.cropBox
        return if (page.rotation % 180 != 0) box.height to box.width else box.width to box.height
    }

    /** Convierte coordenadas "visuales" en coordenadas de la página, según su rotación. */
    private fun applyVisualTransform(cs: PDPageContentStream, page: PDPage) {
        val b = page.cropBox
        val m = when (page.rotation) {
            90 -> Matrix(0f, 1f, -1f, 0f, b.lowerLeftX + b.width, b.lowerLeftY)
            180 -> Matrix(-1f, 0f, 0f, -1f, b.lowerLeftX + b.width, b.lowerLeftY + b.height)
            270 -> Matrix(0f, -1f, 1f, 0f, b.lowerLeftX, b.lowerLeftY + b.height)
            else -> Matrix(1f, 0f, 0f, 1f, b.lowerLeftX, b.lowerLeftY)
        }
        cs.transform(m)
    }

    private fun drawText(cs: PDPageContentStream, page: PDPage, font: PDFont, size: Float, text: String,
                         x: Float, y: Float, angle: Double) {
        cs.saveGraphicsState()
        applyVisualTransform(cs, page)
        cs.beginText()
        cs.setFont(font, size)
        cs.setTextMatrix(Matrix.getRotateInstance(angle, x, y))
        cs.showText(text)
        cs.endText()
        cs.restoreGraphicsState()
    }

    private fun decodeSampled(f: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private val N_PARENT = COSName.getPDFName("Parent")
        private val N_ANNOTS = COSName.getPDFName("Annots")
        private val N_STRUCT_PARENTS = COSName.getPDFName("StructParents")
        private val N_SUBTYPE = COSName.getPDFName("Subtype")
        private val N_P = COSName.getPDFName("P")
        private val N_POPUP = COSName.getPDFName("Popup")
        private val N_IRT = COSName.getPDFName("IRT")
        private val N_DEST = COSName.getPDFName("Dest")
        private val N_A = COSName.getPDFName("A")
        private val N_S = COSName.getPDFName("S")
        private val N_D = COSName.getPDFName("D")
        private val N_NEXT = COSName.getPDFName("Next")
    }
}

/** Cuánto se reduce el PDF: tamaño máximo de las fotos (lado largo, en píxeles) y calidad JPEG. */
enum class CompressLevel(val label: String, val detail: String, val maxSide: Int, val quality: Float) {
    LIGHT("Ligera", "Casi sin diferencia visible", 2400, 0.85f),
    RECOMMENDED("Recomendada", "Buen equilibrio entre peso y calidad", 1600, 0.7f),
    STRONG("Máxima", "El menor peso; fotos algo más suaves", 1100, 0.5f),
}

data class CompressResult(val before: Long, val after: Long, val images: Int) {
    val saved: Float get() = if (before <= 0) 0f else (1f - after.toFloat() / before).coerceAtLeast(0f)
}

/** Línea de texto reconocida, en fracciones de la página (origen arriba a la izquierda). */
data class OcrLine(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)
