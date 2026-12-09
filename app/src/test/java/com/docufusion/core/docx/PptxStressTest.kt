package com.docufusion.core.docx

import com.docufusion.core.office.Animation
import com.docufusion.core.office.AnimEffect
import com.docufusion.core.office.AnimTrigger
import com.docufusion.core.office.BulletKind
import com.docufusion.core.office.ChartKind
import com.docufusion.core.office.ChartSeries
import com.docufusion.core.office.Frac
import com.docufusion.core.office.NewSlideLayout
import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.ShapeKind
import com.docufusion.core.office.SlideItem
import com.docufusion.core.office.TextFormat
import com.docufusion.core.office.ThemePreset
import com.docufusion.core.office.Transition
import com.docufusion.core.office.TransitionType
import com.docufusion.core.office.WordArtStyle
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile

/**
 * Prueba de resistencia de Presenta: aplica todas las ediciones de la app a presentaciones con animaciones,
 * audio, vídeo, imágenes transformadas, ArteLetra, tablas y gráficos, y comprueba que el archivo sigue sano
 * (referencias, animaciones, partes y tipos), además de pasar el validador de Microsoft en la integración continua.
 */
class PptxStressTest {
    private fun res(name: String) = File(javaClass.classLoader!!.getResource(name)!!.toURI())
    private val out = File("build/ooxml-check").apply { mkdirs() }

