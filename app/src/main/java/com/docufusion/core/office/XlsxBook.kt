package com.docufusion.core.office

import com.docufusion.core.docx.DocxException
import com.docufusion.core.docx.Ns
import com.docufusion.core.docx.OoxmlPackage
import com.docufusion.core.docx.childElements
import com.docufusion.core.docx.descendants
import com.docufusion.core.docx.insertAfter
import org.w3c.dom.Element
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.floor

/** Una hoja leída (valores visibles, con negrita y relleno básicos). */
class SheetData(
    val name: String,
    val rows: List<SheetRow>,
    val columnCount: Int,
    val truncated: Boolean,
    val columnWidths: Map<Int, Float>,   // ancho en "caracteres"
)

class SheetRow(val index: Int, val cells: Map<Int, Cell>)

data class Cell(
    val text: String,
    val bold: Boolean = false,
    val fillHex: String? = null,
    val numeric: Boolean = false,
    val isFormula: Boolean = false,
    val isError: Boolean = false,
)

/** Formatos de número que ofrece la cinta de opciones. */
enum class NumberFormatKind(val label: String, val code: String?, val builtinId: Int?) {
    GENERAL("General", null, 0),
    INTEGER("Número sin decimales", "#,##0", 3),
    NUMBER("Número con 2 decimales", "#,##0.00", 4),
    CURRENCY("Moneda (€)", "#,##0.00 \"€\"", null),
    CURRENCY_USD("Moneda ($)", "\"$\"#,##0.00", null),
    PERCENT("Porcentaje", "0%", 9),
    PERCENT2("Porcentaje con 2 decimales", "0.00%", 10),
    DATE("Fecha", "dd/mm/yyyy", null),
}

/**
 * Libro de Excel (.xlsx): lectura en streaming, cálculo de fórmulas, edición de celdas,
 * formato (negrita, relleno, número), insertar/eliminar filas y ordenar.
 */
class XlsxBook private constructor(private val pkg: OoxmlPackage) : Closeable {
    private val main = pkg.mainDocumentPart()
    val sheets: List<Pair<String, String>>  // nombre, parte
    private val shared: List<String>
    private var styles: List<CellStyle>
    private val stylesPart: String?
    private val date1904: Boolean

    private class CellStyle(val numFmt: Int, val formatCode: String?, val bold: Boolean, val fill: String?)
    private class RawCell(val type: String, val value: String?, val formula: String?, val style: Int)

    companion object {
        fun open(file: File) = XlsxBook(OoxmlPackage.open(file))
        private val BUILTIN_DATE_FORMATS = (14..22).toSet() + setOf(45, 46, 47)
        private val BUILTIN_CODES = mapOf(1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 9 to "0%", 10 to "0.00%", 11 to "0.00E+00")

        fun columnIndex(ref: String): Int {
            var n = 0
            for (ch in ref) { if (!ch.isLetter()) break; n = n * 26 + (ch.uppercaseChar() - 'A' + 1) }
            return n - 1
        }

        fun columnName(index: Int): String {
            var i = index + 1; val sb = StringBuilder()
            while (i > 0) { val r = (i - 1) % 26; sb.insert(0, 'A' + r); i = (i - 1) / 26 }
            return sb.toString()
        }

        private fun key(col: Int, row: Int) = (row.toLong() shl 16) or col.toLong()
    }

    init {
        val wb = pkg.xml(main).documentElement
        date1904 = wb.descendants(SML, "workbookPr").firstOrNull()?.getAttribute("date1904").let { it == "1" || it == "true" }
        val rels = pkg.rels(main)
        sheets = wb.descendants(SML, "sheet").mapNotNull { s ->
            val rid = s.getAttributeNS(Ns.R, "id")
            val part = rels.byId(rid)?.targetPart?.let { pkg.resolve(it) } ?: return@mapNotNull null
            s.getAttribute("name") to part
        }
        shared = rels.all().firstOrNull { it.type.endsWith("/sharedStrings") }?.let { pkg.resolve(it.targetPart) }?.let { part ->
            pkg.xml(part).documentElement.childElements().filter { it.localName == "si" }.map { si ->
                si.descendants(SML, "t").filter { (it.parentNode as? Element)?.localName != "rPh" }
                    .joinToString("") { it.textContent ?: "" }
            }
        } ?: emptyList()
        stylesPart = rels.all().firstOrNull { it.type.endsWith("/styles") }?.let { pkg.resolve(it.targetPart) }
        styles = readStyles()
    }

