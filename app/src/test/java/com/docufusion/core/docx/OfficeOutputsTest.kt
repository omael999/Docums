package com.docufusion.core.docx

import com.docufusion.core.office.NewSlideLayout
import com.docufusion.core.office.Frac
import com.docufusion.core.office.NumberFormatKind
import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.SlideItem
import com.docufusion.core.office.Transition
import com.docufusion.core.office.TransitionType
import com.docufusion.core.office.XlsxBook
import com.docufusion.core.office.CellRange
import com.docufusion.core.office.CellFormat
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
        // Gráficos, formato condicional, filtro, lista desplegable, inmovilizar, combinar, columnas y anchos
        for ((src, file) in listOf(x to "excel_funciones_X.xlsx", f to "excel_funciones_F.xlsx")) {
            XlsxBook.open(File(out, src)).use { bk ->
                val reg = bk.currentRegion(0, 0, 0)
                for (k in com.docufusion.core.office.ChartKind.entries) bk.addChart(0, reg, k, "Gráfico ${k.label}")
                for (kind in com.docufusion.core.office.CfKind.entries)
                    bk.addConditionalFormat(0, reg, kind, "10", "50", com.docufusion.core.office.CfStyle.entries[kind.ordinal % 3])
                bk.addConditionalFormat(0, reg, com.docufusion.core.office.CfKind.CONTAINS, "a\"b", null, com.docufusion.core.office.CfStyle.GREEN)
                bk.setListValidation(0, com.docufusion.core.office.CellRange(0, 30, 0, 40), listOf("Sí", "No", "Quizá"))
                bk.setFreeze(0, 1, 1)
                val vals = bk.distinctValues(0, reg, reg.c1)
                bk.applyFilter(0, reg, reg.c1, vals.take(1).toSet())
                bk.mergeAndCenter(0, com.docufusion.core.office.CellRange(0, 45, 3, 46))
                bk.setColumnWidth(0, 1, 18f)
                bk.insertColumn(0, 1)
                bk.deleteColumn(0, 3)
                bk.insertRow(0, 1)
                bk.replaceAll(0, "a", "A")
                val chart = bk.readSheet(0).charts.first()
                bk.updateChart(0, chart.part, com.docufusion.core.office.ChartKind.LINE, "Cambiado")
                bk.deleteChart(0, bk.readSheet(0).charts.last().part)
                File(out, file).outputStream().use { bk.save(it) }
            }
            record(file, src)
        }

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
        // Animaciones, vídeo y audio
        PptxDeck.open(res("P.pptx")).use { d ->
            val shapes = d.readSlide(0).items.filterIsInstance<SlideItem.Text>().mapNotNull { it.shapeId }
            val wa = d.addWordArt(0, "Animado", com.docufusion.core.office.WordArtStyle.AZUL)
            val vid = d.addMedia(0, ByteArray(4096) { (it % 251).toByte() }, "mp4", true, png(), 640, 360, "video.mp4")
            d.addMedia(1, ByteArray(1024), "mp3", false, png(), 64, 64, "musica.mp3")
            val effects = com.docufusion.core.office.AnimEffect.entries
            val triggers = com.docufusion.core.office.AnimTrigger.entries
            val targets = shapes + wa + vid
            d.setAnimations(0, effects.mapIndexed { i, e ->
                com.docufusion.core.office.Animation(targets[i % targets.size], e, triggers[i % triggers.size], 400 + 100 * i)
            })
            val t1 = d.readSlide(1).items.filterIsInstance<SlideItem.Text>().first().shapeId!!
            d.setAnimations(1, listOf(com.docufusion.core.office.Animation(t1, com.docufusion.core.office.AnimEffect.FADE,
                com.docufusion.core.office.AnimTrigger.AFTER_PREVIOUS, 800)))
            File(out, "powerpoint_animaciones_video.pptx").outputStream().use { d.save(it) }
        }
        record("powerpoint_animaciones_video.pptx", p)

        // Otros formatos convertidos al abrirlos (OpenDocument, CSV, TXT, RTF y los antiguos de 1997)
        val samples = File("../ci-samples")
        val tpl = File("src/main/assets/plantilla.pptx")
        tpl.copyTo(File(out, "orig_plantilla.pptx"), overwrite = true)
        fun docx(name: String, blocks: List<com.docufusion.core.convert.RBlock>) {
            require(blocks.isNotEmpty()) { "$name sin contenido" }
            File(out, name).outputStream().use { com.docufusion.core.convert.DocxWriter.write(blocks, it) }; record(name)
        }
        fun xlsx(name: String, sheets: List<com.docufusion.core.convert.XSheet>) {
            require(sheets.any { it.cells.isNotEmpty() }) { "$name sin celdas" }
            File(out, name).outputStream().use { com.docufusion.core.convert.XlsxWriter.write(sheets, it) }; record(name)
        }
        fun pptx(name: String, deck: com.docufusion.core.convert.ImportedDeck) {
            require(deck.slides.isNotEmpty()) { "$name sin diapositivas" }
            com.docufusion.core.convert.DeckBuilder.build(deck, tpl, File(out, name))
            PptxDeck.open(File(out, name)).use { check(it.slideCount == deck.slides.size) { "$name: ${it.slideCount} diapositivas" } }
            record(name, "orig_plantilla.pptx")
        }
        docx("convertido_txt.docx", com.docufusion.core.convert.TextImport.toBlocks(com.docufusion.core.convert.decodeText(File(samples, "notas.txt").readBytes())))
        docx("convertido_rtf.docx", com.docufusion.core.convert.RtfImport.toBlocks(File(samples, "A.rtf").readBytes()))
        docx("convertido_odt.docx", com.docufusion.core.convert.OdtImport.toBlocks(File(samples, "A.odt")))
        docx("convertido_doc.docx", com.docufusion.core.convert.LegacyImport.doc(File(samples, "A.doc")))
        xlsx("convertido_csv.xlsx", listOf(com.docufusion.core.convert.CsvImport.toSheet(com.docufusion.core.convert.decodeText(File(samples, "ventas.csv").readBytes()), "ventas")))
        xlsx("convertido_ods.xlsx", com.docufusion.core.convert.OdsImport.toSheets(File(samples, "X.ods")))
        xlsx("convertido_xls.xlsx", com.docufusion.core.convert.LegacyImport.xls(File(samples, "X.xls")))
        pptx("convertido_odp.pptx", com.docufusion.core.convert.OdpImport.read(File(samples, "P.odp")))
        pptx("convertido_ppt.pptx", com.docufusion.core.convert.LegacyImport.ppt(File(samples, "P.ppt")))

        // Encabezado, pie con "Página X de Y" y portada sin encabezado
        DocxDocument.open(res("A.docx")).use { d ->
            d.setHeader("Informe trimestral\nDocums", Alignment.RIGHT)
            d.setFooter("Confidencial", Alignment.LEFT, DocxDocument.PageNumberStyle.PAGE_OF, Alignment.CENTER)
            d.setDifferentFirst(true)
            d.setHeaderFooterDistance(500, 600)
            val last = d.blocks().filterIsInstance<Block.Para>().last().el
            d.insertPageBreakAfter(last)
            File(out, "word_encabezado_pie.docx").outputStream().use { d.save(it) }
        }
        DocxDocument.open(File(out, "word_encabezado_pie.docx")).use { d ->
            val hf = d.headerFooter()
            check(hf.headerText == "Informe trimestral\nDocums") { hf.toString() }
            check(hf.pageNumbers == DocxDocument.PageNumberStyle.PAGE_OF && hf.differentFirst) { hf.toString() }
        }
        record("word_encabezado_pie.docx", a)

        // Excel: formato de rangos, bordes, copiar/pegar, series, duplicados, texto en columnas, hojas, vínculos y protección
        XlsxBook.open(res("X.xlsx")).use { bk ->
            bk.formatRange(0, CellRange(0, 0, 3, 0), CellFormat(bold = true, italic = true, fontColor = "FFFFFF", fill = "4472C4", fontSize = 12f, align = "center"))
            bk.formatRange(0, CellRange(0, 0, 3, 2), CellFormat(borders = com.docufusion.core.office.BorderKind.ALL))
            // Copiar formato (brocha): el de A1 se repite sobre A31:C31; el de una celda vacía quita el formato
            bk.copyFormat(0, CellRange(0, 0, 0, 0), CellRange(0, 30, 2, 30))
            bk.cellLook(0, 2, 30).let { check(it.bold && it.italic && it.fillHex.equals("4472C4", true)) { "copiar formato: $it" } }
            bk.setCell(0, 0, 31, "valor"); bk.formatRange(0, CellRange(0, 31, 0, 31), CellFormat(bold = true))
            bk.copyFormat(0, CellRange(10, 40, 10, 40), CellRange(0, 31, 0, 31))
            bk.cellLook(0, 0, 31).let { check(!it.bold && bk.cellInput(0, 0, 31) == "valor") { "quitar formato con la brocha: $it" } }
            bk.copyFormat(0, CellRange(0, 0, 1, 0), CellRange(4, 32, 4, 32))
            check(bk.cellLook(0, 5, 32).bold) { "la brocha debe ampliarse al tamaño del origen" }
            bk.formatRange(0, CellRange(1, 1, 1, 2), CellFormat(decimals = 1))
            bk.formatRange(0, CellRange(1, 1, 1, 2), CellFormat(decimals = 1))
            bk.formatRange(0, CellRange(0, 2, 0, 2), CellFormat(wrap = true, underline = true, strike = true))
            // Serie 1, 2, 3… y meses
            bk.setCell(0, 5, 0, "1"); bk.setCell(0, 5, 1, "3"); bk.fill(0, CellRange(5, 0, 5, 5), down = true, series = true)
            bk.setCell(0, 6, 0, "enero"); bk.fill(0, CellRange(6, 0, 6, 3), down = true, series = true)
            // Copiar con fórmula y pegar más abajo
            bk.setCell(0, 4, 1, "=B2*2")
            val clip = bk.copy(0, CellRange(4, 1, 4, 1))
            bk.paste(0, 4, 2, clip)
            // Duplicados y texto en columnas
            listOf("Ana,Norte", "Luis,Sur", "Ana,Norte").forEachIndexed { i, t -> bk.setCell(0, 0, 20 + i, t) }
            bk.textToColumns(0, 0, 20, 22, ",")
            val removed = bk.removeDuplicates(0, CellRange(0, 20, 1, 22), hasHeader = false)
            check(removed == 1) { "duplicados quitados: $removed" }
            bk.setHyperlink(0, 0, 25, "anthropic.com", "Sitio web")
            bk.setRowsHidden(0, 15, 16, true)
            bk.setColsHidden(0, 9, 9, true)
            bk.setRowHeight(0, 0, 0, 24f)
            bk.autoFitColumns(0, 0, 3)
            val n = bk.addSheet("Resumen")
            bk.setCell(n, 0, 0, "=SUMA(Ventas!B2:B3)")
            val d = bk.duplicateSheet(0)
            bk.renameSheet(0, "Ventas 2026")
            bk.deleteSheet(d)
            bk.setProtected(1, true)
            bk.clearRange(0, CellRange(6, 0, 6, 3), com.docufusion.core.office.ClearKind.FORMATS)
            File(out, "excel_cinta_completa.xlsx").outputStream().use { bk.save(it) }
        }
        XlsxBook.open(File(out, "excel_cinta_completa.xlsx")).use { bk ->
            val s0 = bk.readSheet(0)
            val cells = s0.rows.associate { it.index to it.cells }
            val head = cells[0]!![0]!!
            check(head.bold && head.italic && head.align == "center" && head.fontHex == "FFFFFF" && head.borders == 15) { head.toString() }
            check(cells[5]!![5]!!.text == "11") { "serie: " + cells[5]!![5] }
            check(cells[3]!![6]!!.text == "abril") { "meses: " + cells[3]!![6] }
            check(bk.cellInput(0, 4, 2) == "=B3*2") { bk.cellInput(0, 4, 2) }
            check(cells[21]!![1]!!.text == "Sur" && cells[22] == null) { "duplicados: " + cells[21] + " / " + cells[22] }
            check(s0.links[0 to 25]?.startsWith("https://anthropic.com") == true) { s0.links.toString() }
            check(15 in s0.hiddenRows && 9 in s0.hiddenCols && s0.rowHeights[0] == 24f) { "ocultas/alto" }
            check(bk.sheets.map { it.first } == listOf("Ventas 2026", "Notas", "Resumen")) { bk.sheets.toString() }
            check(bk.cellInput(2, 0, 0) == "=SUMA('Ventas 2026'!B2:B3)") { bk.cellInput(2, 0, 0) }
            check(bk.readSheet(1).protected)
            check(cells[1]!![1]!!.text.contains(",")) { "decimales: " + cells[1]!![1] }
        }
        record("excel_cinta_completa.xlsx", x)

        // PowerPoint: formas, tabla, gráfico, formato de texto, tema, notas, pie, ocultar, tamaño 4:3
        PptxDeck.open(res("P.pptx")).use { d ->
            val star = d.addShape(1, com.docufusion.core.office.ShapeKind.STAR5)
            d.setShapeText(1, star, "¡Nuevo!")
            d.setTextFormat(1, star, com.docufusion.core.office.TextFormat(bold = true, italic = true, sizePt = 24f, colorHex = "FFFF00", align = "ctr"))
            d.setShapeFill(1, star, "C00000"); d.setShapeLine(1, star, "000000"); d.rotateShape(1, star, 15f)
            d.duplicateShape(1, star); d.arrange(1, star, toFront = false)
            d.addShape(1, com.docufusion.core.office.ShapeKind.LINE)
            val box = d.addTextBox(2, "Uno\nDos\nTres")
            d.setTextFormat(2, box, com.docufusion.core.office.TextFormat(bullets = com.docufusion.core.office.BulletKind.NUMBER, font = "Georgia", grow = 1))
            val tbl = d.addTable(2, 3, 2)
            d.setTableText(2, tbl, "Región\tVentas\nNorte\t120\nSur\t80")
            d.addChart(0, com.docufusion.core.office.ChartKind.COLUMN, "Ventas", listOf("Norte", "Sur"),
                listOf(com.docufusion.core.office.ChartSeries("2026", listOf(120.0, 80.0))))
            d.setNotes(0, "Saludar al público\nPresentar el índice")
            d.setNotes(1, "Explicar la estrella")
            d.setHeaderFooter("Docums", slideNumber = true, date = true)
            d.setHidden(2, true)
            d.applyTheme(com.docufusion.core.office.ThemePreset.VERDE)
            d.resizeSlides(9144000L, 6858000L)
            File(out, "ppt_formas_tabla_grafico_tema.pptx").outputStream().use { d.save(it) }
        }
        PptxDeck.open(File(out, "ppt_formas_tabla_grafico_tema.pptx")).use { d ->
            val s0 = d.readSlide(0); val s1 = d.readSlide(1); val s2 = d.readSlide(2)
            check(s0.notes == "Saludar al público\nPresentar el índice") { s0.notes }
            check(s2.hidden && !s1.hidden)
            check(s0.items.any { it is SlideItem.Chart }) { "sin gráfico" }
            check(s2.items.any { it is SlideItem.Table && it.rows[1][0] == "Norte" }) { "sin tabla" }
            val st = s1.items.filterIsInstance<SlideItem.Text>().first { it.plainText == "¡Nuevo!" }
            val run = st.paragraphs[0].runs[0]
            check(run.bold && run.italic && run.sizePt == 24f && run.colorHex == "FFFF00" && st.look.geom == "star5" && st.look.rotation == 15f) { "$run ${st.look}" }
            check(s1.items.filterIsInstance<SlideItem.Text>().count { it.plainText == "¡Nuevo!" } == 2) { "duplicar" }
            check(s0.items.filterIsInstance<SlideItem.Text>().any { t -> t.paragraphs.any { p -> p.runs.any { it.text == "Docums" } } }) { "pie" }
            check(d.widthEmu == 9144000L)
        }
        record("ppt_formas_tabla_grafico_tema.pptx", p)

        File(out, "pares.txt").writeText(pairs.toString())
    }
}
