package com.docufusion.core.office

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** Valor de una celda o de una expresión. */
sealed class FValue {
    data class Num(val v: Double) : FValue()
    data class Str(val v: String) : FValue()
    data class Bool(val v: Boolean) : FValue()
    data class Err(val code: String) : FValue()           // #DIV/0!, #VALUE!, #REF!, #NAME?, #N/A
    object Empty : FValue()
    class Range(val cells: List<List<FValue>>) : FValue() { val flat get() = cells.flatten() }
}

/** Catálogo de funciones (nombre en español para la interfaz, nombre real en el archivo). */
object FormulaCatalog {
    data class Fn(val es: String, val en: String, val syntax: String, val help: String)

    val functions = listOf(
        Fn("SUMA", "SUM", "SUMA(A1:A10)", "Suma un rango de celdas"),
        Fn("PROMEDIO", "AVERAGE", "PROMEDIO(A1:A10)", "Media aritmética"),
        Fn("CONTAR", "COUNT", "CONTAR(A1:A10)", "Cuenta las celdas con números"),
        Fn("CONTARA", "COUNTA", "CONTARA(A1:A10)", "Cuenta las celdas que no están vacías"),
        Fn("MAX", "MAX", "MAX(A1:A10)", "Valor máximo"),
        Fn("MIN", "MIN", "MIN(A1:A10)", "Valor mínimo"),
        Fn("SI", "IF", "SI(A1>10; \"Sí\"; \"No\")", "Devuelve un valor u otro según una condición"),
        Fn("SUMAR.SI", "SUMIF", "SUMAR.SI(A1:A10; \">5\")", "Suma las celdas que cumplen un criterio"),
        Fn("CONTAR.SI", "COUNTIF", "CONTAR.SI(A1:A10; \"Café\")", "Cuenta las celdas que cumplen un criterio"),
        Fn("PROMEDIO.SI", "AVERAGEIF", "PROMEDIO.SI(A1:A10; \">0\")", "Media de las celdas que cumplen un criterio"),
        Fn("BUSCARV", "VLOOKUP", "BUSCARV(\"Té\"; A1:C10; 2; FALSO)", "Busca en la primera columna y devuelve otra"),
        Fn("SI.ERROR", "IFERROR", "SI.ERROR(A1/B1; 0)", "Valor alternativo si hay error"),
        Fn("Y", "AND", "Y(A1>0; B1>0)", "Verdadero si todas las condiciones lo son"),
        Fn("O", "OR", "O(A1>0; B1>0)", "Verdadero si alguna condición lo es"),
        Fn("NO", "NOT", "NO(A1>0)", "Invierte una condición"),
        Fn("REDONDEAR", "ROUND", "REDONDEAR(A1; 2)", "Redondea a N decimales"),
        Fn("ENTERO", "INT", "ENTERO(A1)", "Parte entera"),
        Fn("ABS", "ABS", "ABS(A1)", "Valor absoluto"),
        Fn("RAIZ", "SQRT", "RAIZ(A1)", "Raíz cuadrada"),
        Fn("POTENCIA", "POWER", "POTENCIA(A1; 2)", "Eleva a una potencia"),
        Fn("RESIDUO", "MOD", "RESIDUO(A1; 2)", "Resto de una división"),
        Fn("PRODUCTO", "PRODUCT", "PRODUCTO(A1:A5)", "Multiplica los valores"),
        Fn("CONCATENAR", "CONCATENATE", "CONCATENAR(A1; \" \"; B1)", "Une textos"),
        Fn("MAYUSC", "UPPER", "MAYUSC(A1)", "Texto en mayúsculas"),
        Fn("MINUSC", "LOWER", "MINUSC(A1)", "Texto en minúsculas"),
        Fn("LARGO", "LEN", "LARGO(A1)", "Número de caracteres"),
        Fn("IZQUIERDA", "LEFT", "IZQUIERDA(A1; 3)", "Primeros caracteres"),
        Fn("DERECHA", "RIGHT", "DERECHA(A1; 3)", "Últimos caracteres"),
        Fn("EXTRAE", "MID", "EXTRAE(A1; 2; 3)", "Caracteres desde una posición"),
        Fn("ESPACIOS", "TRIM", "ESPACIOS(A1)", "Quita espacios sobrantes"),
        Fn("HOY", "TODAY", "HOY()", "Fecha de hoy"),
        Fn("AHORA", "NOW", "AHORA()", "Fecha y hora actuales"),
        Fn("PI", "PI", "PI()", "El número π"),
    )
    private val esToEn = functions.associate { it.es to it.en }
    private val enToEs = functions.associate { it.en to it.es }

