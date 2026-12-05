package com.docufusion.core.docx

import org.w3c.dom.Attr
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory

/** Espacios de nombres OOXML usados por el motor. */
object Ns {
    const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    const val PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
    const val CT = "http://schemas.openxmlformats.org/package/2006/content-types"
    const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    const val WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
    const val PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture"
    const val MC = "http://schemas.openxmlformats.org/markup-compatibility/2006"
    const val W14 = "http://schemas.microsoft.com/office/word/2010/wordml"
    const val WPS = "http://schemas.microsoft.com/office/word/2010/wordprocessingShape"
    const val O = "urn:schemas-microsoft-com:office:office"
    const val XML = "http://www.w3.org/XML/1998/namespace"
    const val XMLNS = "http://www.w3.org/2000/xmlns/"
    const val STRICT_W = "http://purl.oclc.org/ooxml/wordprocessingml/main"
}

/** Tipos de relación (se comparan por el sufijo para aceptar variantes). */
object RelType {
    private const val BASE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/"
    const val OFFICE_DOCUMENT = BASE + "officeDocument"
    const val STYLES = BASE + "styles"
    const val NUMBERING = BASE + "numbering"
    const val THEME = BASE + "theme"
    const val FOOTNOTES = BASE + "footnotes"
    const val ENDNOTES = BASE + "endnotes"
    const val HEADER = BASE + "header"
    const val FOOTER = BASE + "footer"
    const val IMAGE = BASE + "image"
    const val FONT_TABLE = BASE + "fontTable"
    const val SETTINGS = BASE + "settings"

    fun short(type: String) = type.substringAfterLast('/')
    fun matches(type: String, wanted: String) = short(type) == short(wanted)
}

object ContentTypes {
    const val HEADER = "application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"
    const val FOOTER = "application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"
    const val STYLES = "application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"
    const val NUMBERING = "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"
    const val FOOTNOTES = "application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml"
    const val ENDNOTES = "application/vnd.openxmlformats-officedocument.wordprocessingml.endnotes+xml"
    const val RELS = "application/vnd.openxmlformats-package.relationships+xml"

    fun forImageExtension(ext: String): String = when (ext.lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "webp" -> "image/webp"
        "emf" -> "image/x-emf"
        "wmf" -> "image/x-wmf"
        "svg" -> "image/svg+xml"
        else -> "application/octet-stream"
    }
}

object Xml {
    private val factory: DocumentBuilderFactory by lazy {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            // Protección XXE; algunos parsers (Android) no soportan todas las features.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
    }

    private val builder = ThreadLocal<DocumentBuilder>()

    private fun newBuilder(): DocumentBuilder =
        builder.get() ?: factory.newDocumentBuilder().also { builder.set(it) }

    fun parse(bytes: ByteArray): Document {
        val doc = newBuilder().parse(ByteArrayInputStream(bytes))
        restoreRootNamespaceDeclarations(doc, bytes)
        return doc
    }

    fun parse(input: InputStream): Document = parse(input.readBytes())

    fun newDocument(): Document = newBuilder().newDocument()

    /**
     * Algunos parsers (p. ej. el de Android) no exponen los atributos xmlns como nodos.
     * Word necesita que los prefijos listados en mc:Ignorable estén declarados en la raíz,
     * así que leemos las declaraciones directamente del texto de la etiqueta raíz.
     */
    private val xmlnsRegex = Regex("""xmlns(?::([A-Za-z_][\w.\-]*))?\s*=\s*(["'])(.*?)\2""")

    private fun restoreRootNamespaceDeclarations(doc: Document, bytes: ByteArray) {
        val root = doc.documentElement ?: return
        val head = String(bytes, 0, minOf(bytes.size, 65536), Charsets.UTF_8)
        var i = 0
        while (true) {
            i = head.indexOf('<', i)
            if (i < 0 || i + 1 >= head.length) return
            val c = head[i + 1]
            if (c == '?' || c == '!') { i++; continue }
            break
        }
        val end = head.indexOf('>', i)
        if (end < 0) return
        val tag = head.substring(i, end)
        for (m in xmlnsRegex.findAll(tag)) {
            val prefix = m.groupValues[1]
            val uri = m.groupValues[3]
            val qn = if (prefix.isEmpty()) "xmlns" else "xmlns:$prefix"
            root.setAttributeNS(Ns.XMLNS, qn, uri)
        }
    }

