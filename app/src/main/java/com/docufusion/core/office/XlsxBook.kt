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
    val hiddenCols: Set<Int> = emptySet(),
    /** Alto de las filas con alto propio, en puntos. */
    val rowHeights: Map<Int, Float> = emptyMap(),
    /** Hipervínculos (columna, fila) -> dirección. */
    val links: Map<Pair<Int, Int>, String> = emptyMap(),
    val protected: Boolean = false,
    /** Notas (comentarios) por celda. */
    val notes: Map<Pair<Int, Int>, String> = emptyMap(),
    /** Minigráficos dentro de las celdas. */
    val sparks: Map<Pair<Int, Int>, Spark> = emptyMap(),
)

enum class SparkKind(val label: String, val xml: String) { LINE("Línea", "line"), COLUMN("Columnas", "column"), WIN_LOSS("Ganancia o pérdida", "stacked") }
/** Minigráfico de una celda con sus valores actuales. */
data class Spark(val kind: SparkKind, val values: List<Double?>, val colorHex: String = "376092")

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
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    /** Tamaño de letra en puntos (null = 11). */
    val sizePt: Float? = null,
    /** Alineación horizontal: left, center, right (null = general). */
    val align: String? = null,
    val wrap: Boolean = false,
    /** Bordes: 1 izquierda, 2 arriba, 4 derecha, 8 abajo. */
    val borders: Int = 0,
    /** Alineación vertical: top, center (null = abajo). */
    val vAlign: String? = null,
    val indent: Int = 0,
    val formatCode: String? = null,
)

/** Bordes de la cinta de opciones. */
enum class BorderKind(val label: String) { ALL("Todos los bordes"), OUTSIDE("Bordes externos"), THICK("Borde externo grueso"), BOTTOM("Borde inferior"),
    TOP("Borde superior"), TOTAL("Borde de total (superior y doble inferior)"), NONE("Sin bordes") }

/** Qué borrar (Inicio > Borrar). */
enum class ClearKind(val label: String) { CONTENTS("Borrar contenido"), FORMATS("Borrar formatos"), ALL("Borrar todo") }

