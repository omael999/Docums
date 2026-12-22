package com.docufusion.core.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.docufusion.app.io.SlideRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** Herramientas avanzadas de Presenta. Deja las diapositivas dibujadas en build/ppt-check para revisarlas a ojo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class PptProTest {
    private val out = File("build/ooxml-check").apply { mkdirs() }
    private val shots = File("build/ppt-check").apply { mkdirs() }
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())

    private fun photo(): ByteArray {
        val b = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        for (y in 0 until 400 step 1) for (x in 0 until 600) b.setPixel(x, y, android.graphics.Color.rgb(x * 255 / 600, y * 255 / 400, if ((x / 50 + y / 50) % 2 == 0) 200 else 60))
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun draw(d: PptxDeck, i: Int, name: String) {
        val cache = HashMap<String, Bitmap?>()
        val b = SlideRenderer.bitmap(d.readSlide(i), d.widthEmu / 12700f, d.heightEmu / 12700f, 960) { p -> cache.getOrPut(p) { d.readPart(p).let { x -> BitmapFactory.decodeByteArray(x, 0, x.size) } } }
        File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun PptxDeck.frame(s: Int, id: String) = frames(s).getValue(id)

    @Test fun shapesAndPictures() {
        PptxDeck.open(res("P.pptx")).use { d ->
            val s = d.addSlide(0, NewSlideLayout.BLANK)
            val a = d.addShape(s, ShapeKind.ROUND_RECT); val b = d.addShape(s, ShapeKind.HEART); val c = d.addShape(s, ShapeKind.CLOUD)
            d.setShapeText(s, a, "Con degradado")
            d.setFrame(s, a, Frac(0.05f, 0.1f, 0.2f, 0.2f)); d.setFrame(s, b, Frac(0.3f, 0.3f, 0.1f, 0.2f)); d.setFrame(s, c, Frac(0.75f, 0.15f, 0.2f, 0.2f))
            d.align(s, listOf(a, b, c), AlignKind.TOP); assertTrue(listOf(a, b, c).all { kotlin.math.abs(d.frame(s, it).y - 0.1f) < 1e-4 })
            d.distribute(s, listOf(a, b, c), true)
            assertEquals(d.frame(s, b).x - (d.frame(s, a).x + d.frame(s, a).w), d.frame(s, c).x - (d.frame(s, b).x + d.frame(s, b).w), 1e-4f)
            d.setStyle(s, a, ShapeStyle(gradient = Triple("00B0F0", "7030A0", 45f), shadow = ShadowKind.DOWN))
            d.setStyle(s, b, ShapeStyle(opacity = 0.5f, lineWidthPt = 3f, dash = DashKind.DOTS))
            d.setShapeFill(s, c, "FFC000"); d.setStyle(s, c, ShapeStyle(shadow = ShadowKind.SOFT))
            val arrow = d.addShape(s, ShapeKind.DOUBLE_ARROW); d.setFrame(s, arrow, Frac(0.1f, 0.4f, 0.3f, 0.1f)); d.setStyle(s, arrow, ShapeStyle(lineWidthPt = 4f))
            d.setRotation(s, b, 30f); assertEquals(30f, (d.readSlide(s).items.first { (it as? SlideItem.Text)?.shapeId == b } as SlideItem.Text).look.rotation, 0.01f)
            val pic = d.addPicture(s, photo(), "png", 600, 400); d.setFrame(s, pic, Frac(0.55f, 0.45f, 0.3f, 0.36f))
            d.setCrop(s, pic, 0.25f, 0f, 0.25f, 0f); d.frame(s, pic).let { assertEquals(0.625f, it.x, 1e-3f); assertEquals(0.15f, it.w, 1e-3f) }
            d.setCrop(s, pic, 0f, 0f, 0f, 0f); d.frame(s, pic).let { assertEquals(0.55f, it.x, 1e-3f); assertEquals(0.3f, it.w, 1e-3f) }
            d.setCrop(s, pic, 0.1f, 0.1f, 0.1f, 0.1f); d.changeShape(s, pic, ShapeKind.HEART); d.setStyle(s, pic, ShapeStyle(shadow = ShadowKind.STRONG, opacity = 0.8f))
            d.copyStyle(s, a, s, c)
            val draw = d.addDrawing(s, listOf(listOf(0.1f to 0.7f, 0.15f to 0.6f, 0.2f to 0.72f, 0.27f to 0.62f, 0.35f to 0.75f), listOf(0.1f to 0.85f, 0.4f to 0.85f)), "C00000", 4f)
            assertTrue(d.frames(s).containsKey(draw))
            draw(d, s, "formas")
            // Todas las formas de la galería
            val g = d.addSlide(s, NewSlideLayout.BLANK)
            ShapeKind.entries.forEachIndexed { i, k -> val id = d.addShape(g, k); d.setFrame(g, id, Frac(0.02f + (i % 9) * 0.108f, 0.03f + (i / 9) * 0.19f, 0.09f, if (k == ShapeKind.LINE || k.prst == "straightConnector1") 0.05f else 0.13f)) }
            draw(d, g, "galeria")
            // Copiar entre diapositivas y a otra presentación
            val clip = d.copyShape(s, pic); val n = d.pasteShape(g, clip); assertTrue(d.frames(g).containsKey(n))
            PptxDeck.open(res("Tema.pptx")).use { o -> val k = o.pasteShape(0, clip); assertTrue(o.frames(0).containsKey(k)); File(out, "ppt_pegado.pptx").outputStream().use { o.save(it) } }
            d.setPictureBackground(g, photo(), "png", all = false)
            d.moveSlideTo(g, 0); assertTrue(d.readSlide(0).background is PFill.Picture)
            File(out, "ppt_formas.pptx").outputStream().use { d.save(it) }
        }
        PptxDeck.open(File(out, "ppt_formas.pptx")).use { assertTrue(it.slideCount >= 3) }
    }

    @Test fun diagramsAndOutline() {
        PptxDeck.open(res("P.pptx")).use { d ->
            var at = d.slideCount - 1
            for (k in DiagramKind.entries) {
                at = d.addSlide(at, NewSlideLayout.TITLE_ONLY)
                val t = d.readSlide(at).items.filterIsInstance<SlideItem.Text>().first { it.hint != null }
                d.setShapeText(at, t.shapeId!!, k.label)
                d.addDiagram(at, k, k.example.lines()); draw(d, at, "diagrama_${k.name}")
            }
            at = d.addSlide(at, NewSlideLayout.BLANK); d.addDiagram(at, DiagramKind.PROCESS, (1..8).map { "Paso número $it" }); draw(d, at, "diagrama_8")
            at = d.addSlide(at, NewSlideLayout.BLANK); d.addDiagram(at, DiagramKind.LIST, (1..10).map { "Elemento $it" }); draw(d, at, "diagrama_10")
            val before = d.slideCount
            assertEquals(2, d.addSlidesFromText(at, "Introducción\n- Qué es\n- Para qué sirve\n\n2) Cierre\nGracias por venir"))
            assertEquals(before + 2, d.slideCount); draw(d, at + 1, "texto")
            assertTrue(d.outline().contains("Introducción\n   • Qué es")); assertTrue(d.outline().contains("Cierre\n   • Gracias"))
            File(out, "ppt_diagramas.pptx").outputStream().use { d.save(it) }
        }
    }

    @Test fun tablesReplaceUndoAndGroups() {
        PptxDeck.open(res("P.pptx")).use { d ->
            val s = d.addSlide(0, NewSlideLayout.BLANK); val t = d.addTable(s, 3, 3)
            d.setTableText(s, t, "A\tB\tC\n1\t2\t3\n4\t5\t6")
            d.tableInsertRow(s, t, 2); assertEquals("A\tB\tC\n1\t2\t3\n\t\t\n4\t5\t6", d.tableText(s, t))
            d.tableInsertColumn(s, t, 1); assertEquals("A\t\tB\tC", d.tableText(s, t).lines()[0])
            d.tableDeleteRow(s, t, 2); d.tableDeleteColumn(s, t, 0); assertEquals("\tB\tC\n\t2\t3\n\t5\t6", d.tableText(s, t))
            draw(d, s, "tabla")
            d.history.begin()
            val x = d.addTextBox(s, "Hola mundo, hola"); d.setTextFormatRange(s, x, 2, 7, TextFormat(bold = true)); d.history.commit()
            assertEquals(mapOf(s to 2), d.findText("hola")); assertEquals(2, d.replaceText("hola", "Adiós")); d.history.commit()
            fun text() = (d.readSlide(s).items.first { (it as? SlideItem.Text)?.shapeId == x } as SlideItem.Text).plainText
            assertEquals("Adiós mundo, Adiós", text()); assertTrue(d.undo()); assertEquals("Hola mundo, hola", text())
            assertTrue(d.undo()); assertTrue(!d.frames(s).containsKey(x)); assertTrue(d.redo()); assertEquals("Hola mundo, hola", text())
            d.setTextLayout(s, x, anchor = "b", linePercent = 150, columns = 2)
            File(out, "ppt_tabla.pptx").outputStream().use { d.save(it) }
        }
        for (f in listOf("Tema.pptx", "Prueba_completa.pptx")) PptxDeck.open(res(f)).use { d ->
            for (i in 0 until d.slideCount) if (d.hasGroups(i)) {
                draw(d, i, "grupo_${f}_$i"); val n = d.ungroupAll(i); draw(d, i, "grupo_${f}_${i}_suelto"); println("$f $i $n"); assertTrue(n > 0 && !d.hasGroups(i))
            }
            File(out, "ppt_desagrupado_$f").outputStream().use { d.save(it) }
        }
        File(out, "pares_pro.txt").writeText(listOf("ppt_formas.pptx", "ppt_diagramas.pptx", "ppt_tabla.pptx").joinToString("") { "$it|orig_P.pptx\n" } +
            "ppt_pegado.pptx|orig_Tema.pptx,orig_P.pptx\nppt_desagrupado_Tema.pptx|orig_Tema.pptx\nppt_desagrupado_Prueba_completa.pptx|orig_Prueba_completa.pptx\n" +
            listOf("excel_notas", "excel_dinamica", "excel_tabla").joinToString("") { "$it.xlsx|orig_X.xlsx\n" })
        for (n in listOf("P.pptx", "Tema.pptx", "Prueba_completa.pptx", "X.xlsx")) res(n).copyTo(File(out, "orig_$n"), overwrite = true)
    }
}
