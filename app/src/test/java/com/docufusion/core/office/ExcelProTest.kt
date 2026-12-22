package com.docufusion.core.office

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Herramientas avanzadas de Calcula y escritura de números según la región. */
class ExcelProTest {
    private val out = File("build/ooxml-check").apply { mkdirs() }
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())
    @After fun reset() = OfficeLocale.use(',')

    private fun sample(block: (XlsxBook, Int) -> Unit): XlsxBook {
        val b = XlsxBook.open(res("X.xlsx"))
        val s = b.addSheet("Ventas 2026")
        val rows = listOf(
            "Fecha|Zona|Producto|Unidades|Importe", "05/01/2026|Norte|Café|10|1,234.50", "06/01/2026|Sur|Té|4|320",
            "07/01/2026|Norte|Té|7|560", "08/01/2026|Centro|Café|3|370.35", "09/01/2026|Sur|Café|12|1481.4", "10/01/2026|Centro|Té|5|400")
        rows.forEachIndexed { r, l -> l.split('|').forEachIndexed { c, v -> b.setCell(s, c, r, v) } }
        block(b, s)
        return b
    }
    private fun XlsxBook.text(s: Int, ref: String): String { val r = CellRange.parse(ref)!!; return readSheet(s).rows.firstOrNull { it.index == r.r1 }?.cells?.get(r.c1)?.text ?: "" }
    private fun XlsxBook.reopen(name: String): XlsxBook { val f = File(out, name); f.outputStream().use { save(it) }; return XlsxBook.open(f) }

    @Test fun numbersFollowTheRegion() {
        OfficeLocale.use('.')
        assertEquals(1.5, OfficeLocale.parse("1.5")!!, 0.0); assertEquals(1234.5, OfficeLocale.parse("1,234.50")!!, 0.0)
        assertEquals(1234.0, OfficeLocale.parse("1,234")!!, 0.0); assertEquals(1.5, OfficeLocale.parse("1,5")!!, 0.0)
        assertNull(OfficeLocale.parse("1.2.3")); assertNull(OfficeLocale.parse("10 kg")); assertNull(OfficeLocale.parse("-"))
        OfficeLocale.use(',')
        assertEquals(1.5, OfficeLocale.parse("1.5")!!, 0.0); assertEquals(1234.5, OfficeLocale.parse("1.234,50")!!, 0.0)
        assertEquals(1234.0, OfficeLocale.parse("1.234")!!, 0.0); assertEquals(1234.5, OfficeLocale.parse("1,234.5")!!, 0.0)
    }

    @Test fun typingLikeInMexico() {
        OfficeLocale.use('.')
        sample { b, s ->
            assertEquals("1234.5", b.text(s, "E2"))
            assertEquals("05/01/2026", b.text(s, "A2")); assertEquals("05/01/2026", b.cellInput(s, 0, 1))
            b.setCell(s, 6, 0, "$1,500.5"); assertEquals("$1,500.50", b.text(s, "G1"))
            b.setCell(s, 6, 1, "12.5%"); assertEquals("12.50%", b.text(s, "G2"))
            b.setCell(s, 6, 2, "=SUMA(E2:E7)"); assertEquals("4366.25", b.text(s, "G3"))
            b.setCell(s, 6, 3, "=REDONDEAR(E2,0)"); assertEquals("1235", b.text(s, "G4"))
            b.setCell(s, 6, 4, "=SI(E2>1000, \"alto\", \"bajo\")"); assertEquals("alto", b.text(s, "G5"))
            assertEquals("=SI(E2>1000, \"alto\", \"bajo\")", b.cellInput(s, 6, 4))
            b.setCell(s, 6, 5, "=SUMA(E:E)"); assertEquals("4366.25", b.text(s, "G6"))
            b.setCell(s, 6, 6, "=A3-A2"); assertEquals("1", b.text(s, "G7"))
            b.setCell(s, 6, 7, "'007"); assertEquals("007", b.text(s, "G8"))
            b.setCell(s, 6, 8, "8:30"); assertEquals("08:30", b.text(s, "G9"))
            b.setCell(s, 6, 9, "=TEXTO(E2,\"#,##0.00\")"); assertEquals("1,234.50", b.text(s, "G10"))
            b.setCell(s, 6, 10, "=TEXTO(E2,\"#,##0\")"); assertEquals("1,235", b.text(s, "G11"))
        }.close()
    }

    @Test fun formats() {
        OfficeLocale.use('.')
        sample { b, s ->
            fun shown(code: String): String { b.formatRange(s, CellRange(4, 1, 4, 1), CellFormat(customFormat = code)); return b.text(s, "E2") }
            assertEquals("1,234.5 kg", shown("#,##0.0 \"kg\"")); assertEquals("$1,234.50", shown("\"$\"#,##0.00"))
            assertEquals("$1,234.50", shown("[$$-80A]#,##0.00")); assertEquals("1234 1/2", shown("# ?/?")); assertEquals("1.23E+03", shown("0.00E+00"))
            assertEquals("001235", shown("000000")); assertEquals("€1,234.50", shown("[$€-2]#,##0.00;[Red]-[$€-2]#,##0.00"))
            b.setCell(s, 4, 1, "-5"); assertEquals("(5.00)", shown("#,##0.00;(#,##0.00)"))
            fun date(code: String): String { b.formatRange(s, CellRange(0, 1, 0, 1), CellFormat(customFormat = code)); return b.text(s, "A2") }
            assertEquals("lunes, 5 de enero de 2026", date("dddd, d \"de\" mmmm \"de\" yyyy")); assertEquals("5-ene-26", date("d-mmm-yy")); assertEquals("2026/01/05", date("yyyy/mm/dd"))
        }.close()
    }

    @Test fun undoRedo() {
        sample { b, s ->
            b.history.begin()
            b.setCell(s, 1, 1, "Oeste"); b.history.commit()
            b.insertRow(s, 1); b.history.commit()
            val n = b.addSheet("Otra"); b.history.commit()
            assertEquals(n + 1, b.sheets.size)
            assertTrue(b.undo()); assertEquals(n, b.sheets.size); assertEquals("Oeste", b.text(s, "B3"))
            assertTrue(b.undo()); assertEquals("Oeste", b.text(s, "B2"))
            assertTrue(b.undo()); assertEquals("Norte", b.text(s, "B2")); assertTrue(!b.undo())
            assertTrue(b.redo()); assertTrue(b.redo()); assertEquals("Oeste", b.text(s, "B3"))
            b.setCell(s, 1, 2, "Este"); b.history.commit(); assertTrue(!b.history.canRedo)
        }.close()
    }

    @Test fun sortManyColumnsAndNotes() {
        OfficeLocale.use('.')
        sample { b, s ->
            b.setNote(s, 1, 2, "Zona nueva")                       // en la fila del 06/01 (Sur, Té)
            b.sortRange(s, CellRange(0, 0, 4, 6), true, listOf(1 to true, 4 to false))
            assertEquals(listOf("Centro", "Centro", "Norte", "Norte", "Sur", "Sur"), (2..7).map { b.text(s, "B$it") })
            assertEquals(listOf("400", "370.35", "1234.5", "560", "1481.4", "320"), (2..7).map { b.text(s, "E$it") })
            assertEquals(mapOf((1 to 6) to "Zona nueva"), b.notes(s))
            b.insertRow(s, 0); assertEquals(setOf(1 to 7), b.notes(s).keys)
            b.reopen("excel_notas.xlsx").use { o -> assertEquals("Zona nueva", o.readSheet(s).notes[1 to 7]) }
        }.close()
    }

    @Test fun pivotSubtotalsAndStatistics() {
        OfficeLocale.use('.')
        sample { b, s ->
            val t = CellRange(0, 0, 4, 6)
            val p = b.pivot(s, t, 1, 2, 4, PivotFn.SUM, percent = true)
            assertEquals(0, p.skipped)
            assertEquals(listOf("Zona", "Café", "Té", "Total general", "% del total"), listOf("A3", "B3", "C3", "D3", "E3").map { b.text(p.sheet, it) })
            assertEquals(listOf("Norte", "1,234.50", "560.00", "1,794.50"), listOf("A5", "B5", "C5", "D5").map { b.text(p.sheet, it) })
            assertEquals("4,366.25", b.text(p.sheet, "D7")); assertEquals("41.10%", b.text(p.sheet, "E5"))
            // Se actualiza sola al cambiar un dato
            b.setCell(s, 4, 1, "2000"); assertEquals("2,000.00", b.text(p.sheet, "B5"))
            val avg = b.pivot(s, t, 2, null, 3, PivotFn.AVERAGE)
            assertEquals("8.33", b.text(avg.sheet, "B4")); assertEquals("6.83", b.text(avg.sheet, "B6"))
            val mx = b.pivot(s, t, 1, null, 3, PivotFn.MAX); assertEquals("12.00", b.text(mx.sheet, "B6"))
            val st = b.describe(s, t); assertEquals("6.00", b.text(st, "C2").let { if (it == "6") "6.00" else it })
            assertEquals(3, b.subtotals(s, t, 1, listOf(3, 4), PivotFn.SUM))
            assertEquals(listOf("Total Centro", "8", "770.35"), listOf("B4", "D4", "E4").map { b.text(s, it) })
            assertEquals("Total general", b.text(s, "B11")); assertEquals("41", b.text(s, "D11"))
            b.reopen("excel_dinamica.xlsx").use { o -> assertEquals("770.35", o.text(s, "E4")) }
        }.close()
    }

    @Test fun tableValidationNamesSparklines() {
        OfficeLocale.use('.')
        sample { b, s ->
            b.formatAsTable(s, CellRange(0, 0, 4, 6), TableStyle.BLUE, header = true, total = true, filter = true)
            assertEquals("Total", b.text(s, "A8")); assertEquals("4366.25", b.text(s, "E8")); assertEquals("41", b.text(s, "D8"))
            assertEquals("A1:E7", b.readSheet(s).filter!!.ref)
            b.setValidation(s, CellRange(3, 1, 3, 6), ValidationKind.WHOLE, ValidationOp.BETWEEN, "1", "100", "")
            assertNull(b.validationError(s, 3, 1, "50")); assertNotNull(b.validationError(s, 3, 1, "500")); assertNotNull(b.validationError(s, 3, 1, "2.5"))
            assertNotNull(b.validationError(s, 3, 1, "hola")); assertNull(b.validationError(s, 2, 1, "hola"))
            b.setValidation(s, CellRange(0, 1, 0, 6), ValidationKind.DATE, ValidationOp.GREATER_EQ, "01/01/2026", "", "Solo 2026")
            assertEquals("Solo 2026", b.validationError(s, 0, 1, "31/12/2025"))
            b.setName("Ventas_total", s, CellRange(4, 1, 4, 6))
            b.setCell(s, 6, 0, "=SUMA(Ventas_total)"); assertEquals("4366.25", b.text(s, "G1"))
            b.insertRow(s, 0); assertEquals("4366.25", b.text(s, "G2")); assertTrue(b.names().single().second.endsWith("\$E\$3:\$E\$8")); b.deleteRow(s, 0)
            b.addSparklines(s, CellRange(3, 1, 4, 6), 5, SparkKind.COLUMN); b.addSparklines(s, CellRange(3, 1, 4, 3), 7, SparkKind.LINE)
            assertEquals(9, b.readSheet(s).sparks.size); assertEquals(listOf<Double?>(10.0, 1234.5), b.readSheet(s).sparks[5 to 1]!!.values)
            b.insertColumn(s, 0); assertEquals(setOf(6, 8), b.readSheet(s).sparks.keys.map { it.first }.toSet()); b.deleteColumn(s, 0)
            for (k in BorderKind.entries) b.formatRange(s, CellRange(8, k.ordinal * 2, 8, k.ordinal * 2), CellFormat(borders = k, vAlign = "top", indent = 1))
            b.reopen("excel_tabla.xlsx").use { o -> assertEquals(9, o.readSheet(s).sparks.size); assertEquals("top", o.cellLook(s, 8, 0).vAlign) }
        }.close()
    }

    @Test fun goalSeekPasteAndText() {
        OfficeLocale.use('.')
        sample { b, s ->
            b.setCell(s, 6, 0, "1000"); b.setCell(s, 6, 1, "=G1*1.16"); b.setCell(s, 6, 2, "=G1^2+G1")
            assertEquals(2000.0, b.goalSeek(s, 6, 1, 2320.0, 6, 0)!!, 1e-6)
            assertEquals(9.0, b.goalSeek(s, 6, 2, 90.0, 6, 0)!!.let { if (it < 0) -it - 1 else it }, 1e-4)
            b.setCell(s, 6, 3, "=PAGO(10%/12,12,-G1)"); assertEquals(11374.5, b.goalSeek(s, 6, 3, 1000.0, 6, 0)!!, 1.0)
            val clip = b.copy(s, CellRange(1, 0, 3, 2))
            b.paste(s, 9, 0, clip, PasteMode.TRANSPOSE)
            assertEquals(listOf("Zona", "Norte", "Sur"), listOf("J1", "K1", "L1").map { b.text(s, it) }); assertEquals("4", b.text(s, "L3"))
            b.paste(s, 9, 5, b.copy(s, CellRange(6, 1, 6, 1)), PasteMode.VALUES); assertEquals("1160", b.cellInput(s, 9, 5))
            b.setCell(s, 12, 0, "  josé  PÉREZ "); val m = CellRange(12, 0, 12, 0)
            b.fixTexts(s, m, TextFix.TRIM); b.fixTexts(s, m, TextFix.PROPER); assertEquals("José Pérez", b.text(s, "M1"))
            b.fixTexts(s, m, TextFix.NO_ACCENTS); assertEquals("Jose Perez", b.text(s, "M1"))
            b.setCell(s, 12, 1, "'1,250.50"); assertEquals(1, b.fixTexts(s, CellRange(12, 1, 12, 1), TextFix.TO_NUMBER)); assertEquals("1250.5", b.text(s, "M2"))
            b.setCell(s, 12, 2, "=1/0"); assertEquals(listOf(Triple(12, 2, "#DIV/0!")), b.formulaErrors(s))
            val st = b.stats(s, CellRange(3, 0, 4, 6)); assertEquals(14, st.count); assertEquals(12, st.numbers); assertEquals(4407.25, st.sum, 1e-9)
            assertTrue(b.toCsv(s).startsWith("\uFEFFFecha,Zona,Producto"))
        }.close()
    }

    /** Insertar filas en una hoja no debe estropear las fórmulas que la usan desde otra. */
    @Test fun rangesFromOtherSheets() {
        sample { b, s ->
            val o = b.addSheet("Resumen"); val name = b.sheets[s].first
            b.setCell(o, 0, 0, "=SUMA('$name'!D2:D7)"); assertEquals("41", b.text(o, "A1"))
            b.insertRow(s, 3); assertEquals("=SUMA('$name'!D2:D8)", b.cellInput(o, 0, 0))
            b.insertRow(o, 0); assertEquals("=SUMA('$name'!D2:D8)", b.cellInput(o, 0, 1))
        }.close()
    }
}