    private fun readStyles(): List<CellStyle> {
        val part = stylesPart ?: return emptyList()
        val root = pkg.xml(part).documentElement
        val fmts = root.descendants(SML, "numFmt").associate { it.getAttribute("numFmtId").toIntOrNull() to it.getAttribute("formatCode") }
        val fonts = root.childElements().firstOrNull { it.localName == "fonts" }?.childElements()?.map { f ->
            f.childElements().any { it.localName == "b" && it.getAttribute("val") != "0" && it.getAttribute("val") != "false" }
        }.orEmpty()
        val fills = root.childElements().firstOrNull { it.localName == "fills" }?.childElements()?.map { f ->
            f.descendants(SML, "fgColor").firstOrNull()?.getAttribute("rgb")?.takeIf { it.length == 8 }?.substring(2)
        }.orEmpty()
        val xfs = root.childElements().firstOrNull { it.localName == "cellXfs" }?.childElements().orEmpty()
        return xfs.map { xf ->
            val id = xf.getAttribute("numFmtId").toIntOrNull() ?: 0
            CellStyle(id, fmts[id] ?: BUILTIN_CODES[id], fonts.getOrNull(xf.getAttribute("fontId").toIntOrNull() ?: 0) ?: false,
                fills.getOrNull(xf.getAttribute("fillId").toIntOrNull() ?: 0))
        }
    }

    // ------------------------------------------------------------------ datos crudos y cálculo

    private val rawCache = HashMap<Int, Map<Long, RawCell>>()

    private fun saxParse(part: String, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        pkg.stream(part).use { factory.newSAXParser().parse(it, handler) }
    }

    /** Todas las celdas de la hoja (valor, fórmula, estilo), con las fórmulas compartidas ya expandidas. */
    private fun raw(index: Int): Map<Long, RawCell> = rawCache.getOrPut(index) {
        val out = HashMap<Long, RawCell>()
        val sharedMasters = HashMap<String, Triple<String, Int, Int>>() // si -> (fórmula, col, fila)
        val pendingShared = ArrayList<Triple<Long, String, RawCell>>()
        saxParse(sheets[index].second, object : DefaultHandler() {
            var ref = ""; var type = ""; var style = 0
            var value: String? = null; var formula: String? = null; var si: String? = null
            var row = 0; var nextCol = 0
            val text = StringBuilder(); var capture = false; var inIs = false
            override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                when (local) {
                    "row" -> { row = a.getValue("r")?.toIntOrNull()?.minus(1) ?: (row + 1); nextCol = 0 }
                    "c" -> { ref = a.getValue("r") ?: ""; type = a.getValue("t") ?: ""; style = a.getValue("s")?.toIntOrNull() ?: 0; value = null; formula = null; si = null }
                    "f" -> { capture = true; text.setLength(0); si = if (a.getValue("t") == "shared") a.getValue("si") else null }
                    "v" -> { capture = true; text.setLength(0) }
                    "is" -> { inIs = true; text.setLength(0) }
                    "t" -> if (inIs) capture = true
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (capture) text.appendRange(ch, start, start + length) }
            override fun endElement(uri: String?, local: String?, q: String?) {
                when (local) {
                    "f" -> { formula = text.toString(); capture = false }
                    "v" -> { value = text.toString(); capture = false }
                    "t" -> if (inIs) capture = false
                    "is" -> { value = text.toString(); inIs = false; capture = false }
                    "c" -> {
                        val col = if (ref.isNotEmpty()) columnIndex(ref) else nextCol
                        nextCol = col + 1
                        val f = formula
                        val k = key(col, row)
                        val shId = si
                        if (shId != null && !f.isNullOrEmpty()) sharedMasters[shId] = Triple(f, col, row)
                        val cell = RawCell(type, value, f?.takeIf { it.isNotEmpty() }, style)
                        if (shId != null && f.isNullOrEmpty()) pendingShared.add(Triple(k, shId, cell)) else out[k] = cell
                    }
                }
            }
        })
        for ((k, shId, cell) in pendingShared) {
            val master = sharedMasters[shId]
            val col = (k and 0xFFFF).toInt(); val row = (k shr 16).toInt()
            val f = master?.let { (mf, mc, mr) -> FormulaRefs.shift(mf, col - mc, row - mr) }
            out[k] = RawCell(cell.type, cell.value, f, cell.style)
        }
        out
    }

    private fun invalidate() { rawCache.clear() }

    private fun sheetIndexByName(name: String?): Int? =
        if (name == null) null else sheets.indexOfFirst { it.first.equals(name, ignoreCase = true) }.takeIf { it >= 0 }

    private fun constant(c: RawCell): FValue {
        val v = c.value ?: return FValue.Empty
        return when (c.type) {
            "s" -> FValue.Str(shared.getOrNull(v.toIntOrNull() ?: -1) ?: "")
            "inlineStr", "str" -> FValue.Str(v)
            "b" -> FValue.Bool(v == "1")
            "e" -> FValue.Err(v)
            else -> v.toDoubleOrNull()?.let { FValue.Num(it) } ?: FValue.Str(v)
        }
    }

