package com.docufusion.core.office

import com.docufusion.core.docx.DocxException
import com.docufusion.core.docx.Ns
import com.docufusion.core.docx.Xml
import com.docufusion.core.docx.childElements
import com.docufusion.core.docx.descendants
import org.w3c.dom.Element
import kotlin.math.abs

/*
 * Herramientas avanzadas de Calcula: tabla dinámica, subtotales, formato como tabla, notas, minigráficos,
 * nombres, validaciones, buscar objetivo, pegado especial, estadística, limpieza de texto y CSV.
 */

enum class PasteMode(val label: String) { ALL("Todo"), VALUES("Solo valores"), FORMATS("Solo formatos"), TRANSPOSE("Trasponer (filas por columnas)") }

/** Cálculo de una tabla dinámica o de los subtotales. [code]: número de SUBTOTALES. */
enum class PivotFn(val label: String, val code: Int) { SUM("Suma", 9), COUNT("Cuenta", 3), AVERAGE("Promedio", 1), MAX("Máximo", 4), MIN("Mínimo", 5) }

enum class TableStyle(val label: String, val header: String, val band: String) {
    BLUE("Azul", "4472C4", "D9E2F3"), GREEN("Verde", "548235", "E2EFDA"), ORANGE("Naranja", "C55A11", "FBE5D6"),
    PURPLE("Morado", "7030A0", "E9DFF3"), TEAL("Turquesa", "00796B", "D5EEEA"), GRAY("Gris", "404040", "EDEDED"),
}

enum class TextFix(val label: String) {
    UPPER("MAYÚSCULAS"), LOWER("minúsculas"), PROPER("Nombre Propio"), SENTENCE("Primera letra en mayúscula"),
    TRIM("Quitar espacios de sobra"), NO_ACCENTS("Quitar acentos"), DIGITS("Dejar solo los números"), TO_NUMBER("Convertir texto en número"),
}

enum class ValidationKind(val label: String, val xml: String) {
    WHOLE("Número entero", "whole"), DECIMAL("Número", "decimal"), DATE("Fecha", "date"), LENGTH("Longitud del texto", "textLength"),
}
enum class ValidationOp(val label: String, val xml: String, val values: Int) {
    BETWEEN("entre", "between", 2), GREATER_EQ("mayor o igual que", "greaterThanOrEqual", 1), LESS_EQ("menor o igual que", "lessThanOrEqual", 1),
    EQUAL("igual a", "equal", 1), NOT_EQUAL("distinto de", "notEqual", 1), GREATER("mayor que", "greaterThan", 1), LESS("menor que", "lessThan", 1),
}

/** Resumen de la selección para la barra de estado. */
data class RangeStats(val count: Int, val numbers: Int, val sum: Double, val min: Double, val max: Double) { val average get() = if (numbers == 0) 0.0 else sum / numbers }

private const val X14 = "http://schemas.microsoft.com/office/spreadsheetml/2009/9/main"
private const val XM = "http://schemas.microsoft.com/office/excel/2006/main"
private const val SPARK_URI = "{05C60535-1F16-4fd2-B633-F4F36F0B64E0}"
private const val REL_COMMENTS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/comments"
private const val REL_VML = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/vmlDrawing"
private const val VML = "urn:schemas-microsoft-com:vml"
private const val VML_X = "urn:schemas-microsoft-com:office:excel"

// ---------------------------------------------------------------------- utilidades

/** Escribe una fórmula ya en el formato del archivo (nombres en inglés y comas). */
private fun XlsxBook.putFormula(index: Int, col: Int, row: Int, formula: String) {
    val c = ensureCell(index, col, row).second
    c.childElements().filter { it.localName in setOf("f", "v", "is") }.forEach { c.removeChild(it) }
    c.removeAttribute("t")
    c.appendChild(c.ownerDocument.createElementNS(SML, "f").also { it.textContent = formula })
    invalidate(); requestFullRecalc()
}

private fun XlsxBook.putValue(index: Int, col: Int, row: Int, v: FValue) {
    val c = ensureCell(index, col, row).second; val doc = c.ownerDocument
    c.childElements().filter { it.localName in setOf("f", "v", "is") }.forEach { c.removeChild(it) }
    c.removeAttribute("t")
    when (v) {
        is FValue.Num -> c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = numText(v.v) })
        is FValue.Bool -> { c.setAttribute("t", "b"); c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = if (v.v) "1" else "0" }) }
        is FValue.Str -> {
            c.setAttribute("t", "inlineStr")
            val i = doc.createElementNS(SML, "is"); val t = doc.createElementNS(SML, "t")
            t.setAttributeNS(Ns.XML, "xml:space", "preserve"); t.textContent = v.v; i.appendChild(t); c.appendChild(i)
        }
        else -> {}
    }
    invalidate()
}

private fun cellName(c: Int, r: Int) = XlsxBook.columnName(c) + (r + 1)
private fun codeAt(b: XlsxBook, i: Int, c: Int, r: Int) = b.cellLook(i, c, r).formatCode?.takeIf { it.isNotBlank() && !it.equals("General", true) }

// ---------------------------------------------------------------------- selección, errores y CSV

fun XlsxBook.stats(index: Int, range: CellRange): RangeStats {
    val calc = Calc(); var n = 0; var nums = 0; var sum = 0.0; var mn = Double.MAX_VALUE; var mx = -Double.MAX_VALUE
    val (uc, ur) = usedSize(index)
    for (r in range.r1..minOf(range.r2, ur - 1)) for (c in range.c1..minOf(range.c2, uc - 1)) when (val v = calc.value(index, c, r)) {
        FValue.Empty -> {}
        is FValue.Num -> { n++; nums++; sum += v.v; if (v.v < mn) mn = v.v; if (v.v > mx) mx = v.v }
        is FValue.Str -> if (v.v.isNotEmpty()) n++
        else -> n++
    }
    return RangeStats(n, nums, sum, if (nums == 0) 0.0 else mn, if (nums == 0) 0.0 else mx)
}

/** Celdas con error (#DIV/0!, #N/A…) y su explicación. */
fun XlsxBook.formulaErrors(index: Int): List<Triple<Int, Int, String>> {
    val calc = Calc()
    return raw(index).entries.mapNotNull { (k, _) ->
        val c = (k and 0xFFFF).toInt(); val r = (k shr 16).toInt()
        (calc.value(index, c, r) as? FValue.Err)?.let { Triple(c, r, it.code) }
    }.sortedWith(compareBy({ it.second }, { it.first }))
}

