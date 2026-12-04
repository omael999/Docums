package com.docufusion.core.docx

import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.io.OutputStream
import kotlin.random.Random

enum class StyleMode {
    /** Cada documento conserva su aspecto exacto (estilos en conflicto se renombran). */
    KEEP_SOURCE,
    /** Los estilos con el mismo nombre adoptan el formato del primer documento. */
    USE_DESTINATION,
}

data class MergeOptions(
    val styleMode: StyleMode = StyleMode.KEEP_SOURCE,
    /** Cada documento empieza en una página nueva (si es false, sigue en la misma página). */
    val startEachOnNewPage: Boolean = true,
    /** Reinicia la numeración de páginas al empezar cada documento. */
    val restartPageNumbering: Boolean = false,
)

/**
 * Une varios .docx en uno solo conservando tipografía, estilos, listas, imágenes,
 * tablas, encabezados/pies, notas al pie y la configuración de página de cada documento.
 *
 * Cada documento se convierte en una o varias secciones del documento final; por eso los
 * márgenes, la orientación y los encabezados de cada original se mantienen.
 */
class DocxMerger(private val options: MergeOptions = MergeOptions()) {

    fun merge(inputs: List<File>, output: OutputStream, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) {
        require(inputs.isNotEmpty()) { "No hay documentos para unir" }
        val opened = ArrayList<OoxmlPackage>()
        try {
            val target = OoxmlPackage.open(inputs[0]).also { opened.add(it) }
            val ctx = TargetContext(target)
            onProgress(1, inputs.size)
            for (i in 1 until inputs.size) {
                val src = try {
                    OoxmlPackage.open(inputs[i]).also { opened.add(it) }
                } catch (e: DocxException) {
                    throw DocxException("Documento ${i + 1} (${inputs[i].name}): ${e.message}", e)
                }
                DocAppender(ctx, src, i, options).append()
                onProgress(i + 1, inputs.size)
            }
            target.save(output)
        } finally {
            opened.forEach { it.close() }
        }
    }
}

/** Estado del documento destino que se va ampliando. */
internal class TargetContext(val pkg: OoxmlPackage) {
    val mainPart = pkg.mainDocumentPart()
    val doc: Document = pkg.xml(mainPart)
    val body: Element = doc.documentElement.childW("body") ?: throw DocxException("Documento sin cuerpo")
    val theme: ThemeInfo? = ThemeInfo.read(pkg, mainPart)

    var nextDocPrId: Int = 1
    var nextBookmarkId: Int = 0
    val bookmarkNames = HashSet<String>()

    init {
        val scan = ArrayList<Element>()
        scan.add(doc.documentElement)
        for (r in pkg.rels(mainPart).all()) {
            if (!r.external && (RelType.matches(r.type, RelType.HEADER) || RelType.matches(r.type, RelType.FOOTER))) {
                pkg.resolve(r.targetPart)?.let { runCatching { scan.add(pkg.xml(it).documentElement) } }
            }
        }
        for (root in scan) {
            for (d in root.descendants(Ns.WP, "docPr")) {
                d.getAttribute("id").toIntOrNull()?.let { if (it >= nextDocPrId) nextDocPrId = it + 1 }
            }
        }
        for (b in doc.documentElement.descendantsW("bookmarkStart")) {
            b.wAttr("id")?.toIntOrNull()?.let { if (it >= nextBookmarkId) nextBookmarkId = it + 1 }
            b.wAttr("name")?.let { bookmarkNames.add(it) }
        }
    }

    // ---- estilos
    fun stylesPart(): String {
        pkg.relatedPart(mainPart, RelType.STYLES)?.let { return it }
        val name = pkg.uniqueName("word/styles.xml")
        val d = Xml.newDocument()
        val root = d.createElementNS(Ns.W, "w:styles")
        d.appendChild(root)
        pkg.putXml(name, d)
        pkg.setOverride(name, ContentTypes.STYLES)
        pkg.rels(mainPart).addToPart(RelType.STYLES, name)
        return name
    }

    // ---- numeración
    fun numberingPart(): String {
        pkg.relatedPart(mainPart, RelType.NUMBERING)?.let { return it }
        val name = pkg.uniqueName("word/numbering.xml")
        val d = Xml.newDocument()
        d.appendChild(d.createElementNS(Ns.W, "w:numbering"))
        pkg.putXml(name, d)
        pkg.setOverride(name, ContentTypes.NUMBERING)
        pkg.rels(mainPart).addToPart(RelType.NUMBERING, name)
        return name
    }

    /** Parte de notas al pie/finales; si no existe se crea copiando los separadores de [template]. */
    fun notesPart(kind: NoteKind, template: Element?): String {
        pkg.relatedPart(mainPart, kind.relType)?.let { return it }
        val name = pkg.uniqueName("word/${kind.root}.xml")
        val d = Xml.newDocument()
        val root = d.createElementNS(Ns.W, "w:${kind.root}")
        d.appendChild(root)
        if (template != null) {
            for (n in template.childrenW(kind.item)) {
                val type = n.wAttr("type")
                if (type != null && type != "normal") root.appendChild(d.importNode(n, true))
            }
        }
        pkg.putXml(name, d)
        pkg.setOverride(name, kind.contentType)
        pkg.rels(mainPart).addToPart(kind.relType, name)
        return name
    }
}

