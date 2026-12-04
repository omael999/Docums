package com.docufusion.core.office

import com.docufusion.core.docx.Ns
import com.docufusion.core.docx.OoxmlPackage
import com.docufusion.core.docx.childElements
import com.docufusion.core.docx.descendants
import com.docufusion.core.docx.DocxException
import com.docufusion.core.docx.insertAfter
import org.w3c.dom.Element
import java.io.OutputStream
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.Closeable
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.floor

/** Una hoja leída (sólo valores visibles, con negrita y relleno básicos). */
class SheetData(
    val name: String,
    val rows: List<SheetRow>,
    val columnCount: Int,
    val truncated: Boolean,
    val columnWidths: Map<Int, Float>,   // ancho en "caracteres"
)

class SheetRow(val index: Int, val cells: Map<Int, Cell>)

data class Cell(val text: String, val bold: Boolean = false, val fillHex: String? = null, val numeric: Boolean = false)

/**
 * Lector ligero de libros de Excel (.xlsx). Las hojas se leen en streaming (SAX) para que
 * libros grandes no agoten la memoria; se muestra un máximo de [maxRows] filas por hoja.
 */
class XlsxBook private constructor(private val pkg: OoxmlPackage) : Closeable {
    private val main = pkg.mainDocumentPart()
    val sheets: List<Pair<String, String>>  // nombre, parte
    private val shared: List<String>
    private val styles: List<CellStyle>
    private val date1904: Boolean

    private class CellStyle(val numFmt: Int, val formatCode: String?, val bold: Boolean, val fill: String?)