fun explainError(code: String): String = when (code) {
    "#DIV/0!" -> "Se está dividiendo entre cero o entre una celda vacía"
    "#N/A" -> "No se encontró el valor buscado"
    "#NAME?" -> "Hay un nombre de función o de rango mal escrito"
    "#REF!" -> "Apunta a una celda que ya no existe, o a sí misma"
    "#VALUE!" -> "Se está calculando con texto en lugar de números"
    "#NUM!" -> "El número no es válido para esta operación"
    else -> "La fórmula no se puede calcular"
}

/** La hoja como CSV (con BOM, para que Excel lea bien los acentos). */
fun XlsxBook.toCsv(index: Int): String {
    val calc = Calc(); val (cols, rows) = usedSize(index)
    val sep = OfficeLocale.listSeparator
    val sb = StringBuilder("\uFEFF")
    for (r in 0 until rows) {
        sb.append((0 until cols).joinToString(sep.toString()) { c ->
            val t = textAt(index, calc, c, r)
            if (t.any { it == sep || it == '"' || it == '\n' || it == '\r' }) "\"" + t.replace("\"", "\"\"") + "\"" else t
        }.trimEnd(sep)).append("\r\n")
    }
    return sb.toString()
}

// ---------------------------------------------------------------------- pegado especial

internal fun XlsxBook.pasteSpecial(index: Int, col: Int, row: Int, clip: XlsxBook.Clip, mode: PasteMode) {
    val same = clip.book === this
    if (mode == PasteMode.FORMATS) {
        if (!same) throw DocxException("El formato solo se puede pegar en el mismo libro")
        copyFormat2(index, clip, col, row); return
    }
    if (mode == PasteMode.TRANSPOSE)
        clearRangeNoCalc(index, CellRange(col, row, col + clip.range.rows - 1, row + clip.range.cols - 1))
    for ((dc, dr, src) in clip.cells) {
        val c = if (mode == PasteMode.TRANSPOSE) col + dr else col + dc
        val r = if (mode == PasteMode.TRANSPOSE) row + dc else row + dr
        val el = ensureCell(index, c, r).second; val doc = el.ownerDocument
        el.childElements().forEach { el.removeChild(it) }
        el.removeAttribute("t")
        src.getAttribute("t").takeIf { it.isNotEmpty() }?.let { el.setAttribute("t", it) }
        if (same && mode == PasteMode.TRANSPOSE) src.getAttribute("s").takeIf { it.isNotEmpty() }?.let { el.setAttribute("s", it) }
        for (k in src.childElements()) if (k.localName != "f") el.appendChild(doc.importNode(k, true))
    }
    afterEdit()
}

private fun XlsxBook.copyFormat2(index: Int, clip: XlsxBook.Clip, col: Int, row: Int) {
    val styles = clip.cells.associate { (dc, dr, e) -> (dc to dr) to e.getAttribute("s") }
    for (dr in 0 until clip.range.rows) for (dc in 0 until clip.range.cols) {
        val s = styles[dc to dr].orEmpty()
        if (s.isEmpty()) findCell(index, col + dc, row + dr)?.removeAttribute("s") else ensureCell(index, col + dc, row + dr).second.setAttribute("s", s)
    }
    changed()
}

// ---------------------------------------------------------------------- formato como tabla

/** Encabezado de color, filas alternas y filtro; con [total], una fila de totales debajo. */
fun XlsxBook.formatAsTable(index: Int, range: CellRange, style: TableStyle, header: Boolean, total: Boolean, filter: Boolean) {
    val first = range.r1 + if (header) 1 else 0
    if (header) formatRange(index, CellRange(range.c1, range.r1, range.c2, range.r1), CellFormat(bold = true, fontColor = "FFFFFF", fill = style.header))
    val body = CellRange(range.c1, first, range.c2, range.r2)
    formatRange(index, body, CellFormat(fill = style.band)) { (it - first) % 2 == 0 }
    if (first < range.r2) formatRange(index, body, CellFormat(fill = "")) { (it - first) % 2 == 1 }
    formatRange(index, range, CellFormat(borders = BorderKind.OUTSIDE))
    if (total) {
        val tr = range.r2 + 1
        if ((range.c1..range.c2).any { cellInput(index, it, tr).isNotEmpty() }) shiftRows(index, tr, +1, recalc = false)
        val calc = Calc()
        for (c in range.c1..range.c2) {
            val nums = (first..range.r2).count { numAt(calc, index, c, it) != null }
            if (nums > 0 && nums * 2 >= range.r2 - first + 1 && !isDateCell(index, c, first)) {
                putFormula(index, c, tr, "SUBTOTAL(9,${cellName(c, first)}:${cellName(c, range.r2)})")
                codeAt(this, index, c, range.r2)?.let { formatRange(index, CellRange(c, tr, c, tr), CellFormat(customFormat = it)) }
            } else if (c == range.c1) writeInput(index, c, tr, "Total")
        }
        formatRange(index, CellRange(range.c1, tr, range.c2, tr), CellFormat(bold = true, borders = BorderKind.TOTAL))
    }
    afterEdit()
    if (filter && header) applyFilter(index, range, range.c1, null)
}

// ---------------------------------------------------------------------- tabla dinámica y subtotales

/** Resultado de crear una tabla dinámica: la hoja nueva y las filas sin categoría que no se pudieron clasificar. */
class PivotResult(val sheet: Int, val skipped: Int)

/**
 * Tabla dinámica en una hoja nueva: una fila por valor distinto de [rowCol] y, si se indica, una columna por cada valor de
 * [colCol]. Se escribe con fórmulas (SUMAR.SI.CONJUNTO…), así que se actualiza sola al cambiar los datos.
 */