    @Test fun everyEditKeepsTheFileHealthy() {
        val pairs = StringBuilder()
        for (name in listOf("Prueba_completa.pptx", "Tema.pptx", "P.pptx")) {
            val orig = "orig_stress_$name"
            res(name).copyTo(File(out, orig), overwrite = true)
            baseline = PptxIntegrity.check(res(name)).toSet()

            // 1) Texto: editar en medio de fragmentos con formato distinto, añadir y quitar párrafos (también animados)
            val textOut = File(out, "stress_texto_$name")
            PptxDeck.open(res(name)).use { d ->
                for (i in 0 until d.slideCount) {
                    for (t in d.readSlide(i).items.filterIsInstance<SlideItem.Text>().filter { it.shapeId != null }) {
                        val lines = t.paragraphs.map { p -> p.runs.joinToString("") { it.text } }
                        val edited = when {
                            lines.size > 2 -> lines.dropLast(1).mapIndexed { k, l -> if (k == 0) l.take(l.length / 2) + " [editado] " + l.drop(l.length / 2) else l }
                            else -> lines.map { "$it ✓" } + "Línea nueva"
                        }
                        d.setShapeText(i, t.shapeId!!, edited.joinToString("\n"))
                    }
                }
                textOut.outputStream().use { d.save(it) }
            }
            // Los fragmentos sin tocar conservan su formato (Prueba_completa: "varios" en negrita y rojo)
            if (name == "Prueba_completa.pptx") PptxDeck.open(textOut).use { d ->
                val multi = d.readSlide(0).items.filterIsInstance<SlideItem.Text>().first { t -> t.paragraphs.any { p -> p.runs.any { it.text.contains("varios") } } }
                val run = multi.paragraphs[0].runs.first { it.text.contains("varios") }
                check(run.bold && run.colorHex == "FF5050") { "se perdió el formato de un fragmento: $run" }
            }
            assertHealthy(textOut); pairs.append("stress_texto_$name|$orig\n")

            // 2) Formato, formas, orden, duplicar y borrar formas animadas
            val shapesOut = File(out, "stress_formas_$name")
            PptxDeck.open(res(name)).use { d ->
                for (i in 0 until d.slideCount) {
                    val items = d.readSlide(i).items
                    for (t in items.filterIsInstance<SlideItem.Text>().filter { it.shapeId != null }) {
                        d.setTextFormat(i, t.shapeId!!, TextFormat(bold = true, italic = true, underline = true, sizePt = 20f, colorHex = "C00000", align = "ctr", font = "Arial"))
                        d.setTextFormat(i, t.shapeId!!, TextFormat(grow = 1, bullets = BulletKind.BULLET))
                        d.setShapeFill(i, t.shapeId!!, "FFF2CC"); d.setShapeLine(i, t.shapeId!!, "1F3864")
                        d.rotateShape(i, t.shapeId!!, 10f)
                        d.setFrame(i, t.shapeId!!, Frac(t.frame.x + 0.01f, t.frame.y + 0.01f, t.frame.w, t.frame.h))
                    }
                    for (p in items.filterIsInstance<SlideItem.Picture>().filter { it.shapeId != null }) {
                        d.rotateShape(i, p.shapeId!!, 45f); d.arrange(i, p.shapeId!!, toFront = true)
                        d.duplicateShape(i, p.shapeId!!)
                    }
                    // Borra la primera forma animada de la diapositiva (y la mitad de las demás)
                    val animated = d.animations(i).map { it.shapeId }.distinct()
                    animated.filterIndexed { k, _ -> k % 2 == 0 }.forEach { d.deleteShape(i, it) }
                    items.filterIsInstance<SlideItem.Text>().firstOrNull { it.shapeId != null && it.shapeId !in animated }?.let { d.duplicateShape(i, it.shapeId!!); d.arrange(i, it.shapeId!!, false) }
                }
                shapesOut.outputStream().use { d.save(it) }
            }
            assertHealthy(shapesOut); pairs.append("stress_formas_$name|$orig\n")

            // 3) Insertar de todo, animar lo nuevo, transiciones, notas, ocultar, temas, tamaño y pie
            val insertOut = File(out, "stress_insertar_$name")
            PptxDeck.open(res(name)).use { d ->
                for (i in 0 until d.slideCount) {
                    val star = d.addShape(i, ShapeKind.STAR5); d.setShapeText(i, star, "Nuevo")
                    d.addShape(i, ShapeKind.LINE)
                    val tb = d.addTextBox(i, "Cuadro\nde texto")
                    val wa = d.addWordArt(i, "ArteLetra", WordArtStyle.entries.first())
                    d.setWordArt(i, wa, "ArteLetra 2", WordArtStyle.entries.last(), 40f)
                    val tbl = d.addTable(i, 3, 3); d.setTableText(i, tbl, "A\tB\tC\n1\t2\t3\n4\t5\t6")
                    d.addChart(i, ChartKind.entries[i % ChartKind.entries.size], "Gráfico $i", listOf("X", "Y"), listOf(ChartSeries("S", listOf(1.0, 2.0))))
                    // Conserva las animaciones que tenía y añade las nuevas
                    d.setAnimations(i, d.animations(i) + listOf(
                        Animation(star, AnimEffect.FADE, AnimTrigger.ON_CLICK, 500, 0),
                        Animation(tb, AnimEffect.FLY_IN, AnimTrigger.AFTER_PREVIOUS, 700, 0),
                        Animation(wa, AnimEffect.SPIN, AnimTrigger.WITH_PREVIOUS, 1000, 0)))
                    d.setTransition(i, Transition(TransitionType.entries[i % TransitionType.entries.size]))
                    d.setNotes(i, "Notas de la diapositiva ${i + 1}\nSegunda línea")
                }
                d.setHidden(0, true); d.setHidden(0, false); d.setHidden(d.slideCount - 1, true)
                d.setHeaderFooter("Pie de prueba", slideNumber = true, date = true)
                d.applyTheme(ThemePreset.OSCURO)
                d.resizeSlides(9144000L, 6858000L)
                insertOut.outputStream().use { d.save(it) }
            }
            PptxDeck.open(insertOut).use { d ->
                val s0 = d.readSlide(0)
                check(s0.notes.startsWith("Notas de la diapositiva 1")) { s0.notes }
                check(s0.items.any { it is SlideItem.Table } && s0.items.any { it is SlideItem.Chart })
                // La canción de la portada sigue sonando al empezar (su efecto se conserva)
                if (name == "Prueba_completa.pptx") check(ZipFile(insertOut).use { z -> String(z.getInputStream(z.getEntry("ppt/slides/slide1.xml")).readBytes()).contains("playFrom") }) { "se perdió la reproducción automática" }
            }
            assertHealthy(insertOut); pairs.append("stress_insertar_$name|$orig\n")

            // 4) Diapositivas: duplicar (con gráficos y animaciones), mover, añadir de cada diseño, borrar
            val slidesOut = File(out, "stress_diapositivas_$name")
            PptxDeck.open(res(name)).use { d ->
                val n = d.slideCount
                for (i in 0 until n) d.duplicateSlide(i * 2)
                d.moveSlide(0, 1); d.moveSlide(d.slideCount - 1, -2)
                for (l in NewSlideLayout.entries) d.addSlide(d.slideCount - 1, l)
                d.deleteSlide(1); d.deleteSlide(d.slideCount - 1)
                d.setBackground(0, "1F3864")
                slidesOut.outputStream().use { d.save(it) }
            }
            PptxDeck.open(slidesOut).use { d -> for (i in 0 until d.slideCount) d.readSlide(i) }
            assertHealthy(slidesOut); pairs.append("stress_diapositivas_$name|$orig\n")

            // 5) Escribir directamente como en la app: Intro en medio, borrar una línea, formato a una selección, celdas
            val inlineOut = File(out, "stress_escribir_$name")
            PptxDeck.open(res(name)).use { d ->
                for (i in 0 until d.slideCount) {
                    val slide = d.readSlide(i)
                    for (t in slide.items.filterIsInstance<SlideItem.Text>().filter { it.shapeId != null && it.hint == null && it.paragraphs.isNotEmpty() }) {
                        val id = t.shapeId!!
                        val before = t.paragraphs
                        val text = t.editText
                        // Intro tras la primera palabra del primer párrafo y algo escrito en la línea nueva
                        val cut = text.indexOf(' ').takeIf { it in 1 until (text.indexOf('\n').takeIf { n -> n >= 0 } ?: text.length) } ?: 0
                        val split = text.substring(0, cut) + "\nescrito aquí" + text.substring(cut)
                        d.setShapeText(i, id, split)
                        // Los párrafos de debajo conservan su formato
                        val after = d.readSlide(i).items.filterIsInstance<SlideItem.Text>().first { it.shapeId == id }.paragraphs
                        check(after.size == before.size + 1) { "párrafos: ${before.size} -> ${after.size} en $name/$i" }
                        for (k in 1 until before.size) {
                            val a0 = before[k].runs.firstOrNull() ?: continue; val b0 = after[k + 1].runs.firstOrNull() ?: continue
                            check(a0.bold == b0.bold && a0.colorHex == b0.colorHex && a0.sizePt == b0.sizePt && before[k].level == after[k + 1].level) {
                                "el párrafo ${k + 1} cambió de formato al pulsar Intro ($name/$i): $a0 -> $b0"
                            }
                        }
                        // Formato solo a una parte (como al seleccionar texto y pulsar Negrita)
                        if (split.length > 4) d.setTextFormatRange(i, id, 1, minOf(split.length - 1, 8), TextFormat(bold = true, colorHex = "00B050"))
                        // Se borra la línea añadida
                        d.setShapeText(i, id, text)
                    }
                    for (tb in slide.items.filterIsInstance<SlideItem.Table>().filter { it.shapeId != null }) {
                        d.setTableCell(i, tb.shapeId!!, 0, 0, "Celda editada")
                        check(d.readSlide(i).items.filterIsInstance<SlideItem.Table>().first { it.shapeId == tb.shapeId }.rows[0][0] == "Celda editada")
                    }
                }
                inlineOut.outputStream().use { d.save(it) }
            }
            if (name == "Prueba_completa.pptx") PptxDeck.open(inlineOut).use { d ->
                val multi = d.readSlide(0).items.filterIsInstance<SlideItem.Text>().first { t -> t.paragraphs.any { p -> p.runs.any { it.text.contains("varios") } } }
                val run = multi.paragraphs.flatMap { it.runs }.first { it.text.contains("varios") }
                check(run.bold && run.colorHex == "FF5050") { "se perdió el formato de un fragmento al escribir: $run" }
            }
            assertHealthy(inlineOut); pairs.append("stress_escribir_$name|$orig\n")
        }
        File(out, "pares_stress.txt").writeText(pairs.toString())
    }

