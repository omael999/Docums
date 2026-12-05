package com.docufusion.core.convert

import com.docufusion.core.office.CellRange
import com.docufusion.core.office.Frac
import org.apache.poi.ddf.EscherChildAnchorRecord
import org.apache.poi.ddf.EscherClientAnchorRecord
import org.apache.poi.hslf.usermodel.HSLFGroupShape
import org.apache.poi.hslf.usermodel.HSLFPictureShape
import org.apache.poi.hslf.usermodel.HSLFShape
import org.apache.poi.hslf.usermodel.HSLFSlideShow
import org.apache.poi.hslf.usermodel.HSLFTextShape
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.usermodel.CharacterRun
import org.apache.poi.hwpf.usermodel.Paragraph
import org.apache.poi.ss.usermodel.CellType
import java.io.File

/** Formatos binarios antiguos (.doc, .xls, .ppt) leídos con Apache POI y pasados al modelo común. */
object LegacyImport {

    // ------------------------------------------------------------------ .xls

    fun xls(file: File): List<XSheet> = file.inputStream().use { input ->
        HSSFWorkbook(input).use { wb ->
            // Colores leídos directamente de la paleta del archivo: HSSFColor usa java.awt, que no existe en Android
            val palette = runCatching { wb.internalWorkbook.customPalette }.getOrNull()
            fun color(index: Int): String? = when (index) {
                0 -> "000000"; 1 -> "FFFFFF"; 2 -> "FF0000"; 3 -> "00FF00"; 4 -> "0000FF"; 5 -> "FFFF00"; 6 -> "FF00FF"; 7 -> "00FFFF"
                in 8..63 -> palette?.getColor(index)?.takeIf { it.size >= 3 }?.let { "%02X%02X%02X".format(it[0].toInt() and 0xFF, it[1].toInt() and 0xFF, it[2].toInt() and 0xFF) }
                else -> null   // automático
            }
            (0 until wb.numberOfSheets).map { si ->
                val sh = wb.getSheetAt(si)
                val xs = XSheet(sh.sheetName)
                var maxCol = 0
                for (row in sh) for (cell in row) {
                    maxCol = maxOf(maxCol, cell.columnIndex)
                    val style = cell.cellStyle
                    val font = wb.getFontAt(style.fontIndex)
                    val solid = style.fillPattern.toString().let { it == "SOLID_FOREGROUND" || it == "1" }
                    val fill = if (solid) color(style.fillForegroundColor.toInt()) else null
                    val color = font.color.toInt().takeIf { it != 0x7FFF && it != 8 }?.let { color(it) }?.takeIf { it != "000000" }
                    val fmt = style.dataFormatString?.takeIf { it != "General" && it.isNotBlank() }
                    var formula: String? = null
                    val value: Any? = when (cell.cellTypeEnum) {
                        CellType.NUMERIC -> cell.numericCellValue
                        CellType.STRING -> cell.stringCellValue
                        CellType.BOOLEAN -> cell.booleanCellValue
                        CellType.FORMULA -> {
                            formula = runCatching { cell.cellFormula }.getOrNull()
                            when (cell.cachedFormulaResultTypeEnum) {
                                CellType.NUMERIC -> cell.numericCellValue
                                CellType.STRING -> cell.stringCellValue
                                CellType.BOOLEAN -> cell.booleanCellValue
                                else -> null
                            }
                        }
                        else -> null
                    }
                    if (value == null && formula == null && fill == null) continue
                    xs[cell.columnIndex, row.rowNum] = XCell(value, formula, font.bold, font.italic, fill, color, fmt)
                }
                for (c in 0..maxCol) {
                    val w = sh.getColumnWidth(c)
                    if (w != sh.defaultColumnWidth * 256) xs.colWidths[c] = w / 256f
                }
                for (i in 0 until sh.numMergedRegions) {
                    val m = sh.getMergedRegion(i)
                    xs.merges += CellRange(m.firstColumn, m.firstRow, m.lastColumn, m.lastRow)
                }
                xs
            }
        }
    }

    // ------------------------------------------------------------------ .doc