    /** Calcula valores de celdas (con memoria y protección contra referencias circulares). */
    private inner class Calc {
        private val memo = HashMap<Pair<Int, Long>, FValue>()
        private val visiting = HashSet<Pair<Int, Long>>()

        fun value(sheet: Int, col: Int, row: Int): FValue {
            val id = sheet to key(col, row)
            memo[id]?.let { return it }
            val c = raw(sheet)[key(col, row)] ?: return FValue.Empty
            val f = c.formula ?: return constant(c).also { memo[id] = it }
            if (!visiting.add(id)) return FValue.Err("#REF!")   // referencia circular
            val result = evaluator(sheet).evaluate(f).let { r ->
                // Función que no sabemos calcular: usamos el último resultado guardado por Excel.
                if (r is FValue.Err && r.code == "#NAME?" && c.value != null) constant(c) else r
            }
            visiting.remove(id)
            memo[id] = result
            return result
        }

        fun evaluator(sheet: Int) = FormulaEvaluator({ name, col, row ->
            val s = if (name == null) sheet else sheetIndexByName(name) ?: return@FormulaEvaluator FValue.Err("#REF!")
            value(s, col, row).let { if (it is FValue.Range) it.flat.firstOrNull() ?: FValue.Empty else it }
        }, date1904)
    }

    // ------------------------------------------------------------------ lectura para mostrar

    fun readSheet(index: Int, maxRows: Int = 3000): SheetData {
        val (name, part) = sheets[index]
        val widths = HashMap<Int, Float>()
        // Anchos de columna (<cols> va antes de <sheetData>, así que paramos ahí)
        runCatching {
            saxParse(part, object : DefaultHandler() {
                override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                    when (local) {
                        "col" -> {
                            val min = a.getValue("min")?.toIntOrNull() ?: return
                            val max = a.getValue("max")?.toIntOrNull() ?: min
                            val w = a.getValue("width")?.toFloatOrNull() ?: return
                            for (c in min..minOf(max, min + 200)) widths[c - 1] = w
                        }
                        "sheetData" -> throw StopParsing()
                    }
                }
            })
        }

