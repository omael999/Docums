package com.docufusion.app.io

import com.docufusion.core.pdf.PdfInput
import com.docufusion.core.pdf.PdfTools
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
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

/** Unir Word con PDF: el .docx se convierte a PDF (como al convertir desde la app) y se une con los PDF en orden. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MixedMergeTest {
    private val out = File("build/pdf-check").apply { mkdirs() }
    private val tools by lazy { PdfTools(File(out, "tmp").apply { mkdirs() }) }
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())

    @Before fun init() { PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication()) }

    @Test fun wordAndPdfInOnePdf() {
        val word = File(out, "mixto_A_word.pdf")
        word.outputStream().buffered().use { OfficePdf.docx(res("A.docx"), it) }
        val wordPages = tools.pageCount(word)
        val pdfPages = tools.pageCount(res("Informe.pdf"))
        assertTrue("el Word convertido no tiene páginas", wordPages > 0)

        val merged = File(out, "mixto_Informe_A.pdf")
        tools.merge(listOf(PdfInput(res("Informe.pdf"), "Informe"), PdfInput(word, "A")), merged, true) { _, _ -> }
        assertEquals(pdfPages + wordPages, tools.pageCount(merged))

        // El texto del Word aparece después de las páginas del PDF
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(merged).use { d ->
            val s = PDFTextStripper().apply { startPage = pdfPages + 1; endPage = pdfPages + wordPages }
            val text = s.getText(d)
            assertTrue("no se encontró el texto del Word: ${text.take(200)}", text.contains("Texto normal"))
        }
    }
}