    // ------------------------------------------------------------------ serialización

    fun serialize(doc: Document, out: OutputStream) {
        val w = OutputStreamWriter(out, Charsets.UTF_8).buffered(64 * 1024)
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n")
        writeElement(doc.documentElement, w, mapOf("xml" to Ns.XML))
        w.flush()
    }

    fun toBytes(doc: Document): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        serialize(doc, bos)
        return bos.toByteArray()
    }

    /** Serialización canónica (sin declaración) para comparar fragmentos. */
    fun canonical(el: Element): String {
        val sw = java.io.StringWriter()
        writeElement(el, sw, mapOf("xml" to Ns.XML))
        return sw.toString()
    }

    private fun writeElement(el: Element, w: Writer, parentScope: Map<String, String>) {
        var scope = parentScope
        val decls = LinkedHashMap<String, String>()

        fun declare(prefix: String, uri: String) {
            if (prefix == "xml") return
            if (scope[prefix] != uri) {
                if (scope === parentScope) scope = HashMap(parentScope)
                (scope as HashMap)[prefix] = uri
                decls[prefix] = uri
            }
        }

        val attrs = el.attributes
        val plainAttrs = ArrayList<Attr>(attrs.length)
        for (k in 0 until attrs.length) {
            val a = attrs.item(k) as Attr
            if (a.namespaceURI == Ns.XMLNS || a.name == "xmlns" || a.name.startsWith("xmlns:")) {
                val prefix = if (a.name == "xmlns") "" else a.name.substringAfter("xmlns:")
                declare(prefix, a.value)
            } else plainAttrs.add(a)
        }
        val elNs = el.namespaceURI
        val elPrefix = el.prefix ?: ""
        if (elNs != null) declare(elPrefix, elNs)
        else if (elPrefix.isEmpty() && !scope[""].isNullOrEmpty()) declare("", "")

        val attrNames = ArrayList<String>(plainAttrs.size)
        for (a in plainAttrs) {
            val ns = a.namespaceURI
            val local = a.localName ?: a.name
            val qn = when {
                ns == null -> local
                ns == Ns.XML -> "xml:$local"
                else -> {
                    var p = a.prefix
                    if (p.isNullOrEmpty()) {
                        p = scope.entries.firstOrNull { it.value == ns && it.key.isNotEmpty() }?.key ?: "ns0"
                    }
                    declare(p, ns)
                    "$p:$local"
                }
            }
            attrNames.add(qn)
        }

        val qname = if (elPrefix.isEmpty()) (el.localName ?: el.tagName) else "$elPrefix:${el.localName}"
        w.write("<"); w.write(qname)
        for ((p, uri) in decls) {
            w.write(if (p.isEmpty()) " xmlns=\"" else " xmlns:$p=\"")
            escapeAttr(uri, w); w.write("\"")
        }
        for ((idx, a) in plainAttrs.withIndex()) {
            w.write(" "); w.write(attrNames[idx]); w.write("=\"")
            escapeAttr(a.value, w); w.write("\"")
        }
        var child = el.firstChild
        if (child == null) { w.write("/>"); return }
        w.write(">")
        while (child != null) {
            when (child.nodeType) {
                Node.ELEMENT_NODE -> writeElement(child as Element, w, scope)
                Node.TEXT_NODE -> escapeText(child.nodeValue, w)
                Node.CDATA_SECTION_NODE -> escapeText(child.nodeValue, w)
                Node.COMMENT_NODE -> { w.write("<!--"); w.write(child.nodeValue.replace("--", "- -")); w.write("-->") }
                Node.PROCESSING_INSTRUCTION_NODE -> { w.write("<?"); w.write(child.nodeName); w.write(" "); w.write(child.nodeValue); w.write("?>") }
                Node.ENTITY_REFERENCE_NODE -> { /* no se esperan */ }
            }
            child = child.nextSibling
        }
        w.write("</"); w.write(qname); w.write(">")
    }

    private fun escapeText(s: String, w: Writer) {
        for (ch in s) when (ch) {
            '&' -> w.write("&amp;")
            '<' -> w.write("&lt;")
            '>' -> w.write("&gt;")
            '\r' -> w.write("&#13;")
            else -> if (isXmlChar(ch)) w.write(ch.code)
        }
    }

    private fun escapeAttr(s: String, w: Writer) {
        for (ch in s) when (ch) {
            '&' -> w.write("&amp;")
            '<' -> w.write("&lt;")
            '>' -> w.write("&gt;")
            '"' -> w.write("&quot;")
            '\n' -> w.write("&#10;")
            '\r' -> w.write("&#13;")
            '\t' -> w.write("&#9;")
            else -> if (isXmlChar(ch)) w.write(ch.code)
        }
    }

    fun isXmlChar(ch: Char): Boolean {
        val c = ch.code
        return c == 0x9 || c == 0xA || c == 0xD || (c in 0x20..0xFFFD)
    }

    fun sanitize(s: String): String = if (s.all { isXmlChar(it) }) s else s.filter { isXmlChar(it) }
}