    fun doc(file: File): List<RBlock> = file.inputStream().use { input ->
        HWPFDocument(input).use { d ->
            val range = d.range
            val pics = d.picturesTable
            val styles = d.styleSheet
            val out = ArrayList<RBlock>()
            var inFieldCode = false

            fun runs(p: Paragraph, images: MutableList<RBlock>?): List<RRun> {
                val list = ArrayList<RRun>()
                for (k in 0 until p.numCharacterRuns()) {
                    val cr: CharacterRun = p.getCharacterRun(k)
                    if (images != null && runCatching { pics.hasPicture(cr) }.getOrDefault(false)) {
                        runCatching {
                            val pic = pics.extractPicture(cr, false)
                            val w = (pic.dxaGoal * pic.horizontalScalingFactor / 1000L * 635L).takeIf { it > 0 } ?: 3_600_000L
                            val h = (pic.dyaGoal * pic.verticalScalingFactor / 1000L * 635L).takeIf { it > 0 } ?: 2_700_000L
                            images += RBlock.Image(pic.content, pic.suggestFileExtension().ifBlank { "png" }, w, h)
                        }
                        continue
                    }
                    val sb = StringBuilder()
                    for (ch in cr.text()) when (ch) {
                        '\u0013' -> inFieldCode = true             // empieza el código de un campo
                        '\u0014' -> inFieldCode = false            // empieza su resultado
                        '\u0015' -> inFieldCode = false
                        '\r', '\u0007', '\u0001', '\u0002', '\u0008', '\u000C', '\u001F' -> {}
                        '\u000B' -> if (!inFieldCode) sb.append('\n')
                        '\u001E' -> if (!inFieldCode) sb.append('-')
                        else -> if (!inFieldCode) sb.append(ch)
                    }
                    if (sb.isEmpty()) continue
                    val c24 = cr.ico24
                    val color = if (c24 == -1 || c24 == 0) null else "%02X%02X%02X".format(c24 and 0xFF, (c24 shr 8) and 0xFF, (c24 shr 16) and 0xFF)
                    list += RRun(sb.toString(), cr.isBold, cr.isItalic, cr.underlineCode != 0, cr.isStrikeThrough,
                        cr.fontSize / 2f, color, cr.fontName)
                }
                return list
            }

            fun para(p: Paragraph, images: MutableList<RBlock>?): RPara {
                val styleName = runCatching { styles.getStyleDescription(p.styleIndex.toInt())?.name }.getOrNull().orEmpty()
                val heading = Regex("""(?i)(heading|título|titulo|encabezado)\s*(\d)""").find(styleName)?.groupValues?.get(2)?.toIntOrNull()
                    ?: if (styleName.equals("Title", true) || styleName.equals("Título", true)) 1 else 0
                val align = when (p.justification.toInt()) { 1 -> "center"; 2 -> "right"; 3 -> "both"; else -> null }
                val list = if (p.ilfo > 0) '•' else null
                return RPara(runs(p, images), align, heading, list, if (list != null) p.ilvl.toInt() else 0)
            }

            var i = 0
            while (i < range.numParagraphs()) {
                val p = range.getParagraph(i)
                if (p.isInTable) {
                    val t = runCatching { range.getTable(p) }.getOrNull()
                    if (t != null) {
                        val rows = (0 until t.numRows()).map { r ->
                            val row = t.getRow(r)
                            (0 until row.numCells()).map { c ->
                                val cell = row.getCell(c)
                                (0 until cell.numParagraphs()).map { para(cell.getParagraph(it), null) }
                            }
                        }
                        out += RBlock.Table(rows)
                        i += t.numParagraphs().coerceAtLeast(1)
                        continue
                    }
                }
                val images = ArrayList<RBlock>()
                out += RBlock.P(para(p, images))
                out += images
                i++
            }
            out
        }
    }

    // ------------------------------------------------------------------ .ppt

    /** Unidades maestras de PowerPoint 97 (576 por pulgada) a EMU. */
    private fun mu(v: Number): Long = v.toLong() * 914400L / 576

