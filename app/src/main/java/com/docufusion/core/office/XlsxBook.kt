package com.docufusion.core.office

import com.docufusion.core.docx.DocxException
import com.docufusion.core.docx.Ns
import com.docufusion.core.docx.Xml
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
    val hiddenRows: Set<Int> = emptySet(),
    val merges: List<CellRange> = emptyList(),
    val freezeRows: Int = 0,
    val freezeCols: Int = 0,
    val filter: CellRange? = null,
    val charts: List<ChartInfo> = emptyList(),
)

class SheetRow(val index: Int, val cells: Map<Int, Cell>)

data class Cell(
    val text: String,
    val bold: Boolean = false,
    val fillHex: String? = null,
    val numeric: Boolean = false,
    val isFormula: Boolean = false,
    val isError: Boolean = false,
    /** Color de letra por formato condicional. */
    val fontHex: String? = null,
    /** Barra de datos (0..1) y su color. */
    val bar: Float? = null,
    val barHex: String? = null,
    val centered: Boolean = false,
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
/** Rango de celdas (índices desde 0, ambos extremos incluidos). */
data class CellRange(val c1: Int, val r1: Int, val c2: Int, val r2: Int) {
    val ref: String get() = if (c1 == c2 && r1 == r2) cell(c1, r1) else cell(c1, r1) + ":" + cell(c2, r2)
    val absRef: String get() = "$" + XlsxBook.columnName(c1) + "$" + (r1 + 1) + if (c1 == c2 && r1 == r2) "" else
        ":$" + XlsxBook.columnName(c2) + "$" + (r2 + 1)
    operator fun contains(p: Pair<Int, Int>) = p.first in c1..c2 && p.second in r1..r2
    fun intersects(o: CellRange) = c1 <= o.c2 && o.c1 <= c2 && r1 <= o.r2 && o.r1 <= r2
    val cols get() = c2 - c1 + 1
    val rows get() = r2 - r1 + 1
    companion object {
        private fun cell(c: Int, r: Int) = XlsxBook.columnName(c) + (r + 1)
        private val ONE = Regex("""^\$?([A-Za-z]{1,3})\$?(\d+)$""")
        /** "A1:C10", "$B$2" o "Hoja1!A1:B5" (se ignora la hoja). */
        fun parse(text: String): CellRange? {
            val t = text.substringAfterLast('!').trim().replace(" ", "")
            val parts = t.split(':')
            val a = ONE.find(parts[0])?.groupValues ?: return null
            val b = if (parts.size > 1) ONE.find(parts[1])?.groupValues ?: return null else a
            val c1 = XlsxBook.columnIndex(a[1].uppercase()); val r1 = a[2].toInt() - 1
            val c2 = XlsxBook.columnIndex(b[1].uppercase()); val r2 = b[2].toInt() - 1
            if (r1 < 0 || r2 < 0) return null
            return CellRange(minOf(c1, c2), minOf(r1, r2), maxOf(c1, c2), maxOf(r1, r2))
        }
    }
}

enum class ChartKind(val label: String) { COLUMN("Columnas"), BAR("Barras"), LINE("Líneas"), PIE("Circular"), AREA("Área") }

data class ChartSeries(val name: String, val values: List<Double?>)

/** Gráfico de una hoja, con los valores actuales de sus celdas. */
data class ChartInfo(val part: String, val kind: ChartKind, val title: String, val categories: List<String>,
                     val series: List<ChartSeries>, val anchorCol: Int, val anchorRow: Int)

/** Reglas de formato condicional, como en Inicio > Formato condicional de Excel. */
enum class CfKind(val label: String, val values: Int) {
    GREATER("Mayor que", 1), LESS("Menor que", 1), BETWEEN("Entre", 2), EQUAL("Igual a", 1),
    CONTAINS("El texto contiene", 1), DUPLICATES("Valores duplicados", 0), TOP10("10 superiores", 0),
    COLOR_SCALE("Escala de colores", 0), DATA_BAR("Barras de datos", 0),
}

enum class CfStyle(val label: String, val fill: String, val font: String) {
    RED("Relleno rojo claro con texto rojo oscuro", "FFC7CE", "9C0006"),
    YELLOW("Relleno amarillo con texto amarillo oscuro", "FFEB9C", "9C5700"),
    GREEN("Relleno verde con texto verde oscuro", "C6EFCE", "006100"),
}

class XlsxBook private constructor(private val pkg: OoxmlPackage) : Closeable {
    private val main = pkg.mainDocumentPart()
    val sheets: List<Pair<String, String>>  // nombre, parte
    private val shared: List<String>
    private var styles: List<CellStyle>
    private val stylesPart: String?
    private val date1904: Boolean

    private class CellStyle(val numFmt: Int, val formatCode: String?, val bold: Boolean, val fill: String?, val centered: Boolean = false)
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
                fills.getOrNull(xf.getAttribute("fillId").toIntOrNull() ?: 0),
                xf.childElements().firstOrNull { it.localName == "alignment" }?.getAttribute("horizontal") == "center")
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
                    cells[col] = Cell(txt, st?.bold == true, st?.fill, numeric, rc.formula != null, v is FValue.Err, centered = st?.centered == true)
                    if (col + 1 > maxCol) maxCol = col + 1
                }
            }
            if (cells.isEmpty()) null else SheetRow(r, cells)
        }
        val extras = runCatching { sheetExtras(index, rows) }.getOrNull()
        return SheetData(name, extras?.rows ?: rows, maxOf(maxCol, 1), truncated, widths,
            extras?.hidden.orEmpty(), extras?.merges.orEmpty(), extras?.freeze?.first ?: 0, extras?.freeze?.second ?: 0,
            extras?.filter, runCatching { charts(index) }.getOrDefault(emptyList()))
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
    fun applyFormat(index: Int, col: Int, row: Int, bold: Boolean? = null, fillHex: String? = null, numberFormat: NumberFormatKind? = null,
                    align: String? = null) {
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
        if (align != null) {
            xf.childElements().filter { it.localName == "alignment" }.forEach { xf.removeChild(it) }
            val al = doc.createElementNS(SML, "alignment"); al.setAttribute("horizontal", align); al.setAttribute("vertical", "center")
            xf.insertBefore(al, xf.firstChild)
            xf.setAttribute("applyAlignment", "1")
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
        shiftChartRefs { f, chartSheet -> FormulaRefs.shiftRows(f, at, delta, target, chartSheet) }
        for (e in root.childElements().filter { it.localName == "conditionalFormatting" } + root.descendants(SML, "dataValidation")) {
            val parts = e.getAttribute("sqref").split(' ').map { FormulaRefs.shiftRows(it, at, delta, target, target) }.filter { "#REF!" !in it }
            if (parts.isEmpty()) e.parentNode.removeChild(e) else e.setAttribute("sqref", parts.joinToString(" "))
        }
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


    // ================================================================== funciones características de Excel

    private val SHEET_ORDER = listOf("sheetPr", "dimension", "sheetViews", "sheetFormatPr", "cols", "sheetData", "sheetCalcPr",
        "sheetProtection", "protectedRanges", "scenarios", "autoFilter", "sortState", "dataConsolidate", "customSheetViews",
        "mergeCells", "phoneticPr", "conditionalFormatting", "dataValidations", "hyperlinks", "printOptions", "pageMargins",
        "pageSetup", "headerFooter", "rowBreaks", "colBreaks", "customProperties", "cellWatches", "ignoredErrors", "smartTags",
        "drawing", "legacyDrawing", "legacyDrawingHF", "drawingHF", "picture", "oleObjects", "controls", "webPublishItems",
        "tableParts", "extLst")

    /** Coloca un elemento de la hoja en el orden que exige el formato. */
    private fun placeInSheet(root: Element, el: Element): Element {
        val pos = SHEET_ORDER.indexOf(el.localName)
        val next = root.childElements().firstOrNull { val i = SHEET_ORDER.indexOf(it.localName); i > pos }
        if (next != null) root.insertBefore(el, next) else root.appendChild(el)
        return el
    }

    private fun sheetChild(index: Int, name: String): Element? = sheetRoot(index).childElements().firstOrNull { it.localName == name }

    private fun sheetChildOrNew(index: Int, name: String): Element =
        sheetChild(index, name) ?: placeInSheet(sheetRoot(index), sheetRoot(index).ownerDocument.createElementNS(SML, name))

    private fun changed() { invalidate(); modified = true }

    private fun textAt(index: Int, calc: Calc, col: Int, row: Int): String {
        val st = styles.getOrNull(raw(index)[key(col, row)]?.style ?: 0)
        return display(calc.value(index, col, row), st).first
    }

    private fun numAt(calc: Calc, index: Int, col: Int, row: Int): Double? = (calc.value(index, col, row) as? FValue.Num)?.v

    /** La tabla de datos alrededor de una celda (como Ctrl+E / "región actual" de Excel). */
    fun currentRegion(index: Int, col: Int, row: Int): CellRange {
        val map = raw(index)
        fun has(c: Int, r: Int) = c >= 0 && r >= 0 && map[key(c, r)]?.let { !it.value.isNullOrEmpty() || it.formula != null } == true
        var c1 = col; var r1 = row; var c2 = col; var r2 = row
        var grew = true; var guard = 0
        while (grew && guard++ < 400) {
            grew = false
            if (c1 > 0 && (r1 - 1..r2 + 1).any { has(c1 - 1, it) }) { c1--; grew = true }
            if ((r1 - 1..r2 + 1).any { has(c2 + 1, it) }) { c2++; grew = true }
            if (r1 > 0 && (c1 - 1..c2 + 1).any { has(it, r1 - 1) }) { r1--; grew = true }
            if ((c1 - 1..c2 + 1).any { has(it, r2 + 1) }) { r2++; grew = true }
        }
        return CellRange(c1, r1, c2, r2)
    }

    // ------------------------------------------------------------------ gráficos

    private val CHART_NS = "http://schemas.openxmlformats.org/drawingml/2006/chart"
    private val XDR_NS = "http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing"
    private val REL_DRAWING = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing"
    private val REL_CHART = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart"
    private val CT_DRAWING = "application/vnd.openxmlformats-officedocument.drawing+xml"
    private val CT_CHART = "application/vnd.openxmlformats-officedocument.drawingml.chart+xml"
    private val CHART_COLORS = listOf("4472C4", "ED7D31", "A5A5A5", "FFC000", "5B9BD5", "70AD47", "264478", "9E480E")

    private fun quoteSheet(name: String) = if (Regex("^[A-Za-z_][A-Za-z0-9_.]*$").matches(name)) name else "'" + name.replace("'", "''") + "'"

    private class SeriesRef(val nameRef: String?, val catRef: String?, val valRef: String)

    /** Valores de una referencia "Hoja!$A$1:$A$5" (una fila o columna). */
    private fun refValues(calc: Calc, ref: String): List<FValue> {
        val sheetName = if (ref.contains('!')) ref.substringBeforeLast('!').removeSurrounding("'").replace("''", "'") else null
        val si = sheetName?.let { sheetIndexByName(it) } ?: 0
        val r = CellRange.parse(ref) ?: return emptyList()
        val out = ArrayList<FValue>()
        for (row in r.r1..r.r2) for (col in r.c1..r.c2) out += calc.value(si, col, row)
        return out
    }

    private fun refTexts(calc: Calc, ref: String): List<String> {
        val sheetName = if (ref.contains('!')) ref.substringBeforeLast('!').removeSurrounding("'").replace("''", "'") else null
        val si = sheetName?.let { sheetIndexByName(it) } ?: 0
        val r = CellRange.parse(ref) ?: return emptyList()
        val out = ArrayList<String>()
        for (row in r.r1..r.r2) for (col in r.c1..r.c2) out += textAt(si, calc, col, row)
        return out
    }

    private fun xmlEsc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun chartXml(kind: ChartKind, title: String, refs: List<SeriesRef>): String {
        val calc = Calc()
        val sb = StringBuilder()
        sb.append("""<c:chartSpace xmlns:c="$CHART_NS" xmlns:a="${Ns.A}" xmlns:r="${Ns.R}"><c:roundedCorners val="0"/><c:chart>""")
        if (title.isNotBlank()) sb.append("""<c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:pPr><a:defRPr sz="1400" b="1"/></a:pPr><a:r><a:rPr lang="es-ES" sz="1400" b="1"/><a:t>${xmlEsc(title)}</a:t></a:r></a:p></c:rich></c:tx><c:overlay val="0"/></c:title><c:autoTitleDeleted val="0"/>""")
        else sb.append("""<c:autoTitleDeleted val="1"/>""")
        sb.append("<c:plotArea><c:layout/>")
        val tag = when (kind) { ChartKind.COLUMN, ChartKind.BAR -> "barChart"; ChartKind.LINE -> "lineChart"; ChartKind.PIE -> "pieChart"; ChartKind.AREA -> "areaChart" }
        sb.append("<c:$tag>")
        when (kind) {
            ChartKind.COLUMN, ChartKind.BAR -> sb.append("""<c:barDir val="${if (kind == ChartKind.BAR) "bar" else "col"}"/><c:grouping val="clustered"/><c:varyColors val="0"/>""")
            ChartKind.LINE -> sb.append("""<c:grouping val="standard"/><c:varyColors val="0"/>""")
            ChartKind.AREA -> sb.append("""<c:grouping val="standard"/><c:varyColors val="0"/>""")
            ChartKind.PIE -> sb.append("""<c:varyColors val="1"/>""")
        }
        val used = if (kind == ChartKind.PIE) refs.take(1) else refs
        used.forEachIndexed { i, sr ->
            val color = CHART_COLORS[i % CHART_COLORS.size]
            sb.append("""<c:ser><c:idx val="$i"/><c:order val="$i"/>""")
            sr.nameRef?.let { nr ->
                val n = refTexts(calc, nr).firstOrNull().orEmpty()
                sb.append("""<c:tx><c:strRef><c:f>${xmlEsc(nr)}</c:f><c:strCache><c:ptCount val="1"/><c:pt idx="0"><c:v>${xmlEsc(n)}</c:v></c:pt></c:strCache></c:strRef></c:tx>""")
            }
            when (kind) {
                ChartKind.LINE -> sb.append("""<c:spPr><a:ln w="28575" cap="rnd"><a:solidFill><a:srgbClr val="$color"/></a:solidFill><a:round/></a:ln></c:spPr><c:marker><c:symbol val="circle"/><c:size val="5"/></c:marker>""")
                ChartKind.PIE -> {}
                else -> sb.append("""<c:spPr><a:solidFill><a:srgbClr val="$color"/></a:solidFill></c:spPr>""")
            }
            if (kind == ChartKind.COLUMN || kind == ChartKind.BAR) sb.append("""<c:invertIfNegative val="0"/>""")
            if (kind == ChartKind.PIE) {
                val n = refValues(calc, sr.valRef).size
                for (k in 0 until n) sb.append("""<c:dPt><c:idx val="$k"/><c:bubble3D val="0"/><c:spPr><a:solidFill><a:srgbClr val="${CHART_COLORS[k % CHART_COLORS.size]}"/></a:solidFill><a:ln><a:solidFill><a:srgbClr val="FFFFFF"/></a:solidFill></a:ln></c:spPr></c:dPt>""")
                sb.append("""<c:dLbls><c:showLegendKey val="0"/><c:showVal val="0"/><c:showCatName val="0"/><c:showSerName val="0"/><c:showPercent val="1"/><c:showBubbleSize val="0"/><c:showLeaderLines val="1"/></c:dLbls>""")
            }
            sr.catRef?.let { cr ->
                val cats = refTexts(calc, cr)
                sb.append("""<c:cat><c:strRef><c:f>${xmlEsc(cr)}</c:f><c:strCache><c:ptCount val="${cats.size}"/>""")
                cats.forEachIndexed { k, t -> sb.append("""<c:pt idx="$k"><c:v>${xmlEsc(t)}</c:v></c:pt>""") }
                sb.append("</c:strCache></c:strRef></c:cat>")
            }
            val vals = refValues(calc, sr.valRef)
            sb.append("""<c:val><c:numRef><c:f>${xmlEsc(sr.valRef)}</c:f><c:numCache><c:formatCode>General</c:formatCode><c:ptCount val="${vals.size}"/>""")
            vals.forEachIndexed { k, v -> if (v is FValue.Num) sb.append("""<c:pt idx="$k"><c:v>${numText(v.v)}</c:v></c:pt>""") }
            sb.append("</c:numCache></c:numRef></c:val>")
            if (kind == ChartKind.LINE) sb.append("""<c:smooth val="0"/>""")
            sb.append("</c:ser>")
        }
        when (kind) {
            ChartKind.COLUMN, ChartKind.BAR -> sb.append("""<c:gapWidth val="150"/><c:axId val="50010001"/><c:axId val="50010002"/>""")
            ChartKind.LINE -> sb.append("""<c:marker val="1"/><c:axId val="50010001"/><c:axId val="50010002"/>""")
            ChartKind.AREA -> sb.append("""<c:axId val="50010001"/><c:axId val="50010002"/>""")
            ChartKind.PIE -> sb.append("""<c:firstSliceAng val="0"/>""")
        }
        sb.append("</c:$tag>")
        if (kind != ChartKind.PIE) {
            val catPos = if (kind == ChartKind.BAR) "l" else "b"
            val valPos = if (kind == ChartKind.BAR) "b" else "l"
            sb.append("""<c:catAx><c:axId val="50010001"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="$catPos"/><c:numFmt formatCode="General" sourceLinked="1"/><c:majorTickMark val="out"/><c:minorTickMark val="none"/><c:tickLblPos val="nextTo"/><c:crossAx val="50010002"/><c:crosses val="autoZero"/><c:auto val="1"/><c:lblAlgn val="ctr"/><c:lblOffset val="100"/><c:noMultiLvlLbl val="0"/></c:catAx>""")
            sb.append("""<c:valAx><c:axId val="50010002"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="$valPos"/><c:majorGridlines><c:spPr><a:ln w="9525"><a:solidFill><a:srgbClr val="D9D9D9"/></a:solidFill></a:ln></c:spPr></c:majorGridlines><c:numFmt formatCode="General" sourceLinked="1"/><c:majorTickMark val="out"/><c:minorTickMark val="none"/><c:tickLblPos val="nextTo"/><c:crossAx val="50010001"/><c:crosses val="autoZero"/><c:crossBetween val="${if (kind == ChartKind.AREA || kind == ChartKind.LINE) "midCat" else "between"}"/></c:valAx>""")
        }
        sb.append("</c:plotArea>")
        sb.append("""<c:legend><c:legendPos val="${if (kind == ChartKind.PIE) "r" else "b"}"/><c:overlay val="0"/></c:legend><c:plotVisOnly val="1"/><c:dispBlanksAs val="gap"/></c:chart></c:chartSpace>""")
        return sb.toString()
    }

    /** Series de un rango como haría Excel: encabezados arriba y categorías en la primera columna si son texto. */
    private fun seriesFromRange(index: Int, r: CellRange): List<SeriesRef> {
        val calc = Calc()
        val sheet = quoteSheet(sheets[index].first)
        fun isText(c: Int, row: Int) = calc.value(index, c, row) is FValue.Str
        fun isEmpty(c: Int, row: Int) = calc.value(index, c, row) is FValue.Empty
        val header = r.rows > 1 && (r.c1..r.c2).any { isText(it, r.r1) } && (r.c1..r.c2).none { calc.value(index, it, r.r1) is FValue.Num && it != r.c1 }
        val dataR1 = if (header) r.r1 + 1 else r.r1
        val cats = r.cols > 1 && ((dataR1..r.r2).any { isText(r.c1, it) } || (header && isEmpty(r.c1, r.r1)))
        val firstSeriesCol = if (cats) r.c1 + 1 else r.c1
        fun ref(c1: Int, r1: Int, c2: Int, r2: Int) = sheet + "!" + CellRange(c1, r1, c2, r2).absRef
        return (firstSeriesCol..r.c2).map { c ->
            SeriesRef(if (header) ref(c, r.r1, c, r.r1) else null, if (cats) ref(r.c1, dataR1, r.c1, r.r2) else null, ref(c, dataR1, c, r.r2))
        }
    }

    /** Parte de dibujo de la hoja (se crea si no existe). */
    private fun drawingPart(index: Int, create: Boolean): String? {
        val sheetPart = sheets[index].second
        val rels = pkg.rels(sheetPart)
        sheetChild(index, "drawing")?.getAttributeNS(Ns.R, "id")?.let { id -> rels.byId(id)?.targetPart?.let { return pkg.resolve(it) ?: it } }
        if (!create) return null
        val name = pkg.uniqueName("xl/drawings/drawing1.xml")
        pkg.putXml(name, Xml.parse("""<xdr:wsDr xmlns:xdr="$XDR_NS" xmlns:a="${Ns.A}"/>""".toByteArray()))
        pkg.registerContentType(name, CT_DRAWING)
        val rid = rels.addToPart(REL_DRAWING, name)
        val d = sheetRoot(index).ownerDocument.createElementNS(SML, "drawing")
        d.setAttributeNS(Ns.R, "r:id", rid)
        placeInSheet(sheetRoot(index), d)
        return name
    }

    /** Inserta un gráfico con los datos de [range]; queda a la derecha de los datos. */
    fun addChart(index: Int, range: CellRange, kind: ChartKind, title: String) {
        val refs = seriesFromRange(index, range)
        if (refs.isEmpty()) throw DocxException("El rango no tiene números para el gráfico")
        val chartName = pkg.uniqueName("xl/charts/chart1.xml")
        pkg.putXml(chartName, Xml.parse(chartXml(kind, title, refs).toByteArray()))
        pkg.registerContentType(chartName, CT_CHART)
        val dPart = drawingPart(index, create = true)!!
        val rid = pkg.rels(dPart).addToPart(REL_CHART, chartName)
        val root = pkg.xml(dPart).documentElement
        val id = (root.descendants(XDR_NS, "cNvPr").mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 1) + 1
        val count = root.descendants(CHART_NS, "chart").size + 1
        val fc = range.c2 + 2; val fr = range.r1 + (count - 1) * 17   // uno debajo de otro
        val anchor = """<xdr:twoCellAnchor xmlns:xdr="$XDR_NS" xmlns:a="${Ns.A}" editAs="oneCell"><xdr:from><xdr:col>$fc</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>$fr</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>""" +
            """<xdr:to><xdr:col>${fc + 8}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>${fr + 16}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>""" +
            """<xdr:graphicFrame macro=""><xdr:nvGraphicFramePr><xdr:cNvPr id="$id" name="Gráfico $count"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr>""" +
            """<xdr:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/></xdr:xfrm><a:graphic><a:graphicData uri="$CHART_NS"><c:chart xmlns:c="$CHART_NS" xmlns:r="${Ns.R}" r:id="$rid"/></a:graphicData></a:graphic>""" +
            """</xdr:graphicFrame><xdr:clientData/></xdr:twoCellAnchor>"""
        root.appendChild(root.ownerDocument.importNode(Xml.parse(anchor.toByteArray()).documentElement, true))
        changed()
    }

    /** Gráficos de la hoja con los valores actuales de sus celdas. */
    fun charts(index: Int): List<ChartInfo> {
        val dPart = drawingPart(index, create = false) ?: return emptyList()
        val root = pkg.xml(dPart).documentElement
        val rels = pkg.rels(dPart)
        val calc = Calc()
        return root.childElements().filter { it.localName == "twoCellAnchor" || it.localName == "oneCellAnchor" }.mapNotNull { a ->
            val rid = a.descendants(CHART_NS, "chart").firstOrNull()?.getAttributeNS(Ns.R, "id") ?: return@mapNotNull null
            val part = rels.byId(rid)?.targetPart?.let { pkg.resolve(it) } ?: return@mapNotNull null
            val from = a.childElements().firstOrNull { it.localName == "from" }
            val col = from?.childElements()?.firstOrNull { it.localName == "col" }?.textContent?.trim()?.toIntOrNull() ?: 0
            val row = from?.childElements()?.firstOrNull { it.localName == "row" }?.textContent?.trim()?.toIntOrNull() ?: 0
            runCatching { readChart(part, calc, col, row) }.getOrNull()
        }
    }

    private fun readChart(part: String, calc: Calc, col: Int, row: Int): ChartInfo {
        val cs = pkg.xml(part).documentElement
        val plot = cs.descendants(CHART_NS, "plotArea").first()
        val group = plot.childElements().first { it.localName.endsWith("Chart") }
        val kind = when (group.localName) {
            "barChart", "bar3DChart" -> if (group.descendants(CHART_NS, "barDir").firstOrNull()?.getAttribute("val") == "bar") ChartKind.BAR else ChartKind.COLUMN
            "lineChart", "line3DChart", "scatterChart", "stockChart" -> ChartKind.LINE
            "pieChart", "pie3DChart", "doughnutChart", "ofPieChart" -> ChartKind.PIE
            else -> ChartKind.AREA
        }
        val sers = group.childElements().filter { it.localName == "ser" }
        fun f(el: Element?, name: String): String? = el?.childElements()?.firstOrNull { it.localName == name }
            ?.descendants(CHART_NS, "f")?.firstOrNull()?.textContent?.trim()
        fun cache(el: Element?, name: String): List<String> = el?.childElements()?.firstOrNull { it.localName == name }
            ?.descendants(CHART_NS, "pt")?.map { it.textContent.trim() }.orEmpty()
        val series = sers.map { s ->
            val nameRef = f(s, "tx")
            val name = nameRef?.let { refTexts(calc, it).firstOrNull() } ?: cache(s, "tx").firstOrNull() ?: ""
            val valRef = f(s, "val")
            val values = valRef?.let { refValues(calc, it).map { v -> (v as? FValue.Num)?.v } } ?: cache(s, "val").map { it.toDoubleOrNull() }
            ChartSeries(name, values)
        }
        val catRef = f(sers.firstOrNull(), "cat")
        val cats = catRef?.let { refTexts(calc, it) } ?: cache(sers.firstOrNull(), "cat")
        val title = cs.descendants(CHART_NS, "title").firstOrNull()?.descendants(Ns.A, "t")?.joinToString("") { it.textContent } ?: ""
        return ChartInfo(part, kind, title, cats, series, col, row)
    }

    /** Cambia el tipo o el título de un gráfico, manteniendo sus datos. */
    fun updateChart(index: Int, part: String, kind: ChartKind, title: String) {
        val cs = pkg.xml(part).documentElement
        val group = cs.descendants(CHART_NS, "plotArea").first().childElements().first { it.localName.endsWith("Chart") }
        fun f(el: Element, name: String): String? = el.childElements().firstOrNull { it.localName == name }
            ?.descendants(CHART_NS, "f")?.firstOrNull()?.textContent?.trim()
        val refs = group.childElements().filter { it.localName == "ser" }.mapNotNull { s ->
            f(s, "val")?.let { SeriesRef(f(s, "tx"), f(s, "cat"), it) }
        }
        if (refs.isEmpty()) return
        pkg.putXml(part, Xml.parse(chartXml(kind, title, refs).toByteArray()))
        changed()
    }

    fun deleteChart(index: Int, part: String) {
        val dPart = drawingPart(index, create = false) ?: return
        val rels = pkg.rels(dPart)
        val rel = rels.all().firstOrNull { pkg.resolve(it.targetPart) == part } ?: return
        val root = pkg.xml(dPart).documentElement
        root.childElements().filter { a -> a.descendants(CHART_NS, "chart").any { it.getAttributeNS(Ns.R, "id") == rel.id } }
            .forEach { root.removeChild(it) }
        rels.remove(rel.id)
        pkg.deletePart(part)
        changed()
    }

    // ------------------------------------------------------------------ formato condicional

    private fun stylesRoot(): Element = pkg.xml(stylesPart ?: throw DocxException("El libro no tiene hoja de estilos")).documentElement

    /** Añade un formato diferencial (relleno y color de letra) y devuelve su índice. */
    private fun addDxf(style: CfStyle): Int {
        val root = stylesRoot()
        val doc = root.ownerDocument
        val order = listOf("numFmts", "fonts", "fills", "borders", "cellStyleXfs", "cellXfs", "cellStyles", "dxfs", "tableStyles", "colors", "extLst")
        val dxfs = root.childElements().firstOrNull { it.localName == "dxfs" } ?: doc.createElementNS(SML, "dxfs").also { e ->
            val next = root.childElements().firstOrNull { order.indexOf(it.localName) > order.indexOf("dxfs") }
            if (next != null) root.insertBefore(e, next) else root.appendChild(e)
        }
        val xml = """<dxf xmlns="$SML"><font><color rgb="FF${style.font}"/></font><fill><patternFill><bgColor rgb="FF${style.fill}"/></patternFill></fill></dxf>"""
        val existing = dxfs.childElements().indexOfFirst { it.getElementsByTagNameNS(SML, "bgColor").item(0)?.let { b -> (b as Element).getAttribute("rgb") == "FF${style.fill}" } == true &&
            it.getElementsByTagNameNS(SML, "color").item(0)?.let { c -> (c as Element).getAttribute("rgb") == "FF${style.font}" } == true }
        if (existing >= 0) return existing
        dxfs.appendChild(doc.importNode(Xml.parse(xml.toByteArray()).documentElement, true))
        dxfs.setAttribute("count", dxfs.childElements().size.toString())
        return dxfs.childElements().size - 1
    }

    private fun cfFormulaValue(v: String): String = v.trim().replace(',', '.').toDoubleOrNull()?.let { numText(it) }
        ?: ("\"" + v.trim().replace("\"", "\"\"") + "\"")

    /** Añade una regla de formato condicional a [range]. */
    fun addConditionalFormat(index: Int, range: CellRange, kind: CfKind, v1: String?, v2: String?, style: CfStyle) {
        val root = sheetRoot(index)
        val priority = (root.descendants(SML, "cfRule").mapNotNull { it.getAttribute("priority").toIntOrNull() }.maxOrNull() ?: 0) + 1
        val first = XlsxBook.columnName(range.c1) + (range.r1 + 1)
        val rule = when (kind) {
            CfKind.GREATER, CfKind.LESS, CfKind.EQUAL -> {
                val op = when (kind) { CfKind.GREATER -> "greaterThan"; CfKind.LESS -> "lessThan"; else -> "equal" }
                """<cfRule type="cellIs" dxfId="${addDxf(style)}" priority="$priority" operator="$op"><formula>${xmlEsc(cfFormulaValue(v1 ?: "0"))}</formula></cfRule>"""
            }
            CfKind.BETWEEN -> """<cfRule type="cellIs" dxfId="${addDxf(style)}" priority="$priority" operator="between"><formula>${xmlEsc(cfFormulaValue(v1 ?: "0"))}</formula><formula>${xmlEsc(cfFormulaValue(v2 ?: "0"))}</formula></cfRule>"""
            CfKind.CONTAINS -> {
                val t = (v1 ?: "").replace("\"", "\"\"")
                """<cfRule type="containsText" dxfId="${addDxf(style)}" priority="$priority" operator="containsText" text="${xmlEsc(v1 ?: "")}"><formula>${xmlEsc("NOT(ISERROR(SEARCH(\"$t\",$first)))")}</formula></cfRule>"""
            }
            CfKind.DUPLICATES -> """<cfRule type="duplicateValues" dxfId="${addDxf(style)}" priority="$priority"/>"""
            CfKind.TOP10 -> """<cfRule type="top10" dxfId="${addDxf(style)}" priority="$priority" rank="10"/>"""
            CfKind.COLOR_SCALE -> """<cfRule type="colorScale" priority="$priority"><colorScale><cfvo type="min"/><cfvo type="percentile" val="50"/><cfvo type="max"/><color rgb="FFF8696B"/><color rgb="FFFFEB84"/><color rgb="FF63BE7B"/></colorScale></cfRule>"""
            CfKind.DATA_BAR -> """<cfRule type="dataBar" priority="$priority"><dataBar><cfvo type="min"/><cfvo type="max"/><color rgb="FF638EC6"/></dataBar></cfRule>"""
        }
        val doc = root.ownerDocument
        val cf = doc.importNode(Xml.parse("""<conditionalFormatting xmlns="$SML" sqref="${range.ref}">$rule</conditionalFormatting>""".toByteArray()).documentElement, true) as Element
        // Junto a los demás formatos condicionales (pueden ser varios seguidos)
        val last = root.childElements().lastOrNull { it.localName == "conditionalFormatting" }
        if (last != null) root.insertBefore(cf, last.nextSibling) else placeInSheet(root, cf)
        changed()
    }

    /** Quita las reglas de formato condicional que tocan [range] (o todas si es null). */
    fun clearConditionalFormats(index: Int, range: CellRange?) {
        val root = sheetRoot(index)
        root.childElements().filter { it.localName == "conditionalFormatting" }.filter { cf ->
            range == null || cf.getAttribute("sqref").split(' ').mapNotNull { CellRange.parse(it) }.any { it.intersects(range) }
        }.forEach { root.removeChild(it) }
        changed()
    }

    fun conditionalFormatCount(index: Int): Int = sheetRoot(index).descendants(SML, "cfRule").size

    private class Look(val fill: String?, val font: String?)

    private fun dxfLooks(): List<Look> = runCatching {
        stylesRoot().childElements().firstOrNull { it.localName == "dxfs" }?.childElements()?.map { d ->
            val fill = d.descendants(SML, "bgColor").firstOrNull()?.getAttribute("rgb")?.takeIf { it.length == 8 }?.substring(2)
                ?: d.descendants(SML, "fgColor").firstOrNull()?.getAttribute("rgb")?.takeIf { it.length == 8 }?.substring(2)
            val font = d.descendants(SML, "color").firstOrNull { (it.parentNode as? Element)?.localName == "font" }?.getAttribute("rgb")
                ?.takeIf { it.length == 8 }?.substring(2)
            Look(fill, font)
        }
    }.getOrNull().orEmpty()

    private fun lerp(a: String, b: String, t: Double): String {
        val x = a.toInt(16); val y = b.toInt(16)
        fun ch(v: Int, s: Int) = (v shr s) and 255
        fun mix(s: Int) = (ch(x, s) + (ch(y, s) - ch(x, s)) * t).toInt().coerceIn(0, 255)
        return "%02X%02X%02X".format(mix(16), mix(8), mix(0))
    }

    private class Extras(val rows: List<SheetRow>, val hidden: Set<Int>, val merges: List<CellRange>, val freeze: Pair<Int, Int>, val filter: CellRange?)

    /** Filas ocultas, celdas combinadas, paneles inmovilizados, filtro y formato condicional aplicado. */
    private fun sheetExtras(index: Int, rows: List<SheetRow>): Extras {
        val root = sheetRoot(index)
        val hidden = root.childElements().firstOrNull { it.localName == "sheetData" }?.childElements()
            ?.filter { it.getAttribute("hidden") == "1" || it.getAttribute("hidden") == "true" }
            ?.mapNotNull { it.getAttribute("r").toIntOrNull()?.minus(1) }?.toSet().orEmpty()
        val merges = root.descendants(SML, "mergeCell").mapNotNull { CellRange.parse(it.getAttribute("ref")) }
        val filter = sheetChild(index, "autoFilter")?.getAttribute("ref")?.let { CellRange.parse(it) }
        val freeze = freeze(index)
        val cfs = root.childElements().filter { it.localName == "conditionalFormatting" }
        if (cfs.isEmpty()) return Extras(rows, hidden, merges, freeze, filter)

        val cells = rows.associate { it.index to HashMap(it.cells) }
        val calc = Calc()
        val looks = dxfLooks()
        data class R(val ranges: List<CellRange>, val rule: Element, val priority: Int)
        val rules = cfs.flatMap { cf ->
            val ranges = cf.getAttribute("sqref").split(' ').mapNotNull { CellRange.parse(it) }
            cf.childElements().filter { it.localName == "cfRule" }.map { R(ranges, it, it.getAttribute("priority").toIntOrNull() ?: 999) }
        }.sortedBy { it.priority }
        val styled = HashSet<Pair<Int, Int>>()
        val lastRow = rows.lastOrNull()?.index ?: 0
        for (rr in rules) {
            val targets = rr.ranges.flatMap { r ->
                (r.r1..minOf(r.r2, lastRow)).flatMap { row -> (r.c1..minOf(r.c2, r.c1 + 200)).map { c -> c to row } }
            }
            val nums = targets.mapNotNull { (c, row) -> numAt(calc, index, c, row) }
            val type = rr.rule.getAttribute("type")
            fun formulas() = rr.rule.childElements().filter { it.localName == "formula" }.map { it.textContent.trim() }
            fun constValue(f: String): FValue = f.toDoubleOrNull()?.let { FValue.Num(it) }
                ?: if (f.startsWith("\"")) FValue.Str(f.removeSurrounding("\"").replace("\"\"", "\"")) else FValue.Empty
            val look = rr.rule.getAttribute("dxfId").toIntOrNull()?.let { looks.getOrNull(it) }
            val counts = if (type == "duplicateValues") targets.map { (c, row) -> textAt(index, calc, c, row) }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount() else emptyMap()
            val top = if (type == "top10") nums.sortedDescending().take(rr.rule.getAttribute("rank").toIntOrNull() ?: 10).lastOrNull() else null
            val lo = nums.minOrNull(); val hi = nums.maxOrNull()
            val sortedNums = nums.sorted()
            for ((c, row) in targets) {
                val cur = cells[row]?.get(c) ?: continue
                val v = calc.value(index, c, row)
                val n = (v as? FValue.Num)?.v
                when (type) {
                    "colorScale" -> {
                        if (n == null || lo == null || hi == null || (c to row) in styled) continue
                        val colors = rr.rule.descendants(SML, "color").map { it.getAttribute("rgb").takeLast(6) }
                        val fill = if (hi == lo) colors.first() else if (colors.size >= 3) {
                            val mid = sortedNums[sortedNums.size / 2]
                            if (n <= mid) lerp(colors[0], colors[1], if (mid == lo) 1.0 else (n - lo) / (mid - lo))
                            else lerp(colors[1], colors[2], if (hi == mid) 1.0 else (n - mid) / (hi - mid))
                        } else lerp(colors[0], colors.getOrElse(1) { colors[0] }, (n - lo) / (hi - lo))
                        cells[row]!![c] = cur.copy(fillHex = fill); styled += c to row
                    }
                    "dataBar" -> {
                        if (n == null || lo == null || hi == null) continue
                        val color = rr.rule.descendants(SML, "color").firstOrNull()?.getAttribute("rgb")?.takeLast(6) ?: "638EC6"
                        val frac = if (hi == lo) 1.0 else 0.1 + 0.9 * (n - minOf(lo, 0.0)) / (hi - minOf(lo, 0.0))
                        cells[row]!![c] = cur.copy(bar = frac.toFloat().coerceIn(0f, 1f), barHex = color)
                    }
                    else -> {
                        if ((c to row) in styled || look == null) continue
                        val match = when (type) {
                            "cellIs" -> {
                                val fs = formulas().map { constValue(it) }
                                val a = fs.getOrNull(0); val b = fs.getOrNull(1)
                                fun cmp(x: FValue?): Int? = when {
                                    n != null && x is FValue.Num -> n.compareTo(x.v)
                                    v is FValue.Str && x is FValue.Str -> v.v.compareTo(x.v, ignoreCase = true)
                                    else -> null
                                }
                                when (rr.rule.getAttribute("operator")) {
                                    "greaterThan" -> (cmp(a) ?: 0) > 0 && cmp(a) != null
                                    "lessThan" -> cmp(a)?.let { it < 0 } == true
                                    "greaterThanOrEqual" -> cmp(a)?.let { it >= 0 } == true
                                    "lessThanOrEqual" -> cmp(a)?.let { it <= 0 } == true
                                    "equal" -> cmp(a) == 0
                                    "notEqual" -> cmp(a)?.let { it != 0 } == true
                                    "between" -> (cmp(a)?.let { it >= 0 } == true) && (cmp(b)?.let { it <= 0 } == true)
                                    else -> false
                                }
                            }
                            "containsText" -> cur.text.contains(rr.rule.getAttribute("text"), ignoreCase = true)
                            "duplicateValues" -> cur.text.isNotEmpty() && (counts[cur.text] ?: 0) > 1
                            "top10" -> n != null && top != null && n >= top
                            else -> false
                        }
                        if (match) { cells[row]!![c] = cur.copy(fillHex = look.fill ?: cur.fillHex, fontHex = look.font); styled += c to row }
                    }
                }
            }
        }
        return Extras(rows.map { SheetRow(it.index, cells[it.index] ?: it.cells) }, hidden, merges, freeze, filter)
    }

    // ------------------------------------------------------------------ filtros

    private fun rowElement(index: Int, row: Int, create: Boolean): Element? {
        val sd = sheetData(index)
        val rows = sd.childElements().filter { it.localName == "row" }
        rows.firstOrNull { it.getAttribute("r").toIntOrNull() == row + 1 }?.let { return it }
        if (!create) return null
        val el = sd.ownerDocument.createElementNS(SML, "row"); el.setAttribute("r", (row + 1).toString())
        val after = rows.firstOrNull { (it.getAttribute("r").toIntOrNull() ?: 0) > row + 1 }
        if (after != null) sd.insertBefore(el, after) else sd.appendChild(el)
        return el
    }

    /** Valores distintos (como en la lista del filtro de Excel) de una columna del rango, sin el encabezado. */
    fun distinctValues(index: Int, range: CellRange, col: Int): List<String> {
        val calc = Calc()
        return (range.r1 + 1..range.r2).map { textAt(index, calc, col, it) }.distinct()
            .sortedWith(compareBy<String> { it.isEmpty() }.thenBy { it.replace(',', '.').toDoubleOrNull() ?: Double.MAX_VALUE }.thenBy { it.lowercase() })
    }

    /** Valores que el filtro deja ver en cada columna (vacío = sin filtro en esa columna). */
    fun filterSelection(index: Int): Map<Int, Set<String>> {
        val af = sheetChild(index, "autoFilter") ?: return emptyMap()
        val r = CellRange.parse(af.getAttribute("ref")) ?: return emptyMap()
        return af.childElements().filter { it.localName == "filterColumn" }.associate { fc ->
            val vals = fc.descendants(SML, "filter").map { it.getAttribute("val") }.toMutableSet()
            if (fc.descendants(SML, "filters").firstOrNull()?.getAttribute("blank") == "1") vals += ""
            (r.c1 + (fc.getAttribute("colId").toIntOrNull() ?: 0)) to vals.toSet()
        }
    }

    /** Filtra la tabla [range] (con encabezado) dejando ver solo [allowed] en la columna [col]. */
    fun applyFilter(index: Int, range: CellRange, col: Int, allowed: Set<String>?) {
        val root = sheetRoot(index)
        val doc = root.ownerDocument
        val old = sheetChild(index, "autoFilter")
        val keep: MutableMap<Int, Set<String>> = if (old != null && CellRange.parse(old.getAttribute("ref")) == range) filterSelection(index).toMutableMap() else mutableMapOf()
        if (allowed == null) keep.remove(col) else keep[col] = allowed
        old?.let { root.removeChild(it) }
        val af = doc.createElementNS(SML, "autoFilter"); af.setAttribute("ref", range.ref)
        for ((c, vals) in keep.toSortedMap()) {
            val fc = doc.createElementNS(SML, "filterColumn"); fc.setAttribute("colId", (c - range.c1).toString())
            val fs = doc.createElementNS(SML, "filters")
            if ("" in vals) fs.setAttribute("blank", "1")
            for (v in vals.filter { it.isNotEmpty() }) fs.appendChild(doc.createElementNS(SML, "filter").also { it.setAttribute("val", v) })
            fc.appendChild(fs); af.appendChild(fc)
        }
        placeInSheet(root, af)
        // Oculta las filas que no cumplen (igual que Excel)
        val calc = Calc()
        for (r in range.r1 + 1..range.r2) {
            val visible = keep.all { (c, vals) -> textAt(index, calc, c, r) in vals }
            val el = rowElement(index, r, create = !visible)
            if (visible) el?.removeAttribute("hidden") else el?.setAttribute("hidden", "1")
        }
        changed()
    }

    /** Quita el filtro y vuelve a mostrar las filas. */
    fun clearFilter(index: Int) {
        val af = sheetChild(index, "autoFilter")
        val r = af?.getAttribute("ref")?.let { CellRange.parse(it) }
        af?.let { sheetRoot(index).removeChild(it) }
        if (r != null) for (row in r.r1..r.r2) rowElement(index, row, false)?.removeAttribute("hidden")
        changed()
    }

    // ------------------------------------------------------------------ validación de datos (listas desplegables)

    /** Lista desplegable en [range] con las opciones [items]. */
    fun setListValidation(index: Int, range: CellRange, items: List<String>) {
        val clean = items.map { it.trim().replace(",", ";") }.filter { it.isNotEmpty() }.distinct()
        removeValidation(index, range)
        if (clean.isEmpty()) return
        val dvs = sheetChildOrNew(index, "dataValidations")
        val xml = """<dataValidation xmlns="$SML" type="list" allowBlank="1" showInputMessage="1" showErrorMessage="1" sqref="${range.ref}"><formula1>${xmlEsc("\"" + clean.joinToString(",") + "\"")}</formula1></dataValidation>"""
        dvs.appendChild(dvs.ownerDocument.importNode(Xml.parse(xml.toByteArray()).documentElement, true))
        dvs.setAttribute("count", dvs.childElements().size.toString())
        changed()
    }

    fun removeValidation(index: Int, range: CellRange) {
        val dvs = sheetChild(index, "dataValidations") ?: return
        dvs.childElements().filter { dv -> dv.getAttribute("sqref").split(' ').mapNotNull { CellRange.parse(it) }.any { it.intersects(range) } }
            .forEach { dvs.removeChild(it) }
        if (dvs.childElements().isEmpty()) dvs.parentNode.removeChild(dvs) else dvs.setAttribute("count", dvs.childElements().size.toString())
        changed()
    }

    /** Opciones de la lista desplegable de una celda (null si no tiene). */
    fun listValidation(index: Int, col: Int, row: Int): List<String>? {
        val dvs = sheetChild(index, "dataValidations") ?: return null
        val dv = dvs.childElements().firstOrNull { d ->
            d.getAttribute("type") == "list" && d.getAttribute("sqref").split(' ').mapNotNull { CellRange.parse(it) }.any { (col to row) in it }
        } ?: return null
        val f = dv.childElements().firstOrNull { it.localName == "formula1" }?.textContent?.trim() ?: return null
        return if (f.startsWith("\"")) f.removeSurrounding("\"").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        else refTexts(Calc(), if (f.contains('!')) f else quoteSheet(sheets[index].first) + "!" + f).filter { it.isNotEmpty() }
    }

    // ------------------------------------------------------------------ inmovilizar paneles

    fun freeze(index: Int): Pair<Int, Int> {
        val pane = sheetChild(index, "sheetViews")?.descendants(SML, "pane")?.firstOrNull { it.getAttribute("state").startsWith("frozen") }
            ?: return 0 to 0
        return (pane.getAttribute("ySplit").toDoubleOrNull()?.toInt() ?: 0) to (pane.getAttribute("xSplit").toDoubleOrNull()?.toInt() ?: 0)
    }

    /** Inmoviliza las primeras [rows] filas y [cols] columnas (0 y 0 = movilizar). */
    fun setFreeze(index: Int, rows: Int, cols: Int) {
        val views = sheetChildOrNew(index, "sheetViews")
        val doc = views.ownerDocument
        val view = views.childElements().firstOrNull { it.localName == "sheetView" } ?: doc.createElementNS(SML, "sheetView").also {
            it.setAttribute("workbookViewId", "0"); views.appendChild(it)
        }
        view.childElements().filter { it.localName == "pane" || it.localName == "selection" }.forEach { view.removeChild(it) }
        if (rows > 0 || cols > 0) {
            val pane = doc.createElementNS(SML, "pane")
            if (cols > 0) pane.setAttribute("xSplit", cols.toString())
            if (rows > 0) pane.setAttribute("ySplit", rows.toString())
            pane.setAttribute("topLeftCell", XlsxBook.columnName(cols) + (rows + 1))
            val active = when { rows > 0 && cols > 0 -> "bottomRight"; rows > 0 -> "bottomLeft"; else -> "topRight" }
            pane.setAttribute("activePane", active)
            pane.setAttribute("state", "frozen")
            view.insertBefore(pane, view.firstChild)
            val sel = doc.createElementNS(SML, "selection"); sel.setAttribute("pane", active)
            view.insertBefore(sel, pane.nextSibling)
        }
        changed()
    }

    // ------------------------------------------------------------------ combinar celdas

    fun merges(index: Int): List<CellRange> = sheetRoot(index).descendants(SML, "mergeCell").mapNotNull { CellRange.parse(it.getAttribute("ref")) }

    /** Combinar y centrar, como el botón de Excel. */
    fun mergeAndCenter(index: Int, range: CellRange) {
        if (range.cols == 1 && range.rows == 1) return
        unmerge(index, range)
        val mc = sheetChildOrNew(index, "mergeCells")
        val m = mc.ownerDocument.createElementNS(SML, "mergeCell"); m.setAttribute("ref", range.ref)
        mc.appendChild(m); mc.setAttribute("count", mc.childElements().size.toString())
        applyFormat(index, range.c1, range.r1, align = "center")
        changed()
    }

    fun unmerge(index: Int, range: CellRange) {
        val mc = sheetChild(index, "mergeCells") ?: return
        mc.childElements().filter { CellRange.parse(it.getAttribute("ref"))?.intersects(range) == true }.forEach { mc.removeChild(it) }
        if (mc.childElements().isEmpty()) mc.parentNode.removeChild(mc) else mc.setAttribute("count", mc.childElements().size.toString())
        changed()
    }

    // ------------------------------------------------------------------ columnas

    fun insertColumn(index: Int, at: Int) = shiftColumns(index, at, +1)
    fun deleteColumn(index: Int, at: Int) = shiftColumns(index, at, -1)

    private fun shiftColumns(index: Int, at: Int, delta: Int) {
        for (i in sheets.indices) expandSharedFormulas(i)
        val sd = sheetData(index)
        for (row in sd.childElements().filter { it.localName == "row" }) {
            val rn = row.getAttribute("r")
            for (c in row.childElements().filter { it.localName == "c" }) {
                val col = columnIndex(c.getAttribute("r"))
                when {
                    delta < 0 && col == at -> row.removeChild(c)
                    col >= at + (if (delta < 0) 1 else 0) -> c.setAttribute("r", columnName(col + delta) + rn)
                }
            }
            row.removeAttribute("spans")
        }
        val target = sheets[index].first
        for (i in sheets.indices) for (row in sheetData(i).childElements()) for (c in row.childElements()) {
            val f = c.childElements().firstOrNull { it.localName == "f" } ?: continue
            f.textContent = FormulaRefs.shiftCols(f.textContent ?: "", at, delta, target, sheets[i].first)
        }
        shiftAreas(index) { FormulaRefs.shiftCols(it, at, delta, target, target) }
        shiftChartRefs { f, chartSheet -> FormulaRefs.shiftCols(f, at, delta, target, chartSheet) }
        // Anchos de columna
        sheetChild(index, "cols")?.childElements()?.forEach { col ->
            val mn = col.getAttribute("min").toIntOrNull() ?: return@forEach; val mx = col.getAttribute("max").toIntOrNull() ?: mn
            fun sh(v: Int) = if (v - 1 >= at + (if (delta < 0) 1 else 0)) v + delta else v
            col.setAttribute("min", sh(mn).coerceAtLeast(1).toString()); col.setAttribute("max", sh(mx).coerceAtLeast(1).toString())
        }
        sheetRoot(index).descendants(SML, "dimension").forEach { it.parentNode.removeChild(it) }
        afterEdit()
    }

    /** Las referencias de los gráficos de todas las hojas siguen a sus datos al insertar o eliminar filas/columnas. */
    private fun shiftChartRefs(fix: (String, String) -> String) {
        for (i in sheets.indices) {
            val dPart = runCatching { drawingPart(i, create = false) }.getOrNull() ?: continue
            for (rel in pkg.rels(dPart).all().filter { it.type == REL_CHART }) {
                val part = pkg.resolve(rel.targetPart) ?: continue
                for (f in pkg.xml(part).documentElement.descendants(CHART_NS, "f")) f.textContent = fix(f.textContent.trim(), sheets[i].first)
            }
        }
    }

    /** Ajusta rangos de combinadas, formato condicional, validaciones y filtro tras mover filas/columnas. */
    private fun shiftAreas(index: Int, fix: (String) -> String) {
        val root = sheetRoot(index)
        for (e in root.descendants(SML, "mergeCell") + root.descendants(SML, "hyperlink")) {
            e.getAttribute("ref").takeIf { it.isNotEmpty() }?.let { e.setAttribute("ref", fix(it)) }
        }
        root.descendants(SML, "mergeCell").filter { "#REF!" in it.getAttribute("ref") }.forEach { it.parentNode.removeChild(it) }
        for (e in root.childElements().filter { it.localName == "conditionalFormatting" } + root.descendants(SML, "dataValidation")) {
            val parts = e.getAttribute("sqref").split(' ').map { fix(it) }.filter { "#REF!" !in it }
            if (parts.isEmpty()) e.parentNode.removeChild(e) else e.setAttribute("sqref", parts.joinToString(" "))
        }
        sheetChild(index, "autoFilter")?.let { af ->
            val r = fix(af.getAttribute("ref"))
            if ("#REF!" in r) af.parentNode.removeChild(af) else af.setAttribute("ref", r)
        }
    }

    /** Ancho de una columna en caracteres, como en Excel. */
    fun setColumnWidth(index: Int, col: Int, width: Float) {
        val cols = sheetChild(index, "cols") ?: run {
            val e = sheetRoot(index).ownerDocument.createElementNS(SML, "cols"); placeInSheet(sheetRoot(index), e)
        }
        val doc = cols.ownerDocument
        val n = col + 1
        // Parte los grupos que incluyen la columna para dejarla sola
        for (c in cols.childElements().toList()) {
            val mn = c.getAttribute("min").toIntOrNull() ?: continue; val mx = c.getAttribute("max").toIntOrNull() ?: mn
            if (n !in mn..mx) continue
            if (mn < n) { val a = c.cloneNode(true) as Element; a.setAttribute("max", (n - 1).toString()); cols.insertBefore(a, c) }
            if (mx > n) { val b = c.cloneNode(true) as Element; b.setAttribute("min", (n + 1).toString()); cols.insertBefore(b, c.nextSibling) }
            cols.removeChild(c)
        }
        val e = doc.createElementNS(SML, "col")
        e.setAttribute("min", n.toString()); e.setAttribute("max", n.toString())
        e.setAttribute("width", "%.2f".format(java.util.Locale.ROOT, width.coerceIn(1f, 255f))); e.setAttribute("customWidth", "1")
        val after = cols.childElements().firstOrNull { (it.getAttribute("min").toIntOrNull() ?: 0) > n }
        if (after != null) cols.insertBefore(e, after) else cols.appendChild(e)
        changed()
    }

    // ------------------------------------------------------------------ buscar y reemplazar

    /** Celdas cuyo texto contiene [text] (sin distinguir mayúsculas). */
    fun find(index: Int, text: String): List<Pair<Int, Int>> {
        if (text.isEmpty()) return emptyList()
        val calc = Calc()
        return raw(index).keys.map { (it and 0xFFFF).toInt() to (it shr 16).toInt() }
            .filter { (c, r) -> textAt(index, calc, c, r).contains(text, ignoreCase = true) }
            .sortedWith(compareBy({ it.second }, { it.first }))
    }

    /** Reemplaza en las celdas con texto o número (no en fórmulas). Devuelve cuántas cambió. */
    fun replaceAll(index: Int, find: String, replacement: String): Int {
        if (find.isEmpty()) return 0
        val map = raw(index)
        var n = 0
        for ((k, rc) in map.entries.toList()) {
            if (rc.formula != null) continue
            val c = (k and 0xFFFF).toInt(); val r = (k shr 16).toInt()
            val text = cellInput(index, c, r)
            if (!text.contains(find, ignoreCase = true)) continue
            setCell(index, c, r, text.replace(find, replacement, ignoreCase = true))
            n++
        }
        return n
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

    /** Ajusta columnas tras insertar (delta=+1) o eliminar (delta=-1) la columna [at] (desde 0) de [targetSheet]. */
    fun shiftCols(formula: String, at: Int, delta: Int, targetSheet: String, formulaSheet: String): String = mapOutsideQuotes(formula) { part ->
        REF.replace(part) { m ->
            val (sheetRaw, dc, colS, dr, rowS) = m.destructured
            val sheet = if (sheetRaw.isEmpty()) formulaSheet else sheetRaw.dropLast(1).removeSurrounding("'").replace("''", "'")
            if (!sheet.equals(targetSheet, ignoreCase = true)) return@replace m.value
            val col = XlsxBook.columnIndex(colS)
            val inRange = part.getOrNull(m.range.first - 1) == ':' || part.getOrNull(m.range.last + 1) == ':'
            val isEnd = part.getOrNull(m.range.first - 1) == ':'
            val newCol = when {
                delta > 0 -> if (col >= at) col + 1 else col
                col < at -> col
                col > at -> col - 1
                inRange -> if (isEnd) col - 1 else col
                else -> return@replace "#REF!"
            }
            sheetRaw + dc + XlsxBook.columnName(newCol) + dr + rowS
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