// ---------------------------------------------------------------------- utilidades DOM

fun Element.childElements(): List<Element> {
    val out = ArrayList<Element>()
    var n = firstChild
    while (n != null) { if (n is Element) out.add(n); n = n.nextSibling }
    return out
}

fun Element.isW(local: String) = namespaceURI == Ns.W && localName == local

fun Element.childW(local: String): Element? {
    var n = firstChild
    while (n != null) { if (n is Element && n.isW(local)) return n; n = n.nextSibling }
    return null
}

fun Element.childrenW(local: String): List<Element> = childElements().filter { it.isW(local) }

/** Lista estática (no viva) de descendientes con espacio W y nombre local dado. */
fun Element.descendantsW(local: String): List<Element> = descendants(Ns.W, local)

fun Element.descendants(ns: String, local: String): List<Element> {
    val nl = getElementsByTagNameNS(ns, local)
    return List(nl.length) { nl.item(it) as Element }
}

fun Element.allDescendants(includeSelf: Boolean = false): List<Element> {
    val out = ArrayList<Element>()
    if (includeSelf) out.add(this)
    fun walk(e: Element) {
        var n = e.firstChild
        while (n != null) { if (n is Element) { out.add(n); walk(n) }; n = n.nextSibling }
    }
    walk(this)
    return out
}

fun Element.wAttr(name: String): String? = if (hasAttributeNS(Ns.W, name)) getAttributeNS(Ns.W, name) else null

fun Element.setW(name: String, value: String) = setAttributeNS(Ns.W, "w:$name", value)

fun Element.removeW(name: String) { if (hasAttributeNS(Ns.W, name)) removeAttributeNS(Ns.W, name) }

fun Document.w(local: String): Element = createElementNS(Ns.W, "w:$local")

fun Element.wNew(local: String): Element = ownerDocument.w(local)

fun Element.remove() { parentNode?.removeChild(this) }

fun Element.insertAfter(newNode: Node, ref: Node) {
    val next = ref.nextSibling
    if (next == null) appendChild(newNode) else insertBefore(newNode, next)
}

fun Element.textContentOrEmpty(): String = textContent ?: ""

/**
 * Orden de los hijos de pPr / rPr / sectPr / estilos según el esquema OOXML.
 * Word rechaza documentos con elementos fuera de orden, así que toda inserción pasa por aquí.
 */