internal enum class NoteKind(val root: String, val item: String, val ref: String, val relType: String, val contentType: String) {
    FOOTNOTE("footnotes", "footnote", "footnoteReference", RelType.FOOTNOTES, ContentTypes.FOOTNOTES),
    ENDNOTE("endnotes", "endnote", "endnoteReference", RelType.ENDNOTES, ContentTypes.ENDNOTES),
}

/** Añade un documento fuente al final del destino. */
internal class DocAppender(
    private val ctx: TargetContext,
    private val src: OoxmlPackage,
    private val docIndex: Int,
    private val options: MergeOptions,
) {
    private val tgt = ctx.pkg
    private val srcMain = src.mainDocumentPart()
    private val srcDoc = src.xml(srcMain)
    private val srcBody = srcDoc.documentElement.childW("body") ?: throw DocxException("Documento ${docIndex + 1} sin cuerpo")
    private val srcTheme = ThemeInfo.read(src, srcMain)
    private val themeDiffers = srcTheme != null && srcTheme.fingerprint != ctx.theme?.fingerprint

    private val styleMap = HashMap<String, String>()
    private val numMap = HashMap<String, String>()
    private val noteMaps = HashMap<NoteKind, HashMap<String, String>>()
    private val partMap = HashMap<String, String>()          // parte fuente -> parte destino
    private val relMap = HashMap<String, String>()           // "parteFuente#rId|parteDestino" -> rId destino
    private val bookmarkIdMap = HashMap<String, String>()
    private val bookmarkRename = HashMap<String, String>()
    private val importedAbstractNums = ArrayList<Element>()

    /** Estilo de párrafo por defecto del fuente, si hay que hacerlo explícito en el destino. */
    private var explicitParaStyle: String? = null
    private var explicitTableStyle: String? = null

    fun append() {
        importNumbering()
        importStyles()
        fixAbstractNumStyleRefs()
        importFonts()
        mergeRootNamespaces(ctx.doc, srcDoc)

        // 1) El último sectPr del destino pasa a ser un salto de sección dentro de un párrafo.
        val tgtSect = ctx.body.childElements().lastOrNull()?.takeIf { it.isW("sectPr") }
        if (tgtSect != null) {
            ctx.body.removeChild(tgtSect)
            val last = ctx.body.childElements().lastOrNull()
            val holder = if (last != null && last.isW("p") && last.childW("pPr")?.childW("sectPr") == null) last
            else ctx.doc.w("p").also { ctx.body.appendChild(it) }
            setOrdered(ensurePPr(holder), tgtSect, SchemaOrder.PPR)
        }

        // 2) Importar el contenido del fuente.
        val srcChildren = srcBody.childElements()
        val srcSect = srcChildren.lastOrNull()?.takeIf { it.isW("sectPr") }
        val imported = srcChildren.filter { it !== srcSect }.map { ctx.doc.importNode(it, true) as Element }
        val newSect = (srcSect?.let { ctx.doc.importNode(it, true) as Element })
            ?: (tgtSect?.cloneNode(true) as Element?)?.also { s ->
                s.childElements().filter { it.isW("headerReference") || it.isW("footerReference") }.forEach { it.remove() }
            }
            ?: ctx.doc.w("sectPr")
        processContent(imported + newSect, srcMain, ctx.mainPart)

        for (e in imported) ctx.body.appendChild(e)
        ctx.body.appendChild(newSect)

        // 3) Primera sección del documento añadido: salto de página, numeración y encabezados propios.
        val firstSect = imported.asSequence()
            .flatMap { it.allDescendants(includeSelf = true).asSequence() }
            .firstOrNull { it.isW("sectPr") && (it.parentNode as? Element)?.isW("pPr") == true } ?: newSect
        configureFirstSection(firstSect)
    }

    // ------------------------------------------------------------------ secciones

    private fun configureFirstSection(sect: Element) {
        val type = sect.wNew("type")
        type.setW("val", if (options.startEachOnNewPage) "nextPage" else "continuous")
        setOrdered(sect, type, SchemaOrder.SECTPR)
        if (options.restartPageNumbering) {
            val pg = ensureOrdered(sect, "pgNumType", SchemaOrder.SECTPR)
            pg.setW("start", "1")
        }
        // En Word, una sección sin encabezado "hereda" el de la sección anterior. El documento
        // original no tenía nada antes, así que creamos encabezados/pies vacíos para no heredar
        // los del documento anterior.
        val titlePg = sect.childW("titlePg")?.let { it.wAttr("val") != "0" && it.wAttr("val") != "false" } ?: false
        val needed = mutableListOf("default")
        if (titlePg) needed.add("first")
        for (kind in listOf("header", "footer")) {
            val refs = sect.childrenW("${kind}Reference")
            for (t in needed) {
                if (refs.none { (it.wAttr("type") ?: "default") == t }) addEmptyHeaderFooter(sect, kind, t)
            }
            // Si el destino usa encabezados pares/impares y el fuente no, reutilizamos el predeterminado.
            if (targetUsesEvenOdd() && !sourceUsesEvenOdd()) {
                val all = sect.childrenW("${kind}Reference")
                val def = all.firstOrNull { (it.wAttr("type") ?: "default") == "default" }
                if (def != null && all.none { it.wAttr("type") == "even" }) {
                    val even = def.cloneNode(true) as Element
                    even.setW("type", "even")
                    sect.insertBefore(even, def)
                }
            }
        }
    }

    private fun settingsHasEvenOdd(pkg: OoxmlPackage, main: String): Boolean {
        val part = pkg.relatedPart(main, RelType.SETTINGS) ?: return false
        val s = runCatching { pkg.xml(part) }.getOrNull() ?: return false
        val e = s.documentElement.childW("evenAndOddHeaders") ?: return false
        return e.wAttr("val").let { it == null || it == "1" || it == "true" || it == "on" }
    }

    private fun targetUsesEvenOdd() = settingsHasEvenOdd(tgt, ctx.mainPart)
    private fun sourceUsesEvenOdd() = settingsHasEvenOdd(src, srcMain)

    private fun addEmptyHeaderFooter(sect: Element, kind: String, type: String) {
        val isHeader = kind == "header"
        val name = tgt.uniqueName("word/${kind}_doc${docIndex + 1}_$type.xml")
        val d = Xml.newDocument()
        val root = d.createElementNS(Ns.W, if (isHeader) "w:hdr" else "w:ftr")
        root.setAttributeNS(Ns.XMLNS, "xmlns:r", Ns.R)
        d.appendChild(root)
        val p = d.w("p")
        val styleId = styleMap[if (isHeader) "Header" else "Footer"]
        if (styleId != null) {
            val ps = d.w("pStyle"); ps.setW("val", styleId); ensurePPr(p).appendChild(ps)
        }
        root.appendChild(p)
        tgt.putXml(name, d)
        tgt.setOverride(name, if (isHeader) ContentTypes.HEADER else ContentTypes.FOOTER)
        val rid = tgt.rels(ctx.mainPart).addToPart(if (isHeader) RelType.HEADER else RelType.FOOTER, name)
        val ref = sect.wNew("${kind}Reference")
        ref.setW("type", type)
        ref.setAttributeNS(Ns.R, "r:id", rid)
        // Las referencias de encabezado/pie van al principio de sectPr.
        val firstNonRef = sect.childElements().firstOrNull { !it.isW("headerReference") && !it.isW("footerReference") }
        if (firstNonRef != null) sect.insertBefore(ref, firstNonRef) else sect.appendChild(ref)
    }

    // ------------------------------------------------------------------ procesado de contenido

    /**
     * Reescribe un bloque de contenido importado para que funcione en el destino:
     * estilos, numeración, relaciones (imágenes, enlaces, encabezados…), notas, marcadores,
     * identificadores de dibujos y fuentes/colores de tema.
     */
    private fun processContent(roots: List<Element>, srcPart: String, tgtPart: String) {
        val all = roots.flatMap { it.allDescendants(includeSelf = true) }
        val toRemove = ArrayList<Element>()

        // Pasada 1: marcadores (para poder renombrar anclas de hipervínculos).
        val removedBookmarkIds = HashSet<String>()
        for (e in all) {
            if (!e.isW("bookmarkStart")) continue
            val name = e.wAttr("name") ?: ""
            val oldId = e.wAttr("id") ?: continue
            if (name == "_GoBack") { toRemove.add(e); removedBookmarkIds.add(oldId); continue }
            val newId = (ctx.nextBookmarkId++).toString()
            bookmarkIdMap[oldId] = newId
            e.setW("id", newId)
            if (name in ctx.bookmarkNames) {
                var n = 2
                var candidate = "${name}_$n"
                while (candidate in ctx.bookmarkNames) { n++; candidate = "${name}_$n" }
                bookmarkRename[name] = candidate
                e.setW("name", candidate)
                ctx.bookmarkNames.add(candidate)
            } else ctx.bookmarkNames.add(name)
        }

        // Pasada 2: todo lo demás.
        for (e in all) {
            // Atributos de relación (r:id, r:embed, r:link, o:relid…)
            rewriteRelationshipAttributes(e, srcPart, tgtPart)

            if (e.namespaceURI == Ns.W14 || e.hasAttributeNS(Ns.W14, "paraId") || e.hasAttributeNS(Ns.W14, "textId")) {
                if (e.hasAttributeNS(Ns.W14, "paraId")) e.removeAttributeNS(Ns.W14, "paraId")
                if (e.hasAttributeNS(Ns.W14, "textId")) e.removeAttributeNS(Ns.W14, "textId")
            }
            if (e.namespaceURI == Ns.WP && e.localName == "docPr") {
                e.setAttribute("id", (ctx.nextDocPrId++).toString())
                continue
            }
            if (e.namespaceURI != Ns.W) continue
            when (e.localName) {
                "pStyle", "rStyle", "tblStyle" -> e.wAttr("val")?.let { v -> styleMap[v]?.let { e.setW("val", it) } }
                "numId" -> e.wAttr("val")?.let { v -> if (v != "0") numMap[v]?.let { e.setW("val", it) } }
                "footnoteReference" -> e.wAttr("id")?.let { e.setW("id", copyNote(NoteKind.FOOTNOTE, it)) }
                "endnoteReference" -> e.wAttr("id")?.let { e.setW("id", copyNote(NoteKind.ENDNOTE, it)) }
                "commentRangeStart", "commentRangeEnd", "commentReference" -> toRemove.add(e)
                "bookmarkEnd" -> e.wAttr("id")?.let { id ->
                    if (id in removedBookmarkIds) toRemove.add(e) else bookmarkIdMap[id]?.let { e.setW("id", it) }
                }
                "hyperlink" -> e.wAttr("anchor")?.let { a -> bookmarkRename[a]?.let { e.setW("anchor", it) } }
                "p" -> explicitParaStyle?.let { st ->
                    val pPr = e.childW("pPr")
                    if (pPr?.childW("pStyle") == null) {
                        val ps = e.wNew("pStyle"); ps.setW("val", st)
                        setOrdered(ensurePPr(e), ps, SchemaOrder.PPR)
                    }
                }
                "tbl" -> explicitTableStyle?.let { st ->
                    val tblPr = ensureTblPr(e)
                    if (tblPr.childW("tblStyle") == null) {
                        val ts = e.wNew("tblStyle"); ts.setW("val", st)
                        setOrdered(tblPr, ts, SchemaOrder.TBLPR)
                    }
                }
            }
        }
        for (e in toRemove) e.remove()
        if (themeDiffers) roots.forEach { ThemeFreezer.freeze(it, srcTheme) }
    }

    private fun rewriteRelationshipAttributes(e: Element, srcPart: String, tgtPart: String) {
        val attrs = e.attributes
        if (attrs.length == 0) return
        val todo = ArrayList<Triple<String, String, String>>() // ns, qname, valor
        for (k in 0 until attrs.length) {
            val a = attrs.item(k)
            val ns = a.namespaceURI
            if (ns == Ns.R || (ns == Ns.O && a.localName == "relid")) {
                todo.add(Triple(ns, a.nodeName, a.nodeValue))
            }
        }
        for ((ns, qn, value) in todo) {
            if (value.isEmpty()) continue
            val newId = copyRelationship(srcPart, value, tgtPart) ?: continue
            e.setAttributeNS(ns, qn, newId)
        }
    }

    /** Copia la relación [relId] de [srcPart] (y la parte a la que apunta) hacia [tgtPart]. */
    private fun copyRelationship(srcPart: String, relId: String, tgtPart: String): String? {
        val key = "$srcPart#$relId|$tgtPart"
        relMap[key]?.let { return it }
        val rel = src.rels(srcPart).byId(relId) ?: return null
        val newId = if (rel.external) {
            tgt.rels(tgtPart).add(rel.type, rel.target, external = true)
        } else {
            val srcTarget = src.resolve(rel.targetPart) ?: return null
            val newPart = copyPart(srcTarget, rel.type)
            tgt.rels(tgtPart).addToPart(rel.type, newPart)
        }
        relMap[key] = newId
        return newId
    }

    /** Copia una parte del fuente al destino (recursivamente con sus relaciones). */
    private fun copyPart(srcName: String, relType: String): String {
        partMap[srcName]?.let { return it }
        val dir = srcName.substringBeforeLast('/', "")
        val file = PartPaths.sanitizeFileName(srcName.substringAfterLast('/'))
        val base = file.substringBeforeLast('.', file)
        val ext = file.substringAfterLast('.', "")
        val desired = (if (dir.isEmpty()) "" else "$dir/") + base + "_d${docIndex + 1}" + (if (ext.isEmpty()) "" else ".$ext")
        val newName = tgt.uniqueName(desired)
        partMap[srcName] = newName

        // Tipo de contenido
        val type = src.contentType(srcName) ?: ContentTypes.forImageExtension(ext)
        if (src.hasOverride(srcName)) tgt.setOverride(newName, type) else tgt.registerContentType(newName, type)

        val isHeaderFooter = RelType.matches(relType, RelType.HEADER) || RelType.matches(relType, RelType.FOOTER)
        if (isHeaderFooter) {
            // Encabezados y pies contienen texto con estilos: se procesan como el cuerpo.
            val d = src.xml(srcName)
            tgt.putXml(newName, d)
            processContent(listOf(d.documentElement), srcName, newName)
        } else {
            tgt.copyPartFrom(src, srcName, newName)
            if (src.hasRels(srcName)) {
                val newRels = tgt.rels(newName)
                for (r in src.rels(srcName).all()) {
                    if (r.external) newRels.add(r.type, r.target, external = true, id = r.id)
                    else {
                        val t = src.resolve(r.targetPart) ?: continue
                        val copied = copyPart(t, r.type)
                        newRels.add(r.type, PartPaths.relativize(PartPaths.dirOf(newName), copied), id = r.id)
                    }
                }
            }
        }
        return newName
    }

    // ------------------------------------------------------------------ notas

    private fun copyNote(kind: NoteKind, srcId: String): String {
        val map = noteMaps.getOrPut(kind) { HashMap() }
        map[srcId]?.let { return it }
        val srcPart = src.relatedPart(srcMain, kind.relType) ?: return srcId
        val srcRoot = src.xml(srcPart).documentElement
        val note = srcRoot.childrenW(kind.item).firstOrNull { it.wAttr("id") == srcId } ?: return srcId
        val tgtPart = ctx.notesPart(kind, srcRoot)
        val tgtDoc = tgt.xml(tgtPart)
        mergeRootNamespaces(tgtDoc, srcRoot.ownerDocument)
        val maxId = tgtDoc.documentElement.childrenW(kind.item).mapNotNull { it.wAttr("id")?.toIntOrNull() }.maxOrNull() ?: 0
        val newId = (maxOf(maxId, 0) + 1).toString()
        map[srcId] = newId
        val copy = tgtDoc.importNode(note, true) as Element
        copy.setW("id", newId)
        tgtDoc.documentElement.appendChild(copy)
        processContent(listOf(copy), srcPart, tgtPart)
        return newId
    }

    // ------------------------------------------------------------------ numeración (listas)

    private fun importNumbering() {
        val srcPart = src.relatedPart(srcMain, RelType.NUMBERING) ?: return
        val srcRoot = src.xml(srcPart).documentElement
        val abstracts = srcRoot.childrenW("abstractNum")
        val nums = srcRoot.childrenW("num")
        if (nums.isEmpty()) return

        val tgtPart = ctx.numberingPart()
        val tgtDoc = tgt.xml(tgtPart)
        val tgtRoot = tgtDoc.documentElement
        mergeRootNamespaces(tgtDoc, srcRoot.ownerDocument)

        var nextAbs = (tgtRoot.childrenW("abstractNum").mapNotNull { it.wAttr("abstractNumId")?.toIntOrNull() }.maxOrNull() ?: -1) + 1
        var nextNum = (tgtRoot.childrenW("num").mapNotNull { it.wAttr("numId")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
        var nextPic = (tgtRoot.childrenW("numPicBullet").mapNotNull { it.wAttr("numPicBulletId")?.toIntOrNull() }.maxOrNull() ?: -1) + 1

        // Viñetas con imagen
        val picMap = HashMap<String, String>()
        val firstAbstractInTgt = tgtRoot.childrenW("abstractNum").firstOrNull()
            ?: tgtRoot.childrenW("num").firstOrNull()
            ?: tgtRoot.childW("numIdMacAtCleanup")
        for (pb in srcRoot.childrenW("numPicBullet")) {
            val copy = tgtDoc.importNode(pb, true) as Element
            val newId = (nextPic++).toString()
            pb.wAttr("numPicBulletId")?.let { picMap[it] = newId }
            copy.setW("numPicBulletId", newId)
            processContent(listOf(copy), srcPart, tgtPart)
            if (firstAbstractInTgt != null) tgtRoot.insertBefore(copy, firstAbstractInTgt) else tgtRoot.appendChild(copy)
        }

        val absMap = HashMap<String, String>()
        val firstNumInTgt = tgtRoot.childrenW("num").firstOrNull() ?: tgtRoot.childW("numIdMacAtCleanup")
        for (a in abstracts) {
            val copy = tgtDoc.importNode(a, true) as Element
            val newId = (nextAbs++).toString()
            a.wAttr("abstractNumId")?.let { absMap[it] = newId }
            copy.setW("abstractNumId", newId)
            // nsid identifica la lista: si coincide con otra, Word las fusionaría.
            copy.childW("nsid")?.setW("val", "%08X".format(Random.nextInt()))
            for (pic in copy.descendantsW("lvlPicBulletId")) pic.wAttr("val")?.let { v -> picMap[v]?.let { pic.setW("val", it) } }
            if (themeDiffers) ThemeFreezer.freeze(copy, srcTheme)
            importedAbstractNums.add(copy)
            if (firstNumInTgt != null) tgtRoot.insertBefore(copy, firstNumInTgt) else tgtRoot.appendChild(copy)
        }
        val cleanup = tgtRoot.childW("numIdMacAtCleanup")
        for (n in nums) {
            val copy = tgtDoc.importNode(n, true) as Element
            val newId = (nextNum++).toString()
            n.wAttr("numId")?.let { numMap[it] = newId }
            copy.setW("numId", newId)
            copy.childW("abstractNumId")?.let { an -> an.wAttr("val")?.let { v -> absMap[v]?.let { an.setW("val", it) } } }
            if (themeDiffers) ThemeFreezer.freeze(copy, srcTheme)
            if (cleanup != null) tgtRoot.insertBefore(copy, cleanup) else tgtRoot.appendChild(copy)
        }
    }

    private fun fixAbstractNumStyleRefs() {
        for (a in importedAbstractNums) {
            for (e in a.allDescendants(includeSelf = true)) {
                if (e.isW("pStyle") || e.isW("styleLink") || e.isW("numStyleLink")) {
                    e.wAttr("val")?.let { v -> styleMap[v]?.let { e.setW("val", it) } }
                }
            }
        }
    }

    // ------------------------------------------------------------------ estilos

    private fun importStyles() {
        val srcPart = src.relatedPart(srcMain, RelType.STYLES) ?: return
        val srcRoot = src.xml(srcPart).documentElement
        val tgtPart = ctx.stylesPart()
        val tgtDoc = tgt.xml(tgtPart)
        val tgtRoot = tgtDoc.documentElement
        mergeRootNamespaces(tgtDoc, srcRoot.ownerDocument)

        val srcStyles = srcRoot.childrenW("style")
        val srcById = srcStyles.associateBy { it.wAttr("styleId") ?: "" }
        val tgtStyles = tgtRoot.childrenW("style")
        val tgtById = tgtStyles.associateBy { it.wAttr("styleId") ?: "" }
        val tgtByName = tgtStyles.associateBy { it.childW("name")?.wAttr("val")?.lowercase() ?: "" }
        val usedIds = HashSet(tgtById.keys)
        val usedNames = HashSet(tgtByName.keys)

        // Diferencias entre los valores por defecto (docDefaults) de ambos documentos.
        val srcDefaults = srcRoot.childW("docDefaults")
        val tgtDefaults = tgtRoot.childW("docDefaults")
        val diffR = propDiff(defaultsProps(srcDefaults, "rPrDefault", "rPr", srcTheme),
            defaultsProps(tgtDefaults, "rPrDefault", "rPr", ctx.theme), RUN_IMPLICIT)
        val diffP = propDiff(defaultsProps(srcDefaults, "pPrDefault", "pPr", srcTheme),
            defaultsProps(tgtDefaults, "pPrDefault", "pPr", ctx.theme), PARA_IMPLICIT)
        val defaultsDiffer = options.styleMode == StyleMode.KEEP_SOURCE && (diffR.isNotEmpty() || diffP.isNotEmpty())

        // Orden topológico por basedOn (padres primero).
        val ordered = ArrayList<Element>()
        val visited = HashSet<String>()
        fun visit(s: Element) {
            val id = s.wAttr("styleId") ?: return
            if (!visited.add(id)) return
            s.childW("basedOn")?.wAttr("val")?.let { p -> srcById[p]?.let { visit(it) } }
            ordered.add(s)
        }
        srcStyles.forEach { visit(it) }

        val added = ArrayList<Element>()
        for (s in ordered) {
            val id = s.wAttr("styleId") ?: continue
            val type = s.wAttr("type") ?: "paragraph"
            val name = s.childW("name")?.wAttr("val") ?: id

            val candidate = tgtDoc.importNode(s, true) as Element
            candidate.childElements().filter { it.isW("rsid") }.forEach { it.remove() }
            if (themeDiffers) ThemeFreezer.freeze(candidate, srcTheme)
            candidate.childW("basedOn")?.let { b -> b.wAttr("val")?.let { v -> styleMap[v]?.let { b.setW("val", it) } } }
            for (n in candidate.descendantsW("numId")) n.wAttr("val")?.let { v -> numMap[v]?.let { n.setW("val", it) } }
            if (defaultsDiffer && candidate.childW("basedOn") == null && type == "paragraph") {
                bakeDefaults(candidate, diffP, diffR)
            }

            val sameId = tgtById[id]
            val sameName = tgtByName[name.lowercase()]
            val existing = sameId?.takeIf { it.wAttr("type") == s.wAttr("type") }
                ?: sameName?.takeIf { it.wAttr("type") == s.wAttr("type") }

            if (existing != null) {
                val existingId = existing.wAttr("styleId")!!
                if (options.styleMode == StyleMode.USE_DESTINATION ||
                    styleKey(candidate, null) == styleKey(existing, ctx.theme)
                ) {
                    styleMap[id] = existingId
                    continue
                }
            }
            val conflict = id in usedIds || name.lowercase() in usedNames
            val newId = if (id in usedIds) uniqueValue(id, usedIds) { "${it}_${docIndex + 1}" } else id
            val newName = if (name.lowercase() in usedNames) uniqueValue(name, usedNames, lower = true) { "$it (${docIndex + 1})" } else name
            usedIds.add(newId); usedNames.add(newName.lowercase())
            styleMap[id] = newId
            candidate.setW("styleId", newId)
            candidate.childW("name")?.setW("val", newName) ?: run {
                val n = candidate.wNew("name"); n.setW("val", newName); setOrdered(candidate, n, SchemaOrder.STYLE)
            }
            if (conflict || candidate.wAttr("default") != null) candidate.removeW("default")
            added.add(candidate)
        }

        // next / link apuntan a otros estilos: se ajustan al final (pueden ser cíclicos).
        val addedIds = added.mapNotNull { it.wAttr("styleId") }.toHashSet()
        for (c in added) {
            for (ref in listOf("next", "link")) {
                val e = c.childW(ref) ?: continue
                val v = e.wAttr("val")
                val mapped = v?.let { styleMap[it] }
                // Un vínculo párrafo<->carácter debe ser mutuo: sólo se mantiene si ambos estilos son nuevos.
                if (mapped == null || (ref == "link" && mapped !in addedIds)) e.remove() else e.setW("val", mapped)
            }
            val lastStyle = tgtRoot.childrenW("style").lastOrNull()
            if (lastStyle != null) tgtRoot.insertAfter(c, lastStyle) else tgtRoot.appendChild(c)
        }

        // Párrafos/tablas sin estilo usan el estilo por defecto: si el del fuente se renombró,
        // hay que indicarlo explícitamente para que conserven su aspecto.
        fun defaultOf(styles: List<Element>, type: String) =
            styles.firstOrNull { it.wAttr("type") == type && it.wAttr("default").let { d -> d == "1" || d == "true" } }
                ?.wAttr("styleId")
        val srcDefPara = defaultOf(srcStyles, "paragraph")
        val tgtDefPara = defaultOf(tgtStyles, "paragraph")
        if (srcDefPara != null && styleMap[srcDefPara] != null && styleMap[srcDefPara] != tgtDefPara) {
            explicitParaStyle = styleMap[srcDefPara]
        }
        val srcDefTbl = defaultOf(srcStyles, "table")
        val tgtDefTbl = defaultOf(tgtStyles, "table")
        if (srcDefTbl != null && styleMap[srcDefTbl] != null && styleMap[srcDefTbl] != tgtDefTbl) {
            explicitTableStyle = styleMap[srcDefTbl]
        }
    }

    private fun uniqueValue(base: String, used: Set<String>, lower: Boolean = false, make: (String) -> String): String {
        var candidate = make(base)
        var i = 2
        while ((if (lower) candidate.lowercase() else candidate) in used) {
            candidate = make("$base$i"); i++
        }
        return candidate
    }

    /** Clave para comparar dos estilos ignorando rsid, next/link y metadatos de interfaz. */
    private fun styleKey(style: Element, theme: ThemeInfo?): String {
        val c = style.cloneNode(true) as Element
        if (theme != null && themeDiffers) ThemeFreezer.freeze(c, theme)
        for (e in c.childElements()) {
            if (e.namespaceURI == Ns.W && e.localName in IGNORED_STYLE_CHILDREN) e.remove()
        }
        c.removeW("default"); c.removeW("customStyle")
        return Xml.canonical(c).replace(Regex("""\s+"""), " ")
    }

    private fun defaultsProps(defaults: Element?, wrapper: String, inner: String, theme: ThemeInfo?): Element? {
        val e = defaults?.childW(wrapper)?.childW(inner) ?: return null
        val c = e.cloneNode(true) as Element
        if (themeDiffers) ThemeFreezer.freeze(c, theme)
        return c
    }

    /** Propiedades del fuente que difieren de las del destino (incluye valores implícitos). */
    private fun propDiff(src: Element?, tgt: Element?, implicit: Map<String, Map<String, String>>): List<Element> {
        val out = ArrayList<Element>()
        val srcChildren = src?.childElements().orEmpty()
        val tgtChildren = tgt?.childElements().orEmpty()
        for (c in srcChildren) {
            val t = tgtChildren.firstOrNull { it.localName == c.localName }
            if (t == null || Xml.canonical(c) != Xml.canonical(t)) out.add(c)
        }
        for (t in tgtChildren) {
            if (srcChildren.any { it.localName == t.localName }) continue
            val defaults = implicit[t.localName] ?: continue
            val e = t.ownerDocument.w(t.localName)
            for ((k, v) in defaults) e.setW(k, v)
            out.add(e)
        }
        return out
    }

    private fun bakeDefaults(style: Element, diffP: List<Element>, diffR: List<Element>) {
        fun merge(target: Element, props: List<Element>, order: List<String>) {
            for (p in props) {
                val existing = target.childW(p.localName)
                if (existing == null) {
                    setOrdered(target, style.ownerDocument.importNode(p, true) as Element, order)
                } else if (p.localName in ATTRIBUTE_MERGED) {
                    val attrs = p.attributes
                    for (k in 0 until attrs.length) {
                        val a = attrs.item(k)
                        if (a.namespaceURI == Ns.W && !existing.hasAttributeNS(Ns.W, a.localName)) {
                            existing.setAttributeNS(Ns.W, "w:${a.localName}", a.nodeValue)
                        }
                    }
                }
            }
        }
        if (diffP.isNotEmpty()) merge(ensureOrdered(style, "pPr", SchemaOrder.STYLE), diffP, SchemaOrder.PPR)
        if (diffR.isNotEmpty()) merge(ensureOrdered(style, "rPr", SchemaOrder.STYLE), diffR, SchemaOrder.RPR)
    }

    // ------------------------------------------------------------------ fuentes

    private fun importFonts() {
        val srcPart = src.relatedPart(srcMain, RelType.FONT_TABLE) ?: return
        val tgtPart = tgt.relatedPart(ctx.mainPart, RelType.FONT_TABLE) ?: return
        val srcRoot = src.xml(srcPart).documentElement
        val tgtDoc = tgt.xml(tgtPart)
        val tgtRoot = tgtDoc.documentElement
        mergeRootNamespaces(tgtDoc, srcRoot.ownerDocument)
        val existing = tgtRoot.childrenW("font").mapNotNull { it.wAttr("name") }.toHashSet()
        for (f in srcRoot.childrenW("font")) {
            val name = f.wAttr("name") ?: continue
            if (name in existing) continue
            val copy = tgtDoc.importNode(f, true) as Element
            tgtRoot.appendChild(copy)
            // Fuentes incrustadas (embedRegular… con r:id) se copian también.
            processContent(listOf(copy), srcPart, tgtPart)
            existing.add(name)
        }
    }

    companion object {
        private val IGNORED_STYLE_CHILDREN = setOf("next", "link", "rsid", "uiPriority", "qFormat", "semiHidden",
            "unhideWhenUsed", "hidden", "locked", "aliases", "autoRedefine", "personal", "personalCompose", "personalReply")
        private val ATTRIBUTE_MERGED = setOf("rFonts", "lang", "spacing", "ind")
        private val RUN_IMPLICIT = mapOf(
            "sz" to mapOf("val" to "20"),
            "szCs" to mapOf("val" to "20"),
            "rFonts" to mapOf("ascii" to "Times New Roman", "hAnsi" to "Times New Roman", "cs" to "Times New Roman"),
            "b" to mapOf("val" to "0"), "i" to mapOf("val" to "0"),
            "color" to mapOf("val" to "auto"),
            "kern" to mapOf("val" to "0"),
        )
        private val PARA_IMPLICIT = mapOf(
            "spacing" to mapOf("before" to "0", "after" to "0", "line" to "240", "lineRule" to "auto"),
            "ind" to mapOf("left" to "0", "right" to "0", "firstLine" to "0"),
            "jc" to mapOf("val" to "left"),
        )

        /** Copia las declaraciones de espacios de nombres y mc:Ignorable de la raíz fuente a la destino. */
        internal fun mergeRootNamespaces(tgtDoc: Document, srcDoc: Document) {
            val tgtRoot = tgtDoc.documentElement
            val srcRoot = srcDoc.documentElement
            val declared = HashMap<String, String>()
            fun collect(e: Element, into: MutableMap<String, String>) {
                val attrs = e.attributes
                for (k in 0 until attrs.length) {
                    val a = attrs.item(k)
                    if (a.nodeName.startsWith("xmlns:")) into[a.nodeName.substringAfter("xmlns:")] = a.nodeValue
                }
                e.prefix?.let { p -> if (e.namespaceURI != null) into.putIfAbsent(p, e.namespaceURI) }
            }
            collect(tgtRoot, declared)
            val srcDecl = LinkedHashMap<String, String>()
            collect(srcRoot, srcDecl)
            for ((p, uri) in srcDecl) {
                if (p !in declared) {
                    tgtRoot.setAttributeNS(Ns.XMLNS, "xmlns:$p", uri)
                    declared[p] = uri
                }
            }
            val srcIgn = srcRoot.getAttributeNS(Ns.MC, "Ignorable").split(' ').filter { it.isNotBlank() }
            if (srcIgn.isNotEmpty()) {
                val tgtIgn = tgtRoot.getAttributeNS(Ns.MC, "Ignorable").split(' ').filter { it.isNotBlank() }.toMutableList()
                for (p in srcIgn) if (p !in tgtIgn && declared[p] == srcDecl[p]) tgtIgn.add(p)
                if ("mc" !in declared) tgtRoot.setAttributeNS(Ns.XMLNS, "xmlns:mc", Ns.MC)
                tgtRoot.setAttributeNS(Ns.MC, "mc:Ignorable", tgtIgn.joinToString(" "))
            }
        }
    }
}
