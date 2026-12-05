package com.docufusion.core.docx

import com.docufusion.core.office.NewSlideLayout
import com.docufusion.core.office.Frac
import com.docufusion.core.office.NumberFormatKind
import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.SlideItem
import com.docufusion.core.office.Transition
import com.docufusion.core.office.TransitionType
import com.docufusion.core.office.XlsxBook
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * Genera documentos editados de todos los tipos en build/ooxml-check/ para que el validador
 * oficial de Microsoft (tools/ooxml-validator) compruebe que se abren bien en Office.
 */
class OfficeOutputsTest {
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())
    private val out = File("build/ooxml-check").apply { mkdirs() }
    private val pairs = StringBuilder()

    private fun original(name: String): String { res(name).copyTo(File(out, "orig_$name"), overwrite = true); return "orig_$name" }
    private fun record(edited: String, vararg originals: String) { pairs.append(edited).append('|').append(originals.joinToString(",")).append('\n') }

    /** PNG mínimo (1×1 píxel); el tamaño mostrado lo fija insertImageAfter. */
    private fun png(): ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg==")

    @Test fun generateAll() {
        val a = original("A.docx"); val b = original("B.docx"); val c = original("C.docx")
        val p = original("P.pptx"); val x = original("X.xlsx"); val f = original("F.xlsx")

        // Word: unir
        File(out, "word_unido_ABC.docx").outputStream().use { DocxMerger(MergeOptions(restartPageNumbering = true)).merge(listOf(res("A.docx"), res("B.docx"), res("C.docx")), it) }
        record("word_unido_ABC.docx", a, b, c)
        File(out, "word_unido_CA_estilos_destino.docx").outputStream().use {
            DocxMerger(MergeOptions(styleMode = StyleMode.USE_DESTINATION, startEachOnNewPage = false)).merge(listOf(res("C.docx"), res("A.docx")), it)
        }
        record("word_unido_CA_estilos_destino.docx", a, c)

        // Word: todas las funciones del editor
        DocxDocument.open(res("A.docx")).use { d ->
            val par = d.allParagraphs().first { d.text(it).startsWith("Texto normal") }
            d.setText(par, d.text(par) + " editado")
            d.applyFormat(par, 0, 5, RunFormat.Bold(true)); d.applyFormat(par, 0, 5, RunFormat.Color("C00000"))
            d.applyFormat(par, 6, 12, RunFormat.Highlight("yellow")); d.applyFormat(par, 6, 12, RunFormat.Size(14f))
            d.applyFormat(par, 0, 3, RunFormat.Font("Georgia")); d.applyFormat(par, 3, 5, RunFormat.VerticalAlign("superscript"))
            d.setAlignment(par, Alignment.JUSTIFY); d.setLineSpacing(par, 1.5f); d.setSpaceBefore(par, 12); d.setSpaceAfter(par, 6)
            d.insertHyperlink(par, 0, 5, "www.ejemplo.com")
            val split = d.splitParagraph(par, 10)
            d.setHeading(split, 2)
            val np = d.insertParagraphAfter(split, "Elemento")
            d.toggleList(np, numbered = false)
            d.toggleList(d.insertParagraphAfter(np, "Paso"), numbered = true)
            val t = d.insertTableAfter(np, 3, 3); d.addTableRow(t)
            d.insertImageAfter(np, png(), "png", 120, 60)
            d.insertPageBreakAfter(np)
            d.duplicateBlock(np)
            d.replaceAll("punto A", "elemento A", matchCase = true)
            d.setOrientation(true); d.setPageSize(DocxDocument.PageSize.LETTER); d.setMarginsCustom(1000, 1000, 1200, 1200)
            File(out, "word_editado.docx").outputStream().use { d.save(it) }
        }
        record("word_editado.docx", a)
        DocxDocument.createBlank().use { d ->
            val first = d.blocks().first().el
            d.setText(first, "Documento nuevo"); d.setHeading(first, 1)
            d.insertTableAfter(d.insertParagraphAfter(first, "Texto"), 2, 2)
            File(out, "word_nuevo.docx").outputStream().use { d.save(it) }
        }
        record("word_nuevo.docx")
        // Imágenes con tamaño, ajuste y posición, y WordArt
        DocxDocument.open(res("A.docx")).use { d ->
            val first = d.blocks().first().el
            val wa = d.insertWordArtAfter(first, "WordArt de prueba", com.docufusion.core.office.WordArtStyle.AZUL, 40f)
            var prev = wa
            for ((i, mode) in DocxDocument.WrapMode.entries.withIndex()) {
                val img = d.insertImageAfter(prev, png(), "png", 120, 60)
                val h = DocxDocument.HAlign.entries[i % DocxDocument.HAlign.entries.size]
                d.setDrawingLayout(img, 0, DocxDocument.DrawingLayout(360000L * (2 + i), 180000L * (2 + i), mode, h, 360000L * i, 90000L * i))
                prev = img
            }
            val wa2 = d.insertWordArtAfter(prev, "Otro\nWordArt", com.docufusion.core.office.WordArtStyle.CONTORNO, 28f)
            d.setWordArt(wa2, 0, "WordArt cambiado", com.docufusion.core.office.WordArtStyle.DORADO, 36f)
            d.setDrawingLayout(wa2, 0, d.drawingsIn(wa2).first().layout.copy(wrap = DocxDocument.WrapMode.FRONT, hAlign = DocxDocument.HAlign.CUSTOM, xEmu = 720000))
            File(out, "word_imagenes_wordart.docx").outputStream().use { d.save(it) }
        }
        record("word_imagenes_wordart.docx", a)

        // Excel
        XlsxBook.open(res("F.xlsx")).use { bk ->
            bk.setCell(0, 5, 5, "=SUMA(B2:B5; 10)"); bk.setCell(0, 5, 6, "=PROMEDIO(C2:C5)")
            bk.setCell(0, 0, 7, "Texto nuevo"); bk.setCell(0, 1, 7, "12,5"); bk.setCell(0, 2, 7, "15%")
            bk.applyFormat(0, 3, 1, numberFormat = NumberFormatKind.CURRENCY)
            bk.applyFormat(0, 0, 0, bold = true, fillHex = "FFD966")
            bk.applyFormat(0, 2, 7, numberFormat = NumberFormatKind.DATE)
            bk.insertRow(0, 2); bk.deleteRow(0, 4)
            bk.sortByColumn(0, 1, ascending = false)
            File(out, "excel_editado.xlsx").outputStream().use { bk.save(it) }
        }
        record("excel_editado.xlsx", f)
        XlsxBook.open(res("X.xlsx")).use { bk ->
            bk.setCell(0, 1, 1, "99"); bk.setCell(1, 0, 1, "=Ventas!B2*2")
            File(out, "excel_editado2.xlsx").outputStream().use { bk.save(it) }
        }
        record("excel_editado2.xlsx", x)

        // PowerPoint
        PptxDeck.open(res("P.pptx")).use { d ->
            val body = d.readSlide(1).items.filterIsInstance<SlideItem.Text>()[1]
            d.setShapeText(1, body.shapeId!!, "Uno\nDos\nTres")
            d.setTransition(0, Transition(TransitionType.PUSH, "r")); d.setTransition(1, Transition(TransitionType.FADE, speed = "slow"))
            for (tt in TransitionType.entries) d.setTransition(2, Transition(tt))
            val n = d.addSlide(1, NewSlideLayout.TITLE_AND_CONTENT)
            d.setShapeText(n, d.readSlide(n).items.filterIsInstance<SlideItem.Text>().first().shapeId!!, "Título")
            d.addTextBox(n, "Caja"); d.setBackground(n, "FFF2CC")
            d.addSlide(n, NewSlideLayout.BLANK)
            d.duplicateSlide(0); d.moveSlide(0, 1); d.deleteSlide(d.slideCount - 1)
            File(out, "powerpoint_editado.pptx").outputStream().use { d.save(it) }
        }
        record("powerpoint_editado.pptx", p)
        PptxDeck.open(res("P.pptx")).use { d ->
            val pid = d.addPicture(0, png(), "png", 120, 60)
            d.setFrame(0, pid, Frac(0.05f, 0.6f, 0.25f, 0.3f))
            for ((i, st) in com.docufusion.core.office.WordArtStyle.entries.withIndex()) d.addWordArt(i % d.slideCount, "WordArt ${st.label}", st, 40f)
            val w = d.addWordArt(1, "Antes", com.docufusion.core.office.WordArtStyle.ROJO)
            d.setWordArt(1, w, "Después\ndos líneas", com.docufusion.core.office.WordArtStyle.VERDE, 48f)
            val t = d.readSlide(0).items.filterIsInstance<SlideItem.Text>().first()
            d.setFrame(0, t.shapeId!!, Frac(0.1f, 0.05f, 0.8f, 0.2f))
            File(out, "powerpoint_imagenes_wordart.pptx").outputStream().use { d.save(it) }
        }
        record("powerpoint_imagenes_wordart.pptx", p)

        File(out, "pares.txt").writeText(pairs.toString())
    }
}