    fun ppt(file: File): ImportedDeck = file.inputStream().use { input ->
        HSLFSlideShow(input).use { ss ->
            val atom = ss.documentRecord.documentAtom
            val w = mu(atom.slideSizeX).takeIf { it > 0 } ?: 9_144_000L
            val h = mu(atom.slideSizeY).takeIf { it > 0 } ?: 6_858_000L
            val slides = ss.slides.map { slide ->
                val shapes = ArrayList<ImportedShape>()
                fun anchor(s: HSLFShape): Frac? {
                    // Posición leída de los registros (sin usar java.awt, que no existe en Android)
                    s.getEscherChild<EscherClientAnchorRecord>(EscherClientAnchorRecord.RECORD_ID.toInt())?.let { a ->
                        val top = a.flag.toInt(); val left = a.col1.toInt(); val right = a.dx1.toInt(); val bottom = a.row1.toInt()
                        return Frac(mu(left).toFloat() / w, mu(top).toFloat() / h, mu(right - left).toFloat() / w, mu(bottom - top).toFloat() / h)
                    }
                    s.getEscherChild<EscherChildAnchorRecord>(EscherChildAnchorRecord.RECORD_ID.toInt())?.let { a ->
                        return Frac(mu(a.dx1).toFloat() / w, mu(a.dy1).toFloat() / h, mu(a.dx2 - a.dx1).toFloat() / w, mu(a.dy2 - a.dy1).toFloat() / h)
                    }
                    return null
                }
                fun visit(s: HSLFShape) {
                    when (s) {
                        is HSLFGroupShape -> s.shapes.forEach { visit(it) }
                        is HSLFPictureShape -> runCatching {
                            val f = anchor(s) ?: return@runCatching
                            val pd = s.pictureData ?: return@runCatching
                            shapes += ImportedShape.Picture(f, pd.data, pd.type.extension.removePrefix("."), 800, 600)
                        }
                        is HSLFTextShape -> runCatching {
                            val f = anchor(s) ?: return@runCatching
                            val paras = s.textParagraphs.map { p ->
                                val align = runCatching { p.textAlign?.name }.getOrNull()?.let {
                                    when (it) { "CENTER" -> "center"; "RIGHT" -> "right"; "JUSTIFY" -> "both"; else -> null }
                                }
                                val bullet = runCatching { p.isBullet }.getOrDefault(false)
                                RPara(p.textRuns.map { r ->
                                    RRun(r.rawText.replace('\u000B', '\n').replace("\r", ""), r.isBold, r.isItalic, r.isUnderlined, r.isStrikethrough,
                                        r.fontSize?.toFloat(), null, r.fontFamily)
                                }, align, 0, if (bullet) '•' else null, runCatching { p.indentLevel }.getOrDefault(0))
                            }
                            if (paras.any { it.text.isNotBlank() }) shapes += ImportedShape.Text(f, paras)
                        }
                    }
                }
                val all = try { slide.shapes } catch (e: LinkageError) { null }   // p. ej. tablas: POI usa java.awt
                if (all != null) all.forEach { visit(it) }
                else runCatching {
                    // Sin posiciones: el primer bloque de texto como título y el resto debajo
                    val blocks = slide.textParagraphs.map { ps -> ps.map { p ->
                        RPara(p.textRuns.map { r -> RRun(r.rawText.replace('\u000B', '\n').replace("\r", ""), r.isBold, r.isItalic) },
                            null, 0, if (runCatching { p.isBullet }.getOrDefault(false)) '•' else null)
                    } }.filter { b -> b.any { it.text.isNotBlank() } }
                    blocks.firstOrNull()?.let { shapes += ImportedShape.Text(Frac(0.06f, 0.05f, 0.88f, 0.16f), it.map { p -> p.copy(runs = p.runs.map { r -> r.copy(sizePt = 36f) }) }) }
                    blocks.drop(1).flatten().takeIf { it.isNotEmpty() }?.let { shapes += ImportedShape.Text(Frac(0.06f, 0.25f, 0.88f, 0.68f), it) }
                }
                ImportedSlide(shapes)
            }
            ImportedDeck(w, h, slides)
        }
    }
}