        val calc = Calc()
        val byRow = raw(index).entries.groupBy({ (it.key shr 16).toInt() }, { (it.key and 0xFFFF).toInt() to it.value })
        val rowIdx = byRow.keys.sorted()
        val truncated = rowIdx.size > maxRows
        var maxCol = 0
        val rows = rowIdx.take(maxRows).mapNotNull { r ->
            val cells = HashMap<Int, Cell>()
            for ((col, rc) in byRow[r].orEmpty()) {
                val st = styles.getOrNull(rc.style)
                val v = if (rc.formula != null) calc.value(index, col, r) else constant(rc)
                val (txt, numeric) = display(v, st)
                if (txt.isNotEmpty() || st?.fill != null || st?.bold == true) {
                    cells[col] = Cell(txt, st?.bold == true, st?.fill, numeric, rc.formula != null, v is FValue.Err)
                    if (col + 1 > maxCol) maxCol = col + 1
                }
            }
            if (cells.isEmpty()) null else SheetRow(r, cells)
        }
        return SheetData(name, rows, maxOf(maxCol, 1), truncated, widths)
    }

    private class StopParsing : RuntimeException()

    private fun display(v: FValue, st: CellStyle?): Pair<String, Boolean> = when (v) {
        is FValue.Num -> formatNumber(v.v, st) to true
        is FValue.Str -> v.v to false
        is FValue.Bool -> (if (v.v) "VERDADERO" else "FALSO") to false
        is FValue.Err -> v.code to false
        FValue.Empty -> "" to false
        is FValue.Range -> display(v.flat.firstOrNull() ?: FValue.Empty, st)
    }

    private fun formatNumber(d: Double, st: CellStyle?): String {
        if (st != null && isDateFormat(st)) return formatDate(d, st)
        val code = st?.formatCode?.takeIf { it.isNotBlank() && !it.equals("General", true) } ?: return trimNumber(d)
        val section = code.split(';').first()
        val clean = section.replace(Regex("\\[[^]]*]"), "")
        val percent = clean.contains('%')
        val unquoted = clean.replace(Regex("\"[^\"]*\""), "")
        if (unquoted.contains('E') && unquoted.contains("0")) return "%.2E".format(Locale.ROOT, d).replace('.', ',')
        val decimals = Regex("""\.([0#]+)""").find(unquoted)?.groupValues?.get(1)?.length ?: 0
        val grouping = unquoted.contains(",")
        val symbols = DecimalFormatSymbols(Locale("es", "ES")).apply { decimalSeparator = ','; groupingSeparator = '.' }
        val pattern = (if (grouping) "#,##0" else "0") + (if (decimals > 0) "." + "0".repeat(decimals) else "")
        val body = DecimalFormat(pattern, symbols).format(if (percent) d * 100 else d)
        val prefix = when { clean.startsWith("\"$\"") || clean.startsWith("$") || clean.startsWith("[$$") -> "$"; else -> "" }
        val suffix = when { clean.contains('€') -> " €"; percent -> "%"; else -> "" }
        return prefix + body + suffix
    }

    private fun isDateFormat(st: CellStyle): Boolean {
        if (st.numFmt in BUILTIN_DATE_FORMATS) return true
        val code = st.formatCode?.lowercase()?.replace(Regex("\"[^\"]*\"|\\[[^]]*]"), "") ?: return false
        return (code.contains('d') || code.contains('y') || code.contains("h:") || code.contains("mm")) && !code.contains('0') && !code.contains('#')
    }

    private fun formatDate(serial: Double, st: CellStyle): String {
        val base = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
        val dt = base.plusSeconds((serial * 86400).toLong())
        val hasTime = serial % 1.0 != 0.0 || st.formatCode?.contains("h") == true
        val hasDate = serial >= 1.0
        return when {
            hasDate && hasTime -> dt.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
            hasDate -> LocalDate.from(dt).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
            else -> dt.format(DateTimeFormatter.ofPattern("HH:mm"))
        }
    }

    private fun trimNumber(d: Double): String {
        if (abs(d) < 1e15 && d == floor(d)) return d.toLong().toString()
        val s = "%.10g".format(Locale.ROOT, d).let { if ('e' in it) it else it.trimEnd('0').trimEnd('.') }
        return if ("e" in s) s else s.replace('.', ',')
    }

    // ------------------------------------------------------------------ edición de celdas

    var modified = false; private set

    private fun sheetRoot(index: Int): Element = pkg.xml(sheets[index].second).documentElement
    private fun sheetData(index: Int): Element =
        sheetRoot(index).childElements().firstOrNull { it.localName == "sheetData" } ?: throw DocxException("Hoja sin datos")

    private fun findCell(index: Int, col: Int, row: Int): Element? {
        val ref = columnName(col) + (row + 1)
        val r = sheetData(index).childElements().firstOrNull { it.getAttribute("r") == (row + 1).toString() } ?: return null
        return r.childElements().firstOrNull { it.localName == "c" && it.getAttribute("r") == ref }
    }

    /** Lo que el usuario escribió en la celda (fórmulas en español, como en Excel en español). */
    fun cellInput(index: Int, col: Int, row: Int): String {
        val rc = raw(index)[key(col, row)] ?: return ""
        rc.formula?.let { return FormulaCatalog.toUser(it) }
        return when (val v = constant(rc)) {
            is FValue.Num -> trimNumber(v.v)
            is FValue.Str -> v.v
            is FValue.Bool -> if (v.v) "VERDADERO" else "FALSO"
            is FValue.Err -> v.code
            else -> ""
        }
    }

    /** Crea (si falta) la fila y la celda, respetando el orden del archivo. */
    private fun ensureCell(index: Int, col: Int, row: Int): Pair<Element, Element> {
        val sd = sheetData(index)
        val doc = sd.ownerDocument
        val rowNum = row + 1
        val rows = sd.childElements().filter { it.localName == "row" }
        val r = rows.firstOrNull { it.getAttribute("r").toIntOrNull() == rowNum } ?: doc.createElementNS(SML, "row").also {
            it.setAttribute("r", rowNum.toString())
            val after = rows.lastOrNull { e -> (e.getAttribute("r").toIntOrNull() ?: 0) < rowNum }
            if (after == null) sd.insertBefore(it, sd.firstChild) else sd.insertAfter(it, after)
        }
        r.removeAttribute("spans")
        val ref = columnName(col) + rowNum
        val cells = r.childElements().filter { it.localName == "c" }
        val c = cells.firstOrNull { it.getAttribute("r") == ref } ?: doc.createElementNS(SML, "c").also {
            it.setAttribute("r", ref)
            val after = cells.lastOrNull { e -> columnIndex(e.getAttribute("r")) < col }
            if (after == null) r.insertBefore(it, r.firstChild) else r.insertAfter(it, after)
        }
        return r to c
    }

    /**
     * Escribe en una celda: "=SUMA(A1:A3)" (o "=SUM(A1:A3)") se guarda como fórmula y se calcula;
     * los números como números y el resto como texto. El formato de la celda se conserva.
     */
    fun setCell(index: Int, col: Int, row: Int, input: String) {
        val existing = findCell(index, col, row)
        if (existing == null && input.isEmpty()) return
        val f0 = existing?.childElements()?.firstOrNull { it.localName == "f" }
        if (f0 != null && f0.getAttribute("t") == "shared" && f0.hasAttribute("ref")) expandSharedFormulas(index)
        val (r, c) = ensureCell(index, col, row)
        val doc = c.ownerDocument
        c.childElements().filter { it.localName in setOf("f", "v", "is") }.forEach { c.removeChild(it) }
        c.removeAttribute("t")
        val trimmed = input.trim()
        val number = trimmed.replace(".", "").replace(',', '.').takeIf { Regex("""-?\d+(\.\d+)?([eE][-+]?\d+)?""").matches(it) }?.toDoubleOrNull()
            ?: trimmed.takeIf { Regex("""-?\d+(\.\d+)?""").matches(it) }?.toDoubleOrNull()
        when {
            input.isEmpty() -> if (!c.hasAttribute("s")) r.removeChild(c)
            trimmed.startsWith("=") && trimmed.length > 1 -> {
                c.appendChild(doc.createElementNS(SML, "f").also { it.textContent = FormulaCatalog.toFile(trimmed) })
                requestFullRecalc()
            }
            trimmed.endsWith("%") && trimmed.dropLast(1).replace(',', '.').toDoubleOrNull() != null -> {
                c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = (trimmed.dropLast(1).replace(',', '.').toDouble() / 100).toString() })
                applyFormat(index, col, row, numberFormat = NumberFormatKind.PERCENT)
            }
            number != null -> c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = numText(number) })
            else -> {
                c.setAttribute("t", "inlineStr")
                val isEl = doc.createElementNS(SML, "is")
                val t = doc.createElementNS(SML, "t")
                t.setAttributeNS(Ns.XML, "xml:space", "preserve")
                t.textContent = input
                isEl.appendChild(t); c.appendChild(isEl)
            }
        }
        afterEdit()
    }

    private fun numText(d: Double): String = if (abs(d) < 1e15 && d == floor(d)) d.toLong().toString() else d.toString()

    /** Tras cada cambio: recalcula todas las fórmulas y guarda sus resultados en el archivo. */
    private fun afterEdit() {
        invalidate()
        dropCalcChain()
        recalcAll()
        modified = true
    }

    private fun recalcAll() {
        val calc = Calc()
        for (i in sheets.indices) {
            val formulas = raw(i).filter { it.value.formula != null }
            if (formulas.isEmpty() || formulas.size > 50_000) continue
            val byRef = HashMap<String, Element>()
            for (row in sheetData(i).childElements()) for (c in row.childElements()) if (c.localName == "c") byRef[c.getAttribute("r")] = c
            for ((k, _) in formulas) {
                val col = (k and 0xFFFF).toInt(); val r = (k shr 16).toInt()
                val c = byRef[columnName(col) + (r + 1)] ?: continue
                val result = calc.value(i, col, r)
                val doc = c.ownerDocument
                c.childElements().filter { it.localName == "v" || it.localName == "is" }.forEach { c.removeChild(it) }
                val v = doc.createElementNS(SML, "v")
                when (result) {
                    is FValue.Num -> { c.removeAttribute("t"); v.textContent = numText(result.v) }
                    is FValue.Str -> { c.setAttribute("t", "str"); v.textContent = result.v }
                    is FValue.Bool -> { c.setAttribute("t", "b"); v.textContent = if (result.v) "1" else "0" }
                    is FValue.Err -> { c.setAttribute("t", "e"); v.textContent = result.code }
                    else -> { c.removeAttribute("t"); v.textContent = "0" }
                }
                c.appendChild(v)
            }
        }
        invalidate()
    }

    /** Convierte las fórmulas compartidas de la hoja en fórmulas normales (para poder editarlas o moverlas). */
    private fun expandSharedFormulas(index: Int) {
        val rawMap = raw(index)
        for (row in sheetData(index).childElements()) for (c in row.childElements()) {
            if (c.localName != "c") continue
            val f = c.childElements().firstOrNull { it.localName == "f" } ?: continue
            if (f.getAttribute("t") != "shared") continue
            val k = key(columnIndex(c.getAttribute("r")), c.getAttribute("r").dropWhile { it.isLetter() }.toInt() - 1)
            val text = rawMap[k]?.formula ?: continue
            f.removeAttribute("t"); f.removeAttribute("ref"); f.removeAttribute("si")
            f.textContent = text
        }
        invalidate()
    }

    /** Suma automática (Σ): propone =SUMA(...) con los números contiguos de arriba o de la izquierda. */
    fun suggestAutoSum(index: Int, col: Int, row: Int): String {
        val map = raw(index)
        fun isNum(c: Int, r: Int) = map[key(c, r)]?.let { constant(it) is FValue.Num || it.formula != null } == true
        var r = row - 1
        while (r >= 0 && isNum(col, r)) r--
        if (r < row - 1) return "=SUMA(${columnName(col)}${r + 2}:${columnName(col)}$row)"
        var c = col - 1
        while (c >= 0 && isNum(c, row)) c--
        if (c < col - 1) return "=SUMA(${columnName(c + 1)}${row + 1}:${columnName(col - 1)}${row + 1})"
        return "=SUMA()"
    }

    // ------------------------------------------------------------------ formato de celda

    /** Negrita, relleno (hex RRGGBB, "" para quitar) y formato de número de una celda. */
    fun applyFormat(index: Int, col: Int, row: Int, bold: Boolean? = null, fillHex: String? = null, numberFormat: NumberFormatKind? = null) {
        val part = stylesPart ?: throw DocxException("El libro no tiene hoja de estilos")
        val root = pkg.xml(part).documentElement
        val doc = root.ownerDocument
        fun section(name: String, before: List<String>): Element = root.childElements().firstOrNull { it.localName == name } ?: run {
            val e = doc.createElementNS(SML, name)
            val anchor = root.childElements().firstOrNull { it.localName in before }
            if (anchor != null) root.insertBefore(e, anchor) else root.appendChild(e)
            e
        }
        val cellXfs = section("cellXfs", listOf("cellStyles", "dxfs", "tableStyles", "colors", "extLst"))
        val (_, c) = ensureCell(index, col, row)
        val current = c.getAttribute("s").toIntOrNull() ?: 0
        val base = cellXfs.childElements().getOrNull(current) ?: cellXfs.childElements().firstOrNull()
        val xf = (base?.cloneNode(true) as Element?) ?: doc.createElementNS(SML, "xf").also {
            it.setAttribute("numFmtId", "0"); it.setAttribute("fontId", "0"); it.setAttribute("fillId", "0"); it.setAttribute("borderId", "0")
        }
        if (bold != null) {
            val fonts = section("fonts", listOf("fills", "borders", "cellStyleXfs", "cellXfs"))
            val fontList = fonts.childElements()
            val src = fontList.getOrNull(xf.getAttribute("fontId").toIntOrNull() ?: 0)
            val font = (src?.cloneNode(true) as Element?) ?: doc.createElementNS(SML, "font")
            font.childElements().filter { it.localName == "b" }.forEach { font.removeChild(it) }
            if (bold) font.insertBefore(doc.createElementNS(SML, "b"), font.firstChild)
            fonts.appendChild(font)
            fonts.setAttribute("count", fonts.childElements().size.toString())
            xf.setAttribute("fontId", (fonts.childElements().size - 1).toString())
            xf.setAttribute("applyFont", "1")
        }
        if (fillHex != null) {
            if (fillHex.isEmpty()) xf.setAttribute("fillId", "0") else {
                val fills = section("fills", listOf("borders", "cellStyleXfs", "cellXfs"))
                val fill = doc.createElementNS(SML, "fill")
                val pf = doc.createElementNS(SML, "patternFill"); pf.setAttribute("patternType", "solid")
                val fg = doc.createElementNS(SML, "fgColor"); fg.setAttribute("rgb", "FF" + fillHex.uppercase())
                val bg = doc.createElementNS(SML, "bgColor"); bg.setAttribute("indexed", "64")
                pf.appendChild(fg); pf.appendChild(bg); fill.appendChild(pf); fills.appendChild(fill)
                fills.setAttribute("count", fills.childElements().size.toString())
                xf.setAttribute("fillId", (fills.childElements().size - 1).toString())
            }
            xf.setAttribute("applyFill", "1")
        }
        if (numberFormat != null) {
            val id = numberFormat.builtinId ?: run {
                val numFmts = section("numFmts", listOf("fonts", "fills", "borders", "cellStyleXfs", "cellXfs"))
                numFmts.childElements().firstOrNull { it.getAttribute("formatCode") == numberFormat.code }?.getAttribute("numFmtId")?.toInt()
                    ?: ((numFmts.childElements().mapNotNull { it.getAttribute("numFmtId").toIntOrNull() }.maxOrNull() ?: 163) + 1).coerceAtLeast(164).also { newId ->
                        val nf = doc.createElementNS(SML, "numFmt")
                        nf.setAttribute("numFmtId", newId.toString()); nf.setAttribute("formatCode", numberFormat.code!!)
                        numFmts.appendChild(nf)
                        numFmts.setAttribute("count", numFmts.childElements().size.toString())
                    }
            }
            xf.setAttribute("numFmtId", id.toString())
            xf.setAttribute("applyNumberFormat", "1")
        }
        // Reutiliza un xf idéntico si ya existe
        val existing = cellXfs.childElements().indexOfFirst { it.isEqualNode(xf) }
        val newIndex = if (existing >= 0) existing else {
            cellXfs.appendChild(xf)
            cellXfs.setAttribute("count", cellXfs.childElements().size.toString())
            cellXfs.childElements().size - 1
        }
        c.setAttribute("s", newIndex.toString())
        styles = readStyles()
        invalidate()
        modified = true
    }

    fun isBold(index: Int, col: Int, row: Int): Boolean =
        styles.getOrNull(raw(index)[key(col, row)]?.style ?: 0)?.bold == true

    // ------------------------------------------------------------------ filas y orden

    /** Inserta una fila vacía en [at] (desde 0), desplazando las de abajo y ajustando fórmulas. */
    fun insertRow(index: Int, at: Int) = shiftRows(index, at, +1)

    /** Elimina la fila [at] (desde 0), subiendo las de abajo y ajustando fórmulas. */
    fun deleteRow(index: Int, at: Int) = shiftRows(index, at, -1)

    private fun shiftRows(index: Int, at: Int, delta: Int) {
        for (i in sheets.indices) expandSharedFormulas(i)
        val sd = sheetData(index)
        val rows = sd.childElements().filter { it.localName == "row" }
        if (delta < 0) rows.firstOrNull { it.getAttribute("r").toIntOrNull() == at + 1 }?.let { sd.removeChild(it) }
        val toShift = sd.childElements().filter { (it.getAttribute("r").toIntOrNull() ?: 0) > at + (if (delta < 0) 1 else 0) }
        for (r in toShift) {
            val n = r.getAttribute("r").toInt() + delta
            r.setAttribute("r", n.toString())
            for (c in r.childElements()) if (c.localName == "c") {
                val ref = c.getAttribute("r"); c.setAttribute("r", ref.takeWhile { it.isLetter() } + n)
            }
        }
        // Fórmulas de todas las hojas que apuntan a esta hoja
        val target = sheets[index].first
        for (i in sheets.indices) {
            for (row in sheetData(i).childElements()) for (c in row.childElements()) {
                val f = c.childElements().firstOrNull { it.localName == "f" } ?: continue
                f.textContent = FormulaRefs.shiftRows(f.textContent ?: "", at, delta, target, sheets[i].first)
            }
        }
        // Celdas combinadas, hipervínculos y validaciones de esta hoja
        val root = sheetRoot(index)
        for (e in root.descendants(SML, "mergeCell") + root.descendants(SML, "hyperlink")) {
            e.getAttribute("ref").takeIf { it.isNotEmpty() }?.let { e.setAttribute("ref", FormulaRefs.shiftRows(it, at, delta, target, target)) }
        }
        root.descendants(SML, "mergeCell").filter { "#REF!" in it.getAttribute("ref") }.forEach { it.parentNode.removeChild(it) }
        root.descendants(SML, "dimension").forEach { it.parentNode.removeChild(it) }
        afterEdit()
    }

    /**
     * Ordena la tabla de datos que contiene la columna [col] (columnas contiguas con datos), como Excel.
     * Si la primera fila es de texto se trata como encabezado. Las fórmulas se mueven con su fila.
     */
    fun sortByColumn(index: Int, col: Int, ascending: Boolean) {
        expandSharedFormulas(index)
        val map = raw(index)
        val usedCols = map.keys.map { (it and 0xFFFF).toInt() }.toSortedSet()
        if (col !in usedCols) return
        var c1 = col; while ((c1 - 1) in usedCols) c1--
        var c2 = col; while ((c2 + 1) in usedCols) c2++
        val rowsWithData = map.keys.filter { (it and 0xFFFF).toInt() in c1..c2 }.map { (it shr 16).toInt() }.toSortedSet()
        if (rowsWithData.size < 2) return
        val first = rowsWithData.first()
        val header = (c1..c2).all { c -> map[key(c, first)]?.let { constant(it) is FValue.Str && it.formula == null } ?: true }
        val bodyRows = rowsWithData.filter { !(header && it == first) }
        if (bodyRows.size < 2) return

        val calc = Calc()
        fun sortKey(r: Int): Any? = when (val v = calc.value(index, col, r)) {
            is FValue.Num -> v.v; is FValue.Str -> v.v.lowercase(); is FValue.Bool -> if (v.v) 1.0 else 0.0; else -> null
        }
        val cmp = Comparator<Int> { a, b ->
            val ka = sortKey(a); val kb = sortKey(b)
            when {
                ka == null && kb == null -> 0; ka == null -> 1; kb == null -> -1   // vacías al final
                ka is Double && kb is String -> if (ascending) -1 else 1
                ka is String && kb is Double -> if (ascending) 1 else -1
                else -> { @Suppress("UNCHECKED_CAST") val c = (ka as Comparable<Any>).compareTo(kb); if (ascending) c else -c }
            }
        }
        val order = bodyRows.sortedWith(cmp)          // order[i] = fila de origen que va a bodyRows[i]

        // Saca las celdas de la tabla de cada fila de origen
        val sd = sheetData(index)
        val rowEl = sd.childElements().filter { it.localName == "row" }.associateBy { it.getAttribute("r").toInt() - 1 }
        val taken = HashMap<Int, List<Element>>()
        for (r in bodyRows) {
            val el = rowEl[r] ?: continue
            val cells = el.childElements().filter { it.localName == "c" && columnIndex(it.getAttribute("r")) in c1..c2 }
            cells.forEach { el.removeChild(it) }
            taken[r] = cells
        }
        // Y las coloca en su nueva fila, ajustando las fórmulas relativas
        for ((i, target) in bodyRows.withIndex()) {
            val src = order[i]
            for (cell in taken[src].orEmpty()) {
                val c = columnIndex(cell.getAttribute("r"))
                cell.setAttribute("r", columnName(c) + (target + 1))
                cell.childElements().firstOrNull { it.localName == "f" }?.let { f ->
                    f.textContent = FormulaRefs.shift(f.textContent ?: "", 0, target - src)
                }
                val (rowElement, placeholder) = ensureCell(index, c, target)
                rowElement.replaceChild(cell, placeholder)
            }
        }
        afterEdit()
    }

    // ------------------------------------------------------------------ guardar

    /** Pide a Excel que recalcule todas las fórmulas al abrir el libro. */
    private fun requestFullRecalc() {
        val wb = pkg.xml(main).documentElement
        val calc = wb.childElements().firstOrNull { it.localName == "calcPr" } ?: run {
            val e = wb.ownerDocument.createElementNS(SML, "calcPr")
            val anchor = wb.childElements().lastOrNull { it.localName in setOf("sheets", "functionGroups", "externalReferences", "definedNames") }
            if (anchor != null) wb.insertAfter(e, anchor) else wb.appendChild(e)
            e
        }
        calc.setAttribute("fullCalcOnLoad", "1")
    }

    /** calcChain.xml queda desfasada al cambiar celdas y Excel pediría "reparar": se elimina (Excel la regenera). */
    private fun dropCalcChain() {
        val rels = pkg.rels(main)
        rels.all().filter { it.type.endsWith("/calcChain") }.forEach { rel ->
            pkg.resolve(rel.targetPart)?.let { pkg.deletePart(it) }
            rels.remove(rel.id)
        }
    }

    fun save(out: OutputStream) { pkg.save(out); modified = false }

    override fun close() = pkg.close()
}

