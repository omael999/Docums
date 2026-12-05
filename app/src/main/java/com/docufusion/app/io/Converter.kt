package com.docufusion.app.io

import android.content.Context
import android.net.Uri
import com.docufusion.core.convert.CsvImport
import com.docufusion.core.convert.DeckBuilder
import com.docufusion.core.convert.DocxWriter
import com.docufusion.core.convert.LegacyImport
import com.docufusion.core.convert.OdpImport
import com.docufusion.core.convert.OdsImport
import com.docufusion.core.convert.OdtImport
import com.docufusion.core.convert.RtfImport
import com.docufusion.core.convert.TextImport
import com.docufusion.core.convert.XlsxWriter
import com.docufusion.core.convert.decodeText
import java.io.File
import java.io.IOException

/**
 * Abre otros formatos (OpenDocument, CSV, TXT, RTF y los antiguos .doc/.xls/.ppt) convirtiéndolos
 * a Escribe (.docx), Calcula (.xlsx) o Presenta (.pptx). El original nunca se toca.
 */
object Converter {
    /** Extensiones que se convierten al abrirlas. */
    val EXTENSIONS = setOf("odt", "ott", "ods", "ots", "odp", "otp", "csv", "tsv", "txt", "rtf", "doc", "dot", "xls", "xlt", "ppt", "pps", "pot")

    val MIMES = arrayOf(
        "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation", "text/csv", "text/comma-separated-values", "text/tab-separated-values",
        "text/plain", "application/rtf", "text/rtf", "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
    )

    fun targetType(name: String): DocType = when (name.substringAfterLast('.', "").lowercase()) {
        "ods", "ots", "csv", "tsv", "xls", "xlt" -> DocType.XLSX
        "odp", "otp", "ppt", "pps", "pot" -> DocType.PPTX
        "odt", "ott", "txt", "rtf", "doc", "dot" -> DocType.DOCX
        else -> DocType.UNKNOWN
    }

    fun formatName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "odt", "ott", "ods", "ots", "odp", "otp" -> "OpenDocument"
        "csv", "tsv" -> "CSV"
        "txt" -> "texto"
        "rtf" -> "RTF"
        else -> "formato antiguo"
    }

    private fun newExt(t: DocType) = when (t) { DocType.XLSX -> "xlsx"; DocType.PPTX -> "pptx"; else -> "docx" }

    /** Plantilla vacía de presentación, copiada de los recursos de la app. */
    private fun template(context: Context): File {
        val f = File(context.cacheDir, "plantilla.pptx")
        if (!f.exists() || f.length() == 0L) {
            context.assets.open("plantilla.pptx").use { i -> f.outputStream().use { i.copyTo(it) } }
        }
        return f
    }

    /**
     * Convierte [src] y devuelve el documento nuevo. Si el original está en el teléfono, "Guardar"
     * crea a su lado una copia con la extensión nueva (p. ej. "Informe.docx" junto a "Informe.doc").
     */
    fun convert(context: Context, files: FileStore, src: LocalFile): LocalFile {
        val type = targetType(src.name)
        if (type == DocType.UNKNOWN) throw IOException("Tipo de archivo no compatible: ${src.name}")
        val base = src.name.substringBeforeLast('.')
        val newName = "$base.${newExt(type)}"
        val out = files.newExportFile(newName)
        val ext = src.name.substringAfterLast('.', "").lowercase()
        try {
            when (ext) {
                "txt" -> out.outputStream().use { DocxWriter.write(TextImport.toBlocks(decodeText(src.file.readBytes())), it) }
                "rtf" -> out.outputStream().use { DocxWriter.write(RtfImport.toBlocks(src.file.readBytes()), it) }
                "odt", "ott" -> out.outputStream().use { DocxWriter.write(OdtImport.toBlocks(src.file), it) }
                "doc", "dot" -> {
                    // Algunos ".doc" son en realidad RTF o HTML guardados con otra extensión
                    val head = src.file.inputStream().use { i -> ByteArray(5).also { i.read(it) } }
                    val blocks = if (String(head, Charsets.ISO_8859_1) == "{\\rtf") RtfImport.toBlocks(src.file.readBytes()) else LegacyImport.doc(src.file)
                    out.outputStream().use { DocxWriter.write(blocks, it) }
                }
                "csv", "tsv" -> out.outputStream().use { XlsxWriter.write(listOf(CsvImport.toSheet(decodeText(src.file.readBytes()), base.take(31).ifBlank { "Hoja1" })), it) }
                "ods", "ots" -> out.outputStream().use { XlsxWriter.write(OdsImport.toSheets(src.file), it) }
                "xls", "xlt" -> out.outputStream().use { XlsxWriter.write(LegacyImport.xls(src.file), it) }
                "odp", "otp" -> DeckBuilder.build(OdpImport.read(src.file), template(context), out)
                "ppt", "pps", "pot" -> DeckBuilder.build(LegacyImport.ppt(src.file), template(context), out)
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("\"${src.name}\" es demasiado grande para convertirlo en este teléfono.")
        } catch (e: Throwable) {
            if (e is IOException && e.message?.startsWith("\"") == true) throw e
            val why = if (e.javaClass.name.contains("Encrypted") || e.message?.contains("password", true) == true)
                "está protegido con contraseña" else "no se pudo leer (${formatName(src.name)})"
            throw IOException("\"${src.name}\" $why.", e)
        }
        // Destino al guardar: junto al original, sin pisar nada que ya exista
        val target = src.sourceUri?.takeIf { it.scheme == "file" }?.path?.let { File(it) }?.parentFile?.let { dir ->
            var f = File(dir, newName); var n = 2
            while (f.exists()) { f = File(dir, "$base ($n).${newExt(type)}"); n++ }
            Uri.fromFile(f)
        }
        return LocalFile(out, target?.lastPathSegment ?: newName, type, target)
    }
}