fun XlsxBook.pivot(index: Int, range: CellRange, rowCol: Int, colCol: Int?, valueCol: Int, fn: PivotFn, percent: Boolean = false): PivotResult {
    if (range.rows < 2) throw DocxException("Hace falta una tabla con encabezado y datos")
    val calc = Calc(); val r1 = range.r1 + 1; val r2 = range.r2
    fun distinct(c: Int): List<FValue> = (r1..r2).map { calc.value(index, c, it) }.filter { it is FValue.Num || it is FValue.Bool || (it is FValue.Str && it.v.isNotBlank()) }
        .distinctBy { if (it is FValue.Str) it.v.lowercase() else it }
        .sortedWith(compareBy<FValue> { if (it is FValue.Num) 0 else 1 }.thenBy { (it as? FValue.Num)?.v ?: 0.0 }.thenBy { (it as? FValue.Str)?.v?.lowercase() ?: "" })
    val rows = distinct(rowCol); val cols = colCol?.let { distinct(it) }.orEmpty()
    if (rows.isEmpty()) throw DocxException("La columna elegida para las filas está vacía")
    if (rows.size > 2000) throw DocxException("Hay demasiados valores distintos (${rows.size}) para las filas")
    if (cols.size > 60) throw DocxException("Hay demasiados valores distintos (${cols.size}) para las columnas")
    val skipped = (r1..r2).count { calc.value(index, rowCol, it).let { v -> v is FValue.Empty || (v is FValue.Str && v.v.isBlank()) } && calc.value(index, valueCol, it) !is FValue.Empty }
    fun title(c: Int) = textAt(index, calc, c, range.r1).ifBlank { "Columna ${XlsxBook.columnName(c)}" }
    val rowCode = codeAt(this, index, rowCol, r1); val colCode = colCol?.let { codeAt(this, index, it, r1) }
    val valueCode = codeAt(this, index, valueCol, r1).takeIf { fn != PivotFn.COUNT }
    val rowTitle = title(rowCol); val valueTitle = title(valueCol); val colTitle = colCol?.let { title(it) }
    val sheetRef = quoteSheet(sheets[index].first) + "!"
    fun abs(c: Int) = sheetRef + CellRange(c, r1, c, r2).absRef
    val s = addSheet("Dinámica " + sheets[index].first.take(20))
    val head = 2; val top = 3; val lastRow = top + rows.size - 1
    val nCols = maxOf(1, cols.size)
    writeInput(s, 0, 0, "${fn.label} de $valueTitle por $rowTitle" + (colTitle?.let { " y $it" } ?: ""))
    putValue(s, 0, head, FValue.Str(rowTitle))
    if (cols.isEmpty()) putValue(s, 1, head, FValue.Str("${fn.label} de $valueTitle")) else cols.forEachIndexed { i, v -> putValue(s, 1 + i, head, v) }
    val criteria = { c: Int, r: Int -> "${abs(rowCol)},\$A${r + 1}" + if (colCol != null) ",${abs(colCol)},${XlsxBook.columnName(c)}\$${head + 1}" else "" }
    fun cellFormula(c: Int, r: Int, crit: String): String = when (fn) {
        PivotFn.SUM -> "SUMIFS(${abs(valueCol)},$crit)"
        PivotFn.COUNT -> "COUNTIFS($crit,${abs(valueCol)},\"<>\")"
        PivotFn.AVERAGE -> "IFERROR(AVERAGEIFS(${abs(valueCol)},$crit),\"\")"
        PivotFn.MAX -> "_xlfn.MAXIFS(${abs(valueCol)},$crit)"
        PivotFn.MIN -> "_xlfn.MINIFS(${abs(valueCol)},$crit)"
    }
    rows.forEachIndexed { i, v ->
        putValue(s, 0, top + i, v)
        for (k in 0 until nCols) putFormula(s, 1 + k, top + i, cellFormula(1 + k, top + i, criteria(1 + k, top + i)))
    }
    // Totales: de los datos originales, para que promedios y máximos sean correctos
    val tr = lastRow + 1; val tc = 1 + nCols
    putValue(s, 0, tr, FValue.Str("Total general"))
    fun whole() = when (fn) {
        PivotFn.SUM -> "SUM(${CellRange(1, top, nCols, lastRow).ref})"; PivotFn.COUNT -> "SUM(${CellRange(1, top, nCols, lastRow).ref})"
        PivotFn.AVERAGE -> "AVERAGE(${abs(valueCol)})"; PivotFn.MAX -> "MAX(${CellRange(1, top, nCols, lastRow).ref})"; PivotFn.MIN -> "MIN(${CellRange(1, top, nCols, lastRow).ref})"
    }
    if (cols.isEmpty()) putFormula(s, 1, tr, whole()) else {
        for (k in 0 until nCols) {
            val col = XlsxBook.columnName(1 + k); val span = "$col${top + 1}:$col${lastRow + 1}"
            putFormula(s, 1 + k, tr, when (fn) {
                PivotFn.AVERAGE -> "IFERROR(AVERAGEIFS(${abs(valueCol)},${abs(colCol!!)},$col\$${head + 1}),\"\")"
                PivotFn.MAX -> "MAX($span)"; PivotFn.MIN -> "MIN($span)"; else -> "SUM($span)" })
        }
        putValue(s, tc, head, FValue.Str("Total general"))
        for (i in rows.indices) {
            val r = top + i; val span = CellRange(1, r, nCols, r).ref
            putFormula(s, tc, r, when (fn) {
                PivotFn.AVERAGE -> "IFERROR(AVERAGEIFS(${abs(valueCol)},${abs(rowCol)},\$A${r + 1}),\"\")"
                PivotFn.MAX -> "MAX($span)"; PivotFn.MIN -> "MIN($span)"; else -> "SUM($span)" })
        }
        putFormula(s, tc, tr, whole())
    }
    var lastCol = if (cols.isEmpty()) 1 else tc
    if (percent && (fn == PivotFn.SUM || fn == PivotFn.COUNT)) {
        val t = lastCol; lastCol++
        putValue(s, lastCol, head, FValue.Str("% del total"))
        val tn = XlsxBook.columnName(t)
        for (r in top..tr) putFormula(s, lastCol, r, "IF($tn\$${tr + 1}=0,0,$tn${r + 1}/$tn\$${tr + 1})")
        formatRange(s, CellRange(lastCol, top, lastCol, tr), CellFormat(numberFormat = NumberFormatKind.PERCENT2))
    }
    formatRange(s, CellRange(0, 0, 0, 0), CellFormat(bold = true, fontSize = 14f))
    val whole = fn != PivotFn.AVERAGE && (r1..r2).all { numAt(calc, index, valueCol, it).let { v -> v == null || v == kotlin.math.floor(v) } }
    val code = valueCode ?: if (fn == PivotFn.COUNT) "0" else if (whole) "#,##0" else "#,##0.##"
    formatRange(s, CellRange(1, top, if (cols.isEmpty()) 1 else tc, tr), CellFormat(customFormat = if (code == "#,##0.##") "#,##0.00" else code))
    rowCode?.let { formatRange(s, CellRange(0, top, 0, lastRow), CellFormat(customFormat = it, align = "left")) }
    if (cols.isNotEmpty()) colCode?.let { formatRange(s, CellRange(1, head, nCols, head), CellFormat(customFormat = it)) }
    formatRange(s, CellRange(0, head, lastCol, head), CellFormat(bold = true, fontColor = "FFFFFF", fill = TableStyle.GREEN.header))
    formatRange(s, CellRange(1, head, lastCol, head), CellFormat(align = "right"))
    formatRange(s, CellRange(0, tr, lastCol, tr), CellFormat(bold = true, fill = TableStyle.GREEN.band, borders = BorderKind.TOP))
    afterEdit()
    autoFitColumns(s, 0, lastCol)
    // El título es más largo que las columnas: no debe ensanchar la primera
    val c2 = Calc()
    setColumnWidth(s, 0, ((head..tr).maxOf { textAt(s, c2, 0, it).length } * 1.15f + 3f).coerceIn(12f, 45f))
    setFreeze(s, head + 1, 1)
    return PivotResult(s, skipped)
}