/** Desplazamiento de referencias dentro de fórmulas (fórmulas compartidas, insertar/eliminar filas). */
object FormulaRefs {
    private val REF = Regex("""(?<![A-Za-z0-9_.$])((?:'(?:[^']|'')+'|[A-Za-z_][\w.]*)!)?(\$?)([A-Z]{1,3})(\$?)(\d+)(?![\w(])""")

    private inline fun mapOutsideQuotes(f: String, block: (String) -> String): String {
        val sb = StringBuilder(); var i = 0
        while (i < f.length) {
            val q = f.indexOf('"', i)
            if (q < 0) { sb.append(block(f.substring(i))); break }
            sb.append(block(f.substring(i, q)))
            val end = f.indexOf('"', q + 1).let { if (it < 0) f.length - 1 else it }
            sb.append(f, q, end + 1); i = end + 1
        }
        return sb.toString()
    }

    /** Desplaza las referencias relativas (sin $) en [dCol] columnas y [dRow] filas. */
    fun shift(formula: String, dCol: Int, dRow: Int): String = mapOutsideQuotes(formula) { part ->
        REF.replace(part) { m ->
            val (sheet, dc, colS, dr, rowS) = m.destructured
            val col = if (dc.isEmpty()) XlsxBook.columnIndex(colS) + dCol else XlsxBook.columnIndex(colS)
            val row = if (dr.isEmpty()) rowS.toInt() + dRow else rowS.toInt()
            if (col < 0 || row < 1) "#REF!" else sheet + dc + XlsxBook.columnName(col) + dr + row
        }
    }

    /** Ajusta filas tras insertar (delta=+1) o eliminar (delta=-1) la fila [at] (desde 0) de [targetSheet]. */
    fun shiftRows(formula: String, at: Int, delta: Int, targetSheet: String, formulaSheet: String): String = mapOutsideQuotes(formula) { part ->
        REF.replace(part) { m ->
            val (sheetRaw, dc, colS, dr, rowS) = m.destructured
            val sheet = if (sheetRaw.isEmpty()) formulaSheet else sheetRaw.dropLast(1).removeSurrounding("'").replace("''", "'")
            if (!sheet.equals(targetSheet, ignoreCase = true)) return@replace m.value
            val row = rowS.toInt() - 1
            val inRange = part.getOrNull(m.range.first - 1) == ':' || part.getOrNull(m.range.last + 1) == ':'
            val isEnd = part.getOrNull(m.range.first - 1) == ':'
            val newRow = when {
                delta > 0 -> if (row >= at) row + 1 else row
                row < at -> row
                row > at -> row - 1
                inRange -> if (isEnd) row - 1 else row   // el rango se encoge
                else -> return@replace "#REF!"
            }
            sheetRaw + dc + colS + dr + (newRow + 1)
        }
    }
}

internal const val SML = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