    /**
     * Convierte lo que escribe el usuario ("=SUMA(A1:A3; 2,5)") al formato del archivo ("SUM(A1:A3,2.5)").
     * Acepta también la notación inglesa directamente.
     */
    fun toFile(userFormula: String): String {
        val f = userFormula.trim().removePrefix("=")
        val spanish = f.contains(';')
        val sb = StringBuilder()
        var i = 0
        while (i < f.length) {
            val ch = f[i]
            when {
                ch == '"' -> { val end = f.indexOf('"', i + 1).let { if (it < 0) f.length - 1 else it }; sb.append(f, i, end + 1); i = end + 1 }
                ch.isLetter() || ch == '_' -> {
                    var j = i
                    while (j < f.length && (f[j].isLetterOrDigit() || f[j] == '.' || f[j] == '_' || f[j] == '$')) j++
                    val word = f.substring(i, j)
                    val up = word.uppercase()
                    val isFn = j < f.length && f[j] == '('
                    sb.append(when {
                        isFn -> esToEn[up] ?: up
                        up == "VERDADERO" -> "TRUE"
                        up == "FALSO" -> "FALSE"
                        else -> word.uppercase()
                    })
                    i = j
                }
                spanish && ch == ';' -> { sb.append(','); i++; while (i < f.length && f[i] == ' ') i++ }
                !spanish && ch == ',' && !(i > 0 && f[i - 1].isDigit() && i + 1 < f.length && f[i + 1].isDigit()) -> { sb.append(','); i++; while (i < f.length && f[i] == ' ') i++ }
                spanish && ch == ',' && i > 0 && f[i - 1].isDigit() && i + 1 < f.length && f[i + 1].isDigit() -> { sb.append('.'); i++ }
                else -> { sb.append(ch); i++ }
            }
        }
        return sb.toString()
    }

    /** Formato del archivo -> lo que ve el usuario (funciones en español, ";" como separador). */
    fun toUser(fileFormula: String): String {
        val f = fileFormula
        val sb = StringBuilder("=")
        var i = 0
        while (i < f.length) {
            val ch = f[i]
            when {
                ch == '"' -> { val end = f.indexOf('"', i + 1).let { if (it < 0) f.length - 1 else it }; sb.append(f, i, end + 1); i = end + 1 }
                ch.isLetter() || ch == '_' -> {
                    var j = i
                    while (j < f.length && (f[j].isLetterOrDigit() || f[j] == '.' || f[j] == '_' || f[j] == '$')) j++
                    val word = f.substring(i, j)
                    val isFn = j < f.length && f[j] == '('
                    sb.append(when {
                        isFn -> enToEs[word.uppercase().removePrefix("_XLFN.")] ?: word
                        word == "TRUE" -> "VERDADERO"
                        word == "FALSE" -> "FALSO"
                        else -> word
                    })
                    i = j
                }
                ch == ',' -> { sb.append("; "); i++ }
                ch == '.' && i > 0 && f[i - 1].isDigit() && i + 1 < f.length && f[i + 1].isDigit() -> { sb.append(','); i++ }
                else -> { sb.append(ch); i++ }
            }
        }
        return sb.toString()
    }
}

/**
 * Evaluador de fórmulas de Excel (subconjunto habitual): aritmética, comparaciones, "&",
 * porcentajes, referencias A1/$A$1, rangos, otras hojas ('Hoja 2'!A1) y las funciones del catálogo.
 */
