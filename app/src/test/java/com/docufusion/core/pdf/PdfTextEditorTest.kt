package com.docufusion.core.pdf

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/** Edición directa del texto de un PDF: se cambia la línea y el resto de la página queda igual. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfTextEditorTest {
    private val out = File("build/pdf-check").apply { mkdirs() }
    private val tools by lazy { PdfTools(File(out, "tmp").apply { mkdirs() }) }

    @Before fun init() { PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication()) }

    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())

    private fun text(f: File): String = PDDocument.load(f).use { PDFTextStripper().getText(it) }

    /** PDF de prueba: dos líneas con Tj y una fila con TJ y un hueco grande (dos "celdas"). */
    private fun sample(): File {
        val f = File(out, "muestra.pdf")
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 12f); cs.newLineAtOffset(72f, 700f)
                cs.showText("Hola mundo"); cs.newLineAtOffset(0f, -20f)
                cs.showText("Segunda linea aqui"); cs.newLineAtOffset(0f, -20f)
                cs.showTextWithPositioning(arrayOf("Total:", -3000f, "100 EUR"))
                cs.endText()
                cs.beginText(); cs.setFont(PDType1Font.TIMES_BOLD, 18f); cs.setNonStrokingColor(0.8f, 0.1f, 0.1f)
                cs.newLineAtOffset(72f, 760f); cs.showText("Titulo rojo"); cs.endText()
            }
            doc.save(f)
        }
        return f
    }

    @Test fun replacesOnlyTheEditedLines() {
        val src = sample()
        val lines = tools.textLines(src, null, 0)
        val texts = lines.map { it.text }
        assertTrue(texts.toString(), texts.containsAll(listOf("Titulo rojo", "Hola mundo", "Segunda linea aqui", "Total:", "100 EUR")))
        val hola = lines.first { it.text == "Hola mundo" }
        val eur = lines.first { it.text == "100 EUR" }
        val titulo = lines.first { it.text == "Titulo rojo" }
        assertEquals(12f, hola.sizePt, 0.2f)
        assertTrue("color del título: ${titulo.rgb.toString(16)}", (titulo.rgb shr 16 and 255) > 180)
        assertTrue(titulo.bold && titulo.serif)

        val edited = File(out, "muestra_editada.pdf")
        tools.applyEdits(src, null, edited, listOf(
            PdfEdit.ReplaceText(0, hola, "Adiós mundo cruel"),
            PdfEdit.ReplaceText(0, eur, "250 EUR"),
            PdfEdit.ReplaceText(0, titulo, "Título cambiado"),
        ))
        val t = text(edited)
        assertTrue(t, t.contains("Adiós mundo cruel"))
        assertTrue(t, t.contains("250 EUR"))
        assertTrue(t, t.contains("Título cambiado"))
        assertTrue(t, t.contains("Segunda linea aqui"))
        assertTrue(t, t.contains("Total:"))
        assertFalse(t, t.contains("Hola mundo"))
        assertFalse(t, t.contains("100 EUR"))

        // Mismo sitio, mismo tamaño y mismo color; lo que no se tocó no se mueve.
        val after = tools.textLines(edited, null, 0)
        val adios = after.first { it.text == "Adiós mundo cruel" }
        assertEquals(hola.x, adios.x, 0.002f); assertEquals(hola.y, adios.y, 0.004f); assertEquals(12f, adios.sizePt, 0.2f)
        val total = after.first { it.text == "Total:" }
        val totalBefore = lines.first { it.text == "Total:" }
        assertEquals(totalBefore.x, total.x, 0.001f); assertEquals(totalBefore.y, total.y, 0.001f)
        val nuevoTitulo = after.first { it.text == "Título cambiado" }
        assertTrue((nuevoTitulo.rgb shr 16 and 255) > 180)
        assertEquals(after.size, lines.size)
    }

    @Test fun deletesALine() {
        val src = sample()
        val l = tools.textLines(src, null, 0).first { it.text == "Segunda linea aqui" }
        val edited = File(out, "muestra_borrada.pdf")
        tools.applyEdits(src, null, edited, listOf(PdfEdit.ReplaceText(0, l, "")))
        val t = text(edited)
        assertFalse(t, t.contains("Segunda"))
        assertTrue(t, t.contains("Hola mundo"))
    }

    /** PDF real (LibreOffice) con fuentes TrueType incrustadas como subconjunto. */
    @Test fun editsARealPdfWithEmbeddedFonts() {
        val src = res("Informe.pdf")
        val lines = tools.textLines(src, null, 0)
        val intro = lines.firstOrNull { it.text.startsWith("Introducción B") }
        assertNotNull(lines.joinToString { it.text }, intro)
        val normal = lines.first { it.text.startsWith("Texto normal de B") }
        val edited = File(out, "informe_editado.pdf")
        tools.applyEdits(src, null, edited, listOf(
            // Letras que ya están en la fuente incrustada: se reutiliza la misma fuente
            PdfEdit.ReplaceText(0, intro!!, "Título introductorio (1)"),
            // Con letras que la fuente incrustada no tiene: se usa la estándar más parecida
            PdfEdit.ReplaceText(0, normal, "Texto cambiado desde Docums: XYZ 2026 ¿bien?"),
        ))
        val t = text(edited)
        assertTrue(t, t.contains("Título introductorio (1)"))
        assertTrue(t, t.contains("Texto cambiado desde Docums: XYZ 2026 ¿bien?"))
        assertFalse(t, t.contains("Introducción B"))
        assertTrue(t, t.contains("Documento B - Anexo"))
        assertTrue(t, t.contains("Dos B"))
        val after = tools.textLines(edited, null, 0)
        println("ANTES:\n" + lines.joinToString("\n") { "  ${it.text} [${it.fontName} ${it.sizePt}]" })
        println("DESPUES:\n" + after.joinToString("\n") { "  ${it.text} [${it.fontName} ${it.sizePt}]" })
        val nueva = after.first { it.text == "Título introductorio (1)" }
        assertTrue(abs(nueva.x - intro.x) < 0.003f && abs(nueva.y - intro.y) < 0.006f)
        assertEquals("misma fuente incrustada", intro.fontName, nueva.fontName)
        File(out, "lineas.txt").writeText(after.joinToString("\n") { "${it.id}: ${it.text} [${it.fontName} ${it.sizePt}]" })
    }

    /** Vista previa de la página mientras se escribe: el texto se cambia de verdad, sin taparlo con blanco. */
    @Test fun previewsOnePageWithTheRealChange() {
        val src = res("Informe.pdf")
        val lines = tools.textLines(src, null, 0)
        val intro = lines.first { it.text.startsWith("Introducción B") }
        val pv = File(out, "vista_previa.pdf")
        tools.previewPage(src, null, 0, listOf(PdfEdit.ReplaceText(0, intro, "")), pv)
        assertEquals(1, tools.pageCount(pv))
        val t = text(pv)
        assertFalse(t, t.contains("Introducción B"))
        assertTrue(t, t.contains("Documento B - Anexo"))
        // Sin rectángulos blancos añadidos: el contenido no gana operadores de relleno "re ... f"
        val content = PDDocument.load(pv).use { d -> d.getPage(0).contents.readBytes().toString(Charsets.ISO_8859_1) }
        assertFalse("no debe taparse con blanco", Regex("""1 1 1 rg\s[^Q]*re\s+f""").containsMatchIn(content))
        // La letra del PDF se puede usar en pantalla para escribir (TrueType incrustada con tabla Unicode)
        val font = tools.lineFont(src, null, 0, intro.id, intro.text)
        println("Letra del PDF para escribir: ${font?.size ?: 0} bytes (${intro.fontName})")
    }

    /** PDF con fondo de color (como uno de Word): el texto se cambia en su sitio y con su letra, sin tapar el fondo. */
    @Test fun editsTextOnAColoredBackground() {
        val src = res("Fondo.pdf")
        val lines = tools.textLines(src, null, 0)
        File(out, "fondo_lineas.txt").writeText(lines.joinToString("\n") { "${it.id}: ${it.text} [${it.fontName} ${it.sizePt} ${Integer.toHexString(it.rgb)}]" })
        val cupo = lines.first { it.text.startsWith("Cupo") }
        val lugar = lines.first { it.text.startsWith("Lugar") }
        val edits = listOf(
            PdfEdit.ReplaceText(0, cupo, "Cupo limitado a treinta personas. Confirma tu asistencia antes del jueves."),
            PdfEdit.ReplaceText(0, lugar, "Lugar: Casa de la Cultura, calle Morelos 52."),
        )
        val saved = File(out, "fondo_editado.pdf")
        tools.applyEdits(src, null, saved, edits)
        tools.previewPage(src, null, 0, listOf(PdfEdit.ReplaceText(0, cupo, "")), File(out, "fondo_escribiendo.pdf"))
        val after = tools.textLines(saved, null, 0)
        val nuevo = after.first { it.text.startsWith("Cupo") }
        assertEquals("Cupo limitado a treinta personas. Confirma tu asistencia antes del jueves.", nuevo.text)
        assertEquals("misma letra", cupo.fontName, nuevo.fontName)
        assertEquals("mismo color", cupo.rgb, nuevo.rgb)
        assertEquals("misma letra", lugar.fontName, after.first { it.text.startsWith("Lugar") }.fontName)
        val font = tools.lineFont(src, null, 0, cupo.id, cupo.text)
        File(out, "fondo_letra.txt").writeText("letra para escribir: ${font?.size ?: 0} bytes")
    }

    /** Cambiar "25" por "52" en una línea que llena el renglón no la parte en dos (se mide con el ancho real). */
    @Test fun editingAFullLineKeepsItOnOneLine() {
        val src = res("Fondo.pdf")
        val lines = tools.textLines(src, null, 0)
        val paras = com.docufusion.app.ui.pdf.groupParagraphs(0, lines)
        val lugar = paras.first { it.original.startsWith("Lugar") }
        val a = com.docufusion.app.ui.pdf.ActiveText.forPara(lugar, lugar.original.replace("25.", "52."), 0, 595.28f to 841.89f)
        val edits = com.docufusion.app.ui.pdf.commitToEdits(a)
        assertEquals(edits.joinToString { it.javaClass.simpleName }, 1, edits.size)
        assertEquals("Lugar: Casa de la Cultura, calle Morelos 52.", (edits[0] as PdfEdit.ReplaceText).text)
        // Una palabra más larga en un párrafo de una línea: cabe hasta el margen, no baja de renglón
        val cupo = paras.first { it.original.startsWith("Cupo") }
        val c = com.docufusion.app.ui.pdf.ActiveText.forPara(cupo, cupo.original.replace("veinte", "treinta"), 0, 595.28f to 841.89f)
        val e3 = com.docufusion.app.ui.pdf.commitToEdits(c)
        assertEquals(e3.joinToString { it.javaClass.simpleName }, 1, e3.size)
        assertTrue(cupo.limit > cupo.right + 0.05f)
        // Un párrafo de dos líneas, con una palabra cambiada, sigue en dos líneas
        val te = paras.first { it.original.startsWith("Te esperamos") }
        val b = com.docufusion.app.ui.pdf.ActiveText.forPara(te, te.original.replace("cuatro", "cinco"), 0, 595.28f to 841.89f)
        val e2 = com.docufusion.app.ui.pdf.commitToEdits(b)
        assertTrue(e2.joinToString { it.javaClass.simpleName }, e2.none { it is PdfEdit.Text })
    }

    @Test fun drawsWordArt() {
        val src = sample()
        val edited = File(out, "muestra_wordart.pdf")
        tools.applyEdits(src, null, edited, com.docufusion.core.office.WordArtStyle.entries.mapIndexed { i, st ->
            PdfEdit.WordArt(0, 0.1f, 0.3f + i * 0.07f, "WordArt ${st.label}", st, 28f)
        } + PdfEdit.WordArt(0, 0.1f, 0.9f, "Dos\nlíneas", com.docufusion.core.office.WordArtStyle.AZUL, 20f))
        val t = text(edited)
        assertTrue(t, t.contains("WordArt Degradado azul"))
        assertTrue(t, t.contains("WordArt Contorno negro"))
        assertTrue(t, t.contains("Hola mundo"))
    }

    /** PDF -> Escribe: el texto, el tamaño de la página y un .docx válido para el validador. */
    @Test fun convertsToEscribe() {
        val src = sample()
        val check = File("build/ooxml-check").apply { mkdirs() }
        val outDocx = File(check, "pdf_como_escribe.docx")
        val r = PdfToDocx.convert(tools, src, null, outDocx)
        assertEquals(1, r.pages)
        assertTrue(r.hasText)
        com.docufusion.core.docx.DocxDocument.open(outDocx).use { d ->
            val all = d.blocks().filterIsInstance<com.docufusion.core.docx.Block.Para>().joinToString("\n") { d.text(it.el) }
            assertTrue(all, all.contains("Titulo rojo"))
            assertTrue(all, all.contains("Hola mundo"))
            val ps = d.pageSetup()
            assertTrue("ancho ${ps.widthTwips}", abs(ps.widthTwips - 11906) < 60)
        }
        File(check, "pares_pdf.txt").writeText("pdf_como_escribe.docx|\n")
    }
}