/** Subtotales por grupo: ordena por [byCol] y añade una fila de total tras cada grupo y un total general. Devuelve los grupos. */
fun XlsxBook.subtotals(index: Int, range: CellRange, byCol: Int, valueCols: List<Int>, fn: PivotFn): Int {
    if (range.rows < 3) throw DocxException("Hace falta una tabla con encabezado y datos")
    if (valueCols.isEmpty()) throw DocxException("Elige al menos una columna con números")
    sortRange(index, range, true, listOf(byCol to true))
    val calc = Calc()
    val texts = (range.r1 + 1..range.r2).map { textAt(index, calc, byCol, it) }
    val groups = ArrayList<Triple<String, Int, Int>>()
    texts.forEachIndexed { i, t ->
        val r = range.r1 + 1 + i
        if (groups.isNotEmpty() && groups.last().first.equals(t, true)) groups[groups.size - 1] = groups.last().copy(third = r) else groups += Triple(t, r, r)
    }
    if (groups.size > 500) throw DocxException("Hay demasiados grupos (${groups.size})")
    val codes = valueCols.associateWith { codeAt(this, index, it, range.r1 + 1) }
    // Total general y, de abajo arriba, el de cada grupo
    shiftRows(index, range.r2 + 1, +1, recalc = false)
    for (g in groups.asReversed()) shiftRows(index, g.third + 1, +1, recalc = false)
    fun total(row: Int, label: String, a: Int, b: Int, fill: String) {
        writeInput(index, byCol, row, label)
        for (c in valueCols) if (c != byCol) putFormula(index, c, row, "SUBTOTAL(${fn.code},${cellName(c, a)}:${cellName(c, b)})")
        formatRange(index, CellRange(range.c1, row, range.c2, row), CellFormat(bold = true, fill = fill, borders = BorderKind.TOP))
        for (c in valueCols) (if (fn == PivotFn.COUNT) "0" else codes[c])?.let { formatRange(index, CellRange(c, row, c, row), CellFormat(customFormat = it)) }
    }
    groups.forEachIndexed { i, g ->
        total(g.third + 1 + i, "Total " + g.first.ifEmpty { "(vacías)" }, g.second + i, g.third + i, "E2EFDA")
        for (r in g.second + i..g.third + i) rowElement(index, r, true)?.setAttribute("outlineLevel", "1")
    }
    val last = range.r2 + groups.size + 1
    total(last, "Total general", range.r1 + 1, last - 1, "C6E0B4")
    afterEdit()
    return groups.size
}

/** Hoja nueva con la estadística de cada columna de números (con fórmulas vivas). */
fun XlsxBook.describe(index: Int, range: CellRange): Int {
    val calc = Calc(); val header = hasHeader(index, range); val r1 = range.r1 + if (header) 1 else 0
    val cols = (range.c1..range.c2).filter { c -> !isDateCell(index, c, r1) && (r1..range.r2).any { numAt(calc, index, c, it) != null } }
    if (cols.isEmpty()) throw DocxException("No hay números en ${range.ref}")
    val names = cols.map { c -> if (header) textAt(index, calc, c, range.r1).ifBlank { XlsxBook.columnName(c) } else "Columna ${XlsxBook.columnName(c)}" }
    val sheetRef = quoteSheet(sheets[index].first) + "!"
    val rows = listOf("Cuántos números" to "COUNT(%)", "Suma" to "SUM(%)", "Promedio" to "AVERAGE(%)", "Mediana" to "MEDIAN(%)",
        "Valor más repetido (moda)" to "IFERROR(MODE(%),\"No hay\")", "Mínimo" to "MIN(%)", "Máximo" to "MAX(%)", "Rango" to "MAX(%)-MIN(%)",
        "Desviación estándar" to "IFERROR(STDEV(%),\"\")", "Varianza" to "IFERROR(VAR(%),\"\")", "Primer cuartil" to "QUARTILE(%,1)", "Tercer cuartil" to "QUARTILE(%,3)")
    val s = addSheet("Estadística " + sheets[index].first.take(18))
    writeInput(s, 0, 0, "Medida")
    names.forEachIndexed { i, n -> putValue(s, i + 1, 0, FValue.Str(n)) }
    rows.forEachIndexed { r, (label, f) ->
        writeInput(s, 0, r + 1, label)
        cols.forEachIndexed { i, c -> putFormula(s, i + 1, r + 1, f.replace("%", sheetRef + CellRange(c, r1, c, range.r2).absRef)) }
    }
    formatRange(s, CellRange(1, 2, cols.size, rows.size), CellFormat(customFormat = "#,##0.00"))
    formatAsTable(s, CellRange(0, 0, cols.size, rows.size), TableStyle.BLUE, header = true, total = false, filter = false)
    formatRange(s, CellRange(1, 0, cols.size, 0), CellFormat(align = "right"))
    autoFitColumns(s, 0, cols.size)
    return s
}

