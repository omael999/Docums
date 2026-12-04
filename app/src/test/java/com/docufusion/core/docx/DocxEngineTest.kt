package com.docufusion.core.docx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Pruebas del motor de Word (JVM puro, no necesitan emulador):
 *   ./gradlew :app:testDebugUnitTest
 * A.docx (tema Calibri), B.docx (tema Georgia/Impact, horizontal, Título 1 rojo), C.docx (notas al pie).
 */
class DocxEngineTest {
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())

    private fun mergeToTemp(vararg names: String, options: MergeOptions = MergeOptions()): File {
        val out = File.createTempFile("merged", ".docx")
        out.outputStream().use { DocxMerger(options).merge(names.map { res(it) }, it) }
        return out
    }

    private fun part(file: File, name: String): String {
        ZipInputStream(file.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == name) return z.readBytes().toString(Charsets.UTF_8)
            }
        }
        error("falta $name")
    }

    @Test fun mergeKeepsSourceFontsAndStyles() {
        val out = mergeToTemp("A.docx", "B.docx", "C.docx")
        val styles = part(out, "word/styles.xml")
        // El texto de B conserva su fuente de tema (Georgia) y sus títulos (Impact, rojo)
        assertTrue(Regex("""w:styleId="Normal_2".*?Georgia""", RegexOption.DOT_MATCHES_ALL).containsMatchIn(styles))
        assertTrue(Regex("""w:styleId="Heading1_2".*?Impact.*?C00000""", RegexOption.DOT_MATCHES_ALL).containsMatchIn(styles))
        val doc = part(out, "word/document.xml")
        assertEquals(3, Regex("<w:sectPr").findAll(doc).count())     // una sección por documento
        assertTrue(doc.contains("w:orient=\"landscape\""))           // B sigue en horizontal
        assertTrue(part(out, "word/footnotes.xml").contains("Nota al pie del documento C"))
        DocxDocument.open(out).use { d ->
            val p = d.allParagraphs().first { d.text(it).contains("Georgia") }
            assertEquals("Georgia", d.spans(p).first().look.font)
            assertEquals(14f, d.spans(p).first().look.sizePt)
        }
    }

    @Test fun editingPreservesFormatting() {
        DocxDocument.open(res("A.docx")).use { d ->
            val p = d.allParagraphs().first { d.text(it).startsWith("Texto normal de A") }
            val t = d.text(p)
            val i = t.indexOf("negrita") + 3
            d.setText(p, t.substring(0, i) + "XYZ" + t.substring(i))
            val bold = d.spans(p).first { it.look.bold }
            assertEquals("negXYZrita", d.text(p).substring(bold.start, bold.end))
            d.applyFormat(p, 0, 5, RunFormat.Italic(true))
            assertTrue(d.spans(p).first().let { it.end == 5 && it.look.italic })
            val newP = d.splitParagraph(p, 10)
            assertEquals(10, d.text(p).length)
            assertEquals(2, d.replaceAll("punto A", "elemento A", matchCase = true))
            val bos = ByteArrayOutputStream(); d.save(bos)
            assertTrue(bos.size() > 1000)
            assertTrue(d.text(newP).isNotEmpty())
        }
    }

    @Test fun blankDocumentRoundTrip() {
        DocxDocument.createBlank().use { d ->
            val p = d.blocks().first().el
            d.setText(p, "Hola\tmundo\ncon salto")
            d.setHeading(p, 1)
            d.toggleList(d.insertParagraphAfter(p, "uno"), numbered = true)
            val f = File.createTempFile("blank", ".docx")
            f.outputStream().use { d.save(it) }
            DocxDocument.open(f).use { r ->
                assertEquals("Hola\tmundo\ncon salto", r.text(r.allParagraphs().first()))
                assertEquals("1.", r.listLabels().values.first())
            }
        }
    }
}
