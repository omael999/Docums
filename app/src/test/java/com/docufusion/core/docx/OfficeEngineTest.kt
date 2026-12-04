package com.docufusion.core.docx

import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.SlideItem
import com.docufusion.core.office.XlsxBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Pruebas de edición de PowerPoint y Excel (JVM). */
class OfficeEngineTest {
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())

    @Test fun editPowerPoint() {
        val out = File.createTempFile("pres", ".pptx")
        PptxDeck.open(res("P.pptx")).use { d ->
            assertEquals(3, d.slideCount)
            val body = d.readSlide(1).items.filterIsInstance<SlideItem.Text>()[1]
            d.setShapeText(1, body.shapeId!!, "Uno\nDos\nTres\nCuatro")
            d.duplicateSlide(1)
            d.moveSlide(0, 1)
            out.outputStream().use { d.save(it) }
        }
        PptxDeck.open(out).use { d ->
            assertEquals(4, d.slideCount)
            val t = d.readSlide(0).items.filterIsInstance<SlideItem.Text>()[1]
            assertEquals("Uno\nDos\nTres\nCuatro", t.plainText)
            assertEquals(t.plainText, d.readSlide(2).items.filterIsInstance<SlideItem.Text>()[1].plainText)
        }
    }

    @Test fun editExcel() {
        val out = File.createTempFile("libro", ".xlsx")
        XlsxBook.open(res("X.xlsx")).use { b ->
            b.setCell(0, 1, 1, "15,75")
            b.setCell(0, 0, 9, "Nuevo")
            b.setCell(0, 2, 9, "=B2*2")
            out.outputStream().use { b.save(it) }
        }
        XlsxBook.open(out).use { b ->
            val s = b.readSheet(0)
            val cells = s.rows.associate { it.index to it.cells }
            assertEquals("15,75", cells[1]!![1]!!.text)
            assertEquals("Nuevo", cells[9]!![0]!!.text)
            assertEquals("=B2*2", b.cellInput(0, 2, 9))
            assertTrue(cells[1]!![2]!!.text.contains("2026"))   // la fecha conserva su formato
        }
    }
}