// ---------------------------------------------------------------------- buscar objetivo

/** Valor que hay que poner en ([cc], [cr]) para que la fórmula de ([tc], [tr]) dé [goal]; null si no se encuentra. */
fun XlsxBook.goalSeek(index: Int, tc: Int, tr: Int, goal: Double, cc: Int, cr: Int): Double? {
    raw(index)[XlsxBook.key(tc, tr)]?.formula ?: throw DocxException("${cellName(tc, tr)} no tiene una fórmula")
    if (raw(index)[XlsxBook.key(cc, cr)]?.formula != null) throw DocxException("${cellName(cc, cr)} tiene una fórmula; elige una celda con un número")
    val id = index to XlsxBook.key(cc, cr)
    fun f(x: Double): Double? = (Calc(id to FValue.Num(x)).value(index, tc, tr) as? FValue.Num)?.v?.minus(goal)?.takeIf { it.isFinite() }
    val x0 = numAt(Calc(), index, cc, cr) ?: 0.0
    val tol = maxOf(1e-9, abs(goal) * 1e-10)
    val f0 = f(x0); if (f0 != null && abs(f0) <= tol) return x0
    // Secante: exacta de inmediato en fórmulas lineales
    var a = x0; var fa = f0
    var b = if (x0 == 0.0) 1.0 else x0 * 1.01; var fb = f(b)
    if (fa != null && fb != null && fa == fb) { b = x0 + maxOf(1.0, abs(x0)); fb = f(b) }
    var best: Double? = null; var bestErr = Double.MAX_VALUE
    repeat(60) {
        val ya = fa; val yb = fb
        if (ya == null || yb == null || ya == yb) return@repeat
        val x = b - yb * (b - a) / (yb - ya)
        if (!x.isFinite()) return@repeat
        val y = f(x)
        a = b; fa = yb; b = x; fb = y
        if (y != null && abs(y) < bestErr) { bestErr = abs(y); best = x }
        if (y != null && abs(y) <= tol) return round(x)
    }
    // Bisección, buscando un cambio de signo cada vez más lejos
    var step = maxOf(1.0, abs(x0) * 0.1)
    repeat(60) {
        for ((lo, hi) in listOf(x0 - step to x0, x0 to x0 + step)) {
            var l = lo; var h = hi; var fl = f(l) ?: return@repeat; val fh = f(h) ?: return@repeat
            if (fl * fh > 0) continue
            repeat(200) { val m = (l + h) / 2; val fm = f(m) ?: return@repeat; if (fl * fm <= 0) h = m else { l = m; fl = fm } }
            val m = (l + h) / 2
            if ((f(m)?.let { abs(it) } ?: Double.MAX_VALUE) <= maxOf(1e-6, abs(goal) * 1e-7)) return round(m)
        }
        step *= 1.8
    }
    return best?.takeIf { bestErr <= maxOf(1e-6, abs(goal) * 1e-6) }?.let { round(it) }
}

/** Quita el ruido de los últimos decimales si el resultado sigue siendo el mismo. */
private fun round(x: Double): Double = java.math.BigDecimal(x).round(java.math.MathContext(12)).toDouble()

// ---------------------------------------------------------------------- texto