object SchemaOrder {
    val PPR = listOf(
        "pStyle", "keepNext", "keepLines", "pageBreakBefore", "framePr", "widowControl", "numPr",
        "suppressLineNumbers", "pBdr", "shd", "tabs", "suppressAutoHyphens", "kinsoku", "wordWrap",
        "overflowPunct", "topLinePunct", "autoSpaceDE", "autoSpaceDN", "bidi", "adjustRightInd",
        "snapToGrid", "spacing", "ind", "contextualSpacing", "mirrorIndents", "suppressOverlap", "jc",
        "textDirection", "textAlignment", "textboxTightWrap", "outlineLvl", "divId", "cnfStyle", "rPr",
        "sectPr", "pPrChange"
    )
    val RPR = listOf(
        "ins", "del", "moveFrom", "moveTo",
        "rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline",
        "shadow", "emboss", "imprint", "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing",
        "w", "kern", "position", "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText",
        "vertAlign", "rtl", "cs", "em", "lang", "eastAsianLayout", "specVanish", "oMath", "rPrChange"
    )
    val SECTPR = listOf(
        "headerReference", "footerReference", "footnotePr", "endnotePr", "type", "pgSz", "pgMar",
        "paperSrc", "pgBorders", "lnNumType", "pgNumType", "cols", "formProt", "vAlign", "noEndnote",
        "titlePg", "textDirection", "bidi", "rtlGutter", "docGrid", "printerSettings", "sectPrChange"
    )
    val STYLE = listOf(
        "name", "aliases", "basedOn", "next", "link", "autoRedefine", "hidden", "uiPriority", "semiHidden",
        "unhideWhenUsed", "qFormat", "locked", "personal", "personalCompose", "personalReply", "rsid",
        "pPr", "rPr", "tblPr", "trPr", "tcPr", "tblStylePr"
    )
    val TBLPR = listOf(
        "tblStyle", "tblpPr", "tblOverlap", "bidiVisual", "tblStyleRowBandSize", "tblStyleColBandSize",
        "tblW", "jc", "tblCellSpacing", "tblInd", "tblBorders", "shd", "tblLayout", "tblCellMar", "tblLook",
        "tblCaption", "tblDescription", "tblPrChange"
    )
}

/**
 * Inserta (o reemplaza) [child] dentro de [parent] respetando [order].
 * Elementos desconocidos se colocan al final.
 */
fun setOrdered(parent: Element, child: Element, order: List<String>): Element {
    val name = child.localName
    parent.childElements().firstOrNull { it.namespaceURI == child.namespaceURI && it.localName == name }?.let {
        parent.replaceChild(child, it); return child
    }
    val myIdx = order.indexOf(name).let { if (it < 0) Int.MAX_VALUE else it }
    val before = parent.childElements().firstOrNull {
        val idx = order.indexOf(it.localName).let { i -> if (i < 0) Int.MAX_VALUE else i }
        idx > myIdx
    }
    if (before != null) parent.insertBefore(child, before) else parent.appendChild(child)
    return child
}

/** Devuelve el hijo W [local] de [parent], creándolo en la posición correcta si falta. */
fun ensureOrdered(parent: Element, local: String, order: List<String>): Element =
    parent.childW(local) ?: setOrdered(parent, parent.wNew(local), order)

fun ensurePPr(p: Element): Element {
    p.childW("pPr")?.let { return it }
    val pPr = p.wNew("pPr")
    val first = p.firstChild
    if (first == null) p.appendChild(pPr) else p.insertBefore(pPr, first)
    return pPr
}

fun ensureRPr(r: Element): Element {
    r.childW("rPr")?.let { return it }
    val rPr = r.wNew("rPr")
    val first = r.firstChild
    if (first == null) r.appendChild(rPr) else r.insertBefore(rPr, first)
    return rPr
}

fun ensureTblPr(tbl: Element): Element {
    tbl.childW("tblPr")?.let { return it }
    val p = tbl.wNew("tblPr")
    val first = tbl.firstChild
    if (first == null) tbl.appendChild(p) else tbl.insertBefore(p, first)
    return p
}