class FormulaEvaluator(
    private val cellValue: (sheet: String?, col: Int, row: Int) -> FValue,
    private val date1904: Boolean = false,
) {
    fun evaluate(formula: String): FValue = try {
        val p = Parser(formula.removePrefix("="))
        val v = p.expr()
        if (!p.atEnd()) FValue.Err("#NAME?") else v
    } catch (e: FormulaError) { FValue.Err(e.code) } catch (e: Exception) { FValue.Err("#VALUE!") }

    private class FormulaError(val code: String) : RuntimeException()

    private inner class Parser(private val s: String) {
        private var i = 0
        fun atEnd(): Boolean { ws(); return i >= s.length }
        private fun ws() { while (i < s.length && s[i] == ' ') i++ }
        private fun peek(str: String): Boolean { ws(); return s.startsWith(str, i) }
        private fun eat(str: String): Boolean { if (peek(str)) { i += str.length; return true }; return false }

        fun expr(): FValue = comparison()

        private fun comparison(): FValue {
            var l = concat()
            while (true) {
                val op = listOf("<=", ">=", "<>", "=", "<", ">").firstOrNull { peek(it) } ?: return l
                i += op.length
                val r = concat()
                l = FValue.Bool(compare(l, r, op))
            }
        }

        private fun concat(): FValue {
            var l = additive()
            while (eat("&")) { val r = additive(); l = FValue.Str(text(l) + text(r)) }
            return l
        }

        private fun additive(): FValue {
            var l = term()
            while (true) {
                l = when {
                    eat("+") -> num2(l, term()) { a, b -> a + b }
                    peek("-") -> { i++; num2(l, term()) { a, b -> a - b } }
                    else -> return l
                }
            }
        }

        private fun term(): FValue {
            var l = power()
            while (true) {
                l = when {
                    eat("*") -> num2(l, power()) { a, b -> a * b }
                    eat("/") -> { val r = power(); if (num(r) == 0.0) FValue.Err("#DIV/0!") else num2(l, r) { a, b -> a / b } }
                    else -> return l
                }
            }
        }

        private fun power(): FValue {
            var l = unary()
            while (eat("^")) { val r = unary(); l = num2(l, r) { a, b -> a.pow(b) } }
            return l
        }

        private fun unary(): FValue = when {
            eat("-") -> num1(unary()) { -it }
            eat("+") -> unary()
            else -> { val v = primary(); if (eat("%")) num1(v) { it / 100 } else v }
        }

        private fun primary(): FValue {
            ws()
            if (i >= s.length) throw FormulaError("#VALUE!")
            val ch = s[i]
            if (ch == '(') { i++; val v = expr(); if (!eat(")")) throw FormulaError("#VALUE!"); return v }
            if (ch == '"') {
                val sb = StringBuilder(); i++
                while (i < s.length) {
                    if (s[i] == '"') { if (i + 1 < s.length && s[i + 1] == '"') { sb.append('"'); i += 2; continue }; i++; break }
                    sb.append(s[i]); i++
                }
                return FValue.Str(sb.toString())
            }
            if (ch.isDigit() || ch == '.') {
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (i < s.length && (s[i] == 'E' || s[i] == 'e')) { i++; if (i < s.length && (s[i] == '+' || s[i] == '-')) i++; while (i < s.length && s[i].isDigit()) i++ }
                return FValue.Num(s.substring(start, i).toDouble())
            }
            // Referencia a otra hoja: 'Mi hoja'!A1 o Hoja2!A1
            var sheet: String? = null
            if (ch == '\'') {
                val end = s.indexOf("'!", i + 1)
                if (end < 0) throw FormulaError("#REF!")
                sheet = s.substring(i + 1, end).replace("''", "'"); i = end + 2
            } else {
                val m = Regex("""[A-Za-z_][\w.]*!""").find(s, i)
                if (m != null && m.range.first == i) { sheet = m.value.dropLast(1); i = m.range.last + 1 }
            }
            val word = Regex("""[A-Za-z_$][\w.$]*""").find(s, i)?.takeIf { it.range.first == i }?.value
                ?: throw FormulaError("#NAME?")
            i += word.length
            if (sheet == null && peek("(")) { i++; return call(word.uppercase().removePrefix("_XLFN.")) }
            val ref = parseRef(word) ?: run {
                return when (word.uppercase()) { "TRUE" -> FValue.Bool(true); "FALSE" -> FValue.Bool(false); else -> throw FormulaError("#NAME?") }
            }
            if (peek(":")) {
                i++
                val word2 = Regex("""[A-Za-z$][\w$]*""").find(s, i)?.takeIf { it.range.first == i }?.value ?: throw FormulaError("#REF!")
                i += word2.length
                val ref2 = parseRef(word2) ?: throw FormulaError("#REF!")
                val (c1, c2) = minOf(ref.first, ref2.first) to maxOf(ref.first, ref2.first)
                val (r1, r2) = minOf(ref.second, ref2.second) to maxOf(ref.second, ref2.second)
                if ((r2 - r1 + 1).toLong() * (c2 - c1 + 1) > 200_000) throw FormulaError("#REF!")
                return FValue.Range((r1..r2).map { r -> (c1..c2).map { c -> cellValue(sheet, c, r) } })
            }
            return cellValue(sheet, ref.first, ref.second)
        }

        private fun args(): List<FValue> {
            val out = ArrayList<FValue>()
            if (eat(")")) return out
            while (true) {
                ws()
                out.add(if (peek(",") || peek(")")) FValue.Empty else expr())
                if (eat(",")) continue
                if (eat(")")) return out
                throw FormulaError("#VALUE!")
            }
        }

        private fun call(name: String): FValue {
            // SI / SI.ERROR evalúan todos sus argumentos (suficiente para hojas normales)
            val a = args()
            return Functions.apply(name, a, date1904)
        }
    }

    companion object {
        /** "B12" o "$B$12" -> (columna, fila) desde 0. */
        fun parseRef(word: String): Pair<Int, Int>? {
            val m = Regex("""^\$?([A-Za-z]{1,3})\$?(\d+)$""").matchEntire(word) ?: return null
            val col = XlsxBook.columnIndex(m.groupValues[1].uppercase())
            val row = m.groupValues[2].toInt() - 1
            if (col < 0 || col > 16383 || row < 0 || row > 1048575) return null
            return col to row
        }

        fun num(v: FValue): Double = when (v) {
            is FValue.Num -> v.v
            is FValue.Bool -> if (v.v) 1.0 else 0.0
            is FValue.Empty -> 0.0
            is FValue.Str -> v.v.trim().replace(',', '.').toDoubleOrNull() ?: throw FormulaError("#VALUE!")
            is FValue.Err -> throw FormulaError(v.code)
            is FValue.Range -> v.flat.firstOrNull()?.let { num(it) } ?: 0.0
        }

        fun text(v: FValue): String = when (v) {
            is FValue.Num -> formatNumber(v.v)
            is FValue.Str -> v.v
            is FValue.Bool -> if (v.v) "VERDADERO" else "FALSO"
            is FValue.Empty -> ""
            is FValue.Err -> throw FormulaError(v.code)
            is FValue.Range -> v.flat.firstOrNull()?.let { text(it) } ?: ""
        }

        fun formatNumber(d: Double): String =
            if (abs(d) < 1e15 && d == floor(d)) d.toLong().toString()
            else "%.10g".format(java.util.Locale.ROOT, d).let { if ('e' in it) it else it.trimEnd('0').trimEnd('.') }

        private inline fun num1(a: FValue, f: (Double) -> Double): FValue =
            if (a is FValue.Err) a else FValue.Num(f(num(a)))

        private inline fun num2(a: FValue, b: FValue, f: (Double, Double) -> Double): FValue = when {
            a is FValue.Err -> a
            b is FValue.Err -> b
            else -> FValue.Num(f(num(a), num(b))).let { if (it.v.isNaN() || it.v.isInfinite()) FValue.Err("#NUM!") else it }
        }

        fun compare(a: FValue, b: FValue, op: String): Boolean {
            if (a is FValue.Err) throw FormulaError(a.code)
            if (b is FValue.Err) throw FormulaError(b.code)
            val c: Int = if ((a is FValue.Num || a is FValue.Empty || a is FValue.Bool) && (b is FValue.Num || b is FValue.Empty || b is FValue.Bool)) {
                num(a).compareTo(num(b))
            } else text(a).lowercase().compareTo(text(b).lowercase())
            return when (op) { "=" -> c == 0; "<>" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
        }
    }

    private object Functions {
        private fun numbers(args: List<FValue>, countText: Boolean = false): List<Double> = args.flatMap { a ->
            when (a) {
                is FValue.Range -> a.flat.mapNotNull { v -> when (v) { is FValue.Num -> v.v; is FValue.Err -> throw FormulaError(v.code); else -> null } }
                is FValue.Empty -> emptyList()
                else -> listOf(num(a))
            }
        }

        private fun all(args: List<FValue>) = args.flatMap { if (it is FValue.Range) it.flat else listOf(it) }

        /** Criterios tipo ">5", "<>0", "Café". */
        private fun matches(v: FValue, criterion: FValue): Boolean {
            val c = text(criterion)
            val op = listOf("<=", ">=", "<>", "=", "<", ">").firstOrNull { c.startsWith(it) }
            val rhsText = if (op != null) c.removePrefix(op) else c
            val rhs: FValue = rhsText.replace(',', '.').toDoubleOrNull()?.let { FValue.Num(it) } ?: FValue.Str(rhsText)
            if (v is FValue.Empty && rhsText.isNotEmpty() && op == null) return false
            return runCatching { compare(v, rhs, op ?: "=") }.getOrDefault(false)
        }

        private fun round(x: Double, digits: Int): Double {
            val f = 10.0.pow(digits)
            return (abs(x) * f + 1e-9).let { floor(it + 0.5) } / f * (if (x < 0) -1 else 1)
        }

        fun apply(name: String, a: List<FValue>, date1904: Boolean): FValue = when (name) {
            "SUM" -> FValue.Num(numbers(a).sum())
            "AVERAGE" -> numbers(a).let { if (it.isEmpty()) FValue.Err("#DIV/0!") else FValue.Num(it.average()) }
            "COUNT" -> FValue.Num(all(a).count { it is FValue.Num }.toDouble())
            "COUNTA" -> FValue.Num(all(a).count { it !is FValue.Empty && !(it is FValue.Str && it.v.isEmpty()) }.toDouble())
            "MAX" -> FValue.Num(numbers(a).maxOrNull() ?: 0.0)
            "MIN" -> FValue.Num(numbers(a).minOrNull() ?: 0.0)
            "PRODUCT" -> FValue.Num(numbers(a).fold(1.0) { x, y -> x * y })
            "IF" -> {
                val cond = a.getOrNull(0) ?: throw FormulaError("#VALUE!")
                if (cond is FValue.Err) cond
                else if (num(cond) != 0.0) a.getOrElse(1) { FValue.Bool(true) } else a.getOrElse(2) { FValue.Bool(false) }
            }
            "IFERROR" -> a.getOrNull(0)?.takeIf { it !is FValue.Err } ?: a.getOrElse(1) { FValue.Str("") }
            "AND" -> FValue.Bool(all(a).filter { it !is FValue.Empty }.all { num(it) != 0.0 })
            "OR" -> FValue.Bool(all(a).filter { it !is FValue.Empty }.any { num(it) != 0.0 })
            "NOT" -> FValue.Bool(num(a[0]) == 0.0)
            "ROUND" -> FValue.Num(round(num(a[0]), num(a.getOrElse(1) { FValue.Num(0.0) }).toInt()))
            "INT" -> FValue.Num(floor(num(a[0])))
            "ABS" -> FValue.Num(abs(num(a[0])))
            "SQRT" -> num(a[0]).let { if (it < 0) FValue.Err("#NUM!") else FValue.Num(sqrt(it)) }
            "POWER" -> FValue.Num(num(a[0]).pow(num(a[1])))
            "MOD" -> num(a[1]).let { d -> if (d == 0.0) FValue.Err("#DIV/0!") else FValue.Num(num(a[0]) - d * floor(num(a[0]) / d)) }
            "PI" -> FValue.Num(Math.PI)
            "CONCATENATE", "CONCAT" -> FValue.Str(all(a).joinToString("") { text(it) })
            "UPPER" -> FValue.Str(text(a[0]).uppercase())
            "LOWER" -> FValue.Str(text(a[0]).lowercase())
            "LEN" -> FValue.Num(text(a[0]).length.toDouble())
            "TRIM" -> FValue.Str(text(a[0]).trim().replace(Regex(" +"), " "))
            "LEFT" -> FValue.Str(text(a[0]).take(num(a.getOrElse(1) { FValue.Num(1.0) }).toInt()))
            "RIGHT" -> FValue.Str(text(a[0]).takeLast(num(a.getOrElse(1) { FValue.Num(1.0) }).toInt()))
            "MID" -> text(a[0]).let { t -> val st = num(a[1]).toInt() - 1; FValue.Str(t.drop(st.coerceAtLeast(0)).take(num(a[2]).toInt())) }
            "SUMIF" -> {
                val range = (a[0] as? FValue.Range)?.flat ?: listOf(a[0])
                val sumRange = (a.getOrNull(2) as? FValue.Range)?.flat ?: range
                FValue.Num(range.indices.filter { matches(range[it], a[1]) }.sumOf { (sumRange.getOrNull(it) as? FValue.Num)?.v ?: 0.0 })
            }
            "COUNTIF" -> {
                val range = (a[0] as? FValue.Range)?.flat ?: listOf(a[0])
                FValue.Num(range.count { matches(it, a[1]) }.toDouble())
            }
            "AVERAGEIF" -> {
                val range = (a[0] as? FValue.Range)?.flat ?: listOf(a[0])
                val avgRange = (a.getOrNull(2) as? FValue.Range)?.flat ?: range
                val vals = range.indices.filter { matches(range[it], a[1]) }.mapNotNull { (avgRange.getOrNull(it) as? FValue.Num)?.v }
                if (vals.isEmpty()) FValue.Err("#DIV/0!") else FValue.Num(vals.average())
            }
            "VLOOKUP" -> {
                val table = a[1] as? FValue.Range ?: throw FormulaError("#VALUE!")
                val col = num(a[2]).toInt() - 1
                val exact = a.getOrNull(3)?.let { num(it) == 0.0 } ?: false
                val key = a[0]
                val rowIdx = if (exact) table.cells.indexOfFirst { r -> r.isNotEmpty() && runCatching { compare(r[0], key, "=") }.getOrDefault(false) }
                else table.cells.indexOfLast { r -> r.isNotEmpty() && r[0] !is FValue.Empty && runCatching { compare(r[0], key, "<=") }.getOrDefault(false) }
                if (rowIdx < 0) FValue.Err("#N/A") else table.cells[rowIdx].getOrNull(col) ?: FValue.Err("#REF!")
            }
            "TODAY" -> FValue.Num(serial(LocalDate.now().atStartOfDay(), date1904).let { floor(it) })
            "NOW" -> FValue.Num(serial(LocalDateTime.now(), date1904))
            else -> FValue.Err("#NAME?")
        }

        private fun serial(dt: LocalDateTime, date1904: Boolean): Double {
            val base = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
            val secs = ChronoUnit.SECONDS.between(base, dt)
            return (secs / 86400.0 * 1e6).roundToLong() / 1e6
        }
    }
}