fun fixText(t: String, fix: TextFix): String = when (fix) {
    TextFix.UPPER -> t.uppercase()
    TextFix.LOWER -> t.lowercase()
    TextFix.PROPER -> Regex("""\p{L}+""").replace(t.lowercase()) { it.value.replaceFirstChar { c -> c.titlecase() } }
    TextFix.SENTENCE -> t.lowercase().let { s -> val i = s.indexOfFirst { it.isLetter() }; if (i < 0) s else s.substring(0, i) + s[i].titlecase() + s.substring(i + 1) }
    TextFix.TRIM -> t.replace('\u00A0', ' ').trim().replace(Regex(" {2,}"), " ")
    TextFix.NO_ACCENTS -> java.text.Normalizer.normalize(t.replace("ñ", "\uE000").replace("Ñ", "\uE001"), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace("\uE000", "ñ").replace("\uE001", "Ñ")
    TextFix.DIGITS -> t.filter { it.isDigit() }
    TextFix.TO_NUMBER -> t
}

/** Cambia el texto de las celdas (las fórmulas no se tocan). Devuelve cuántas cambió. */
fun XlsxBook.fixTexts(index: Int, range: CellRange, fix: TextFix): Int {
    var n = 0
    for ((k, rc) in raw(index).entries.toList()) {
        val c = (k and 0xFFFF).toInt(); val r = (k shr 16).toInt()
        if ((c to r) !in range || rc.formula != null) continue
        val v = constant(rc) as? FValue.Str ?: continue
        if (fix == TextFix.TO_NUMBER) {
            val num = OfficeLocale.parse(v.v.trim().removePrefix("$").removeSuffix("€")) ?: continue
            putValue(index, c, r, FValue.Num(num))
            if (cellLook(index, c, r).formatCode == "@") formatRange(index, CellRange(c, r, c, r), CellFormat(customFormat = "General"))
            n++; continue
        }
        val t = fixText(v.v, fix)
        if (t != v.v) { putValue(index, c, r, FValue.Str(t)); n++ }      // sigue siendo texto: "007" no pierde los ceros
    }
    if (n > 0) afterEdit()
    return n
}

// ---------------------------------------------------------------------- validación de datos

private fun validationValue(kind: ValidationKind, v: String, b: XlsxBook): String? =
    if (kind == ValidationKind.DATE) b.parseDate(v)?.first?.let { b.numText(it) } ?: OfficeLocale.parse(v)?.let { b.numText(it) }
    else OfficeLocale.parse(v)?.let { b.numText(it) }

/** Solo permite valores que cumplan la condición; [message] es lo que se avisa al escribir otra cosa. */
fun XlsxBook.setValidation(index: Int, range: CellRange, kind: ValidationKind, op: ValidationOp, v1: String, v2: String, message: String) {
    val a = validationValue(kind, v1, this) ?: throw DocxException("\"$v1\" no es ${if (kind == ValidationKind.DATE) "una fecha" else "un número"}")
    val b = if (op.values == 2) validationValue(kind, v2, this) ?: throw DocxException("\"$v2\" no es válido") else null
    removeValidation(index, range)
    val dvs = sheetChildOrNew(index, "dataValidations")
    val msg = message.ifBlank { validationText(kind, op, v1, v2) }.take(225)
    val xml = """<dataValidation xmlns="$SML" type="${kind.xml}" operator="${op.xml}" allowBlank="1" showInputMessage="1" showErrorMessage="1" errorTitle="Valor no permitido" error="${xmlEsc(msg)}" sqref="${range.ref}"><formula1>$a</formula1>${b?.let { "<formula2>$it</formula2>" } ?: ""}</dataValidation>"""
    dvs.appendChild(dvs.ownerDocument.importNode(Xml.parse(xml.toByteArray()).documentElement, true))
    dvs.setAttribute("count", dvs.childElements().size.toString())
    changed()
}

fun validationText(kind: ValidationKind, op: ValidationOp, v1: String, v2: String): String {
    val what = when (kind) { ValidationKind.WHOLE -> "un número entero"; ValidationKind.DECIMAL -> "un número"; ValidationKind.DATE -> "una fecha"; ValidationKind.LENGTH -> "un texto con una cantidad de letras" }
    return "Aquí va $what ${op.label} $v1" + if (op.values == 2) " y $v2" else ""
}

/** Motivo por el que [input] no se puede escribir en la celda (null = se puede). */
fun XlsxBook.validationError(index: Int, col: Int, row: Int, input: String): String? {
    if (input.isBlank() || input.startsWith("=")) return null
    val dv = sheetChild(index, "dataValidations")?.childElements()?.firstOrNull { d ->
        d.getAttribute("showErrorMessage") == "1" && d.getAttribute("errorStyle").let { it.isEmpty() || it == "stop" } &&
            d.getAttribute("sqref").split(' ').mapNotNull { CellRange.parse(it) }.any { (col to row) in it }
    } ?: return null
    val msg = dv.getAttribute("error").ifEmpty { "El valor no cumple la validación de esta celda" }
    val type = dv.getAttribute("type")
    if (type == "list") {
        val opts = listValidation(index, col, row) ?: return null
        return if (opts.isEmpty() || opts.any { it.equals(input.trim(), true) }) null else "Elige un valor de la lista: " + opts.take(6).joinToString(", ")
    }
    fun formula(n: Int): Double? = dv.childElements().firstOrNull { it.localName == "formula$n" }?.textContent?.trim()?.let { f ->
        f.toDoubleOrNull() ?: (Calc().evaluator(index).evaluate(f) as? FValue.Num)?.v
    }
    val x = when (type) {
        "textLength" -> input.length.toDouble()
        "date", "time" -> parseDate(input)?.first ?: return msg
        "whole", "decimal" -> OfficeLocale.parse(input.trim().removePrefix("$").removeSuffix("%")) ?: return msg
        else -> return null
    }
    if (type == "whole" && x != kotlin.math.floor(x)) return msg
    val a = formula(1) ?: return null; val b = formula(2)
    val ok = when (dv.getAttribute("operator").ifEmpty { "between" }) {
        "between" -> b == null || x in minOf(a, b)..maxOf(a, b); "notBetween" -> b == null || x !in minOf(a, b)..maxOf(a, b)
        "greaterThan" -> x > a; "greaterThanOrEqual" -> x >= a; "lessThan" -> x < a; "lessThanOrEqual" -> x <= a
        "equal" -> x == a; "notEqual" -> x != a; else -> true
    }
    return if (ok) null else msg
}

// ---------------------------------------------------------------------- nombres

/** Nombres del libro con su referencia, para mostrarlos. */
fun XlsxBook.names(): List<Pair<String, String>> = pkg.xml(main).documentElement.descendants(SML, "definedName")
    .filter { !it.getAttribute("name").startsWith("_xlnm") }.map { it.getAttribute("name") to it.textContent.trim() }

fun validName(name: String): Boolean = Regex("""[\p{L}_][\p{L}\d_.]*""").matches(name) && FormulaEvaluator.parseRef(name) == null &&
    !Regex("[RrCcFfLl]").matches(name) && name.uppercase() !in setOf("VERDADERO", "FALSO", "TRUE", "FALSE")

fun XlsxBook.setName(name: String, index: Int, range: CellRange) {
    if (!validName(name)) throw DocxException("\"$name\" no sirve como nombre: empieza por una letra, sin espacios, y que no parezca una celda (como A1)")
    deleteName(name)
    val wb = pkg.xml(main).documentElement
    val list = wb.childElements().firstOrNull { it.localName == "definedNames" } ?: wb.ownerDocument.createElementNS(SML, "definedNames").also { e ->
        val next = wb.childElements().firstOrNull { it.localName in setOf("calcPr", "oleSize", "customWorkbookViews", "pivotCaches", "smartTagPr", "smartTagTypes", "webPublishing", "fileRecoveryPr", "webPublishObjects", "extLst") }
        if (next != null) wb.insertBefore(e, next) else wb.appendChild(e)
    }
    val el = wb.ownerDocument.createElementNS(SML, "definedName")
    el.setAttribute("name", name); el.textContent = quoteSheet(sheets[index].first) + "!" + range.absRef
    val after = list.childElements().firstOrNull { it.getAttribute("name").compareTo(name, true) > 0 }
    if (after != null) list.insertBefore(el, after) else list.appendChild(el)
    afterEdit()
}

fun XlsxBook.deleteName(name: String) {
    val wb = pkg.xml(main).documentElement
    val hits = wb.descendants(SML, "definedName").filter { it.getAttribute("name").equals(name, true) }
    if (hits.isEmpty()) return
    val list = hits.first().parentNode as Element
    hits.forEach { it.parentNode.removeChild(it) }
    if (list.childElements().isEmpty()) list.parentNode.removeChild(list)
    afterEdit()
}

// ---------------------------------------------------------------------- notas

private fun XlsxBook.commentsPart(index: Int): String? =
    pkg.rels(sheets[index].second).all().firstOrNull { it.type.endsWith("/comments") && !it.external }?.let { pkg.resolve(it.targetPart) }

private fun XlsxBook.vmlPart(index: Int): String? {
    val id = sheetChild(index, "legacyDrawing")?.getAttributeNS(Ns.R, "id") ?: return null
    return pkg.rels(sheets[index].second).byId(id)?.targetPart?.let { pkg.resolve(it) }
}

/** Notas de la hoja (columna, fila) -> texto. */
fun XlsxBook.notes(index: Int): Map<Pair<Int, Int>, String> {
    val part = commentsPart(index) ?: return emptyMap()
    return pkg.xml(part).documentElement.descendants(SML, "comment").mapNotNull { c ->
        val r = CellRange.parse(c.getAttribute("ref")) ?: return@mapNotNull null
        (r.c1 to r.r1) to c.descendants(SML, "t").joinToString("") { it.textContent ?: "" }.trim()
    }.toMap()
}

/** Pone, cambia o quita (texto vacío) la nota de una celda. */
fun XlsxBook.setNote(index: Int, col: Int, row: Int, text: String) {
    val all = LinkedHashMap(notes(index))
    if (text.isBlank()) all.remove(col to row) else all[col to row] = text.trim()
    writeNotes(index, all, keepOthers = true)
    changed()
}

/** Escribe la parte de comentarios y sus recuadros (VML), que es donde Excel guarda dónde se dibujan. */
private fun XlsxBook.writeNotes(index: Int, notes: Map<Pair<Int, Int>, String>, keepOthers: Boolean) {
    val sheetPart = sheets[index].second; val rels = pkg.rels(sheetPart)
    val oldPart = commentsPart(index)
    val oldEls = oldPart?.let { p -> pkg.xml(p).documentElement.descendants(SML, "comment").associateBy { it.getAttribute("ref") } }.orEmpty()
    val vPart = vmlPart(index)
    // Se conservan los demás dibujos antiguos de la hoja (botones, casillas)
    val foreign = vPart?.let { p -> runCatching {
        pkg.xml(p).documentElement.childElements().filter { e -> e.localName == "shape" && e.descendants(VML_X, "ClientData").none { it.getAttribute("ObjectType") == "Note" } }
    }.getOrNull() }.orEmpty()
    if (notes.isEmpty()) {
        oldPart?.let { p -> rels.all().filter { it.type.endsWith("/comments") }.forEach { rels.remove(it.id) }; pkg.deletePart(p) }
        if (foreign.isEmpty() && vPart != null) {
            val ld = sheetChild(index, "legacyDrawing")!!
            rels.remove(ld.getAttributeNS(Ns.R, "id")); sheetRoot(index).removeChild(ld); pkg.deletePart(vPart)
        } else if (vPart != null) pkg.xml(vPart).documentElement.let { r -> r.childElements().filter { it.localName == "shape" && it !in foreign }.forEach { r.removeChild(it) } }
        return
    }
    val sorted = notes.entries.sortedWith(compareBy({ it.key.second }, { it.key.first }))
    val cPart = oldPart ?: pkg.uniqueName("xl/comments1.xml").also { p ->
        pkg.putXml(p, Xml.parse("""<comments xmlns="$SML"><authors><author>Docums</author></authors><commentList/></comments>""".toByteArray()))
        pkg.setOverride(p, "application/vnd.openxmlformats-officedocument.spreadsheetml.comments+xml")
        rels.addToPart(REL_COMMENTS, p)
    }
    val root = pkg.xml(cPart).documentElement; val doc = root.ownerDocument
    val list = root.descendants(SML, "commentList").first()
    list.childElements().forEach { list.removeChild(it) }
    for ((k, t) in sorted) {
        val ref = cellName(k.first, k.second)
        val old = oldEls[ref]
        if (old != null && old.descendants(SML, "t").joinToString("") { it.textContent ?: "" }.trim() == t) { list.appendChild(old); continue }
        val xml = """<comment xmlns="$SML" ref="$ref" authorId="0"><text><r><rPr><sz val="9"/><color indexed="81"/><rFont val="Tahoma"/><family val="2"/></rPr><t xml:space="preserve">${xmlEsc(t)}</t></r></text></comment>"""
        list.appendChild(doc.importNode(Xml.parse(xml.toByteArray()).documentElement, true))
    }
    val sb = StringBuilder("""<xml xmlns:v="$VML" xmlns:o="urn:schemas-microsoft-com:office:office" xmlns:x="$VML_X"><o:shapelayout v:ext="edit"><o:idmap v:ext="edit" data="${index + 1}"/></o:shapelayout><v:shapetype id="_x0000_t202" coordsize="21600,21600" o:spt="202" path="m,l,21600r21600,l21600,xe"><v:stroke joinstyle="miter"/><v:path gradientshapeok="t" o:connecttype="rect"/></v:shapetype>""")
    sorted.forEachIndexed { i, (k, t) ->
        val (c, r) = k; val h = (t.length / 28 + 3).coerceIn(4, 14)
        sb.append("""<v:shape id="_x0000_s${(index + 1) * 1024 + i + 1}" type="#_x0000_t202" style="position:absolute;margin-left:80pt;margin-top:2pt;width:130pt;height:${h * 15}pt;z-index:${i + 1};visibility:hidden" fillcolor="#ffffe1" o:insetmode="auto"><v:fill color2="#ffffe1"/><v:shadow on="t" color="black" obscured="t"/><v:path o:connecttype="none"/><v:textbox style="mso-direction-alt:auto"><div style="text-align:left"/></v:textbox><x:ClientData ObjectType="Note"><x:MoveWithCells/><x:SizeWithCells/><x:Anchor>${c + 1}, 15, $r, 2, ${c + 3}, 31, ${r + h}, 1</x:Anchor><x:AutoFill>False</x:AutoFill><x:Row>$r</x:Row><x:Column>$c</x:Column></x:ClientData></v:shape>""")
    }
    sb.append("</xml>")
    val vdoc = Xml.parse(sb.toString().toByteArray())
    if (keepOthers) foreign.forEach { vdoc.documentElement.appendChild(vdoc.importNode(it, true)) }
    if (vPart != null) pkg.putXml(vPart, vdoc) else {
        val name = pkg.uniqueName("xl/drawings/vmlDrawing1.vml")
        pkg.putXml(name, vdoc)
        pkg.ensureDefault("vml", "application/vnd.openxmlformats-officedocument.vmlDrawing")
        val rid = rels.addToPart(REL_VML, name)
        val sr = sheetRoot(index)
        val ld = sr.ownerDocument.createElementNS(SML, "legacyDrawing"); ld.setAttributeNS(Ns.R, "r:id", rid)
        placeInSheet(sr, ld)
    }
}

/** Las notas acompañan a su fila al ordenar. */
internal fun XlsxBook.moveNotesWithRows(index: Int, range: CellRange, map: Map<Int, Int>) {
    val all = notes(index)
    if (all.keys.none { it in range }) return
    writeNotes(index, all.entries.associate { (k, v) -> (if (k in range) k.first to (map[k.second] ?: k.second) else k) to v }, true)
}

/** Al insertar o eliminar filas y columnas: notas, minigráficos y nombres siguen a sus celdas. */
internal fun XlsxBook.shiftExtras(index: Int, fix: (String) -> String) {
    val all = notes(index)
    if (all.isNotEmpty()) writeNotes(index, all.entries.mapNotNull { (k, v) -> CellRange.parse(fix(cellName(k.first, k.second)))?.let { (it.c1 to it.r1) to v } }.toMap(), true)
    for (sp in sheetRoot(index).descendants(X14, "sparkline")) {
        val sq = sp.childElements().firstOrNull { it.localName == "sqref" }; val f = sp.childElements().firstOrNull { it.localName == "f" }
        f?.textContent = fix(f?.textContent ?: "")
        val n = fix(sq?.textContent ?: "")
        if ("#REF!" in n || "#REF!" in (f?.textContent ?: "")) sp.parentNode.removeChild(sp) else sq?.textContent = n
    }
    pruneSparks(index)
    for (dn in pkg.xml(main).documentElement.descendants(SML, "definedName")) if ('!' in dn.textContent) dn.textContent = fix(dn.textContent)
}

// ---------------------------------------------------------------------- minigráficos

/** Un minigráfico por fila: a la derecha de cada fila de [data], en la columna [destCol]. */
fun XlsxBook.addSparklines(index: Int, data: CellRange, destCol: Int, kind: SparkKind, colorHex: String = "376092") {
    clearSparklines(index, CellRange(destCol, data.r1, destCol, data.r2))
    val root = sheetRoot(index); val doc = root.ownerDocument
    val sheet = quoteSheet(sheets[index].first)
    val ext = root.childElements().firstOrNull { it.localName == "extLst" } ?: placeInSheet(root, doc.createElementNS(SML, "extLst"))
    val holder = ext.childElements().firstOrNull { it.getAttribute("uri").equals(SPARK_URI, true) }
    val lines = (data.r1..data.r2).joinToString("") { r -> "<x14:sparkline><xm:f>${xmlEsc(sheet)}!${CellRange(data.c1, r, data.c2, r).ref}</xm:f><xm:sqref>${cellName(destCol, r)}</xm:sqref></x14:sparkline>" }
    val type = if (kind == SparkKind.LINE) "" else " type=\"${kind.xml}\""
    val group = """<x14:sparklineGroup$type displayEmptyCellsAs="gap"${if (kind == SparkKind.LINE) " markers=\"0\" high=\"1\" low=\"1\"" else " negative=\"1\""}><x14:colorSeries rgb="FF$colorHex"/><x14:colorNegative rgb="FFD00000"/><x14:colorAxis rgb="FF000000"/><x14:colorMarkers rgb="FFD00000"/><x14:colorFirst rgb="FFD00000"/><x14:colorLast rgb="FFD00000"/><x14:colorHigh rgb="FF00B050"/><x14:colorLow rgb="FFD00000"/><x14:sparklines>$lines</x14:sparklines></x14:sparklineGroup>"""
    val xml = """<ext xmlns="$SML" xmlns:x14="$X14" uri="$SPARK_URI"><x14:sparklineGroups xmlns:xm="$XM">$group</x14:sparklineGroups></ext>"""
    val el = doc.importNode(Xml.parse(xml.toByteArray()).documentElement, true) as Element
    val groups = holder?.descendants(X14, "sparklineGroups")?.firstOrNull()
    if (groups != null) groups.appendChild(el.descendants(X14, "sparklineGroup").first()) else ext.appendChild(el)
    changed()
}

fun XlsxBook.clearSparklines(index: Int, range: CellRange) {
    sheetRoot(index).descendants(X14, "sparkline").filter { sp ->
        sp.childElements().firstOrNull { it.localName == "sqref" }?.textContent?.let { CellRange.parse(it) }?.intersects(range) == true
    }.forEach { it.parentNode.removeChild(it) }
    pruneSparks(index); changed()
}

private fun XlsxBook.pruneSparks(index: Int) {
    val root = sheetRoot(index)
    root.descendants(X14, "sparklineGroup").filter { it.descendants(X14, "sparkline").isEmpty() }.forEach { it.parentNode.removeChild(it) }
    root.descendants(X14, "sparklineGroups").filter { it.childElements().isEmpty() }.forEach { g -> val e = g.parentNode; e.parentNode.removeChild(e) }
    root.childElements().firstOrNull { it.localName == "extLst" && it.childElements().isEmpty() }?.let { root.removeChild(it) }
}

internal fun XlsxBook.sparklines(index: Int): Map<Pair<Int, Int>, Spark> {
    val groups = sheetRoot(index).descendants(X14, "sparklineGroup")
    if (groups.isEmpty()) return emptyMap()
    val calc = Calc(); val out = HashMap<Pair<Int, Int>, Spark>()
    for (g in groups) {
        val kind = when (g.getAttribute("type")) { "column" -> SparkKind.COLUMN; "stacked" -> SparkKind.WIN_LOSS; else -> SparkKind.LINE }
        val color = g.descendants(X14, "colorSeries").firstOrNull()?.getAttribute("rgb")?.takeIf { it.length == 8 }?.drop(2) ?: "376092"
        for (sp in g.descendants(X14, "sparkline")) {
            val at = sp.childElements().firstOrNull { it.localName == "sqref" }?.textContent?.let { CellRange.parse(it) } ?: continue
            val f = sp.childElements().firstOrNull { it.localName == "f" }?.textContent?.trim() ?: continue
            val si = if ('!' in f) sheetIndexByName(f.substringBeforeLast('!').removeSurrounding("'").replace("''", "'")) ?: continue else index
            val r = CellRange.parse(f.substringAfterLast('!')) ?: continue
            out[at.c1 to at.r1] = Spark(kind, (r.r1..r.r2).flatMap { row -> (r.c1..r.c2).map { c -> numAt(calc, si, c, row) } }.take(500), color)
        }
    }
    return out
}