    /** Problemas que ya traía el archivo original (no los causa la app). */
    private var baseline = emptySet<String>()

    private fun assertHealthy(f: File) {
        val problems = PptxIntegrity.check(f).filter { it !in baseline }
        check(problems.isEmpty()) { "${f.name}:\n" + problems.joinToString("\n") }
        // Se vuelve a abrir y se leen todas las diapositivas sin errores
        PptxDeck.open(f).use { d -> for (i in 0 until d.slideCount) d.readSlide(i) }
    }
}

/** Comprobaciones que hace PowerPoint al abrir (las que el esquema XML no ve) y que llevan a "reparar". */
object PptxIntegrity {
    private const val P = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun check(file: File): List<String> {
        val problems = ArrayList<String>()
        ZipFile(file).use { z ->
            val names = z.entries().toList().map { it.name }.toSet()
            fun xml(n: String) = Xml.parse(z.getInputStream(z.getEntry(n)).readBytes()).documentElement
            // Tipos de contenido
            val ct = xml("[Content_Types].xml")
            val defaults = ct.childElements().filter { it.localName == "Default" }.map { it.getAttribute("Extension").lowercase() }.toSet()
            val overrides = ct.childElements().filter { it.localName == "Override" }.map { it.getAttribute("PartName").trimStart('/') }.toSet()
            for (n in names) if (!n.endsWith("/") && n != "[Content_Types].xml" && n !in overrides && n.substringAfterLast('.').lowercase() !in defaults) problems += "sin tipo de contenido: $n"
            for (o in overrides) if (o !in names) problems += "tipo de contenido de una parte que no existe: $o"
            // Relaciones: destino existente y cada r:id usado definido
            val chartUsers = HashMap<String, MutableList<String>>()
            for (rels in names.filter { it.endsWith(".rels") }) {
                val dir = rels.substringBeforeLast("_rels/")
                val owner = dir + rels.substringAfterLast('/').removeSuffix(".rels")
                val ids = HashSet<String>()
                for (r in xml(rels).childElements()) {
                    if (!ids.add(r.getAttribute("Id"))) problems += "$rels: Id repetido ${r.getAttribute("Id")}"
                    if (r.getAttribute("TargetMode") == "External") continue
                    val target = resolve(dir, r.getAttribute("Target"))
                    if (target !in names) problems += "$rels: apunta a una parte que no existe ($target)"
                    if (owner.startsWith("ppt/slides/") && (r.getAttribute("Type").endsWith("/chart") || r.getAttribute("Type").endsWith("/diagramData")))
                        chartUsers.getOrPut(target) { ArrayList() } += owner
                }
                if (owner in names && owner.endsWith(".xml")) {
                    val used = xml(owner).let { root -> (listOf(root) + root.allDescendants()).flatMap { e ->
                        (0 until e.attributes.length).map { e.attributes.item(it) }.filter { it.namespaceURI == R }.map { it.nodeValue } } }
                    for (u in used) if (u.isNotEmpty() && u !in ids) problems += "$owner usa $u, que no está en sus relaciones"
                }
            }
            for ((part, users) in chartUsers) if (users.size > 1) problems += "$part lo comparten varias diapositivas: $users"
            // Diapositivas: ids de forma únicos y animaciones que apuntan a formas y párrafos que existen
            for (s in names.filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }) {
                val root = xml(s)
                val shapes = root.descendants(P, "cNvPr").map { it.getAttribute("id") }
                shapes.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { problems += "$s: id de forma repetido $it" }
                val paraCount = root.descendants(P, "sp").associate { sp ->
                    (sp.descendants(P, "cNvPr").firstOrNull()?.getAttribute("id") ?: "") to sp.descendants(A, "p").size
                }
                val timing = root.childElements().firstOrNull { it.localName == "timing" } ?: continue
                for (t in timing.descendants(P, "spTgt")) {
                    val id = t.getAttribute("spid")
                    if (id !in shapes) problems += "$s: animación de una forma que no existe ($id)"
                    t.descendants(P, "pRg").forEach { r ->
                        val end = r.getAttribute("end").toIntOrNull() ?: 0
                        if (end >= (paraCount[id] ?: 0)) problems += "$s: animación del párrafo $end de la forma $id, que no lo tiene"
                    }
                }
                timing.descendants(P, "bldP").forEach { b -> if (b.getAttribute("spid") !in shapes) problems += "$s: bldP de una forma que no existe" }
                val cTnIds = timing.descendants(P, "cTn").map { it.getAttribute("id") }
                cTnIds.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { problems += "$s: cTn id repetido $it" }
                // Contenedores de tiempo vacíos
                timing.descendants(P, "childTnLst").filter { it.childElements().isEmpty() }.forEach { problems += "$s: lista de animaciones vacía" }
            }
            // Presentación: ids de diapositivas y secciones
            val pres = xml("ppt/presentation.xml")
            val sldIds = pres.descendants(P, "sldId").map { it.getAttribute("id") }
            sldIds.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { problems += "presentation.xml: sldId repetido $it" }
            pres.allDescendants().filter { it.localName == "sldId" && it.namespaceURI != P }.forEach {
                if (it.getAttribute("id") !in sldIds) problems += "sección con una diapositiva que no existe (${it.getAttribute("id")})"
            }
        }
        return problems
    }

    private fun resolve(dir: String, target: String): String {
        val parts = ArrayList<String>()
        val path = if (target.startsWith("/")) target.trimStart('/') else dir + target
        for (seg in path.split('/')) when (seg) { ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1); ".", "" -> {}; else -> parts += seg }
        return parts.joinToString("/")
    }

    private fun Element.childElements(): List<Element> = (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()
    private fun Element.allDescendants(): List<Element> = childElements().flatMap { listOf(it) + it.allDescendants() }
    private fun Element.descendants(ns: String, local: String): List<Element> =
        allDescendants().filter { it.localName == local && it.namespaceURI == ns }
}