    companion object {
        fun open(file: File) = XlsxBook(OoxmlPackage.open(file))
        private val BUILTIN_DATE_FORMATS = (14..22).toSet() + setOf(45, 46, 47)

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
                // Texto de todas las <t>, excepto las de guía fonética (rPh)
                si.descendants(SML, "t").filter { (it.parentNode as? org.w3c.dom.Element)?.localName != "rPh" }
                    .joinToString("") { it.textContent ?: "" }
            }
        } ?: emptyList()
        styles = readStyles(rels.all().firstOrNull { it.type.endsWith("/styles") }?.let { pkg.resolve(it.targetPart) })
    }

    private fun readStyles(part: String?): List<CellStyle> {
        if (part == null) return emptyList()
        val root = pkg.xml(part).documentElement
        val fmts = root.descendants(SML, "numFmt").associate { it.getAttribute("numFmtId").toIntOrNull() to it.getAttribute("formatCode") }
        val fonts = root.descendants(SML, "fonts").firstOrNull()?.childElements()?.map { f -> f.childElements().any { it.localName == "b" && it.getAttribute("val") != "0" } }.orEmpty()
        val fills = root.descendants(SML, "fills").firstOrNull()?.childElements()?.map { f ->
            f.descendants(SML, "fgColor").firstOrNull()?.getAttribute("rgb")?.takeIf { it.length == 8 }?.substring(2)
        }.orEmpty()
        val xfs = root.descendants(SML, "cellXfs").firstOrNull()?.childElements().orEmpty()
        return xfs.map { xf ->
            val id = xf.getAttribute("numFmtId").toIntOrNull() ?: 0
            CellStyle(id, fmts[id], fonts.getOrNull(xf.getAttribute("fontId").toIntOrNull() ?: 0) ?: false,
                fills.getOrNull(xf.getAttribute("fillId").toIntOrNull() ?: 0))
        }
    }

    fun readSheet(index: Int, maxRows: Int = 3000): SheetData {
        val (name, part) = sheets[index]
        val rows = ArrayList<SheetRow>()
        val widths = HashMap<Int, Float>()
        var maxCol = 0
        var truncated = false

        val handler = object : DefaultHandler() {
            var rowIndex = 0
            var cells = HashMap<Int, Cell>()
            var cellRef = ""; var cellType = ""; var cellStyle = 0
            var nextCol = 0
            val text = StringBuilder()
            var inValue = false; var inInline = false; var inFormula = false
            var value: String? = null
            var formula: String? = null

            override fun startElement(uri: String?, local: String?, qName: String?, a: Attributes) {
                when (local ?: qName?.substringAfter(':')) {
                    "row" -> {
                        rowIndex = (a.getValue("r")?.toIntOrNull() ?: (rowIndex + 1))
                        cells = HashMap(); nextCol = 0
                        if (rows.size >= maxRows) { truncated = true; throw StopParsing() }
                    }
                    "c" -> {
                        cellRef = a.getValue("r") ?: ""
                        cellType = a.getValue("t") ?: ""
                        cellStyle = a.getValue("s")?.toIntOrNull() ?: 0
                        value = null; formula = null
                    }
                    "f" -> { inFormula = true; text.setLength(0) }
                    "v" -> { inValue = true; text.setLength(0) }
                    "is" -> { inInline = true; text.setLength(0) }
                    "t" -> if (!inInline) text.setLength(0)
                    "col" -> {
                        val min = a.getValue("min")?.toIntOrNull() ?: return
                        val max = a.getValue("max")?.toIntOrNull() ?: min
                        val w = a.getValue("width")?.toFloatOrNull() ?: return
                        for (c in min..minOf(max, min + 200)) widths[c - 1] = w
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inValue || inInline || inFormula) text.appendRange(ch, start, start + length)
            }

            override fun endElement(uri: String?, local: String?, qName: String?) {
                when (local ?: qName?.substringAfter(':')) {
                    "v" -> { value = text.toString(); inValue = false }
                    "f" -> { formula = text.toString(); inFormula = false }
                    "is" -> { value = text.toString(); inInline = false }
                    "c" -> {
                        val col = if (cellRef.isNotEmpty()) columnIndex(cellRef) else nextCol
                        nextCol = col + 1
                        val raw = value
                        if (raw.isNullOrEmpty() && !formula.isNullOrEmpty()) {
                            cells[col] = Cell("=$formula", styles.getOrNull(cellStyle)?.bold == true, styles.getOrNull(cellStyle)?.fill)
                            if (col + 1 > maxCol) maxCol = col + 1
                        } else if (raw != null) {
                            val st = styles.getOrNull(cellStyle)
                            val (txt, numeric) = formatCell(raw, cellType, st)
                            if (txt.isNotEmpty() || st?.fill != null) {
                                cells[col] = Cell(txt, st?.bold == true, st?.fill, numeric)
                                if (col + 1 > maxCol) maxCol = col + 1
                            }
                        }
                    }
                    "row" -> if (cells.isNotEmpty()) rows.add(SheetRow(rowIndex - 1, cells))
                }
            }
        }
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        try {
            pkg.stream(part).use { factory.newSAXParser().parse(it, handler) }
        } catch (e: StopParsing) { /* límite de filas */ }
        return SheetData(name, rows, maxOf(maxCol, 1), truncated, widths)
    }

    private class StopParsing : RuntimeException()

    private fun formatCell(raw: String, type: String, st: CellStyle?): Pair<String, Boolean> = when (type) {
        "s" -> (shared.getOrNull(raw.toIntOrNull() ?: -1) ?: "") to false
        "b" -> (if (raw == "1") "VERDADERO" else "FALSO") to false
        "str", "inlineStr", "e" -> raw to false
        else -> {
            val d = raw.toDoubleOrNull()
            when {
                d == null -> raw to false
                st != null && isDateFormat(st) -> formatDate(d, st) to true
                st?.formatCode?.contains('%') == true || st?.numFmt == 9 || st?.numFmt == 10 ->
                    trimNumber(d * 100) + "%" to true
                else -> trimNumber(d) to true
            }
        }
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
        val s = "%.10g".format(java.util.Locale.ROOT, d).trimEnd('0').trimEnd('.')
        return if ("e" in s) s else s.replace('.', ',')
    }

    // ------------------------------------------------------------------ edición

    var modified = false; private set

    private fun sheetRoot(index: Int): Element = pkg.xml(sheets[index].second).documentElement

    private fun findCell(index: Int, col: Int, row: Int): Element? {
        val ref = columnName(col) + (row + 1)
        val sheetData = sheetRoot(index).childElements().firstOrNull { it.localName == "sheetData" } ?: return null
        val r = sheetData.childElements().firstOrNull { it.getAttribute("r") == (row + 1).toString() } ?: return null
        return r.childElements().firstOrNull { it.localName == "c" && it.getAttribute("r") == ref }
    }

    /** Lo que el usuario escribió en la celda: fórmula (=…), texto o número. */
    fun cellInput(index: Int, col: Int, row: Int): String {
        val c = findCell(index, col, row) ?: return ""
        val f = c.childElements().firstOrNull { it.localName == "f" }?.textContent
        if (!f.isNullOrEmpty()) return "=$f"
        val v = c.childElements().firstOrNull { it.localName == "v" }?.textContent
        return when (c.getAttribute("t")) {
            "s" -> shared.getOrNull(v?.toIntOrNull() ?: -1) ?: ""
            "inlineStr" -> c.descendants(SML, "t").joinToString("") { it.textContent ?: "" }
            "b" -> if (v == "1") "VERDADERO" else "FALSO"
            else -> v?.let { n -> n.toDoubleOrNull()?.let { trimNumber(it) } ?: n } ?: ""
        }
    }

    /**
     * Escribe en una celda. "=SUMA(...)" se guarda como fórmula (Excel la recalcula al abrir),
     * los números como números y el resto como texto. El formato (estilo) de la celda se conserva.
     */
    fun setCell(index: Int, col: Int, row: Int, input: String) {
        val root = sheetRoot(index)
        val doc = root.ownerDocument
        val sheetData = root.childElements().firstOrNull { it.localName == "sheetData" }
            ?: throw DocxException("Hoja sin datos")
        val rowNum = row + 1
        val ref = columnName(col) + rowNum

        // Fila (ordenada)
        val rows = sheetData.childElements().filter { it.localName == "row" }
        var r = rows.firstOrNull { it.getAttribute("r").toIntOrNull() == rowNum }
        if (r == null) {
            r = doc.createElementNS(SML, "row").also { it.setAttribute("r", rowNum.toString()) }
            val after = rows.lastOrNull { (it.getAttribute("r").toIntOrNull() ?: 0) < rowNum }
            if (after == null) sheetData.insertBefore(r, sheetData.firstChild) else sheetData.insertAfter(r, after)
            r.removeAttribute("spans")
        }
        // Celda (ordenada por columna)
        val cells = r.childElements().filter { it.localName == "c" }
        var c = cells.firstOrNull { it.getAttribute("r") == ref }
        if (c == null) {
            if (input.isEmpty()) return
            c = doc.createElementNS(SML, "c").also { it.setAttribute("r", ref) }
            val after = cells.lastOrNull { columnIndex(it.getAttribute("r")) < col }
            if (after == null) r.insertBefore(c, r.firstChild) else r.insertAfter(c, after)
            r.removeAttribute("spans")
        }
        val f = c.childElements().firstOrNull { it.localName == "f" }
        if (f != null && f.getAttribute("t") == "shared" && f.hasAttribute("ref")) {
            throw DocxException("Esta celda define una fórmula compartida por otras celdas; edítala en Excel para no romperlas.")
        }
        // Vaciar contenido anterior
        c.childElements().filter { it.localName in setOf("f", "v", "is") }.forEach { c.removeChild(it) }
        c.removeAttribute("t")
        val trimmed = input.trim()
        val number = trimmed.replace(',', '.').takeIf { Regex("""-?\d+(\.\d+)?([eE][-+]?\d+)?""").matches(it) }?.toDoubleOrNull()
        when {
            input.isEmpty() -> if (!c.hasAttribute("s")) r.removeChild(c)
            trimmed.startsWith("=") && trimmed.length > 1 -> {
                c.appendChild(doc.createElementNS(SML, "f").also { it.textContent = trimmed.drop(1) })
                requestFullRecalc()
            }
            number != null -> c.appendChild(doc.createElementNS(SML, "v").also { it.textContent = trimNumberRaw(number) })
            else -> {
                c.setAttribute("t", "inlineStr")
                val isEl = doc.createElementNS(SML, "is")
                val t = doc.createElementNS(SML, "t")
                t.setAttributeNS(Ns.XML, "xml:space", "preserve")
                t.textContent = input
                isEl.appendChild(t); c.appendChild(isEl)
            }
        }
        dropCalcChain()
        modified = true
    }

    private fun trimNumberRaw(d: Double): String =
        if (abs(d) < 1e15 && d == floor(d)) d.toLong().toString() else d.toString()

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

internal const val SML = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