/** Cambios de formato para un rango; lo que es null no se toca. */
data class CellFormat(
    val bold: Boolean? = null, val italic: Boolean? = null, val underline: Boolean? = null, val strike: Boolean? = null,
    /** RRGGBB; "" = automático. */
    val fontColor: String? = null, val fontSize: Float? = null,
    /** RRGGBB; "" = sin relleno. */
    val fill: String? = null,
    val numberFormat: NumberFormatKind? = null,
    /** left, center, right; "" = general. */
    val align: String? = null,
    val wrap: Boolean? = null,
    val borders: BorderKind? = null,
    /** top, center; "" = abajo. */
    val vAlign: String? = null,
    /** Suma o resta niveles de sangría. */
    val indent: Int? = null,
    /** Formato de número propio, con el código de Excel ("#,##0.0 \"kg\""). */
    val customFormat: String? = null,
    /** +1 o -1 decimales. */
    val decimals: Int? = null,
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
    LONG_DATE("Fecha larga", "[\$-80A]dddd, d \"de\" mmmm \"de\" yyyy", null),
    TIME("Hora", "hh:mm", null),
    DATE_TIME("Fecha y hora", "dd/mm/yyyy hh:mm", null),
    ACCOUNTING("Contabilidad (€)", "_-* #,##0.00 \"€\"_-;-* #,##0.00 \"€\"_-;_-* \"-\"?? \"€\"_-;_-@_-", null),
    SCIENTIFIC("Científico", "0.00E+00", 11),
    FRACTION("Fracción", "# ?/?", 12),
    TEXT("Texto", "@", 49),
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

class XlsxBook private constructor(internal val pkg: OoxmlPackage) : Closeable {
    internal val main = pkg.mainDocumentPart()
    var sheets: List<Pair<String, String>>  // nombre, parte
        private set
    private var shared: List<String>
    private var styles: List<CellStyle>
    private val stylesPart: String?
    private val date1904: Boolean

    private class CellStyle(val numFmt: Int, val formatCode: String?, val bold: Boolean, val fill: String?, val centered: Boolean = false,
                            val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false,
                            val fontColor: String? = null, val sizePt: Float? = null, val align: String? = null,
                            val wrap: Boolean = false, val borders: Int = 0, val vAlign: String? = null, val indent: Int = 0)
    internal class RawCell(val type: String, val value: String?, val formula: String?, val style: Int)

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

        internal fun key(col: Int, row: Int) = (row.toLong() shl 16) or col.toLong()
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
        shared = readShared()
        stylesPart = rels.all().firstOrNull { it.type.endsWith("/styles") }?.let { pkg.resolve(it.targetPart) }
        styles = readStyles()
    }

    private fun readShared(): List<String> =
        pkg.rels(main).all().firstOrNull { it.type.endsWith("/sharedStrings") }?.let { pkg.resolve(it.targetPart) }?.let { part ->
            pkg.xml(part).documentElement.childElements().filter { it.localName == "si" }.map { si ->
                si.descendants(SML, "t").filter { (it.parentNode as? Element)?.localName != "rPh" }
                    .joinToString("") { it.textContent ?: "" }
            }
        } ?: emptyList()

    private fun readStyles(): List<CellStyle> {
        val part = stylesPart ?: return emptyList()
        val root = pkg.xml(part).documentElement
        val fmts = root.descendants(SML, "numFmt").associate { it.getAttribute("numFmtId").toIntOrNull() to it.getAttribute("formatCode") }
        fun flag(f: Element, n: String) = f.childElements().any { it.localName == n && it.getAttribute("val") != "0" && it.getAttribute("val") != "false" && it.getAttribute("val") != "none" }
        class F(val b: Boolean, val i: Boolean, val u: Boolean, val s: Boolean, val color: String?, val sz: Float?)
        val fontList = root.childElements().firstOrNull { it.localName == "fonts" }?.childElements()?.map { f ->
            F(flag(f, "b"), flag(f, "i"), flag(f, "u"), flag(f, "strike"),
                f.childElements().firstOrNull { it.localName == "color" }?.getAttribute("rgb")?.takeIf { it.length == 8 }?.substring(2)?.takeIf { it != "000000" },
                f.childElements().firstOrNull { it.localName == "sz" }?.getAttribute("val")?.toFloatOrNull())
        }.orEmpty()
        val fonts = fontList.map { it.b }
        val borderList = root.childElements().firstOrNull { it.localName == "borders" }?.childElements()?.map { b ->
            var m = 0
            for ((n, bit) in listOf("left" to 1, "top" to 2, "right" to 4, "bottom" to 8)) {
                val e = b.childElements().firstOrNull { it.localName == n }
                if (e != null && e.getAttribute("style").isNotEmpty() && e.getAttribute("style") != "none") m = m or bit
            }
            m
        }.orEmpty()
        val fills = root.childElements().firstOrNull { it.localName == "fills" }?.childElements()?.map { f ->
            f.descendants(SML, "fgColor").firstOrNull()?.getAttribute("rgb")?.takeIf { it.length == 8 }?.substring(2)
        }.orEmpty()
        val xfs = root.childElements().firstOrNull { it.localName == "cellXfs" }?.childElements().orEmpty()
        return xfs.map { xf ->
            val id = xf.getAttribute("numFmtId").toIntOrNull() ?: 0
            val font = fontList.getOrNull(xf.getAttribute("fontId").toIntOrNull() ?: 0)
            val al = xf.childElements().firstOrNull { it.localName == "alignment" }
            CellStyle(id, fmts[id] ?: BUILTIN_CODES[id], fonts.getOrNull(xf.getAttribute("fontId").toIntOrNull() ?: 0) ?: false,
                fills.getOrNull(xf.getAttribute("fillId").toIntOrNull() ?: 0),
                al?.getAttribute("horizontal") == "center",
                font?.i == true, font?.u == true, font?.s == true, font?.color, font?.sz,
                al?.getAttribute("horizontal")?.takeIf { it in setOf("left", "center", "right") },
                al?.getAttribute("wrapText").let { it == "1" || it == "true" },
                borderList.getOrNull(xf.getAttribute("borderId").toIntOrNull() ?: 0) ?: 0,
                al?.getAttribute("vertical")?.takeIf { it == "top" || it == "center" }, al?.getAttribute("indent")?.toIntOrNull() ?: 0)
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
    internal fun raw(index: Int): Map<Long, RawCell> = rawCache.getOrPut(index) {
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

    internal fun invalidate() { rawCache.clear(); sizeCache.clear(); filteredCache.clear(); namesCache = null }

    internal fun sheetIndexByName(name: String?): Int? =
        if (name == null) null else sheets.indexOfFirst { it.first.equals(name, ignoreCase = true) }.takeIf { it >= 0 }

    internal fun constant(c: RawCell): FValue {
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
    /** [override]: valor supuesto para una celda (buscar objetivo). */
    internal inner class Calc(private val override: Pair<Pair<Int, Long>, FValue>? = null) {
        private val memo = HashMap<Pair<Int, Long>, FValue>()
        private val visiting = HashSet<Pair<Int, Long>>()
        private val ranges = HashMap<List<Any?>, FValue.Range>()

        fun value(sheet: Int, col: Int, row: Int): FValue {
            val id = sheet to key(col, row)
            memo[id]?.let { return it }
            if (override?.first == id) return override.second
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
        }, date1904, { definedNames()[it.uppercase()] }, { name -> usedSize(if (name == null) sheet else sheetIndexByName(name) ?: sheet) },
            subtotalSkips = { name, col, row ->
                val s = if (name == null) sheet else sheetIndexByName(name) ?: sheet
                row in filteredRows(s) || raw(s)[key(col, row)]?.formula?.contains("SUBTOTAL(") == true
            },
            // Solo se guardan los rangos sin fórmulas a medio calcular
            rangeCache = { name, c1, r1, c2, r2, make ->
                val k = listOf<Any?>(name ?: sheet, c1, r1, c2, r2)
                ranges[k] ?: make().also { if (visiting.size <= 1) ranges[k] = it }
            })
    }

    private val filteredCache = HashMap<Int, Set<Int>>()
    /** Filas que esconde el filtro de la hoja. */
    private fun filteredRows(index: Int): Set<Int> = filteredCache.getOrPut(index) {
        val af = sheetChild(index, "autoFilter")?.takeIf { it.childElements().isNotEmpty() } ?: return@getOrPut emptySet()
        val r = CellRange.parse(af.getAttribute("ref")) ?: return@getOrPut emptySet()
        sheetData(index).childElements().filter { it.getAttribute("hidden") == "1" }.mapNotNull { it.getAttribute("r").toIntOrNull()?.minus(1) }.filter { it in r.r1..r.r2 }.toSet()
    }

    /** ¿La celda tiene formato de fecha u hora? */
    internal fun isDateCell(index: Int, col: Int, row: Int): Boolean = styles.getOrNull(raw(index)[key(col, row)]?.style ?: 0)?.let { isDateFormat(it) } == true

    private var namesCache: Map<String, String>? = null
    /** Nombres definidos en el libro (en mayúsculas) y lo que significan. */
    internal fun definedNames(): Map<String, String> = namesCache ?: pkg.xml(main).documentElement.descendants(SML, "definedName")
        .filter { !it.getAttribute("name").startsWith("_xlnm") }
        .associate { it.getAttribute("name").uppercase() to it.textContent.trim() }.also { namesCache = it }

    private val sizeCache = HashMap<Int, Pair<Int, Int>>()
    /** Columnas y filas usadas de una hoja (para referencias de columna entera como A:A). */
    internal fun usedSize(index: Int): Pair<Int, Int> = sizeCache.getOrPut(index) {
        val keys = raw(index).keys
        (keys.maxOfOrNull { (it and 0xFFFF).toInt() } ?: 0) + 1 to (keys.maxOfOrNull { (it shr 16).toInt() } ?: 0) + 1
    }

    // ------------------------------------------------------------------ deshacer

    val history = com.docufusion.core.docx.History(pkg)
    fun undo(): Boolean = history.undo().also { if (it) reload() }
    fun redo(): Boolean = history.redo().also { if (it) reload() }
    /** Vuelve a leer todo del paquete (tras deshacer). */
    fun reload() {
        invalidate(); shared = readShared(); styles = readStyles(); refreshSheets(); modified = true
    }

    // ------------------------------------------------------------------ lectura para mostrar

    fun readSheet(index: Int, maxRows: Int = 3000): SheetData {
        val (name, part) = sheets[index]
        val widths = HashMap<Int, Float>()
        val hiddenCols = HashSet<Int>()
        // Anchos de columna (<cols> va antes de <sheetData>, así que paramos ahí)
        runCatching {
            saxParse(part, object : DefaultHandler() {
                override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                    when (local) {
                        "col" -> {
                            val min = a.getValue("min")?.toIntOrNull() ?: return
                            val max = a.getValue("max")?.toIntOrNull() ?: min
                            if (a.getValue("hidden") == "1" || a.getValue("hidden") == "true") for (c in min..minOf(max, min + 500)) hiddenCols += c - 1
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
                if (txt.isNotEmpty() || st?.fill != null || st?.bold == true || (st?.borders ?: 0) != 0) {
                    cells[col] = Cell(txt, st?.bold == true, st?.fill, numeric, rc.formula != null, v is FValue.Err, st?.fontColor,
                        centered = st?.centered == true, italic = st?.italic == true, underline = st?.underline == true, strike = st?.strike == true,
                        sizePt = st?.sizePt, align = st?.align, wrap = st?.wrap == true, borders = st?.borders ?: 0, vAlign = st?.vAlign, indent = st?.indent ?: 0)
                    if (col + 1 > maxCol) maxCol = col + 1
                }
            }
            if (cells.isEmpty()) null else SheetRow(r, cells)
        }
        val extras = runCatching { sheetExtras(index, rows) }.getOrNull()
        return SheetData(name, extras?.rows ?: rows, maxOf(maxCol, 1), truncated, widths,
            extras?.hidden.orEmpty(), extras?.merges.orEmpty(), extras?.freeze?.first ?: 0, extras?.freeze?.second ?: 0,
            extras?.filter, runCatching { charts(index) }.getOrDefault(emptyList()), hiddenCols,
            runCatching { rowHeights(index) }.getOrDefault(emptyMap()), runCatching { links(index) }.getOrDefault(emptyMap()),
            runCatching { isProtected(index) }.getOrDefault(false), runCatching { notes(index) }.getOrDefault(emptyMap()),
            runCatching { sparklines(index) }.getOrDefault(emptyMap()))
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
        val sections = code.split(';')
        val negSection = d < 0 && sections.size > 1 && sections[1].isNotBlank()
        val section = when { negSection -> sections[1]; d == 0.0 && sections.size > 2 && sections[2].isNotBlank() -> sections[2]; else -> sections[0] }
        val value = if (negSection) -d else d
        // Quita condiciones y colores; "[$€-40A]" deja solo el símbolo de la moneda. "_x" es un hueco y "*x" un relleno
        val clean = section.replace(Regex("""\[\$([^-\]]*)(-[^\]]*)?]""")) { "\"" + it.groupValues[1] + "\"" }.replace(Regex("""\[[^]]*]"""), "")
            .replace(Regex("""[_*]."""), "").replace(Regex("""\\(.)""")) { "\"" + it.groupValues[1] + "\"" }
        val masked = maskQuotes(clean)
        val percent = masked.contains('%')
        if (masked.contains('E') && masked.contains("0")) return "%.2E".format(Locale.ROOT, d).replace('.', OfficeLocale.decimal)
        fun literal(t: String) = t.replace("\"", "")
        Regex("""([#0?]+\s+)?[#0?]+/[#0-9?]+""").find(masked)?.let { m ->
            return literal(clean.substring(0, m.range.first)).trimStart() + fraction(value, m.value.substringAfter('/').length) + literal(clean.substring(m.range.last + 1)).trimEnd()
        }
        // Texto fijo antes y después del número ("$", " €", " kg"…)
        val m = Regex("""[#0?][#0?.,]*""").find(masked)
            ?: return literal(clean).ifEmpty { trimNumber(d) }.let { if (it == "General") trimNumber(d) else it }
        val num = clean.substring(m.range)
        val prefix = literal(clean.substring(0, m.range.first)).trimStart(); val suffix = literal(clean.substring(m.range.last + 1)).trimEnd()
        val decimals = Regex("""\.([0#?]+)""").find(num)?.groupValues?.get(1)?.length ?: 0
        val intPart = num.substringBefore('.')
        val grouping = intPart.trimEnd(',').contains(',')
        val thousands = intPart.length - intPart.trimEnd(',').length      // "0," = en miles
        val zeros = intPart.count { it == '0' }
        val fixed = Regex("""\.(0*)""").find(num)?.groupValues?.get(1)?.length ?: 0
        val pattern = (if (grouping) "#,##0" else "0".repeat(zeros.coerceAtLeast(1))) +
            (if (decimals > 0) "." + "0".repeat(fixed) + "#".repeat(decimals - fixed) else "")
        var shown = if (percent) value * 100 else value
        repeat(thousands) { shown /= 1000 }
        // Redondeo sobre lo que se ve (15 cifras), como Excel: 2,675 -> 2,68
        val body = DecimalFormat(pattern, OfficeLocale.symbols()).apply { roundingMode = java.math.RoundingMode.HALF_UP }
            .format(java.math.BigDecimal(shown).round(java.math.MathContext(15)))
        val neg = body.startsWith("-") && body.any { it in '1'..'9' }
        return (if (neg) "-" else "") + prefix + body.removePrefix("-") + suffix
    }

    /** Tapa lo que va entre comillas para no confundirlo con el patrón del número. */
    private fun maskQuotes(t: String): String { var q = false; return buildString { for (ch in t) { if (ch == '"') q = !q; append(if (q || ch == '"') '~' else ch) } } }

    /** 2,5 -> "2 1/2". */
    private fun fraction(d: Double, digits: Int): String {
        val whole = floor(abs(d)).toLong(); val rest = abs(d) - whole
        val maxDen = when { digits <= 1 -> 9; digits == 2 -> 99; else -> 999 }
        var best = 0 to 1; var err = rest
        for (den in 1..maxDen) { val n = Math.round(rest * den).toInt(); val e = abs(rest - n.toDouble() / den); if (e < err - 1e-9) { err = e; best = n to den } }
        val sign = if (d < 0) "-" else ""
        return when {
            best.first == 0 -> "$sign$whole"
            best.first == best.second -> "$sign${whole + 1}"
            whole == 0L -> "$sign${best.first}/${best.second}"
            else -> "$sign$whole ${best.first}/${best.second}"
        }
    }

    private fun isDateFormat(st: CellStyle): Boolean {
        if (st.numFmt in BUILTIN_DATE_FORMATS) return true
        val code = st.formatCode?.lowercase()?.replace(Regex("\"[^\"]*\"|\\[[^]]*]"), "") ?: return false
        return (code.contains('d') || code.contains('y') || code.contains("h:") || code.contains("mm")) && !code.contains('0') && !code.contains('#')
    }

    /** Fecha con el formato de la celda; [st] null = como se escribe al editar (25/12/2026 8:30). */
    private fun formatDate(serial: Double, st: CellStyle?): String {
        val base = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
        val dt = base.plusSeconds(Math.round(serial * 86400))
        val code = st?.formatCode?.takeIf { it.isNotBlank() }
        if (code != null) runCatching { return datePattern(code, serial, dt) }
        val hasTime = abs(serial % 1.0) > 1e-9 || (st?.numFmt ?: 0) in 18..22
        return when {
            serial >= 1.0 && hasTime -> dt.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
            serial >= 1.0 -> LocalDate.from(dt).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
            else -> dt.format(DateTimeFormatter.ofPattern(if (dt.second != 0) "HH:mm:ss" else "HH:mm"))
        }
    }

    /** Aplica un código de fecha de Excel ("d mmm yyyy", "dddd, d \"de\" mmmm", "hh:mm AM/PM", "[h]:mm"). */
    private fun datePattern(code: String, serial: Double, dt: LocalDateTime): String {
        val c = code.split(';').first().replace(Regex("""\[\$[^\]]*]"""), "")
        val es = Locale("es", "MX")
        val ampm = Regex("am/pm|a/p", RegexOption.IGNORE_CASE).containsMatchIn(c)
        val out = StringBuilder(); var i = 0; var afterHour = false
        fun p(x: String) = dt.format(DateTimeFormatter.ofPattern(x, es))
        while (i < c.length) {
            val ch = c[i]
            if (ch == '"') { val e = c.indexOf('"', i + 1).let { if (it < 0) c.length else it }; out.append(c, i + 1, e); i = e + 1; continue }
            if (ch == '\\') { if (i + 1 < c.length) out.append(c[i + 1]); i += 2; continue }
            if (ch == '_' || ch == '*') { i += 2; continue }
            if (ch == '[') {
                val e = c.indexOf(']', i); if (e < 0) { i++; continue }
                val w = c.substring(i + 1, e).lowercase()
                if (w.isNotEmpty() && w.all { it == 'h' }) { out.append(floor(serial * 24 + 1e-9).toLong()); afterHour = true }
                else if (w.isNotEmpty() && w.all { it == 'm' }) out.append(floor(serial * 1440 + 1e-9).toLong())
                i = e + 1; continue
            }
            val low = c.substring(i).lowercase()
            if (low.startsWith("am/pm")) { out.append(if (dt.hour < 12) "a. m." else "p. m."); i += 5; continue }
            if (low.startsWith("a/p")) { out.append(if (dt.hour < 12) "a" else "p"); i += 3; continue }
            val k = ch.lowercaseChar()
            if (k !in "dmyhs") { out.append(ch); i++; continue }
            var j = i; while (j < c.length && c[j].lowercaseChar() == k) j++
            val n = j - i
            // "m" son minutos detrás de la hora o delante de los segundos
            val minute = k == 'm' && n <= 2 && (afterHour || Regex("""^[^a-z]*s""").containsMatchIn(c.substring(j).lowercase()))
            out.append(when {
                k == 'y' -> if (n <= 2) p("yy") else p("yyyy")
                k == 'd' -> when (n) { 1 -> p("d"); 2 -> p("dd"); 3 -> p("EEE").trimEnd('.'); else -> p("EEEE") }
                minute -> if (n == 1) p("m") else p("mm")
                k == 'm' -> when (n) { 1 -> p("M"); 2 -> p("MM"); 3 -> p("MMM").trimEnd('.'); 5 -> p("MMMM").take(1).uppercase(); else -> p("MMMM") }
                k == 'h' -> { val h = if (ampm) (dt.hour + 11) % 12 + 1 else dt.hour; if (n == 1) "$h" else "%02d".format(h) }
                else -> if (n == 1) p("s") else p("ss")
            })
            afterHour = k == 'h'
            i = j
        }
        return out.toString()
    }

    internal fun trimNumber(d: Double): String {
        if (abs(d) < 1e15 && d == floor(d)) return d.toLong().toString()
        val s = "%.10g".format(Locale.ROOT, d).let { if ('e' in it) it else it.trimEnd('0').trimEnd('.') }
        return if ("e" in s) s else s.replace('.', OfficeLocale.decimal)
    }

    // ------------------------------------------------------------------ edición de celdas

    var modified = false; private set

    internal fun sheetRoot(index: Int): Element = pkg.xml(sheets[index].second).documentElement
    internal fun sheetData(index: Int): Element =
        sheetRoot(index).childElements().firstOrNull { it.localName == "sheetData" } ?: throw DocxException("Hoja sin datos")

    internal fun findCell(index: Int, col: Int, row: Int): Element? {
        val ref = columnName(col) + (row + 1)
        val r = rowOf(sheetData(index), row + 1) ?: return null
        return r.childElements().firstOrNull { it.localName == "c" && it.getAttribute("r") == ref }
    }

    /** Lo que el usuario escribió en la celda (fórmulas en español, como en Excel en español). */
    fun cellInput(index: Int, col: Int, row: Int): String {
        val rc = raw(index)[key(col, row)] ?: return ""
        rc.formula?.let { return FormulaCatalog.toUser(it) }
        return when (val v = constant(rc)) {
            is FValue.Num -> styles.getOrNull(rc.style)?.takeIf { isDateFormat(it) && v.v >= 0 }?.let { formatDate(v.v, null) } ?: trimNumber(v.v)
            is FValue.Str -> v.v
            is FValue.Bool -> if (v.v) "VERDADERO" else "FALSO"
            is FValue.Err -> v.code
            else -> ""
        }
    }

    // Índice de filas por número, para no recorrer la hoja entera en cada celda
    private var rowsOf: Element? = null
    private val rowsByNum = HashMap<Int, Element>()
    private fun rowOf(sd: Element, num: Int): Element? {
        fun valid(e: Element?) = e != null && e.parentNode === sd && e.getAttribute("r") == num.toString()
        if (rowsOf === sd) {
            rowsByNum[num]?.let { if (valid(it)) return it }
            // Más allá de la última fila: no existe
            if (num > ((sd.lastChild as? Element)?.getAttribute("r")?.toIntOrNull() ?: Int.MAX_VALUE)) return null
        }
        rowsOf = sd; rowsByNum.clear()
        for (e in sd.childElements()) if (e.localName == "row") e.getAttribute("r").toIntOrNull()?.let { rowsByNum.putIfAbsent(it, e) }
        return rowsByNum[num]
    }
    private fun rowOrNew(sd: Element, num: Int): Element = rowOf(sd, num) ?: sd.ownerDocument.createElementNS(SML, "row").also { e ->
        e.setAttribute("r", num.toString())
        val last = (sd.lastChild as? Element)?.getAttribute("r")?.toIntOrNull()
        val next = if (last != null && last < num) null else sd.childElements().firstOrNull { (it.getAttribute("r").toIntOrNull() ?: 0) > num }
        if (next != null) sd.insertBefore(e, next) else sd.appendChild(e)
        rowsByNum[num] = e
    }

    /** Crea (si falta) la fila y la celda, respetando el orden del archivo. */
    internal fun ensureCell(index: Int, col: Int, row: Int): Pair<Element, Element> {
        val sd = sheetData(index)
        val doc = sd.ownerDocument
        val rowNum = row + 1
        val r = rowOrNew(sd, rowNum)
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
        writeInput(index, col, row, input)
        afterEdit()
        widenFor(index, col, row)
    }

    /** Como Excel: si un número o una fecha no cabe, la columna se ensancha (en vez de mostrar ####). */
    private fun widenFor(index: Int, col: Int, row: Int) {
        val (text, numeric) = raw(index)[key(col, row)]?.let { display(Calc().value(index, col, row), styles.getOrNull(it.style)) } ?: return
        if (!numeric || text.length < 9) return
        val cur = sheetChild(index, "cols")?.childElements()?.firstOrNull { (col + 1) in (it.getAttribute("min").toIntOrNull() ?: 0)..(it.getAttribute("max").toIntOrNull() ?: 0) }
            ?.getAttribute("width")?.toFloatOrNull() ?: 9.1f
        if (text.length + 1.5f > cur) setColumnWidth(index, col, text.length + 2f)
    }

    /** Escribe sin recalcular (para cambios de muchas celdas a la vez). */
    internal fun writeInput(index: Int, col: Int, row: Int, input: String) {
        val existing = findCell(index, col, row)
        if (existing == null && input.isEmpty()) return
        val f0 = existing?.childElements()?.firstOrNull { it.localName == "f" }
        if (f0 != null && f0.getAttribute("t") == "shared" && f0.hasAttribute("ref")) expandSharedFormulas(index)
        val (r, c) = ensureCell(index, col, row)
        val doc = c.ownerDocument
        c.childElements().filter { it.localName in setOf("f", "v", "is") }.forEach { c.removeChild(it) }
        c.removeAttribute("t")
        val trimmed = input.trim()
        val number = OfficeLocale.parse(trimmed)
        val isText = styles.getOrNull(c.getAttribute("s").toIntOrNull() ?: 0)?.formatCode == "@"
        fun put(v: Double) { c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = numText(v) }) }
        fun putText(t0: String) {
            c.setAttribute("t", "inlineStr")
            val isEl = doc.createElementNS(SML, "is")
            val t = doc.createElementNS(SML, "t")
            t.setAttributeNS(Ns.XML, "xml:space", "preserve")
            t.textContent = t0
            isEl.appendChild(t); c.appendChild(isEl)
        }
        val money = Regex("""(-?)\s*([$€])\s*(.+)|(.+?)\s*(€)""").matchEntire(trimmed)?.let { m ->
            val sym = m.groupValues[2].ifEmpty { m.groupValues[5] }
            OfficeLocale.parse(m.groupValues[3].ifEmpty { m.groupValues[4] })?.let { sym to if (m.groupValues[1] == "-") -it else it }
        }
        val date = parseDate(trimmed)
        when {
            input.isEmpty() -> if (!c.hasAttribute("s")) r.removeChild(c)
            trimmed.startsWith("=") && trimmed.length > 1 -> {
                c.appendChild(doc.createElementNS(SML, "f").also { it.textContent = FormulaCatalog.toFile(trimmed) })
                requestFullRecalc()
            }
            isText -> putText(input)
            // Un apóstrofo delante obliga a que sea texto, como en Excel
            trimmed.startsWith("'") && trimmed.length > 1 -> putText(trimmed.drop(1))
            trimmed.endsWith("%") && OfficeLocale.parse(trimmed.dropLast(1)) != null -> {
                val p = trimmed.dropLast(1)
                put(OfficeLocale.parse(p)!! / 100)
                applyFormat(index, col, row, numberFormat = if (p.contains('.') || p.contains(',')) NumberFormatKind.PERCENT2 else NumberFormatKind.PERCENT)
            }
            number != null -> put(number)
            money != null -> {
                put(money.second)
                applyFormat(index, col, row, numberFormat = if (money.first == "$") NumberFormatKind.CURRENCY_USD else NumberFormatKind.CURRENCY)
            }
            date != null -> {
                put(date.first)
                val st = styles.getOrNull(c.getAttribute("s").toIntOrNull() ?: 0)
                if (st == null || !isDateFormat(st)) applyFormat(index, col, row, numberFormat = date.second)
            }
            trimmed.equals("VERDADERO", true) || trimmed.equals("FALSO", true) -> {
                c.setAttribute("t", "b")
                c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = if (trimmed.equals("VERDADERO", true)) "1" else "0" })
            }
            else -> putText(input)
        }
        invalidate()
    }

    /** "25/12/2026", "2026-12-25", "8:30" o "25/12/2026 8:30" -> número de fecha de Excel y su formato. */
    internal fun parseDate(text: String): Pair<Double, NumberFormatKind>? {
        val m = Regex("""(?:(\d{1,2})[/-](\d{1,2})[/-](\d{4}|\d{2})|(\d{4})-(\d{1,2})-(\d{1,2}))?(?:(?:^|\s+)(\d{1,2}):(\d{2})(?::(\d{2}))?)?""").matchEntire(text.trim()) ?: return null
        val g = m.groupValues
        val hasDate = g[1].isNotEmpty() || g[4].isNotEmpty(); val hasTime = g[7].isNotEmpty()
        if (!hasDate && !hasTime) return null
        var v = 0.0
        if (hasDate) {
            val date = runCatching {
                if (g[4].isNotEmpty()) LocalDate.of(g[4].toInt(), g[5].toInt(), g[6].toInt())
                else LocalDate.of(g[3].toInt().let { if (it < 100) (if (it < 30) 2000 else 1900) + it else it }, g[2].toInt(), g[1].toInt())
            }.getOrNull() ?: return null
            v += java.time.temporal.ChronoUnit.DAYS.between(if (date1904) LocalDate.of(1904, 1, 1) else LocalDate.of(1899, 12, 30), date)
        }
        if (hasTime) {
            val h = g[7].toInt(); val mi = g[8].toInt(); val se = g[9].toIntOrNull() ?: 0
            if (h > 23 || mi > 59 || se > 59) return null
            v += (h * 3600 + mi * 60 + se) / 86400.0
        }
        return v to when { hasDate && hasTime -> NumberFormatKind.DATE_TIME; hasDate -> NumberFormatKind.DATE; else -> NumberFormatKind.TIME }
    }

    internal fun numText(d: Double): String = if (abs(d) < 1e15 && d == floor(d)) d.toLong().toString() else d.toString()

    /** Tras cada cambio: recalcula todas las fórmulas y guarda sus resultados en el archivo. */
    internal fun afterEdit() {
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
    internal fun expandSharedFormulas(index: Int) {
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

    internal fun shiftRows(index: Int, at: Int, delta: Int, recalc: Boolean = true) {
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
        shiftExtras(index) { f -> FormulaRefs.shiftRows(f, at, delta, target, target) }
        for (e in root.childElements().filter { it.localName == "conditionalFormatting" } + root.descendants(SML, "dataValidation")) {
            val parts = e.getAttribute("sqref").split(' ').map { FormulaRefs.shiftRows(it, at, delta, target, target) }.filter { "#REF!" !in it }
            if (parts.isEmpty()) e.parentNode.removeChild(e) else e.setAttribute("sqref", parts.joinToString(" "))
        }
        sheetChild(index, "autoFilter")?.let { af ->
            val r = FormulaRefs.shiftRows(af.getAttribute("ref"), at, delta, target, target)
            if ("#REF!" in r) af.parentNode.removeChild(af) else af.setAttribute("ref", r)
        }
        root.descendants(SML, "dimension").forEach { it.parentNode.removeChild(it) }
        if (recalc) afterEdit() else changed()
    }

    /** Ordena la tabla que contiene la celda ([col], [row]) por esa columna; el encabezado se queda en su sitio. */
    fun sortByColumn(index: Int, col: Int, ascending: Boolean, row: Int? = null) {
        val at = row ?: raw(index).keys.filter { (it and 0xFFFF).toInt() == col }.minOfOrNull { (it shr 16).toInt() } ?: return
        val r = currentRegion(index, col, at)
        sortRange(index, r, hasHeader(index, r), listOf(col to ascending))
    }

    /** ¿La primera fila del rango es de títulos? (toda de texto y con algo distinto debajo o en negrita). */
    fun hasHeader(index: Int, r: CellRange): Boolean {
        if (r.r2 <= r.r1) return false
        val map = raw(index)
        return (r.c1..r.c2).all { c -> map[key(c, r.r1)]?.let { constant(it) is FValue.Str && it.formula == null } ?: true }
    }

    /** Ordena las filas de [range] por varias columnas (columna, ascendente), en orden de importancia. */
    fun sortRange(index: Int, range: CellRange, header: Boolean, keys: List<Pair<Int, Boolean>>) {
        expandSharedFormulas(index)
        val bodyRows = (range.r1 + (if (header) 1 else 0)..range.r2).toList()
        if (bodyRows.size < 2 || keys.isEmpty()) return
        if (merges(index).any { m -> m.intersects(CellRange(range.c1, bodyRows.first(), range.c2, range.r2)) && m.r1 != m.r2 })
            throw DocxException("No se puede ordenar: hay celdas combinadas de varias filas en ${range.ref}")
        val calc = Calc()
        fun sortKey(c: Int, r: Int): Any? = when (val v = calc.value(index, c, r)) {
            is FValue.Num -> v.v; is FValue.Str -> v.v.takeIf { it.isNotEmpty() }?.let { collate(it) }; is FValue.Bool -> if (v.v) 1.0 else 0.0; else -> null
        }
        val cached = bodyRows.associateWith { r -> keys.map { sortKey(it.first, r) } }
        val cmp = Comparator<Int> { a, b ->
            for ((i, k) in keys.withIndex()) {
                val ka = cached[a]!![i]; val kb = cached[b]!![i]
                val c = when {
                    ka == null && kb == null -> 0; ka == null -> return@Comparator 1; kb == null -> return@Comparator -1   // vacías al final
                    ka is Double && kb is String -> -1
                    ka is String && kb is Double -> 1
                    else -> { @Suppress("UNCHECKED_CAST") (ka as Comparable<Any>).compareTo(kb) }
                }
                if (c != 0) return@Comparator if (k.second) c else -c
            }
            0
        }
        val order = bodyRows.sortedWith(cmp)          // order[i] = fila de origen que va a bodyRows[i]
        val sd = sheetData(index)
        val rowEl = sd.childElements().filter { it.localName == "row" }.associateBy { it.getAttribute("r").toInt() - 1 }
        val taken = HashMap<Int, List<Element>>()
        for (r in bodyRows) {
            val el = rowEl[r] ?: continue
            val cells = el.childElements().filter { it.localName == "c" && columnIndex(it.getAttribute("r")) in range.c1..range.c2 }
            cells.forEach { el.removeChild(it) }
            taken[r] = cells
        }
        // Las coloca en su nueva fila, ajustando las fórmulas relativas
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
        moveNotesWithRows(index, range, bodyRows.withIndex().associate { (i, t) -> order[i] to t })
        afterEdit()
    }

    /** Texto para ordenar sin que importen mayúsculas ni acentos (la ñ va después de la n). */
    private fun collate(t: String): String = java.text.Normalizer.normalize(t.lowercase().replace("ñ", "n\uFFFF"), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    // ================================================================== funciones características de Excel    // ================================================================== funciones características de Excel

    private val SHEET_ORDER = listOf("sheetPr", "dimension", "sheetViews", "sheetFormatPr", "cols", "sheetData", "sheetCalcPr",
        "sheetProtection", "protectedRanges", "scenarios", "autoFilter", "sortState", "dataConsolidate", "customSheetViews",
        "mergeCells", "phoneticPr", "conditionalFormatting", "dataValidations", "hyperlinks", "printOptions", "pageMargins",
        "pageSetup", "headerFooter", "rowBreaks", "colBreaks", "customProperties", "cellWatches", "ignoredErrors", "smartTags",
        "drawing", "legacyDrawing", "legacyDrawingHF", "drawingHF", "picture", "oleObjects", "controls", "webPublishItems",
        "tableParts", "extLst")

    /** Coloca un elemento de la hoja en el orden que exige el formato. */
    internal fun placeInSheet(root: Element, el: Element): Element {
        val pos = SHEET_ORDER.indexOf(el.localName)
        val next = root.childElements().firstOrNull { val i = SHEET_ORDER.indexOf(it.localName); i > pos }
        if (next != null) root.insertBefore(el, next) else root.appendChild(el)
        return el
    }

    internal fun sheetChild(index: Int, name: String): Element? = sheetRoot(index).childElements().firstOrNull { it.localName == name }

    internal fun sheetChildOrNew(index: Int, name: String): Element =
        sheetChild(index, name) ?: placeInSheet(sheetRoot(index), sheetRoot(index).ownerDocument.createElementNS(SML, name))

    internal fun changed() { invalidate(); modified = true }

    internal fun textAt(index: Int, calc: Calc, col: Int, row: Int): String {
        val st = styles.getOrNull(raw(index)[key(col, row)]?.style ?: 0)
        return display(calc.value(index, col, row), st).first
    }

    internal fun numAt(calc: Calc, index: Int, col: Int, row: Int): Double? = (calc.value(index, col, row) as? FValue.Num)?.v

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

    internal fun quoteSheet(name: String) = if (Regex("^[A-Za-z_][A-Za-z0-9_.]*$").matches(name)) name else "'" + name.replace("'", "''") + "'"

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

    internal fun xmlEsc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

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

    private fun cfFormulaValue(v: String): String = OfficeLocale.parse(v)?.let { numText(it) }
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

    internal fun rowElement(index: Int, row: Int, create: Boolean): Element? {
        val sd = sheetData(index)
        return rowOf(sd, row + 1) ?: if (create) rowOrNew(sd, row + 1) else null
    }

    /** Valores distintos (como en la lista del filtro de Excel) de una columna del rango, sin el encabezado. */
    fun distinctValues(index: Int, range: CellRange, col: Int): List<String> {
        val calc = Calc()
        return (range.r1 + 1..range.r2).map { textAt(index, calc, col, it) }.distinct()
            .sortedWith(compareBy<String> { it.isEmpty() }.thenBy { OfficeLocale.parse(it) ?: Double.MAX_VALUE }.thenBy { it.lowercase() })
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
        shiftExtras(index) { f -> FormulaRefs.shiftCols(f, at, delta, target, target) }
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
            writeInput(index, c, r, text.replace(find, replacement, ignoreCase = true))
            n++
        }
        if (n > 0) afterEdit()
        return n
    }

    // ================================================================== formato de rangos

    private val FONT_ORDER = listOf("b", "i", "strike", "condense", "extend", "outline", "shadow", "u", "vertAlign", "sz", "color", "name", "family", "charset", "scheme")

    internal fun stylesRoot0(): Element = pkg.xml(stylesPart ?: throw DocxException("El libro no tiene hoja de estilos")).documentElement

    private fun styleSection(root: Element, name: String, before: List<String>): Element = root.childElements().firstOrNull { it.localName == name } ?: run {
        val e = root.ownerDocument.createElementNS(SML, name)
        val anchor = root.childElements().firstOrNull { it.localName in before }
        if (anchor != null) root.insertBefore(e, anchor) else root.appendChild(e)
        e
    }

    /** Añade [el] a la lista (o reutiliza uno igual) y devuelve su índice. */
    private fun addUnique(list: Element, el: Element): Int {
        val i = list.childElements().indexOfFirst { it.isEqualNode(el) }
        if (i >= 0) return i
        list.appendChild(el)
        list.setAttribute("count", list.childElements().size.toString())
        return list.childElements().size - 1
    }

    private fun numFmtId(root: Element, code: String): Int {
        BUILTIN_CODES.entries.firstOrNull { it.value == code }?.let { return it.key }
        if (code == "General") return 0
        if (code == "@") return 49
        val numFmts = styleSection(root, "numFmts", listOf("fonts", "fills", "borders", "cellStyleXfs", "cellXfs"))
        numFmts.childElements().firstOrNull { it.getAttribute("formatCode") == code }?.getAttribute("numFmtId")?.toIntOrNull()?.let { return it }
        val newId = ((numFmts.childElements().mapNotNull { it.getAttribute("numFmtId").toIntOrNull() }.maxOrNull() ?: 163) + 1).coerceAtLeast(164)
        val nf = root.ownerDocument.createElementNS(SML, "numFmt")
        nf.setAttribute("numFmtId", newId.toString()); nf.setAttribute("formatCode", code)
        numFmts.appendChild(nf); numFmts.setAttribute("count", numFmts.childElements().size.toString())
        return newId
    }

    /** Formato de número con un decimal más o menos (como los botones de Excel). */
    private fun withDecimals(code: String?, delta: Int): String {
        val c = code?.takeIf { it.isNotBlank() && !it.equals("General", true) } ?: "0"
        return c.split(';').joinToString(";") { sec ->
            val m = Regex("""([#0,]*0)(\.(0+))?""").find(sec) ?: return@joinToString sec
            val n = ((m.groupValues[3].length) + delta).coerceIn(0, 10)
            sec.replaceRange(m.range, m.groupValues[1] + (if (n > 0) "." + "0".repeat(n) else ""))
        }
    }

    /** Aplica [f] a todas las celdas del rango (negrita, colores, bordes, alineación, formato de número…). */
    fun formatRange(index: Int, range: CellRange, f: CellFormat, rows: (Int) -> Boolean = { true }) {
        val root = stylesRoot0()
        val doc = root.ownerDocument
        val cellXfs = styleSection(root, "cellXfs", listOf("cellStyles", "dxfs", "tableStyles", "colors", "extLst"))
        val fonts = styleSection(root, "fonts", listOf("fills", "borders", "cellStyleXfs", "cellXfs"))
        val fills = styleSection(root, "fills", listOf("borders", "cellStyleXfs", "cellXfs"))
        val borders = styleSection(root, "borders", listOf("cellStyleXfs", "cellXfs"))
        if (borders.childElements().isEmpty()) addUnique(borders, Xml.parse("""<border xmlns="$SML"><left/><right/><top/><bottom/><diagonal/></border>""".toByteArray()).documentElement.let { doc.importNode(it, true) as Element })
        val memo = HashMap<Triple<Int, Int, Int>, Int>()
        val cells = (range.r2 - range.r1 + 1).toLong() * (range.c2 - range.c1 + 1)
        if (cells > 60_000) throw DocxException("El rango es demasiado grande (más de 60.000 celdas)")
        val rawMap = raw(index)
        for (row in range.r1..range.r2) if (rows(row)) for (col in range.c1..range.c2) {
            val current = rawMap[key(col, row)]?.style ?: (findCell(index, col, row)?.getAttribute("s")?.toIntOrNull() ?: 0)
            val curBorders = styles.getOrNull(current)?.borders ?: 0
            val sides = when (f.borders) {
                null -> -1
                BorderKind.ALL -> 15
                BorderKind.NONE -> 0
                BorderKind.TOP -> curBorders or (if (row == range.r1) 2 else 0)
                BorderKind.TOTAL -> curBorders or (if (row == range.r1) 2 else 0) or (if (row == range.r2) 8 else 0)
                BorderKind.OUTSIDE, BorderKind.THICK -> curBorders or (if (col == range.c1) 1 else 0) or (if (row == range.r1) 2 else 0) or
                    (if (col == range.c2) 4 else 0) or (if (row == range.r2) 8 else 0)
                BorderKind.BOTTOM -> curBorders or (if (row == range.r2) 8 else 0)
            }
            // Lados que se dibujan gruesos o dobles
            val special = when (f.borders) {
                BorderKind.THICK -> (if (col == range.c1) 1 else 0) or (if (row == range.r1) 2 else 0) or (if (col == range.c2) 4 else 0) or (if (row == range.r2) 8 else 0)
                BorderKind.TOTAL -> if (row == range.r2) 8 else 0
                else -> 0
            }
            val newStyle = memo.getOrPut(Triple(current, sides, special)) {
                val base = cellXfs.childElements().getOrNull(current) ?: cellXfs.childElements().firstOrNull()
                val xf = (base?.cloneNode(true) as Element?) ?: doc.createElementNS(SML, "xf").also {
                    it.setAttribute("numFmtId", "0"); it.setAttribute("fontId", "0"); it.setAttribute("fillId", "0"); it.setAttribute("borderId", "0")
                }
                if (f.bold != null || f.italic != null || f.underline != null || f.strike != null || f.fontColor != null || f.fontSize != null) {
                    val src = fonts.childElements().getOrNull(xf.getAttribute("fontId").toIntOrNull() ?: 0)
                    val font = (src?.cloneNode(true) as Element?) ?: doc.createElementNS(SML, "font")
                    fun toggle(name: String, on: Boolean?, attr: String? = null) {
                        if (on == null) return
                        font.childElements().filter { it.localName == name }.forEach { font.removeChild(it) }
                        if (on) font.appendChild(doc.createElementNS(SML, name).also { e -> attr?.let { e.setAttribute("val", it) } })
                    }
                    toggle("b", f.bold); toggle("i", f.italic); toggle("strike", f.strike); toggle("u", f.underline)
                    f.fontSize?.let { sz -> font.childElements().filter { it.localName == "sz" }.forEach { font.removeChild(it) }
                        font.appendChild(doc.createElementNS(SML, "sz").also { it.setAttribute("val", if (sz == floor(sz)) sz.toInt().toString() else sz.toString()) }) }
                    f.fontColor?.let { c -> font.childElements().filter { it.localName == "color" }.forEach { font.removeChild(it) }
                        if (c.isNotEmpty()) font.appendChild(doc.createElementNS(SML, "color").also { it.setAttribute("rgb", "FF" + c.uppercase()) }) }
                    // Orden que exige el formato
                    val kids = font.childElements().sortedBy { FONT_ORDER.indexOf(it.localName).let { i -> if (i < 0) 99 else i } }
                    kids.forEach { font.removeChild(it) }; kids.forEach { font.appendChild(it) }
                    xf.setAttribute("fontId", addUnique(fonts, font).toString()); xf.setAttribute("applyFont", "1")
                }
                f.fill?.let { fill ->
                    if (fill.isEmpty()) xf.setAttribute("fillId", "0") else {
                        val el = Xml.parse("""<fill xmlns="$SML"><patternFill patternType="solid"><fgColor rgb="FF${fill.uppercase()}"/><bgColor indexed="64"/></patternFill></fill>""".toByteArray()).documentElement
                        xf.setAttribute("fillId", addUnique(fills, doc.importNode(el, true) as Element).toString())
                    }
                    xf.setAttribute("applyFill", "1")
                }
                if (sides >= 0) {
                    fun side(n: String, bit: Int) = if (sides and bit != 0) """<$n style="${if (special and bit == 0) "thin" else if (f.borders == BorderKind.TOTAL) "double" else "medium"}"><color indexed="64"/></$n>""" else "<$n/>"
                    val el = Xml.parse("""<border xmlns="$SML">${side("left", 1)}${side("right", 4)}${side("top", 2)}${side("bottom", 8)}<diagonal/></border>""".toByteArray()).documentElement
                    xf.setAttribute("borderId", addUnique(borders, doc.importNode(el, true) as Element).toString())
                    xf.setAttribute("applyBorder", "1")
                }
                val code = when {
                    f.numberFormat != null -> f.numberFormat.code ?: "General"
                    f.customFormat != null -> f.customFormat.ifBlank { "General" }
                    f.decimals != null -> withDecimals(styles.getOrNull(current)?.formatCode, f.decimals)
                    else -> null
                }
                if (code != null) {
                    xf.setAttribute("numFmtId", (f.numberFormat?.builtinId ?: numFmtId(root, code)).toString())
                    xf.setAttribute("applyNumberFormat", "1")
                }
                if (f.align != null || f.wrap != null || f.vAlign != null || f.indent != null) {
                    val al = xf.childElements().firstOrNull { it.localName == "alignment" }
                        ?: doc.createElementNS(SML, "alignment").also { xf.insertBefore(it, xf.firstChild) }
                    f.align?.let { if (it.isEmpty()) al.removeAttribute("horizontal") else al.setAttribute("horizontal", it) }
                    f.wrap?.let { if (it) al.setAttribute("wrapText", "1") else al.removeAttribute("wrapText") }
                    f.vAlign?.let { if (it.isEmpty()) al.removeAttribute("vertical") else al.setAttribute("vertical", it) }
                    f.indent?.let { d ->
                        val n = ((al.getAttribute("indent").toIntOrNull() ?: 0) + d).coerceIn(0, 15)
                        if (n == 0) al.removeAttribute("indent") else { al.setAttribute("indent", n.toString())
                            if (al.getAttribute("horizontal").let { it.isEmpty() || it == "center" }) al.setAttribute("horizontal", "left") }
                    }
                    if (al.attributes.length == 0) xf.removeChild(al)
                    xf.setAttribute("applyAlignment", "1")
                }
                addUnique(cellXfs, xf)
            }
            val (_, c) = ensureCell(index, col, row)
            if (newStyle == 0) c.removeAttribute("s") else c.setAttribute("s", newStyle.toString())
        }
        styles = readStyles()
        invalidate()
        modified = true
    }

    /** Formato actual de una celda (para que los botones de la cinta se vean activos). */
    fun cellLook(index: Int, col: Int, row: Int): Cell {
        val st = styles.getOrNull(raw(index)[key(col, row)]?.style ?: 0)
        return Cell("", st?.bold == true, st?.fill, fontHex = st?.fontColor, italic = st?.italic == true, underline = st?.underline == true,
            strike = st?.strike == true, sizePt = st?.sizePt, align = st?.align, wrap = st?.wrap == true, borders = st?.borders ?: 0, vAlign = st?.vAlign, indent = st?.indent ?: 0,
            formatCode = st?.formatCode)
    }

    // ================================================================== borrar, copiar, pegar y rellenar

    fun clearRange(index: Int, range: CellRange, kind: ClearKind) {
        expandSharedFormulas(index)
        for (row in sheetData(index).childElements().toList()) {
            val r = (row.getAttribute("r").toIntOrNull() ?: continue) - 1
            if (r !in range.r1..range.r2) continue
            for (c in row.childElements().toList()) {
                if (c.localName != "c" || columnIndex(c.getAttribute("r")) !in range.c1..range.c2) continue
                when (kind) {
                    ClearKind.ALL -> row.removeChild(c)
                    ClearKind.CONTENTS -> {
                        c.childElements().filter { it.localName in setOf("f", "v", "is") }.forEach { c.removeChild(it) }
                        c.removeAttribute("t")
                        if (!c.hasAttribute("s")) row.removeChild(c)
                    }
                    ClearKind.FORMATS -> {
                        c.removeAttribute("s")
                        if (c.childElements().isEmpty()) row.removeChild(c)
                    }
                }
            }
        }
        afterEdit()
    }

    /**
     * Copiar formato (la brocha de Office): el formato de [from] se repite sobre [to] sin tocar los valores.
     * Si el destino es más pequeño que el origen (por ejemplo, una celda), se amplía al tamaño del origen.
     */
    fun copyFormat(index: Int, from: CellRange, to: CellRange) {
        val dest = CellRange(to.c1, to.r1, maxOf(to.c2, to.c1 + from.cols - 1), maxOf(to.r2, to.r1 + from.rows - 1))
        if (dest.rows.toLong() * dest.cols > 60_000) throw DocxException("El rango es demasiado grande (más de 60.000 celdas)")
        val map = raw(index)
        for (r in dest.r1..dest.r2) for (c in dest.c1..dest.c2) {
            val s = map[key(from.c1 + (c - dest.c1) % from.cols, from.r1 + (r - dest.r1) % from.rows)]?.style ?: 0
            if (s == 0) {
                val el = findCell(index, c, r) ?: continue
                el.removeAttribute("s")
                if (el.childElements().isEmpty()) el.parentNode.removeChild(el)
            } else ensureCell(index, c, r).second.setAttribute("s", s.toString())
        }
        changed()
    }

    /** Celdas copiadas (con su valor, fórmula y formato). */
    class Clip internal constructor(internal val book: XlsxBook, val range: CellRange, internal val cells: List<Triple<Int, Int, Element>>, val cut: Boolean, internal val sheet: Int)

    fun copy(index: Int, range: CellRange, cut: Boolean = false): Clip {
        expandSharedFormulas(index)
        val out = ArrayList<Triple<Int, Int, Element>>()
        for (row in sheetData(index).childElements()) {
            val r = (row.getAttribute("r").toIntOrNull() ?: continue) - 1
            if (r !in range.r1..range.r2) continue
            for (c in row.childElements()) {
                if (c.localName != "c") continue
                val col = columnIndex(c.getAttribute("r"))
                if (col !in range.c1..range.c2) continue
                val copy = c.cloneNode(true) as Element
                // Textos compartidos: se copian como texto propio de la celda
                if (copy.getAttribute("t") == "s") {
                    val txt = shared.getOrNull(copy.childElements().firstOrNull { it.localName == "v" }?.textContent?.trim()?.toIntOrNull() ?: -1) ?: ""
                    copy.childElements().filter { it.localName == "v" }.forEach { copy.removeChild(it) }
                    copy.setAttribute("t", "inlineStr")
                    val isEl = copy.ownerDocument.createElementNS(SML, "is"); val t = copy.ownerDocument.createElementNS(SML, "t")
                    t.setAttributeNS(Ns.XML, "xml:space", "preserve"); t.textContent = txt; isEl.appendChild(t); copy.appendChild(isEl)
                }
                out += Triple(col - range.c1, r - range.r1, copy)
            }
        }
        return Clip(this, range, out, cut, index)
    }

    /** Pega lo copiado con su esquina superior izquierda en (col, row); las fórmulas se ajustan como en Excel. */
    fun paste(index: Int, col: Int, row: Int, clip: Clip, mode: PasteMode = PasteMode.ALL) {
        if (mode != PasteMode.ALL) return pasteSpecial(index, col, row, clip, mode)
        val sameBook = clip.book === this
        if (clip.cut && sameBook) {
            // Al cortar, la celda de origen se vacía (si no se pega encima de sí misma)
            val dest = CellRange(col, row, col + clip.range.c2 - clip.range.c1, row + clip.range.r2 - clip.range.r1)
            for ((dc, dr, _) in clip.cells) {
                val sc = clip.range.c1 + dc; val sr = clip.range.r1 + dr
                if (clip.sheet == index && sc in dest.c1..dest.c2 && sr in dest.r1..dest.r2) continue
                findCell(clip.sheet, sc, sr)?.let { it.parentNode.removeChild(it) }
            }
        }
        // Primero se vacía el destino
        clearRangeNoCalc(index, CellRange(col, row, col + clip.range.c2 - clip.range.c1, row + clip.range.r2 - clip.range.r1))
        for ((dc, dr, src) in clip.cells) {
            val (_, c) = ensureCell(index, col + dc, row + dr)
            val doc = c.ownerDocument
            val ref = c.getAttribute("r")
            for (i in c.attributes.length - 1 downTo 0) c.removeAttribute(c.attributes.item(i).nodeName)
            c.childElements().forEach { c.removeChild(it) }
            for (i in 0 until src.attributes.length) { val a = src.attributes.item(i); c.setAttribute(a.nodeName, a.nodeValue) }
            c.setAttribute("r", ref)
            if (!sameBook) c.removeAttribute("s")
            for (k in src.childElements()) {
                val n = doc.importNode(k, true) as Element
                if (n.localName == "f") {
                    n.removeAttribute("t"); n.removeAttribute("ref"); n.removeAttribute("si")
                    if (!clip.cut) n.textContent = FormulaRefs.shift(n.textContent ?: "", col - clip.range.c1, row - clip.range.r1)
                }
                c.appendChild(n)
            }
        }
        afterEdit()
    }

    internal fun clearRangeNoCalc(index: Int, range: CellRange) {
        for (row in sheetData(index).childElements().toList()) {
            val r = (row.getAttribute("r").toIntOrNull() ?: continue) - 1
            if (r !in range.r1..range.r2) continue
            for (c in row.childElements().toList()) if (c.localName == "c" && columnIndex(c.getAttribute("r")) in range.c1..range.c2) row.removeChild(c)
        }
        invalidate()
    }

    private val MONTHS = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    private val MONTHS3 = MONTHS.map { it.take(3) }
    private val DAYS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
    private val DAYS3 = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")

    /** El valor k-ésimo de una serie que empieza por [seeds] (números, fechas, meses, días o "Texto 1"). */
    private fun seriesValue(seeds: List<FValue>, k: Int): String? {
        val first = seeds.firstOrNull() ?: return null
        if (first is FValue.Num) {
            val step = (seeds.getOrNull(1) as? FValue.Num)?.let { it.v - first.v } ?: 1.0
            val v = first.v + step * k
            return if (v == floor(v) && abs(v) < 1e15) v.toLong().toString() else v.toString().replace('.', OfficeLocale.decimal)
        }
        val t = (first as? FValue.Str)?.v ?: return null
        for (list in listOf(MONTHS, MONTHS3, DAYS, DAYS3)) {
            val i = list.indexOfFirst { it.equals(t, ignoreCase = true) }
            if (i >= 0) {
                val i2 = (seeds.getOrNull(1) as? FValue.Str)?.v?.let { s2 -> list.indexOfFirst { it.equals(s2, ignoreCase = true) } }?.takeIf { it >= 0 }
                val step = if (i2 != null) i2 - i else 1
                val word = list[Math.floorMod(i + step * k, list.size)]
                return when {
                    t.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
                    t[0].isUpperCase() -> word.replaceFirstChar { it.uppercase() }
                    else -> word
                }
            }
        }
        val m = Regex("""^(.*?)(\d+)$""").find(t) ?: return null
        val n = m.groupValues[2].toLong()
        val n2 = ((seeds.getOrNull(1) as? FValue.Str)?.v?.let { Regex("""(\d+)$""").find(it)?.value?.toLongOrNull() })
        return m.groupValues[1] + (n + (if (n2 != null) n2 - n else 1) * k)
    }

    /**
     * Rellenar: hacia abajo o a la derecha. Con [series] = false copia la primera fila/columna (como Ctrl+D);
     * con true continúa la serie (1, 2, 3…, fechas, meses, días de la semana, "Tema 1, Tema 2…").
     */
    fun fill(index: Int, range: CellRange, down: Boolean, series: Boolean) {
        expandSharedFormulas(index)
        val calc = Calc()
        val lines = if (down) range.c1..range.c2 else range.r1..range.r2
        for (line in lines) {
            fun at(k: Int) = if (down) line to (range.r1 + k) else (range.c1 + k) to line
            val len = if (down) range.r2 - range.r1 + 1 else range.c2 - range.c1 + 1
            // Semillas: las primeras celdas con valor (1 o 2)
            val seeds = ArrayList<FValue>()
            for (k in 0 until minOf(2, len)) { val (c, r) = at(k); val v = calc.value(index, c, r); if (v is FValue.Empty) break; seeds += v }
            if (seeds.isEmpty()) continue
            val (c0, r0) = at(0)
            val srcEl = findCell(index, c0, r0)
            val hasFormula = srcEl?.childElements()?.any { it.localName == "f" } == true
            val nSeeds = if (series && !hasFormula && seeds.size == 2 && seriesValue(seeds, 1) != null) 2 else 1
            for (k in nSeeds until len) {
                val (c, r) = at(k)
                if (!series || hasFormula || seriesValue(seeds, k) == null) {
                    // Copia de la primera celda (con la fórmula ajustada)
                    val clip = Clip(this, CellRange(c0, r0, c0, r0), listOfNotNull(srcEl?.let { Triple(0, 0, it.cloneNode(true) as Element) }), false, index)
                    clearRangeNoCalc(index, CellRange(c, r, c, r))
                    if (clip.cells.isNotEmpty()) {
                        val (_, ce) = ensureCell(index, c, r)
                        val src = clip.cells[0].third
                        for (i in 0 until src.attributes.length) { val a = src.attributes.item(i); if (a.nodeName != "r") ce.setAttribute(a.nodeName, a.nodeValue) }
                        for (kid in src.childElements()) {
                            val n = kid.cloneNode(true) as Element
                            if (n.localName == "f") { n.removeAttribute("t"); n.removeAttribute("ref"); n.removeAttribute("si"); n.textContent = FormulaRefs.shift(n.textContent ?: "", c - c0, r - r0) }
                            ce.appendChild(n)
                        }
                    }
                } else {
                    writeInput(index, c, r, seriesValue(seeds, k)!!)
                    srcEl?.getAttribute("s")?.takeIf { it.isNotEmpty() }?.let { s -> ensureCell(index, c, r).second.setAttribute("s", s) }
                }
            }
        }
        afterEdit()
    }

    /** Quita las filas repetidas del rango (comparando todas sus columnas) y devuelve cuántas quitó. */
    fun removeDuplicates(index: Int, range: CellRange, hasHeader: Boolean): Int {
        expandSharedFormulas(index)
        val calc = Calc()
        val first = range.r1 + if (hasHeader) 1 else 0
        val seen = HashSet<List<String>>()
        val keep = ArrayList<Int>()
        for (r in first..range.r2) {
            val k = (range.c1..range.c2).map { c -> textAt(index, calc, c, r).trim().lowercase() }
            if (k.all { it.isEmpty() }) { keep += r; continue }
            if (seen.add(k)) keep += r
        }
        val removed = (range.r2 - first + 1) - keep.size
        if (removed == 0) return 0
        val body = CellRange(range.c1, first, range.c2, range.r2)
        val clip = copy(index, body)
        clearRangeNoCalc(index, body)
        keep.forEachIndexed { i, srcRow ->
            for ((dc, dr, src) in clip.cells) {
                if (range.r1 + (if (hasHeader) 1 else 0) + dr != srcRow) continue
                val (_, c) = ensureCell(index, range.c1 + dc, first + i)
                for (j in 0 until src.attributes.length) { val a = src.attributes.item(j); if (a.nodeName != "r") c.setAttribute(a.nodeName, a.nodeValue) }
                for (kid in src.childElements()) {
                    val n = c.ownerDocument.importNode(kid, true) as Element
                    if (n.localName == "f") n.textContent = FormulaRefs.shift(n.textContent ?: "", 0, first + i - srcRow)
                    c.appendChild(n)
                }
            }
        }
        afterEdit()
        return removed
    }

    /** Texto en columnas: separa el texto de la columna [col] (filas r1..r2) por [delimiter] en columnas a la derecha. */
    fun textToColumns(index: Int, col: Int, r1: Int, r2: Int, delimiter: String): Int {
        val calc = Calc()
        var maxParts = 0
        for (r in r1..r2) {
            val v = calc.value(index, col, r) as? FValue.Str ?: continue
            val parts = if (delimiter == " ") v.v.trim().split(Regex(" +")) else v.v.split(delimiter)
            if (parts.size < 2) continue
            maxParts = maxOf(maxParts, parts.size)
            parts.forEachIndexed { i, p -> writeInput(index, col + i, r, p.trim()) }
        }
        afterEdit()
        return maxParts
    }

    // ================================================================== hojas

    private val WS_CT = "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"
    private val WS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet"

    private fun refreshSheets() {
        val wb = pkg.xml(main).documentElement
        val rels = pkg.rels(main)
        sheets = wb.descendants(SML, "sheet").mapNotNull { s ->
            val part = rels.byId(s.getAttributeNS(Ns.R, "id"))?.targetPart?.let { pkg.resolve(it) } ?: return@mapNotNull null
            s.getAttribute("name") to part
        }
        invalidate()
        modified = true
    }

    internal fun validSheetName(name: String, except: Int = -1): String {
        val clean = name.replace(Regex("""[\\/?*\[\]:]"""), "").trim().take(31).ifEmpty { "Hoja" }
        if (sheets.withIndex().none { (i, s) -> i != except && s.first.equals(clean, true) }) return clean
        var n = 2
        while (sheets.withIndex().any { (i, s) -> i != except && s.first.equals("$clean ($n)".take(31), true) }) n++
        return "$clean ($n)".take(31)
    }

    internal fun addSheetPart(xml: String, name: String): Int = addSheetPart(Xml.parse(xml.toByteArray()), name)

    internal fun addSheetPart(sheetDoc: org.w3c.dom.Document, name: String): Int {
        val part = pkg.uniqueName("xl/worksheets/sheet1.xml")
        pkg.putXml(part, sheetDoc)
        pkg.setOverride(part, WS_CT)
        val rid = pkg.rels(main).addToPart(WS_REL, part)
        val wb = pkg.xml(main).documentElement
        val list = wb.childElements().first { it.localName == "sheets" }
        val id = (list.childElements().mapNotNull { it.getAttribute("sheetId").toIntOrNull() }.maxOrNull() ?: 0) + 1
        val el = wb.ownerDocument.createElementNS(SML, "sheet")
        el.setAttribute("name", name); el.setAttribute("sheetId", id.toString()); el.setAttributeNS(Ns.R, "r:id", rid)
        list.appendChild(el)
        refreshSheets()
        return sheets.size - 1
    }

    /** Inserta una hoja vacía al final y devuelve su número. */
    fun addSheet(name: String? = null): Int {
        val n = validSheetName(name ?: "Hoja${sheets.size + 1}")
        return addSheetPart("""<worksheet xmlns="$SML" xmlns:r="${Ns.R}"><sheetData/><pageMargins left="0.7" right="0.7" top="0.75" bottom="0.75" header="0.3" footer="0.3"/></worksheet>""", n)
    }

    /** Copia de la hoja (datos y formato; sin gráficos ni tablas, que pertenecen a la original). */
    fun duplicateSheet(index: Int): Int {
        expandSharedFormulas(index)
        val bos = java.io.ByteArrayOutputStream()
        Xml.serialize(pkg.xml(sheets[index].second), bos)
        val copyDoc = Xml.parse(bos.toByteArray())
        val root = copyDoc.documentElement
        root.childElements().filter { it.localName in setOf("drawing", "legacyDrawing", "legacyDrawingHF", "tableParts", "hyperlinks", "picture", "oleObjects", "controls") }
            .forEach { root.removeChild(it) }
        root.descendants(SML, "sheetView").forEach { it.removeAttribute("tabSelected") }
        return addSheetPart(copyDoc, validSheetName(sheets[index].first + " (2)"))
    }

    fun renameSheet(index: Int, newName: String) {
        val old = sheets[index].first
        val name = validSheetName(newName, except = index)
        if (name == old) return
        val wb = pkg.xml(main).documentElement
        wb.descendants(SML, "sheet").getOrNull(index)?.setAttribute("name", name)
        // Las fórmulas y los nombres que apuntan a la hoja usan el nombre nuevo
        val oldRefs = listOf(quoteSheet(old) + "!", "'" + old.replace("'", "''") + "'!")
        val newRef = quoteSheet(name) + "!"
        fun fix(t: String) = oldRefs.fold(t) { acc, o -> acc.replace(o, newRef, ignoreCase = true) }
        for (i in sheets.indices) for (row in sheetData(i).childElements()) for (c in row.childElements())
            c.childElements().filter { it.localName == "f" }.forEach { it.textContent = fix(it.textContent ?: "") }
        wb.descendants(SML, "definedName").forEach { it.textContent = fix(it.textContent ?: "") }
        for (part in pkg.names().filter { it.contains("charts/chart") && it.endsWith(".xml") }) {
            runCatching { pkg.xml(part).documentElement.descendants(CHART_NS, "f").forEach { it.textContent = fix(it.textContent ?: "") } }
        }
        refreshSheets()
    }

    fun deleteSheet(index: Int) {
        if (sheets.size <= 1) throw DocxException("Un libro necesita al menos una hoja")
        val wb = pkg.xml(main).documentElement
        val el = wb.descendants(SML, "sheet")[index]
        val rid = el.getAttributeNS(Ns.R, "id")
        val part = sheets[index].second
        el.parentNode.removeChild(el)
        pkg.rels(main).remove(rid)
        pkg.removeOverride(part)
        pkg.deletePart(part)
        // Nombres locales de la hoja borrada fuera; los de las hojas siguientes, un puesto antes
        for (dn in wb.descendants(SML, "definedName").toList()) {
            val l = dn.getAttribute("localSheetId").toIntOrNull() ?: continue
            if (l == index) dn.parentNode.removeChild(dn) else if (l > index) dn.setAttribute("localSheetId", (l - 1).toString())
        }
        wb.descendants(SML, "workbookView").forEach { it.setAttribute("activeTab", "0"); it.removeAttribute("firstSheet") }
        dropCalcChain()
        refreshSheets()
        afterEdit()
    }

    // ================================================================== filas y columnas: ocultar y alto

    fun setRowsHidden(index: Int, r1: Int, r2: Int, hidden: Boolean) {
        for (r in r1..r2) {
            val row = ensureRow(index, r)
            if (hidden) row.setAttribute("hidden", "1") else row.removeAttribute("hidden")
        }
        changed()
    }

    fun setRowHeight(index: Int, r1: Int, r2: Int, heightPt: Float?) {
        for (r in r1..r2) {
            val row = ensureRow(index, r)
            if (heightPt == null) { row.removeAttribute("ht"); row.removeAttribute("customHeight") }
            else { row.setAttribute("ht", "%.2f".format(Locale.ROOT, heightPt.coerceIn(2f, 409f))); row.setAttribute("customHeight", "1") }
        }
        changed()
    }

    private fun ensureRow(index: Int, r: Int): Element {
        val sd = sheetData(index)
        return rowOrNew(sd, r + 1)
    }

    private fun rowHeights(index: Int): Map<Int, Float> = sheetData(index).childElements()
        .filter { it.getAttribute("customHeight") == "1" || it.getAttribute("customHeight") == "true" }
        .mapNotNull { r -> val n = r.getAttribute("r").toIntOrNull() ?: return@mapNotNull null; r.getAttribute("ht").toFloatOrNull()?.let { (n - 1) to it } }
        .toMap()

    /** Cambia los elementos <col> de las columnas c1..c2 (separándolos de sus grupos si hace falta). */
    private fun editCols(index: Int, c1: Int, c2: Int, change: (Element) -> Unit) {
        val cols = sheetChild(index, "cols") ?: placeInSheet(sheetRoot(index), sheetRoot(index).ownerDocument.createElementNS(SML, "cols"))
        val doc = cols.ownerDocument
        for (n in (c1 + 1)..(c2 + 1)) {
            var target: Element? = null
            for (c in cols.childElements().toList()) {
                val mn = c.getAttribute("min").toIntOrNull() ?: continue; val mx = c.getAttribute("max").toIntOrNull() ?: mn
                if (n !in mn..mx) continue
                if (mn < n) { val a = c.cloneNode(true) as Element; a.setAttribute("max", (n - 1).toString()); cols.insertBefore(a, c) }
                if (mx > n) { val b = c.cloneNode(true) as Element; b.setAttribute("min", (n + 1).toString()); cols.insertBefore(b, c.nextSibling) }
                c.setAttribute("min", n.toString()); c.setAttribute("max", n.toString())
                target = c
            }
            val e = target ?: doc.createElementNS(SML, "col").also {
                it.setAttribute("min", n.toString()); it.setAttribute("max", n.toString()); it.setAttribute("width", "8.43")
                val after = cols.childElements().firstOrNull { x -> (x.getAttribute("min").toIntOrNull() ?: 0) > n }
                if (after != null) cols.insertBefore(it, after) else cols.appendChild(it)
            }
            change(e)
        }
        changed()
    }

    fun setColsHidden(index: Int, c1: Int, c2: Int, hidden: Boolean) =
        editCols(index, c1, c2) { if (hidden) it.setAttribute("hidden", "1") else it.removeAttribute("hidden") }

    /** Autoajustar: el ancho de cada columna según su texto más largo. */
    fun autoFitColumns(index: Int, c1: Int, c2: Int) {
        val calc = Calc()
        val rows = raw(index).keys.map { (it shr 16).toInt() }.distinct()
        val widths = (c1..c2).associateWith { c -> (rows.maxOfOrNull { r -> textAt(index, calc, c, r).length } ?: 0) }
        editCols(index, c1, c2) { e ->
            val c = (e.getAttribute("min").toIntOrNull() ?: 1) - 1
            e.setAttribute("width", "%.2f".format(Locale.ROOT, ((widths[c] ?: 0) * 1.1f + 2f).coerceIn(4f, 80f)))
            e.setAttribute("customWidth", "1")
        }
    }

    // ================================================================== hipervínculos

    private val HL_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink"

    /** Pone un hipervínculo (web, correo o teléfono) en la celda; [text] vacío deja el texto que tenga. */
    fun setHyperlink(index: Int, col: Int, row: Int, url: String, text: String?) {
        val ref = columnName(col) + (row + 1)
        removeHyperlinkInternal(index, ref)
        val part = sheets[index].second
        val target = url.trim().let { u -> if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(u)) u else if ('@' in u) "mailto:$u" else "https://$u" }
        val rid = pkg.rels(part).add(HL_REL, target, external = true)
        val hls = sheetChildOrNew(index, "hyperlinks")
        val h = hls.ownerDocument.createElementNS(SML, "hyperlink")
        h.setAttribute("ref", ref); h.setAttributeNS(Ns.R, "r:id", rid)
        hls.appendChild(h)
        writeInput(index, col, row, text?.takeIf { it.isNotEmpty() } ?: cellInput(index, col, row).ifEmpty { url })
        formatRange(index, CellRange(col, row, col, row), CellFormat(underline = true, fontColor = "0563C1"))
        afterEdit()
    }

    fun removeHyperlink(index: Int, col: Int, row: Int) {
        removeHyperlinkInternal(index, columnName(col) + (row + 1))
        formatRange(index, CellRange(col, row, col, row), CellFormat(underline = false, fontColor = ""))
        changed()
    }

    private fun removeHyperlinkInternal(index: Int, ref: String) {
        val hls = sheetChild(index, "hyperlinks") ?: return
        for (h in hls.childElements().filter { it.getAttribute("ref") == ref }) {
            h.getAttributeNS(Ns.R, "id").takeIf { it.isNotEmpty() }?.let { pkg.rels(sheets[index].second).remove(it) }
            hls.removeChild(h)
        }
        if (hls.childElements().isEmpty()) hls.parentNode.removeChild(hls)
    }

    private fun links(index: Int): Map<Pair<Int, Int>, String> {
        val hls = sheetChild(index, "hyperlinks") ?: return emptyMap()
        val rels = pkg.rels(sheets[index].second)
        return hls.childElements().mapNotNull { h ->
            val r = CellRange.parse(h.getAttribute("ref")) ?: return@mapNotNull null
            val url = h.getAttributeNS(Ns.R, "id").takeIf { it.isNotEmpty() }?.let { rels.byId(it)?.target }
                ?: h.getAttribute("location").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            (r.c1 to r.r1) to url
        }.toMap()
    }

    // ================================================================== proteger hoja

    fun isProtected(index: Int): Boolean = sheetChild(index, "sheetProtection")?.getAttribute("sheet").let { it == "1" || it == "true" }

    fun setProtected(index: Int, on: Boolean) {
        val root = sheetRoot(index)
        sheetChild(index, "sheetProtection")?.let { root.removeChild(it) }
        if (on) {
            val e = root.ownerDocument.createElementNS(SML, "sheetProtection")
            e.setAttribute("sheet", "1"); e.setAttribute("objects", "1"); e.setAttribute("scenarios", "1")
            placeInSheet(root, e)
        }
        changed()
    }

    // ------------------------------------------------------------------ guardar

    /** Pide a Excel que recalcule todas las fórmulas al abrir el libro. */
    internal fun requestFullRecalc() {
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
        var lastSheet = formulaSheet
        REF.replace(part) { m ->
            val (sheetRaw, dc, colS, dr, rowS) = m.destructured
            val sheet = when {
                sheetRaw.isNotEmpty() -> sheetRaw.dropLast(1).removeSurrounding("'").replace("''", "'")
                part.getOrNull(m.range.first - 1) == ':' -> lastSheet      // "Datos!A1:B9": B9 también es de Datos
                else -> formulaSheet
            }
            lastSheet = sheet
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
        var lastSheet = formulaSheet
        REF.replace(part) { m ->
            val (sheetRaw, dc, colS, dr, rowS) = m.destructured
            val sheet = when {
                sheetRaw.isNotEmpty() -> sheetRaw.dropLast(1).removeSurrounding("'").replace("''", "'")
                part.getOrNull(m.range.first - 1) == ':' -> lastSheet      // "Datos!A1:B9": B9 también es de Datos
                else -> formulaSheet
            }
            lastSheet = sheet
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
