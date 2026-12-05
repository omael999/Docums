package com.docufusion.core.convert

import com.docufusion.core.docx.Xml
import com.docufusion.core.docx.childElements
import com.docufusion.core.office.CellRange
import com.docufusion.core.office.Frac
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

/** Texto de un archivo: UTF-8 (con o sin BOM, o UTF-16 con BOM); si no lo es, Windows-1252. */
fun decodeText(bytes: ByteArray): String {
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
    return try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }
}

// ================================================================== TXT y CSV

object TextImport {
    fun toBlocks(text: String): List<RBlock> =
        text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { RBlock.P(RPara(listOf(RRun(it)))) }
}

object CsvImport {
    /** Separador más probable: punto y coma (Europa), coma o tabulador. */
    private fun delimiter(text: String): Char {
        val sample = text.lineSequence().take(20).joinToString("\n")
        var inQ = false
        val counts = HashMap<Char, Int>()
        for (ch in sample) { if (ch == '"') inQ = !inQ; if (!inQ && (ch == ';' || ch == ',' || ch == '\t' || ch == '|')) counts[ch] = (counts[ch] ?: 0) + 1 }
        return counts.maxByOrNull { it.value }?.key ?: ','
    }

    fun parse(text: String): List<List<String>> {
        val d = delimiter(text)
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var inQ = false
        var i = 0
        val t = text.removePrefix("﻿")
        while (i < t.length) {
            val ch = t[i]
            when {
                inQ && ch == '"' && i + 1 < t.length && t[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' && (inQ || cell.isEmpty()) -> inQ = !inQ
                !inQ && ch == d -> { row += cell.toString(); cell.clear() }
                !inQ && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
                    row += cell.toString(); cell.clear(); rows += row; row = ArrayList()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    /** Número escrito a la española ("1.234,5") o a la inglesa ("1234.5"); porcentajes "12%". */
    fun number(s: String, decimalComma: Boolean): Pair<Double, String?>? {
        var v = s.trim()
        if (v.isEmpty() || v.length > 30) return null
        var fmt: String? = null
        if (v.endsWith("%")) { v = v.dropLast(1).trim(); fmt = "0%" }
        v = if (decimalComma) v.replace(".", "").replace(',', '.') else v.replace(",", "")
        if (!Regex("""^[-+]?(\d+\.?\d*|\.\d+)([eE][-+]?\d+)?$""").matches(v)) return null
        val d = v.toDoubleOrNull() ?: return null
        return (if (fmt != null) d / 100 else d) to fmt
    }

    fun toSheet(text: String, name: String): XSheet {
        val d = delimiter(text)
        val rows = parse(text)
        val s = XSheet(name)
        val widths = HashMap<Int, Int>()
        rows.forEachIndexed { r, cols ->
            cols.forEachIndexed { c, raw ->
                if (raw.isEmpty()) return@forEachIndexed
                val n = number(raw, decimalComma = d == ';')
                s[c, r] = if (n != null) XCell(n.first, numFmt = n.second) else XCell(raw, bold = r == 0 && rows.size > 1)
                widths[c] = maxOf(widths[c] ?: 0, raw.length)
            }
        }
        widths.forEach { (c, w) -> s.colWidths[c] = (w + 2).coerceIn(8, 60).toFloat() }
        return s
    }
}

// ================================================================== RTF

/** Lector de RTF: párrafos, negrita, cursiva, subrayado, tamaño, color, fuente, alineación y tablas sencillas. */
object RtfImport {
    private class St(var bold: Boolean = false, var italic: Boolean = false, var under: Boolean = false, var strike: Boolean = false,
                     var sizeHalf: Int = 24, var color: Int = 0, var font: Int = -1, var skip: Boolean = false, var uc: Int = 1) {
        fun copy() = St(bold, italic, under, strike, sizeHalf, color, font, skip, uc)
    }

    fun toBlocks(bytes: ByteArray): List<RBlock> {
        val src = String(bytes, Charsets.ISO_8859_1)
        val blocks = ArrayList<RBlock>()
        val fonts = HashMap<Int, String>()
        val colors = ArrayList<String?>()
        var codepage = Charset.forName("windows-1252")
        val stack = ArrayDeque<St>()
        var st = St()
        var runs = ArrayList<RRun>()
        val text = StringBuilder()
        var align: String? = null
        var inTable = false
        val tableRows = ArrayList<List<List<RPara>>>()
        var curRow = ArrayList<List<RPara>>()
        var curCell = ArrayList<RPara>()
        var destination = ""          // fonttbl, colortbl…
        var fontNum = -1
        val fontName = StringBuilder()
        var r = -1; var g = -1; var b = -1
        val pendingBytes = java.io.ByteArrayOutputStream()

        fun flushBytes() {
            if (pendingBytes.size() > 0) { text.append(String(pendingBytes.toByteArray(), codepage)); pendingBytes.reset() }
        }
        fun flushRun() {
            flushBytes()
            if (text.isEmpty()) return
            runs += RRun(text.toString(), st.bold, st.italic, st.under, st.strike, st.sizeHalf / 2f,
                colors.getOrNull(st.color), fonts[st.font])
            text.clear()
        }
        fun endTable() {
            if (tableRows.isNotEmpty()) blocks += RBlock.Table(tableRows.toList())
            tableRows.clear(); inTable = false
        }
        fun endPara() {
            flushRun()
            val p = RPara(runs.toList(), align)
            runs = ArrayList()
            if (inTable) curCell += p else { if (tableRows.isNotEmpty()) endTable(); blocks += RBlock.P(p) }
        }

        var i = 0
        var skipChars = 0
        while (i < src.length) {
            val ch = src[i]
            when (ch) {
                '{' -> { flushBytes(); flushRun(); stack.addLast(st.copy()); i++ }
                '}' -> {
                    flushBytes()
                    if (destination == "fonttbl" && fontNum >= 0 && fontName.isNotEmpty()) { fonts[fontNum] = fontName.toString().trim().trimEnd(';'); fontName.clear() }
                    flushRun()
                    st = stack.removeLastOrNull() ?: St()
                    if (!st.skip && destination.isNotEmpty() && stack.size <= 1) destination = ""
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= src.length) break
                    val c = src[i]
                    when {
                        c == '\'' -> {                         // \'hh: carácter de la página de códigos
                            val hex = src.substring(i + 1, minOf(i + 3, src.length)); i += 3
                            if (skipChars > 0) { skipChars--; continue }
                            if (!st.skip) hex.toIntOrNull(16)?.let { if (destination == "fonttbl") fontName.append(it.toChar()) else pendingBytes.write(it) }
                        }
                        c == '\\' || c == '{' || c == '}' -> { if (!st.skip) { flushBytes(); text.append(c) }; i++ }
                        c == '~' -> { if (!st.skip) { flushBytes(); text.append(' ') }; i++ }
                        c == '-' || c == '_' -> { if (!st.skip && c == '_') { flushBytes(); text.append('-') }; i++ }
                        c == '*' -> { st.skip = true; i++ }
                        c == '\n' || c == '\r' -> { if (!st.skip) endPara(); i++ }
                        c.isLetter() -> {
                            val start = i
                            while (i < src.length && src[i].isLetter()) i++
                            val word = src.substring(start, i)
                            val ps = i
                            if (i < src.length && (src[i] == '-' || src[i].isDigit())) { i++; while (i < src.length && src[i].isDigit()) i++ }
                            val param = src.substring(ps, i).toIntOrNull()
                            if (i < src.length && src[i] == ' ') i++
                            if (word != "u" && word != "par") flushBytes()
                            when (word) {
                                "fonttbl", "colortbl" -> { destination = word; st.skip = false }
                                "stylesheet", "info", "pict", "object", "header", "headerl", "headerr", "footer", "footerl", "footerr",
                                "footnote", "fldinst", "listtable", "listoverridetable", "themedata", "colorschememapping", "datastore",
                                "latentstyles", "xmlnstbl", "rsidtbl", "generator", "bkmkstart", "bkmkend", "shppict", "nonshppict" -> st.skip = true
                                "ansicpg" -> param?.let { runCatching { codepage = Charset.forName("windows-$it") } }
                                "f" -> if (destination == "fonttbl") fontNum = param ?: -1 else { flushRun(); st.font = param ?: -1 }
                                "red" -> r = param ?: 0; "green" -> g = param ?: 0; "blue" -> b = param ?: 0
                                "b" -> { flushRun(); st.bold = param != 0 }
                                "i" -> { flushRun(); st.italic = param != 0 }
                                "ul" -> { flushRun(); st.under = param != 0 }
                                "ulnone" -> { flushRun(); st.under = false }
                                "strike" -> { flushRun(); st.strike = param != 0 }
                                "fs" -> { flushRun(); st.sizeHalf = param ?: 24 }
                                "cf" -> { flushRun(); st.color = param ?: 0 }
                                "plain" -> { flushRun(); st.bold = false; st.italic = false; st.under = false; st.strike = false; st.sizeHalf = 24; st.color = 0 }
                                "pard" -> { align = null; inTable = false }
                                "ql" -> align = null; "qc" -> align = "center"; "qr" -> align = "right"; "qj" -> align = "both"
                                "par" -> if (!st.skip && destination.isEmpty()) endPara()
                                "line" -> if (!st.skip) text.append('\n')
                                "tab" -> if (!st.skip) text.append('\t')
                                "emdash" -> if (!st.skip) text.append('—'); "endash" -> if (!st.skip) text.append('–')
                                "bullet" -> if (!st.skip) text.append('•')
                                "lquote" -> if (!st.skip) text.append('‘'); "rquote" -> if (!st.skip) text.append('’')
                                "ldblquote" -> if (!st.skip) text.append('“'); "rdblquote" -> if (!st.skip) text.append('”')
                                "u" -> if (!st.skip && param != null) { flushBytes(); text.append((if (param < 0) param + 65536 else param).toChar()); skipChars = st.uc }
                                "uc" -> st.uc = param ?: 1
                                "intbl" -> inTable = true
                                "cell" -> if (!st.skip) { if (text.isNotEmpty() || runs.isNotEmpty()) endPara(); curRow += curCell.toList(); curCell = ArrayList() }
                                "row" -> if (!st.skip) { tableRows += curRow.toList(); curRow = ArrayList() }
                                "page", "sect" -> if (!st.skip && !inTable) endPara()
                            }
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                ';' -> {
                    if (destination == "colortbl") { colors += if (r >= 0) "%02X%02X%02X".format(r, g, b) else null; r = -1; g = -1; b = -1 }
                    else if (destination == "fonttbl") { if (fontNum >= 0) fonts[fontNum] = fontName.toString().trim(); fontName.clear() }
                    else if (!st.skip) { if (skipChars > 0) skipChars-- else pendingBytes.write(';'.code) }
                    i++
                }
                else -> {
                    if (skipChars > 0) skipChars--
                    else if (destination == "fonttbl" && !st.skip) fontName.append(ch)
                    else if (!st.skip && destination.isEmpty()) pendingBytes.write(ch.code and 0xFF)
                    i++
                }
            }
        }
        flushRun()
        if (runs.isNotEmpty()) endPara()
        if (tableRows.isNotEmpty()) endTable()
        return blocks
    }
}

// ================================================================== OpenDocument

private const val TEXT = "urn:oasis:names:tc:opendocument:xmlns:text:1.0"
private const val STYLE = "urn:oasis:names:tc:opendocument:xmlns:style:1.0"
private const val FO = "urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0"
private const val TABLE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
private const val DRAW = "urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
private const val SVG = "urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0"
private const val XLINK = "http://www.w3.org/1999/xlink"
private const val OFFICE = "urn:oasis:names:tc:opendocument:xmlns:office:1.0"
private const val PRES = "urn:oasis:names:tc:opendocument:xmlns:presentation:1.0"

private fun Element.attr(ns: String, name: String): String? = getAttributeNS(ns, name).ifEmpty { null }
private fun Element.desc(ns: String, name: String): List<Element> {
    val nl = getElementsByTagNameNS(ns, name)
    return (0 until nl.length).map { nl.item(it) as Element }
}

/** Estilos de un documento OpenDocument (automáticos y con nombre) con su herencia. */
private class OdfStyles(vararg roots: Element?) {
    class Props(val bold: Boolean?, val italic: Boolean?, val under: Boolean?, val strike: Boolean?, val size: Float?, val color: String?,
                val font: String?, val align: String?, val bg: String?, val parent: String?, val heading: Int?, val colWidth: String?, val numFmt: String?)
    val map = HashMap<String, Props>()
    val listNumbered = HashMap<String, Boolean>()
    init {
        for (root in roots.filterNotNull()) {
            for (s in root.desc(STYLE, "style")) {
                val name = s.attr(STYLE, "name") ?: continue
                val tp = s.childElements().firstOrNull { it.localName == "text-properties" }
                val pp = s.childElements().firstOrNull { it.localName == "paragraph-properties" }
                val cp = s.childElements().firstOrNull { it.localName == "table-cell-properties" }
                val col = s.childElements().firstOrNull { it.localName == "table-column-properties" }
                val weight = tp?.attr(FO, "font-weight")
                val align = when (pp?.attr(FO, "text-align")) { "center" -> "center"; "end", "right" -> "right"; "justify" -> "both"; "start", "left" -> "left"; else -> null }
                val color = tp?.attr(FO, "color")?.removePrefix("#")?.uppercase()?.takeIf { it.length == 6 }
                val bg = (cp?.attr(FO, "background-color") ?: pp?.attr(FO, "background-color"))?.removePrefix("#")?.uppercase()?.takeIf { it.length == 6 }
                val display = s.attr(STYLE, "display-name") ?: name
                val heading = Regex("""(?i)heading[ _]*(?:_20_)?(\d)""").find(display.replace("_20_", " "))?.groupValues?.get(1)?.toIntOrNull()
                    ?: s.attr(STYLE, "default-outline-level")?.toIntOrNull()
                map[name] = Props(
                    weight?.let { it == "bold" || (it.toIntOrNull() ?: 400) >= 600 },
                    tp?.attr(FO, "font-style")?.let { it == "italic" || it == "oblique" },
                    tp?.attr(STYLE, "text-underline-style")?.let { it != "none" },
                    tp?.attr(STYLE, "text-line-through-style")?.let { it != "none" },
                    Units.toPt(tp?.attr(FO, "font-size")), color, tp?.attr(STYLE, "font-name"), align, bg,
                    s.attr(STYLE, "parent-style-name"), heading, col?.attr(STYLE, "column-width"), s.attr(STYLE, "data-style-name"),
                )
            }
            for (l in root.desc(TEXT, "list-style")) {
                val name = l.attr(STYLE, "name") ?: continue
                listNumbered[name] = l.childElements().firstOrNull()?.localName == "list-level-style-number"
            }
        }
    }
    fun <T> get(name: String?, f: (Props) -> T?): T? {
        var n = name; var guard = 0
        while (n != null && guard++ < 10) { val p = map[n] ?: return null; f(p)?.let { return it }; n = p.parent }
        return null
    }
}

private fun odfRun(text: String, style: String?, outer: String?, st: OdfStyles) = RRun(
    text,
    st.get(style) { it.bold } ?: st.get(outer) { it.bold } ?: false,
    st.get(style) { it.italic } ?: st.get(outer) { it.italic } ?: false,
    st.get(style) { it.under } ?: st.get(outer) { it.under } ?: false,
    st.get(style) { it.strike } ?: st.get(outer) { it.strike } ?: false,
    st.get(style) { it.size } ?: st.get(outer) { it.size },
    st.get(style) { it.color } ?: st.get(outer) { it.color },
    st.get(style) { it.font } ?: st.get(outer) { it.font },
)

/** Recorre un text:p / text:h juntando trozos con su formato. */
private fun odfRuns(p: Element, st: OdfStyles): List<RRun> {
    val pStyle = p.attr(TEXT, "style-name")
    val out = ArrayList<RRun>()
    fun walk(n: Node, span: String?) {
        when (n.nodeType) {
            Node.TEXT_NODE -> n.nodeValue?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }?.let { out += odfRun(it, span, pStyle, st) }
            Node.ELEMENT_NODE -> {
                val e = n as Element
                when (e.localName) {
                    "span" -> { var c = e.firstChild; while (c != null) { walk(c, e.attr(TEXT, "style-name") ?: span); c = c.nextSibling } }
                    "s" -> out += odfRun(" ".repeat(e.attr(TEXT, "c")?.toIntOrNull() ?: 1), span, pStyle, st)
                    "tab" -> out += odfRun("\t", span, pStyle, st)
                    "line-break" -> out += odfRun("\n", span, pStyle, st)
                    "note", "annotation", "bookmark-start", "bookmark-end", "soft-page-break", "frame" -> {}
                    else -> { var c = e.firstChild; while (c != null) { walk(c, span); c = c.nextSibling } }
                }
            }
        }
    }
    var c = p.firstChild
    while (c != null) { walk(c, null); c = c.nextSibling }
    // Une trozos vecinos con el mismo formato
    val merged = ArrayList<RRun>()
    for (r in out) { val l = merged.lastOrNull(); if (l != null && l.copy(text = "") == r.copy(text = "")) merged[merged.size - 1] = l.copy(text = l.text + r.text) else merged += r }
    return merged
}

private fun odfPara(p: Element, st: OdfStyles, list: Char? = null, level: Int = 0): RPara {
    val style = p.attr(TEXT, "style-name")
    val heading = if (p.localName == "h") p.attr(TEXT, "outline-level")?.toIntOrNull() ?: 1 else st.get(style) { it.heading } ?: 0
    return RPara(odfRuns(p, st), st.get(style) { it.align }, heading, list, level)
}

object OdtImport {
    fun toBlocks(file: File): List<RBlock> = ZipFile(file).use { z ->
        fun xml(name: String) = z.getEntry(name)?.let { e -> z.getInputStream(e).use { Xml.parse(it.readBytes()).documentElement } }
        val content = xml("content.xml") ?: throw IllegalArgumentException("No es un documento OpenDocument válido")
        val st = OdfStyles(xml("styles.xml"), content)
        val textRoot = content.desc(OFFICE, "text").firstOrNull() ?: return@use emptyList()
        val out = ArrayList<RBlock>()

        fun image(frame: Element): RBlock.Image? {
            val img = frame.childElements().firstOrNull { it.localName == "image" } ?: return null
            val href = img.attr(XLINK, "href") ?: return null
            val entry = z.getEntry(href) ?: return null
            val bytes = z.getInputStream(entry).use { it.readBytes() }
            val w = Units.toEmu(frame.attr(SVG, "width")) ?: 3_600_000L
            val h = Units.toEmu(frame.attr(SVG, "height")) ?: 2_700_000L
            return RBlock.Image(bytes, href.substringAfterLast('.', "png"), w, h)
        }

        fun block(e: Element, listChar: Char? = null, level: Int = 0, into: MutableList<RBlock> = out) {
            when (e.localName) {
                "p", "h" -> {
                    into += RBlock.P(odfPara(e, st, listChar, level))
                    // Imágenes dentro del párrafo
                    for (f in e.desc(DRAW, "frame")) image(f)?.let { into += it }
                }
                "list" -> {
                    val name = e.attr(TEXT, "style-name")
                    val ch = listChar ?: if (name != null && st.listNumbered[name] == true) '1' else '•'
                    for (item in e.childElements().filter { it.localName == "list-item" || it.localName == "list-header" })
                        for (c in item.childElements()) block(c, ch, if (c.localName == "list") level + 1 else level, into)
                }
                "table" -> {
                    val rows = ArrayList<List<List<RPara>>>()
                    fun rowsIn(el: Element) {
                        for (r in el.childElements()) when (r.localName) {
                            "table-row" -> rows += r.childElements().filter { it.localName == "table-cell" || it.localName == "covered-table-cell" }.map { cell ->
                                cell.childElements().filter { it.localName == "p" || it.localName == "h" }.map { odfPara(it, st) }
                            }
                            "table-header-rows", "table-rows", "table-row-group" -> rowsIn(r)
                        }
                    }
                    rowsIn(e)
                    into += RBlock.Table(rows)
                }
                "section", "index-body", "table-of-content" -> e.childElements().forEach { block(it, listChar, level, into) }
            }
        }
        textRoot.childElements().forEach { block(it) }
        out
    }
}

object OdsImport {
    private val REF = Regex("""\[\$?'?([^\].']*?)'?\.(\$?[A-Z]+\$?\d+)(?::\$?'?([^\].']*?)'?\.(\$?[A-Z]+\$?\d+))?\]""")

    /** Fórmula de OpenDocument ("of:=SUM([.A1:.A3])") a la de .xlsx ("SUM(A1:A3)"). */
    fun formula(f: String): String {
        var s = f.removePrefix("of:").removePrefix("oooc:").removePrefix("msoxl:").removePrefix("=")
        s = REF.replace(s) { m ->
            val sheet = m.groupValues[1]
            val a = m.groupValues[2]; val b = m.groupValues[4]
            val prefix = if (sheet.isNotEmpty()) (if (Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(sheet)) sheet else "'" + sheet.replace("'", "''") + "'") + "!" else ""
            prefix + a + (if (b.isNotEmpty()) ":$b" else "")
        }
        // Separador de argumentos ';' -> ',' fuera de comillas
        val sb = StringBuilder(); var inQ = false
        for (ch in s) { if (ch == '"') inQ = !inQ; sb.append(if (!inQ && ch == ';') ',' else ch) }
        return sb.toString()
    }

    private fun dateSerial(iso: String): Double? = runCatching {
        val d = java.time.LocalDateTime.parse(if (iso.length == 10) iso + "T00:00:00" else iso.take(19))
        val base = java.time.LocalDateTime.of(1899, 12, 30, 0, 0)
        java.time.Duration.between(base, d).seconds / 86400.0
    }.getOrNull()

    fun toSheets(file: File): List<XSheet> = ZipFile(file).use { z ->
        fun xml(name: String) = z.getEntry(name)?.let { e -> z.getInputStream(e).use { Xml.parse(it.readBytes()).documentElement } }
        val content = xml("content.xml") ?: throw IllegalArgumentException("No es una hoja OpenDocument válida")
        val st = OdfStyles(xml("styles.xml"), content)
        content.desc(TABLE, "table").filter { (it.parentNode as? Element)?.localName == "spreadsheet" }.map { t ->
            val sheet = XSheet(t.attr(TABLE, "name") ?: "Hoja")
            var col = 0
            for (c in t.desc(TABLE, "table-column")) {
                val rep = (c.attr(TABLE, "number-columns-repeated")?.toIntOrNull() ?: 1).coerceAtMost(256)
                val w = st.get(c.attr(TABLE, "style-name")) { it.colWidth }?.let { Units.toPt(it) }
                repeat(rep) { if (w != null && col < 256) sheet.colWidths[col] = (w / 5.25f).coerceIn(2f, 120f); col++ }
            }
            var r = 0
            val rows = t.desc(TABLE, "table-row")
            for (row in rows) {
                val rowRep = row.attr(TABLE, "number-rows-repeated")?.toIntOrNull() ?: 1
                val cells = row.childElements().filter { it.localName == "table-cell" || it.localName == "covered-table-cell" }
                val hasData = cells.any { it.localName == "table-cell" && (it.hasAttributeNS(OFFICE, "value-type") || it.hasAttributeNS(TABLE, "formula")) }
                if (!hasData) { r += rowRep.coerceAtMost(100000); if (r > 100000) break; continue }
                repeat(rowRep.coerceAtMost(1000)) {
                    var c = 0
                    for (cell in cells) {
                        val rep = (cell.attr(TABLE, "number-columns-repeated")?.toIntOrNull() ?: 1)
                        if (cell.localName == "table-cell") {
                            val type = cell.attr(OFFICE, "value-type")
                            val f = cell.attr(TABLE, "formula")
                            val styleName = cell.attr(TABLE, "style-name")
                            val text = cell.childElements().filter { it.localName == "p" }.joinToString("\n") { p -> odfRuns(p, st).joinToString("") { it.text } }
                            val value: Any? = when (type) {
                                "float", "percentage", "currency" -> cell.attr(OFFICE, "value")?.toDoubleOrNull()
                                "date" -> cell.attr(OFFICE, "date-value")?.let { dateSerial(it) }
                                "time" -> cell.attr(OFFICE, "time-value")?.let { Regex("""PT(\d+)H(\d+)M([\d.]+)S""").find(it)?.destructured
                                    ?.let { (h, m, s) -> (h.toInt() * 3600 + m.toInt() * 60 + s.toDouble()) / 86400 } }
                                "boolean" -> cell.attr(OFFICE, "boolean-value") == "true"
                                "string" -> text
                                else -> text.ifEmpty { null }
                            }
                            val fmt = when (type) { "percentage" -> "0.00%"; "currency" -> "#,##0.00 €"; "date" -> "dd/mm/yyyy"; "time" -> "hh:mm"; else -> null }
                            if (value != null || f != null) {
                                val cellObj = XCell(value, f?.let { formula(it) },
                                    bold = st.get(styleName) { it.bold } ?: false, italic = st.get(styleName) { it.italic } ?: false,
                                    fill = st.get(styleName) { it.bg }, color = st.get(styleName) { it.color }, numFmt = fmt)
                                for (k in 0 until rep.coerceAtMost(256)) sheet[c + k, r] = cellObj
                            }
                            val cs = cell.attr(TABLE, "number-columns-spanned")?.toIntOrNull() ?: 1
                            val rs = cell.attr(TABLE, "number-rows-spanned")?.toIntOrNull() ?: 1
                            if (cs > 1 || rs > 1) sheet.merges += CellRange(c, r, c + cs - 1, r + rs - 1)
                        }
                        c += rep
                        if (c > 16384) break
                    }
                    r++
                }
            }
            sheet
        }
    }
}

/** Una diapositiva leída de OpenDocument: cuadros de texto e imágenes con su posición. */
class ImportedSlide(val shapes: List<ImportedShape>, val background: String? = null)

sealed class ImportedShape(val frame: Frac) {
    class Text(frame: Frac, val paras: List<RPara>, val fill: String? = null) : ImportedShape(frame)
    class Picture(frame: Frac, val bytes: ByteArray, val ext: String, val wPx: Int, val hPx: Int) : ImportedShape(frame)
}

class ImportedDeck(val widthEmu: Long, val heightEmu: Long, val slides: List<ImportedSlide>)

object OdpImport {
    fun read(file: File): ImportedDeck = ZipFile(file).use { z ->
        fun xml(name: String) = z.getEntry(name)?.let { e -> z.getInputStream(e).use { Xml.parse(it.readBytes()).documentElement } }
        val content = xml("content.xml") ?: throw IllegalArgumentException("No es una presentación OpenDocument válida")
        val stylesRoot = xml("styles.xml")
        val st = OdfStyles(stylesRoot, content)
        // Tamaño de la diapositiva: el del diseño de página del patrón que usa la primera diapositiva
        val firstMaster = content.desc(DRAW, "page").firstOrNull()?.attr(DRAW, "master-page-name")
        val masterLayout = stylesRoot?.desc(STYLE, "master-page")?.firstOrNull { it.attr(STYLE, "name") == firstMaster }?.attr(STYLE, "page-layout-name")
            ?: stylesRoot?.desc(STYLE, "master-page")?.firstOrNull()?.attr(STYLE, "page-layout-name")
        val layout = stylesRoot?.desc(STYLE, "page-layout")?.firstOrNull { it.attr(STYLE, "name") == masterLayout }
            ?.childElements()?.firstOrNull { it.localName == "page-layout-properties" }
            ?: stylesRoot?.desc(STYLE, "page-layout-properties")?.firstOrNull()
        val w = Units.toEmu(layout?.attr(FO, "page-width")) ?: 10_080_000L
        val h = Units.toEmu(layout?.attr(FO, "page-height")) ?: 5_670_000L
        val slides = content.desc(DRAW, "page").map { page ->
            val shapes = ArrayList<ImportedShape>()
            fun frac(e: Element): Frac? {
                val x = Units.toEmu(e.attr(SVG, "x")) ?: 0L; val y = Units.toEmu(e.attr(SVG, "y")) ?: 0L
                val ew = Units.toEmu(e.attr(SVG, "width")) ?: return null; val eh = Units.toEmu(e.attr(SVG, "height")) ?: return null
                return Frac(x.toFloat() / w, y.toFloat() / h, ew.toFloat() / w, eh.toFloat() / h)
            }
            fun paras(box: Element, cls: String?): List<RPara> {
                val defSize = when (cls) { "title" -> 40f; "subtitle" -> 28f; "outline" -> 24f; else -> null }
                val out = ArrayList<RPara>()
                fun walk(e: Element, list: Char?, level: Int) {
                    when (e.localName) {
                        "p", "h" -> {
                            val p = odfPara(e, st, list, level)
                            out += p.copy(runs = p.runs.map { if (it.sizePt == null && defSize != null) it.copy(sizePt = defSize) else it })
                        }
                        "list" -> {
                            val name = e.attr(TEXT, "style-name")
                            val ch = if (cls == "outline" || list != null || name != null) (if (name != null && st.listNumbered[name] == true) '1' else '•') else '•'
                            for (item in e.childElements()) for (c in item.childElements()) walk(c, ch, if (c.localName == "list") level + 1 else level)
                        }
                    }
                }
                box.childElements().forEach { walk(it, null, 0) }
                return out
            }
            for (e in page.childElements()) {
                val f = frac(e) ?: continue
                when (e.localName) {
                    "frame" -> {
                        val cls = e.attr(PRES, "class")
                        val tb = e.childElements().firstOrNull { it.localName == "text-box" }
                        val img = e.childElements().firstOrNull { it.localName == "image" }
                        when {
                            tb != null -> { val ps = paras(tb, cls); if (ps.any { it.text.isNotBlank() }) shapes += ImportedShape.Text(f, ps) }
                            img != null -> img.attr(XLINK, "href")?.let { href -> z.getEntry(href)?.let { en ->
                                val bytes = z.getInputStream(en).use { it.readBytes() }
                                shapes += ImportedShape.Picture(f, bytes, href.substringAfterLast('.', "png"), 800, 600)
                            } }
                        }
                    }
                    "custom-shape", "rect", "ellipse" -> {
                        val ps = paras(e, null)
                        val fill = st.get(e.attr(DRAW, "style-name")) { it.bg }
                        if (ps.any { it.text.isNotBlank() }) shapes += ImportedShape.Text(f, ps, fill)
                    }
                }
            }
            ImportedSlide(shapes)
        }
        ImportedDeck(w, h, slides)
    }
}
