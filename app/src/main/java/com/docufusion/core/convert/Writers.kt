package com.docufusion.core.convert

import com.docufusion.core.docx.BlankDocx
import com.docufusion.core.office.CellRange
import com.docufusion.core.office.XlsxBook
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun ZipOutputStream.put(name: String, text: String) = put(name, text.toByteArray(Charsets.UTF_8))
private fun ZipOutputStream.put(name: String, bytes: ByteArray) { putNextEntry(ZipEntry(name)); write(bytes); closeEntry() }

private fun imageType(ext: String) = when (ext.lowercase()) {
    "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "bmp" -> "image/bmp"
    "tif", "tiff" -> "image/tiff"; "emf" -> "image/x-emf"; "wmf" -> "image/x-wmf"; "svg" -> "image/svg+xml"; else -> "image/png"
}

/** Crea un .docx a partir de bloques con formato (párrafos, títulos, listas, tablas e imágenes). */
object DocxWriter {
    fun write(blocks: List<RBlock>, out: OutputStream, page: PageSpec? = null) {
        // Ancho útil: A4 con márgenes de 2,5 cm si no se indica otra página
        val TEXT_WIDTH_TW = page?.let { (it.widthTw - it.left - it.right).coerceAtLeast(1440) } ?: 9072
        var breakNext = false
        val parts = BlankDocx.parts().toMutableMap()
        val media = LinkedHashMap<String, ByteArray>()
        val rels = StringBuilder()
        var docPr = 1
        val body = StringBuilder()

        fun run(r: RRun): String {
            if (r.text.isEmpty()) return ""
            val pr = StringBuilder()
            r.font?.let { pr.append("""<w:rFonts w:ascii="${esc(it)}" w:hAnsi="${esc(it)}" w:cs="${esc(it)}"/>""") }
            if (r.bold) pr.append("<w:b/><w:bCs/>")
            if (r.italic) pr.append("<w:i/><w:iCs/>")
            if (r.strike) pr.append("<w:strike/>")
            r.color?.let { pr.append("""<w:color w:val="$it"/>""") }
            r.sizePt?.let { val hp = (it * 2).toInt().coerceIn(2, 3276); pr.append("""<w:sz w:val="$hp"/><w:szCs w:val="$hp"/>""") }
            if (r.underline) pr.append("""<w:u w:val="single"/>""")
            val sb = StringBuilder("<w:r>")
            if (pr.isNotEmpty()) sb.append("<w:rPr>").append(pr).append("</w:rPr>")
            val pieces = r.text.split('\n')
            pieces.forEachIndexed { i, line ->
                if (i > 0) sb.append("<w:br/>")
                line.split('\t').forEachIndexed { k, t ->
                    if (k > 0) sb.append("<w:tab/>")
                    if (t.isNotEmpty()) sb.append("""<w:t xml:space="preserve">${esc(t)}</w:t>""")
                }
            }
            return sb.append("</w:r>").toString()
        }

        fun para(p: RPara): String {
            val pr = StringBuilder()
            when {
                p.heading in 1..3 -> pr.append("""<w:pStyle w:val="Heading${p.heading}"/>""")
                p.heading > 3 -> pr.append("""<w:pStyle w:val="Heading3"/>""")
                p.list != null -> pr.append("""<w:pStyle w:val="ListParagraph"/>""")
            }
            if (breakNext) { pr.append("<w:pageBreakBefore/>"); breakNext = false }
            if (p.list != null) pr.append("""<w:numPr><w:ilvl w:val="${p.level.coerceIn(0, 8)}"/><w:numId w:val="${if (p.list == '1') 2 else 1}"/></w:numPr>""")
            p.borderBottom?.let { pr.append("""<w:pBdr><w:bottom w:val="single" w:sz="8" w:space="4" w:color="$it"/></w:pBdr>""") }
            p.shade?.let { pr.append("""<w:shd w:val="clear" w:color="auto" w:fill="$it"/>""") }
            if (p.spaceBeforePt != null || p.spaceAfterPt != null || p.lineSpacing != null) {
                pr.append("<w:spacing")
                p.spaceBeforePt?.let { pr.append(""" w:before="${(it * 20).toInt().coerceIn(0, 31680)}"""") }
                p.spaceAfterPt?.let { pr.append(""" w:after="${(it * 20).toInt().coerceIn(0, 31680)}"""") }
                p.lineSpacing?.let { pr.append(""" w:line="${(it * 240).toInt().coerceIn(120, 2400)}" w:lineRule="auto"""") }
                pr.append("/>")
            }
            if (p.indentLeftPt != 0f || p.firstLinePt != 0f) {
                pr.append("<w:ind")
                if (p.indentLeftPt != 0f) pr.append(""" w:left="${(p.indentLeftPt * 20).toInt().coerceIn(-31680, 31680)}"""")
                if (p.firstLinePt > 0f) pr.append(""" w:firstLine="${(p.firstLinePt * 20).toInt().coerceAtMost(31680)}"""")
                else if (p.firstLinePt < 0f) pr.append(""" w:hanging="${(-p.firstLinePt * 20).toInt().coerceAtMost(31680)}"""")
                pr.append("/>")
            }
            p.align?.let { a -> if (a != "left") pr.append("""<w:jc w:val="${if (a == "both") "both" else a}"/>""") }
            return "<w:p>" + (if (pr.isNotEmpty()) "<w:pPr>$pr</w:pPr>" else "") + p.runs.joinToString("") { run(it) } + "</w:p>"
        }

        fun pendingBreak() { if (breakNext) { body.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>"""); breakNext = false } }
        for (b in blocks) when (b) {
            is RBlock.PageBreak -> { if (breakNext) pendingBreak(); breakNext = body.isNotEmpty() }
            is RBlock.P -> body.append(para(b.para))
            is RBlock.Table -> {
                pendingBreak()
                val cols = b.rows.maxOfOrNull { it.size } ?: 0
                if (cols == 0) continue
                val w = TEXT_WIDTH_TW / cols
                val widths = b.colsTw?.takeIf { it.size == cols && it.all { x -> x > 0 } } ?: List(cols) { w }
                body.append("""<w:tbl><w:tblPr><w:tblStyle w:val="TableGrid"/><w:tblW w:w="0" w:type="auto"/><w:tblLook w:val="04A0" w:firstRow="1" w:lastRow="0" w:firstColumn="1" w:lastColumn="0" w:noHBand="0" w:noVBand="1"/></w:tblPr><w:tblGrid>""")
                widths.forEach { body.append("""<w:gridCol w:w="$it"/>""") }
                body.append("</w:tblGrid>")
                for (row in b.rows) {
                    body.append("<w:tr>")
                    for (c in 0 until cols) {
                        body.append("""<w:tc><w:tcPr><w:tcW w:w="${widths[c]}" w:type="dxa"/></w:tcPr>""")
                        val ps = row.getOrNull(c).orEmpty()
                        if (ps.isEmpty()) body.append("<w:p/>") else ps.forEach { body.append(para(it)) }
                        body.append("</w:tc>")
                    }
                    body.append("</w:tr>")
                }
                body.append("</w:tbl>")
            }
            is RBlock.Image -> {
                pendingBreak()
                val ext = b.ext.lowercase().let { if (it == "jpeg") "jpg" else it }
                val name = "media/imagen${media.size + 1}.$ext"
                media["word/$name"] = b.bytes
                val rid = "rIdImg${media.size}"
                rels.append("""<Relationship Id="$rid" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="$name"/>""")
                // Como mucho el ancho de la página
                val maxW = TEXT_WIDTH_TW * 635L
                val k = if (b.widthEmu > maxW) maxW.toDouble() / b.widthEmu else 1.0
                val cx = (b.widthEmu * k).toLong().coerceAtLeast(12700); val cy = (b.heightEmu * k).toLong().coerceAtLeast(12700)
                val id = docPr++
                body.append("""<w:p><w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/><wp:effectExtent l="0" t="0" r="0" b="0"/>""" +
                    """<wp:docPr id="$id" name="Imagen $id"/><wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect="1"/></wp:cNvGraphicFramePr>""" +
                    """<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic><pic:nvPicPr><pic:cNvPr id="$id" name="imagen.$ext"/><pic:cNvPicPr/></pic:nvPicPr>""" +
                    """<pic:blipFill><a:blip r:embed="$rid"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>""" +
                    """</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>""")
            }
        }
        if (body.isEmpty()) body.append("<w:p/>")

        val blankDoc = parts.getValue("word/document.xml")
        val sect = page?.let { pg ->
            """<w:sectPr><w:pgSz w:w="${pg.widthTw}" w:h="${pg.heightTw}"${if (pg.widthTw > pg.heightTw) " w:orient=\"landscape\"" else ""}/>""" +
                """<w:pgMar w:top="${pg.top}" w:right="${pg.right}" w:bottom="${pg.bottom}" w:left="${pg.left}" w:header="${(pg.top / 2).coerceAtLeast(200)}" w:footer="${(pg.bottom / 2).coerceAtLeast(200)}" w:gutter="0"/>""" +
                """<w:cols w:space="708"/><w:docGrid w:linePitch="360"/></w:sectPr>"""
        } ?: blankDoc.substring(blankDoc.indexOf("<w:sectPr"), blankDoc.indexOf("</w:body>"))
        parts["word/document.xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>$body$sect</w:body></w:document>"""
        // Listas: 1 = viñetas, 2 = numerada
        val lvls = { fmt: String ->
            (0..8).joinToString("") { l ->
                val text = if (fmt == "bullet") listOf("•", "◦", "▪")[l % 3] else "%${l + 1}."
                """<w:lvl w:ilvl="$l"><w:start w:val="1"/><w:numFmt w:val="${if (fmt == "bullet") "bullet" else listOf("decimal", "lowerLetter", "lowerRoman")[l % 3]}"/><w:lvlText w:val="$text"/><w:lvlJc w:val="left"/><w:pPr><w:ind w:left="${720 + 360 * l}" w:hanging="360"/></w:pPr>${if (fmt == "bullet") """<w:rPr><w:rFonts w:ascii="Arial" w:hAnsi="Arial"/></w:rPr>""" else ""}</w:lvl>"""
            }
        }
        parts["word/numbering.xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:abstractNum w:abstractNumId="0"><w:multiLevelType w:val="hybridMultilevel"/>${lvls("bullet")}</w:abstractNum><w:abstractNum w:abstractNumId="1"><w:multiLevelType w:val="hybridMultilevel"/>${lvls("decimal")}</w:abstractNum><w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num><w:num w:numId="2"><w:abstractNumId w:val="1"/></w:num></w:numbering>"""
        rels.append("""<Relationship Id="rIdNum" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>""")
        parts["word/_rels/document.xml.rels"] = parts.getValue("word/_rels/document.xml.rels").replace("</Relationships>", "$rels</Relationships>")
        val ct = StringBuilder("""<Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>""")
        val types = parts.getValue("[Content_Types].xml")
        for (ext in media.keys.map { it.substringAfterLast('.') }.distinct())
            if (!types.contains("Extension=\"$ext\"")) ct.append("""<Default Extension="$ext" ContentType="${imageType(ext)}"/>""")
        parts["[Content_Types].xml"] = types.replace("</Types>", "$ct</Types>")

        ZipOutputStream(out).use { z ->
            z.put("[Content_Types].xml", parts.remove("[Content_Types].xml")!!)
            for ((n, t) in parts) z.put(n, t)
            for ((n, b) in media) z.put(n, b)
        }
    }
}

/** Celda para [XlsxWriter]: valor (String, Double o Boolean), fórmula opcional (en inglés, sin "=") y formato. */
data class XCell(
    val value: Any?, val formula: String? = null, val bold: Boolean = false, val italic: Boolean = false,
    val fill: String? = null, val color: String? = null, val numFmt: String? = null,
)

class XSheet(name: String) {
    val name: String = name.replace(Regex("""[\[\]:*?/\\]"""), " ").trim().take(31).ifBlank { "Hoja" }
    val cells = HashMap<Pair<Int, Int>, XCell>()        // (columna, fila) desde 0
    val colWidths = HashMap<Int, Float>()
    val merges = ArrayList<CellRange>()
    operator fun set(col: Int, row: Int, c: XCell) { cells[col to row] = c }
}

/** Crea un .xlsx con valores, fórmulas, negrita/cursiva, rellenos, formatos de número, anchos y celdas combinadas. */
object XlsxWriter {
    private fun num(d: Double): String =
        if (d == Math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else java.math.BigDecimal(d).round(java.math.MathContext(15)).stripTrailingZeros().toPlainString()

    fun write(sheetsIn: List<XSheet>, out: OutputStream) {
        val sheets = sheetsIn.ifEmpty { listOf(XSheet("Hoja1")) }
        // Nombres únicos
        val used = HashSet<String>()
        val names = sheets.map { s -> var n = s.name; var k = 2; while (!used.add(n.lowercase())) n = s.name.take(28) + " ${k++}"; n }

        data class Font(val bold: Boolean, val italic: Boolean, val color: String?)
        val fonts = mutableListOf(Font(false, false, null))
        val fills = mutableListOf<String?>(null, null)        // 0 = ninguno, 1 = gray125 (obligatorios)
        val fmts = LinkedHashMap<String, Int>()
        data class Xf(val font: Int, val fill: Int, val fmt: Int)
        val xfs = mutableListOf(Xf(0, 0, 0))
        fun styleOf(c: XCell): Int {
            if (!c.bold && !c.italic && c.fill == null && c.color == null && (c.numFmt == null || c.numFmt == "General")) return 0
            val f = Font(c.bold, c.italic, c.color).let { ft -> fonts.indexOf(ft).takeIf { it >= 0 } ?: run { fonts += ft; fonts.size - 1 } }
            val fi = c.fill?.let { h -> fills.indexOf(h).takeIf { it >= 2 } ?: run { fills += h; fills.size - 1 } } ?: 0
            val fm = c.numFmt?.takeIf { it != "General" }?.let { code -> fmts.getOrPut(code) { 164 + fmts.size } } ?: 0
            val x = Xf(f, fi, fm)
            return xfs.indexOf(x).takeIf { it >= 0 } ?: run { xfs += x; xfs.size - 1 }
        }

        val sheetXml = sheets.map { s ->
            val sb = StringBuilder()
            sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheetViews><sheetView workbookViewId="0"/></sheetViews><sheetFormatPr defaultRowHeight="15"/>""")
            if (s.colWidths.isNotEmpty()) {
                sb.append("<cols>")
                for ((c, w) in s.colWidths.toSortedMap()) sb.append("""<col min="${c + 1}" max="${c + 1}" width="${String.format(Locale.ROOT, "%.2f", w.coerceIn(1f, 255f))}" customWidth="1"/>""")
                sb.append("</cols>")
            }
            sb.append("<sheetData>")
            for ((r, cells) in s.cells.entries.groupBy({ it.key.second }, { it.key.first to it.value }).toSortedMap()) {
                sb.append("""<row r="${r + 1}">""")
                for ((c, cell) in cells.sortedBy { it.first }) {
                    val ref = XlsxBook.columnName(c) + (r + 1)
                    val st = styleOf(cell).let { if (it == 0) "" else """ s="$it"""" }
                    val v = cell.value
                    val f = cell.formula?.let { "<f>${esc(it)}</f>" } ?: ""
                    when {
                        v is Double || v is Float || v is Int || v is Long -> sb.append("""<c r="$ref"$st>$f<v>${num((v as Number).toDouble())}</v></c>""")
                        v is Boolean -> sb.append("""<c r="$ref"$st t="b">$f<v>${if (v) 1 else 0}</v></c>""")
                        v is String && cell.formula != null -> sb.append("""<c r="$ref"$st t="str">$f<v>${esc(v)}</v></c>""")
                        v is String && v.isNotEmpty() -> sb.append("""<c r="$ref"$st t="inlineStr"><is><t xml:space="preserve">${esc(v)}</t></is></c>""")
                        cell.formula != null -> sb.append("""<c r="$ref"$st>$f</c>""")
                        st.isNotEmpty() -> sb.append("""<c r="$ref"$st/>""")
                    }
                }
                sb.append("</row>")
            }
            sb.append("</sheetData>")
            if (s.merges.isNotEmpty()) {
                sb.append("""<mergeCells count="${s.merges.size}">""")
                s.merges.forEach { sb.append("""<mergeCell ref="${it.ref}"/>""") }
                sb.append("</mergeCells>")
            }
            sb.append("""<pageMargins left="0.7" right="0.7" top="0.75" bottom="0.75" header="0.3" footer="0.3"/></worksheet>""")
            sb.toString()
        }

        val styles = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        if (fmts.isNotEmpty()) {
            styles.append("""<numFmts count="${fmts.size}">""")
            fmts.forEach { (code, id) -> styles.append("""<numFmt numFmtId="$id" formatCode="${esc(code)}"/>""") }
            styles.append("</numFmts>")
        }
        styles.append("""<fonts count="${fonts.size}">""")
        for (f in fonts) styles.append("<font>" + (if (f.bold) "<b/>" else "") + (if (f.italic) "<i/>" else "") +
            """<sz val="11"/>""" + (f.color?.let { """<color rgb="FF$it"/>""" } ?: """<color theme="1"/>""") + """<name val="Calibri"/><family val="2"/><scheme val="minor"/></font>""")
        styles.append("</fonts>")
        styles.append("""<fills count="${fills.size}"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>""")
        for (h in fills.drop(2)) styles.append("""<fill><patternFill patternType="solid"><fgColor rgb="FF$h"/><bgColor indexed="64"/></patternFill></fill>""")
        styles.append("""</fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""")
        styles.append("""<cellXfs count="${xfs.size}">""")
        for (x in xfs) styles.append("""<xf numFmtId="${x.fmt}" fontId="${x.font}" fillId="${x.fill}" borderId="0" xfId="0"""" +
            (if (x.fmt != 0) """ applyNumberFormat="1"""" else "") + (if (x.font != 0) """ applyFont="1"""" else "") + (if (x.fill != 0) """ applyFill="1"""" else "") + "/>")
        styles.append("""</cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""")

        ZipOutputStream(out).use { z ->
            z.put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } +
                """<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/><Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/></Types>""")
            z.put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/></Relationships>""")
            z.put("docProps/core.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><dc:creator>Docums</dc:creator></cp:coreProperties>""")
            z.put("docProps/app.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"><Application>Docums</Application></Properties>""")
            z.put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><bookViews><workbookView/></bookViews><sheets>""" +
                names.mapIndexed { i, n -> """<sheet name="${esc(n)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") +
                """</sheets><calcPr calcId="191029" fullCalcOnLoad="1"/></workbook>""")
            z.put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
                """<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            z.put("xl/styles.xml", styles.toString())
            sheetXml.forEachIndexed { i, x -> z.put("xl/worksheets/sheet${i + 1}.xml", x) }
        }
    }
}
