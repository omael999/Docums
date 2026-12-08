package com.docufusion.core.pdf

import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Imágenes de un PDF: se encuentran (también dentro de formularios), se mueven, escalan, giran y borran. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfImagesTest {
    private val out = File("build/pdf-check").apply { mkdirs() }
    private val tools by lazy { PdfTools(File(out, "tmp").apply { mkdirs() }) }

    @Before fun init() { PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication()) }

    private fun sample(): File {
        val f = File(out, "imagenes.pdf")
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            val bmp = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1A73E8.toInt()) }
            val img = LosslessFactory.createFromImage(doc, bmp)
            // Una imagen dentro de un formulario (como hacen muchos programas de diseño)
            val form = PDFormXObject(doc)
            form.bBox = PDRectangle(0f, 0f, 100f, 100f)
            val res = PDResources(); val name = res.add(img); form.resources = res
            form.contentStream.createOutputStream().use { it.write("q 80 0 0 60 10 10 cm /${name.name} Do Q".toByteArray()) }
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 12f); cs.newLineAtOffset(72f, 780f); cs.showText("Texto que no cambia"); cs.endText()
                cs.drawImage(img, 100f, 500f, 200f, 100f)                         // centro visual (200, 291,89)
                cs.saveGraphicsState(); cs.transform(Matrix.getTranslateInstance(300f, 150f)); cs.drawForm(form); cs.restoreGraphicsState()
            }
            doc.save(f)
        }
        return f
    }

    @Test fun findsMovesRotatesAndDeletes() {
        val src = sample()
        val imgs = tools.pageImages(src, null, 0)
        assertEquals(imgs.toString(), 2, imgs.size)
        val top = imgs[0].geom
        val h = PDRectangle.A4.height
        assertEquals(200f, top.cx, 0.5f); assertEquals(h - 550f, top.cy, 0.5f)
        assertEquals(200f, top.w, 0.5f); assertEquals(100f, top.h, 0.5f); assertEquals(0f, top.rot, 0.5f)
        val inForm = imgs[1].geom
        assertEquals(350f, inForm.cx, 0.5f); assertEquals(h - 190f, inForm.cy, 0.5f); assertEquals(80f, inForm.w, 0.5f)

        // Mover, achicar y girar la primera; borrar la del formulario
        val moved = ImgGeom(300f, 400f, 100f, 50f, 90f)
        val edited = File(out, "imagenes_movidas.pdf")
        tools.applyEdits(src, null, edited, listOf(
            PdfEdit.MoveImage(0, imgs[0], ImgGeom(250f, 300f, 150f, 75f, 0f)),   // un paso intermedio
            PdfEdit.MoveImage(0, imgs[0], moved),
            PdfEdit.MoveImage(0, imgs[1], null),
        ))
        val after = tools.pageImages(edited, null, 0)
        assertEquals(after.toString(), 1, after.size)
        val g = after[0].geom
        assertEquals(moved.cx, g.cx, 0.5f); assertEquals(moved.cy, g.cy, 0.5f)
        assertEquals(moved.w, g.w, 0.5f); assertEquals(moved.h, g.h, 0.5f)
        assertEquals(90f, ((g.rot % 360f) + 360f) % 360f, 0.5f)
        // El resto de la página sigue igual
        val t = PDDocument.load(edited).use { PDFTextStripper().getText(it) }
        assertTrue(t, t.contains("Texto que no cambia"))
        // Y se puede volver a mover la imagen ya movida
        val again = File(out, "imagenes_movidas2.pdf")
        tools.applyEdits(edited, null, again, listOf(PdfEdit.MoveImage(0, after[0], after[0].geom.copy(cx = 100f, rot = 0f))))
        val g2 = tools.pageImages(again, null, 0).single().geom
        assertEquals(100f, g2.cx, 0.5f); assertEquals(0f, g2.rot, 0.5f)
    }

    @Test fun rotatedImageHitTest() {
        val g = ImgGeom(100f, 100f, 80f, 20f, 90f)
        assertTrue(g.contains(100f, 135f))       // girada 90°: ahora es alta y estrecha
        assertTrue(!g.contains(135f, 100f))
    }
}
