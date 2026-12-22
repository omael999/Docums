package com.docufusion.core.office

import com.docufusion.core.docx.DocxException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

/** Cientos de cambios al azar, como alguien que toca todo: nada debe fallar, deshacer debe volver al principio y el archivo debe abrirse. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FuzzTest {
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())
    private fun dump(b: XlsxBook) = b.sheets.indices.joinToString("|") { i -> b.sheets[i].first + b.readSheet(i).rows.joinToString { r -> "${r.index}:" + r.cells.toSortedMap().entries.joinToString { "${it.key}=${it.value.text}" } } }
    private fun dump(d: PptxDeck) = (0 until d.slideCount).joinToString("|") { i -> d.readSlide(i).items.joinToString { "${it::class.simpleName}${it.frame}" + ((it as? SlideItem.Text)?.plainText ?: "") } }

    @Test fun excel() {
        for (seed in 1..12) for (file in listOf("X.xlsx", "F.xlsx")) {
            val rnd = Random(seed); val log = ArrayList<String>()
            XlsxBook.open(res(file)).use { b ->
                val start = dump(b); b.history.begin()
                fun rng(): CellRange { val c = rnd.nextInt(6); val r = rnd.nextInt(9); return CellRange(c, r, c + rnd.nextInt(4), r + rnd.nextInt(6)) }
                val values = listOf("Hola", "12", "3.5", "=A1+B2", "=SUMA(A1:C5)", "25/12/2026", "$45", "10%", "", "=SI(A1>2,\"a\",\"b\")", "=BUSCARV(A1,A1:C5,2,FALSO)", "1,234.50", "ñandú", "'5")
                repeat(35) { step ->
                    val s = rnd.nextInt(b.sheets.size); val r = rng(); val k = rnd.nextInt(26); log += "$k ${r.ref} hoja $s"
                    try {
                        when (k) {
                            in 0..5 -> b.setCell(s, r.c1, r.r1, values.random(rnd)); 6 -> b.insertRow(s, r.r1); 7 -> b.deleteRow(s, r.r1); 8 -> b.insertColumn(s, r.c1); 9 -> b.deleteColumn(s, r.c1)
                            10 -> b.sortRange(s, r, rnd.nextBoolean(), listOf(r.c1 to rnd.nextBoolean())); 11 -> b.formatAsTable(s, r, TableStyle.entries.random(rnd), true, rnd.nextBoolean(), rnd.nextBoolean())
                            12 -> if (r.cols > 1) b.pivot(s, r, r.c1, if (rnd.nextBoolean()) null else r.c1 + 1, r.c2, PivotFn.entries.random(rnd), rnd.nextBoolean()); 13 -> b.subtotals(s, r, r.c1, listOf(r.c2), PivotFn.entries.random(rnd))
                            14 -> b.setNote(s, r.c1, r.r1, if (rnd.nextBoolean()) "nota" else ""); 15 -> b.addSparklines(s, r, r.c2 + 1, SparkKind.entries.random(rnd)); 16 -> b.mergeAndCenter(s, r)
                            17 -> b.paste(s, r.c2, r.r2, b.copy(s, r, rnd.nextBoolean()), PasteMode.entries.random(rnd)); 18 -> b.formatRange(s, r, CellFormat(bold = true, borders = BorderKind.entries.random(rnd), indent = 1))
                            19 -> b.fixTexts(s, r, TextFix.entries.random(rnd)); 20 -> b.setValidation(s, r, ValidationKind.WHOLE, ValidationOp.BETWEEN, "1", "9", ""); 21 -> b.setName("N${rnd.nextInt(3)}x", s, r)
                            22 -> b.addChart(s, r, ChartKind.entries.random(rnd), "g"); 23 -> b.describe(s, r); 24 -> if (b.sheets.size > 1 && rnd.nextBoolean()) b.deleteSheet(s) else b.duplicateSheet(s); 25 -> b.applyFilter(s, r, r.c1, b.distinctValues(s, r, r.c1).take(2).toSet().ifEmpty { null })
                        }
                        b.history.commit()
                    } catch (e: DocxException) { b.history.rollback(); b.reload() } catch (e: Throwable) { throw AssertionError("semilla $seed $file paso $step: ${log.takeLast(4)}", e) }
                }
                val end = dump(b); val f = File.createTempFile("fuzz", ".xlsx"); f.outputStream().use { b.save(it) }
                XlsxBook.open(f).use { o -> assertEquals("al reabrir, semilla $seed $log", end, dump(o)) }
                if (seed <= 3) f.copyTo(File("build/ooxml-check/fuzz_${seed}_$file"), true); f.delete()
                while (b.undo()) Unit
                if (log.size <= 40) assertEquals("al deshacer, semilla $seed", start, dump(b))
                while (b.redo()) Unit
                assertEquals("al rehacer, semilla $seed", end, dump(b))
            }
        }
    }

    @Test fun word() {
        for (seed in 1..15) for (file in listOf("A.docx", "B.docx", "C.docx")) {
            val rnd = Random(seed); val log = ArrayList<String>()
            com.docufusion.core.docx.DocxDocument.open(res(file)).use { d ->
                fun dump(x: com.docufusion.core.docx.DocxDocument) = x.allParagraphs().joinToString("|") { x.text(it) }
                val start = dump(d); var steps = 0
                repeat(30) { step ->
                    val ps = d.allParagraphs(); val p = ps.random(rnd); val len = d.text(p).length; val a = rnd.nextInt(len + 1); val b = rnd.nextInt(a, len + 1); val k = rnd.nextInt(20); log += "$k [$a,$b] de $len"
                    d.checkpoint(); steps++
                    try {
                        when (k) {
                            0, 1 -> d.setText(p, d.text(p).let { it.substring(0, a) + "ñá X" + it.substring(b) }); 2 -> d.setText(p, ""); 3 -> d.splitParagraph(p, a); 4 -> d.mergeWithPrevious(p)
                            5 -> d.applyFormat(p, a, b, com.docufusion.core.docx.RunFormat.Bold(rnd.nextBoolean())); 6 -> d.applyFormat(p, a, b, com.docufusion.core.docx.RunFormat.Size(20f)); 7 -> d.toggleList(p, rnd.nextBoolean())
                            8 -> d.changeIndent(p, 720); 9 -> d.insertHyperlink(p, a, b, "https://a.mx"); 10 -> d.insertText(p, a, "hoy"); 11 -> d.insertParagraphAfter(p, "Nuevo"); 12 -> d.topLevelBlockOf(p)?.let { d.insertTableAfter(it, 2, 2) }
                            13 -> d.topLevelBlockOf(p)?.let { d.insertPageBreakAfter(it) }; 14 -> d.topLevelBlockOf(p)?.let { d.moveBlock(it, rnd.nextBoolean()) }; 15 -> if (d.blocks().size > 2) d.topLevelBlockOf(p)?.let { d.deleteBlock(it) }
                            16 -> d.topLevelBlockOf(p)?.let { d.duplicateBlock(it) }; 17 -> d.setHeading(p, rnd.nextInt(4)); 18 -> d.setOrientation(rnd.nextBoolean()); 19 -> d.find("a", false)
                        }
                    } catch (e: Throwable) { throw AssertionError("semilla $seed $file paso $step: ${log.takeLast(4)}", e) }
                }
                val end = dump(d); val f = File.createTempFile("fuzz", ".docx"); f.outputStream().use { d.save(it) }
                com.docufusion.core.docx.DocxDocument.open(f).use { o -> assertEquals("al reabrir $seed $file $log", end, dump(o)) }
                if (seed <= 3) f.copyTo(File("build/ooxml-check/fuzz_${seed}_$file"), true); f.delete()
                var n = 0; while (n < steps && d.undo()) n++
                if (n == steps) assertEquals("al deshacer $seed $file", start, dump(d))
            }
        }
    }

    @Test fun powerpoint() {
        for (seed in 1..10) for (file in listOf("P.pptx", "Tema.pptx", "Prueba_completa.pptx")) {
            val rnd = Random(seed); val log = ArrayList<String>()
            PptxDeck.open(res(file)).use { d ->
                val start = dump(d); d.history.begin()
                repeat(30) { step ->
                    val s = rnd.nextInt(d.slideCount); val ids = d.frames(s).keys.toList(); val id = ids.randomOrNull(rnd); val k = rnd.nextInt(24); log += "$k diap $s objeto $id"
                    try {
                        when (k) {
                            0 -> d.addShape(s, ShapeKind.entries.random(rnd)); 1 -> d.addDiagram(s, DiagramKind.entries.random(rnd), (1..rnd.nextInt(1, 9)).map { "Cosa $it" }); 2 -> d.addTable(s, 3, 3)
                            3 -> d.addSlide(s, NewSlideLayout.entries.random(rnd)); 4 -> d.duplicateSlide(s); 5 -> d.deleteSlide(s); 6 -> d.moveSlideTo(s, rnd.nextInt(d.slideCount)); 7 -> d.ungroupAll(s)
                            8 -> d.addDrawing(s, listOf(listOf(0.1f to 0.1f, 0.4f to 0.3f, 0.2f to 0.8f)), "FF0000", 3f); 9 -> d.replaceText("a", "é"); 10 -> d.addSlidesFromText(s, "Uno\ndos\n\nTres"); 11 -> d.align(s, ids, AlignKind.entries.random(rnd))
                            12 -> if (ids.size > 2) d.distribute(s, ids, rnd.nextBoolean())
                            else -> if (id != null) when (k) {
                                13 -> d.setStyle(s, id, ShapeStyle(shadow = ShadowKind.entries.random(rnd), lineWidthPt = 2f, dash = DashKind.entries.random(rnd))); 14 -> d.setStyle(s, id, ShapeStyle(opacity = 0.4f)); 15 -> d.setStyle(s, id, ShapeStyle(gradient = Triple("FF0000", "00FF00", 90f)))
                                16 -> d.pasteShape(rnd.nextInt(d.slideCount), d.copyShape(s, id)); 17 -> d.deleteShape(s, id); 18 -> d.setRotation(s, id, rnd.nextInt(360).toFloat()); 19 -> d.copyStyle(s, id, s, ids.random(rnd))
                                20 -> d.step(s, id, rnd.nextBoolean()); 21 -> d.changeShape(s, id, ShapeKind.entries.random(rnd)); 22 -> d.tableInsertColumn(s, id, 1); 23 -> d.setTextLayout(s, id, "ctr", 120, 6f, 2)
                            }
                        }
                        d.history.commit()
                    } catch (e: DocxException) { d.history.rollback(); d.reload() } catch (e: Throwable) { throw AssertionError("semilla $seed $file paso $step: ${log.takeLast(4)}", e) }
                }
                val end = dump(d); val f = File.createTempFile("fuzz", ".pptx"); f.outputStream().use { d.save(it) }
                PptxDeck.open(f).use { o -> assertEquals("al reabrir $seed $file", end, dump(o)) }
                if (seed <= 3) f.copyTo(File("build/ooxml-check/fuzz_${seed}_$file"), true); f.delete()
                while (d.undo()) Unit
                assertEquals("al deshacer $seed $file", start, dump(d)); assertTrue(d.history.canRedo)
            }
        }
        File("build/ooxml-check/pares_fuzz.txt").writeText((1..3).joinToString("") { s -> listOf("P.pptx", "Tema.pptx", "Prueba_completa.pptx", "X.xlsx", "F.xlsx", "A.docx", "B.docx", "C.docx").joinToString("") { "fuzz_${s}_$it|orig_$it\n" } })
        for (n in listOf("A.docx", "B.docx", "C.docx")) res(n).copyTo(File("build/ooxml-check/orig_$n"), true)
        res("F.xlsx").copyTo(File("build/ooxml-check/orig_F.xlsx"), true)
    }
}
