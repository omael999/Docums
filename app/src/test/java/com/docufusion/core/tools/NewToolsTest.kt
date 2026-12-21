package com.docufusion.core.tools

import android.graphics.Bitmap
import android.graphics.Color
import com.docufusion.core.convert.Templates
import com.docufusion.core.pdf.CompressLevel
import com.docufusion.core.pdf.OcrLine
import com.docufusion.core.pdf.PdfTools
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipFile

/** Herramientas nuevas: plantillas, comprimir PDF y PDF con texto buscable (OCR). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewToolsTest {
    private val check = File("build/ooxml-check").apply { mkdirs() }
    private val pdfOut = File("build/pdf-check").apply { mkdirs() }
    private val tools by lazy { PdfTools(File(pdfOut, "tmp").apply { mkdirs() }) }

    @Before fun init() { PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication()) }

    private fun deckTemplate(): File = listOf(File("src/main/assets/plantilla.pptx"), File("app/src/main/assets/plantilla.pptx")).first { it.exists() }

    @Test fun everyTemplateBuildsAValidDocument() {
        val pairs = StringBuilder()
        for (t in Templates.all) {
            val ext = t.fileName.substringAfterLast('.')
            val f = File(check, "plantilla_${t.id}.$ext")
            Templates.build(t.id, f, deckTemplate())
            assertTrue("${t.id} vacío", f.length() > 1000)
            ZipFile(f).use { z ->
                val main = when (ext) { "docx" -> "word/document.xml"; "xlsx" -> "xl/worksheets/sheet1.xml"; else -> "ppt/slides/slide" }
                assertTrue("${t.id}: falta $main", z.entries().asSequence().any { it.name.startsWith(main) })
            }
            pairs.append("${f.name}|\n")
        }
        File(check, "pares_plantillas.txt").writeText(pairs.toString())
        // La factura calcula sola: hay fórmulas de importe, subtotal, IVA y total
        val sheet = ZipFile(File(check, "plantilla_factura.xlsx")).use { z -> z.getInputStream(z.getEntry("xl/worksheets/sheet1.xml")).readBytes().decodeToString() }
        assertTrue(sheet.contains("<f>SUM(D12:D19)</f>"))
        assertTrue(sheet.contains("*0.16</f>"))
    }

    /** PDF con una foto grande guardada sin comprimir, como los de muchos escáneres. */
    private fun heavyPdf(): File {
        val f = File(pdfOut, "pesado.pdf")
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            // Una "foto": degradados con grano, que sin comprimir pesa mucho
            val w = 2000; val h = 1500
            val rnd = java.util.Random(7)
            val px = IntArray(w * h) { i ->
                val x = i % w; val y = i / w; val n = rnd.nextInt(41) - 20
                Color.rgb((128 + 90 * kotlin.math.sin(x / 170.0) * kotlin.math.cos(y / 210.0)).toInt().plus(n).coerceIn(0, 255),
                    (120 + 80 * kotlin.math.sin((x + y) / 260.0)).toInt().plus(n).coerceIn(0, 255),
                    (140 + 70 * kotlin.math.cos(x / 330.0 - y / 190.0)).toInt().plus(n).coerceIn(0, 255))
            }
            val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            val img = LosslessFactory.createFromImage(doc, bmp)
            PDPageContentStream(doc, page).use { cs ->
                cs.drawImage(img, 40f, 300f, 515f, 386f)
                cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f); cs.newLineAtOffset(60f, 780f)
                cs.showText("Texto que no cambia"); cs.endText()
            }
            doc.save(f)
        }
        return f
    }

    @Test fun compressesImagesAndKeepsText() {
        val src = heavyPdf()
        for (level in CompressLevel.entries) {
            val out = File(pdfOut, "comprimido_${level.name.lowercase()}.pdf")
            val r = tools.compress(src, null, out, level)
            assertTrue("${level.label}: ${r.before} -> ${r.after}", r.after < r.before)
            assertEquals(1, r.images)
            PDDocument.load(out).use { d ->
                assertEquals(1, d.numberOfPages)
                assertTrue(PDFTextStripper().getText(d).contains("Texto que no cambia"))
            }
        }
        // Un PDF sin fotos no crece
        val plain = File(pdfOut, "sin_fotos.pdf")
        PDDocument().use { d -> d.addPage(PDPage()); d.save(plain) }
        val r = tools.compress(plain, null, File(pdfOut, "sin_fotos_comprimido.pdf"), CompressLevel.RECOMMENDED)
        assertTrue(r.after <= r.before)
    }

    @Test fun scannedPdfBecomesSearchable() {
        val src = heavyPdf()
        val out = File(pdfOut, "buscable.pdf")
        tools.addTextLayer(src, null, out, mapOf(0 to listOf(
            OcrLine("Factura número 0042 del cliente Pérez", 0.1f, 0.4f, 0.6f, 0.03f),
            OcrLine("Total a pagar: \$1,250.00", 0.1f, 0.45f, 0.4f, 0.03f),
        )))
        val text = PDDocument.load(out).use { PDFTextStripper().getText(it) }
        assertTrue(text, text.contains("Factura número 0042"))
        assertTrue(text, text.contains("Total a pagar"))
    }
}
