package com.docufusion.core.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Funciones de Excel: cada una con el resultado que da Excel. */
class FormulaFunctionsTest {
    // Hoja de prueba:  A: nombres, B: regiones, C: ventas, D: fechas (serie de Excel), E: flujo de caja
    private val data: Map<Pair<Int, Int>, FValue> = buildMap {
        val names = listOf("Ana", "Luis", "Marta", "Pedro", "Sofía")
        val regions = listOf("Norte", "Sur", "Norte", "Este", "Sur")
        val sales = listOf(120.0, 80.0, 200.0, 50.0, 80.0)
        names.forEachIndexed { i, n -> put(0 to i, FValue.Str(n)) }
        regions.forEachIndexed { i, n -> put(1 to i, FValue.Str(n)) }
        sales.forEachIndexed { i, n -> put(2 to i, FValue.Num(n)) }
        put(3 to 0, FValue.Num(46022.0))   // 31/12/2025
        put(3 to 1, FValue.Num(46068.0))   // 15/02/2026
        listOf(-1000.0, 300.0, 400.0, 500.0).forEachIndexed { i, v -> put(4 to i, FValue.Num(v)) }
    }
    private val ev = FormulaEvaluator({ _, c, r -> data[c to r] ?: FValue.Empty })

    private fun f(user: String): FValue = ev.evaluate(FormulaCatalog.toFile(user))
    private fun n(user: String) = (f(user) as? FValue.Num)?.v ?: error("$user = ${f(user)}")
    private fun t(user: String) = (f(user) as? FValue.Str)?.v ?: error("$user = ${f(user)}")

    @Test fun lookups() {
        assertEquals(200.0, n("=BUSCARX(\"Marta\"; A1:A5; C1:C5)"), 1e-9)
        assertEquals("No está", t("=BUSCARX(\"Juan\"; A1:A5; C1:C5; \"No está\")"))
        assertEquals("Sur", t("=INDICE(B1:B5; COINCIDIR(\"Luis\"; A1:A5; 0))"))
        assertEquals(3.0, n("=COINCIDIR(\"Mar*\"; A1:A5; 0)"), 1e-9)
        assertEquals("b", t("=ELEGIR(2; \"a\"; \"b\"; \"c\")"))
        assertEquals(5.0, n("=FILAS(A1:C5)"), 1e-9)
        assertEquals(3.0, n("=COLUMNAS(A1:C5)"), 1e-9)
        assertTrue(FormulaCatalog.toFile("=BUSCARX(1; A1:A2; B1:B2)").startsWith("_xlfn.XLOOKUP("))
        assertEquals("=BUSCARX(1; A1:A2; B1:B2)", FormulaCatalog.toUser("_xlfn.XLOOKUP(1,A1:A2,B1:B2)"))
    }

    @Test fun conditionsAndCriteria() {
        assertEquals(320.0, n("=SUMAR.SI.CONJUNTO(C1:C5; B1:B5; \"Norte\")"), 1e-9)
        assertEquals(1.0, n("=CONTAR.SI.CONJUNTO(B1:B5; \"Sur\"; C1:C5; \">=80\"; A1:A5; \"S*\")"), 1e-9)
        assertEquals(160.0, n("=PROMEDIO.SI.CONJUNTO(C1:C5; B1:B5; \"Norte\")"), 1e-9)
        assertEquals(80.0, n("=MAX.SI.CONJUNTO(C1:C5; B1:B5; \"Sur\")"), 1e-9)
        assertEquals("B", t("=SI.CONJUNTO(C1>150; \"A\"; C1>100; \"B\"; VERDADERO; \"C\")"))
        assertEquals("Dos", t("=CAMBIAR(2; 1; \"Uno\"; 2; \"Dos\"; \"Otro\")"))
        assertEquals("Otro", t("=CAMBIAR(9; 1; \"Uno\"; 2; \"Dos\"; \"Otro\")"))
        assertEquals("x", t("=SI.ND(BUSCARV(\"Zoe\"; A1:C5; 3; FALSO); \"x\")"))
        assertEquals(120.0 * 300 + 80 * 400 + 200 * 500, n("=SUMAPRODUCTO(C1:C3; E2:E4)"), 1e-9)
        assertEquals(530.0, n("=SUBTOTALES(9; C1:C5)"), 1e-9)
    }

    @Test fun mathAndStats() {
        assertEquals(3.15, n("=REDONDEAR.MAS(3,141; 2)"), 1e-9)
        assertEquals(3.14, n("=REDONDEAR.MENOS(3,149; 2)"), 1e-9)
        assertEquals(15.0, n("=MULTIPLO.SUPERIOR(12; 5)"), 1e-9)
        assertEquals(10.0, n("=MULTIPLO.INFERIOR(12; 5)"), 1e-9)
        assertEquals(120.0, n("=FACT(5)"), 1e-9)
        assertEquals(120.0, n("=COMBINAT(10; 3)"), 1e-9)
        assertEquals(6.0, n("=M.C.D(12; 18)"), 1e-9)
        assertEquals(12.0, n("=M.C.M(4; 6)"), 1e-9)
        assertEquals("MMXXVI", t("=NUMERO.ROMANO(2026)"))
        assertEquals(80.0, n("=MEDIANA(C1:C5)"), 1e-9)
        assertEquals(80.0, n("=MODA.UNO(C1:C5)"), 1e-9)
        assertEquals(120.0, n("=K.ESIMO.MAYOR(C1:C5; 2)"), 1e-9)
        assertEquals(1.0, n("=JERARQUIA.EQV(200; C1:C5)"), 1e-9)
        assertEquals(58.137767414994535, n("=DESVEST.M(C1:C5)"), 1e-9)
        assertEquals(120.0, n("=PERCENTIL.INC(C1:C5; 0,75)"), 1e-9)
    }

    @Test fun text() {
        assertEquals("Ana, Luis, Marta", t("=UNIRCADENAS(\", \"; VERDADERO; A1:A3)"))
        assertEquals("Hola Mundo Feliz", t("=NOMPROPIO(\"hola mUNDO feliz\")"))
        assertEquals("b-b-c", t("=SUSTITUIR(\"a-b-c\"; \"a\"; \"b\")"))
        assertEquals("xyzde", t("=REEMPLAZAR(\"abcde\"; 1; 3; \"xyz\")"))
        assertEquals(3.0, n("=HALLAR(\"C\"; \"abcde\")"), 1e-9)
        assertEquals("ana", t("=TEXTOANTES(\"ana@correo.es\"; \"@\")"))
        assertEquals("correo.es", t("=TEXTODESPUES(\"ana@correo.es\"; \"@\")"))
        assertEquals("1.234,50", t("=TEXTO(1234,5; \"#.##0,00\")"))
        assertEquals("31/12/2025", t("=TEXTO(D1; \"dd/mm/aaaa\")"))
        assertEquals(12.5, n("=VALOR(\"12,5\")"), 1e-9)
        assertEquals("***", t("=REPETIR(\"*\"; 3)"))
    }

    @Test fun dates() {
        assertEquals(46022.0, n("=FECHA(2025; 12; 31)"), 1e-9)
        assertEquals(2026.0, n("=AÑO(D2)"), 1e-9)
        assertEquals(2.0, n("=MES(D2)"), 1e-9)
        assertEquals(46081.0, n("=FIN.MES(D2; 0)"), 1e-9)          // 28/02/2026
        assertEquals(46112.0, n("=FECHA.MES(D1; 3)"), 1e-9)        // 31/03/2026
        assertEquals(1.0, n("=SIFECHA(D1; D2; \"M\")"), 1e-9)
        assertEquals(46.0, n("=DIAS(D2; D1)"), 1e-9)
        assertEquals(3.0, n("=DIASEM(D1; 2)"), 1e-9)              // miércoles
        assertEquals(33.0, n("=DIAS.LAB(D1; D2)"), 1e-9)
    }

    @Test fun finance() {
        assertEquals(-188.71233644010877, n("=PAGO(5%/12; 60; 10000)"), 1e-6)
        assertEquals(-41.66666666666667, n("=PAGOINT(5%/12; 1; 60; 10000)"), 1e-6)
        assertEquals(10000.0, n("=VA(5%/12; 60; -188,71233644010877)"), 1e-4)
        assertEquals(0.0889633946932915, n("=TIR(E1:E4)"), 1e-6)
        assertEquals(1800.0, n("=SLN(10000; 1000; 5)"), 1e-9)
    }
}
