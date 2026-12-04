package com.docufusion.core.docx

import org.w3c.dom.Element

/**
 * Vista "texto plano" de un párrafo de Word y operaciones de edición que respetan el formato.
 *
 * El texto visible se reparte en muchos runs (<w:r>), cada uno con su formato. Estas funciones
 * permiten editar el párrafo como si fuera una cadena, tocando sólo los runs afectados: el resto
 * del párrafo conserva exactamente su tipografía y estilo originales.
 *
 *  - Tabulación  -> '\t'
 *  - Salto de línea -> '\n'
 *  - Imagen, símbolo, nota, ecuación… -> '￼' (un carácter "objeto")
 */
object ParagraphText {
    const val OBJECT = '￼'

    enum class Kind { TEXT, TAB, BREAK, OBJECT, HYPHEN }

    class Token(val el: Element, val run: Element?, val kind: Kind, val text: String, val start: Int) {
        val end get() = start + text.length
    }

    fun tokens(p: Element): List<Token> {
        val out = ArrayList<Token>()
        var pos = 0
        fun add(el: Element, run: Element?, kind: Kind, text: String) {
            out.add(Token(el, run, kind, text, pos)); pos += text.length
        }
        fun runTokens(r: Element) {
            for (c in r.childElements()) {
                if (c.namespaceURI == Ns.W) when (c.localName) {
                    "t" -> add(c, r, Kind.TEXT, c.textContentOrEmpty())
                    "tab", "ptab" -> add(c, r, Kind.TAB, "\t")
                    "br", "cr" -> add(c, r, Kind.BREAK, "\n")
                    "noBreakHyphen" -> add(c, r, Kind.HYPHEN, "-")
                    "drawing", "pict", "object", "sym", "footnoteReference", "endnoteReference", "ruby" ->
                        add(c, r, Kind.OBJECT, OBJECT.toString())
                } else if (c.namespaceURI == Ns.MC && c.localName == "AlternateContent") {
                    add(c, r, Kind.OBJECT, OBJECT.toString())
                }
            }
        }
        fun walk(container: Element) {
            for (c in container.childElements()) {
                if (c.namespaceURI == Ns.W) when (c.localName) {
                    "r" -> runTokens(c)
                    "sdt" -> c.childW("sdtContent")?.let { walk(it) }
                    "ins", "moveTo", "hyperlink", "smartTag", "fldSimple", "customXml", "bdo", "dir" -> walk(c)
                } else if (c.localName == "AlternateContent" || c.localName == "oMath" || c.localName == "oMathPara") {
                    add(c, null, Kind.OBJECT, OBJECT.toString())
                }
            }
        }
        walk(p)
        return out
    }

    fun text(p: Element): String {
        val sb = StringBuilder()
        for (t in tokens(p)) sb.append(t.text)
        return sb.toString()
    }

    // ------------------------------------------------------------------ edición de texto

    /** Sustituye el texto del párrafo tocando sólo la parte que cambió. */
    fun setText(p: Element, newTextRaw: String) {
        val newText = Xml.sanitize(newTextRaw)
        val old = text(p)
        if (old == newText) return
        var pre = 0
        val max = minOf(old.length, newText.length)
        while (pre < max && old[pre] == newText[pre]) pre++
        var suf = 0
        while (suf < max - pre && old[old.length - 1 - suf] == newText[newText.length - 1 - suf]) suf++
        val removedEnd = old.length - suf
        val inserted = newText.substring(pre, newText.length - suf)
        when {
            pre == removedEnd -> insert(p, pre, inserted, preferNext = pre == 0)
            inserted.isEmpty() -> delete(p, pre, removedEnd)
            else -> replace(p, pre, removedEnd, inserted)
        }
    }

    /** Reemplaza [start, end) heredando el formato del primer carácter sustituido. */
    fun replace(p: Element, start: Int, end: Int, text: String) {
        if (text.isEmpty()) { delete(p, start, end); return }
        insert(p, start, text, preferNext = true)
        delete(p, start + text.length, end + text.length)
    }

    fun insert(p: Element, pos: Int, textRaw: String, preferNext: Boolean = false) {
        val text = Xml.sanitize(textRaw)
        if (text.isEmpty()) return
        val toks = tokens(p)
        val textToks = toks.filter { it.kind == Kind.TEXT && it.run != null }
        val target = if (preferNext) {
            textToks.firstOrNull { it.start <= pos && pos < it.end } ?: textToks.firstOrNull { it.start <= pos && pos <= it.end }
        } else {
            textToks.lastOrNull { it.start < pos && pos <= it.end } ?: textToks.firstOrNull { it.start <= pos && pos <= it.end }
        }
        if (target != null) {
            insertIntoText(target.el, pos - target.start, text)
            return
        }
        val withRun = toks.filter { it.run != null }
        val before = withRun.lastOrNull { it.end == pos && it.text.isNotEmpty() }
        val after = withRun.firstOrNull { it.start == pos && it.text.isNotEmpty() }
        when {
            before != null && (!preferNext || after == null) -> {
                var ref: org.w3c.dom.Node = before.el
                for (e in createSequence(p, text)) { before.run!!.insertAfter(e, ref); ref = e }
            }
            after != null -> for (e in createSequence(p, text)) after.run!!.insertBefore(e, after.el)
            else -> {
                val r = p.wNew("r")
                markRunProperties(p)?.let { r.appendChild(it) }
                for (e in createSequence(p, text)) r.appendChild(e)
                val anchor = withRun.lastOrNull()?.run
                if (anchor != null && anchor.parentNode != null) (anchor.parentNode as Element).insertAfter(r, anchor)
                else p.appendChild(r)
            }
        }
    }

    fun delete(p: Element, start: Int, end: Int) {
        if (end <= start) return
        val touchedRuns = LinkedHashSet<Element>()
        for (t in tokens(p)) {
            if (t.end <= start || t.start >= end || t.text.isEmpty()) continue
            when (t.kind) {
                Kind.TEXT -> {
                    val s = maxOf(start, t.start) - t.start
                    val e = minOf(end, t.end) - t.start
                    val newText = t.text.removeRange(s, e)
                    if (newText.isEmpty()) t.el.remove() else setT(t.el, newText)
                }
                else -> t.el.remove()
            }
            t.run?.let { touchedRuns.add(it) }
        }
        for (r in touchedRuns) {
            if (r.childElements().none { !it.isW("rPr") }) {
                val parent = r.parentNode as? Element
                r.remove()
                // Contenedores (hipervínculos, inserciones) que quedan vacíos también sobran.
                if (parent != null && parent !== p && parent.namespaceURI == Ns.W &&
                    parent.localName in setOf("hyperlink", "ins", "smartTag") && parent.childElements().isEmpty()
                ) parent.remove()
            }
        }
    }

    private fun setT(t: Element, s: String) {
        t.textContent = s
        // Sin xml:space="preserve" Word recortaría los espacios de los extremos.
        t.setAttributeNS(Ns.XML, "xml:space", "preserve")
    }

    private fun insertIntoText(t: Element, offset: Int, text: String) {
        val s = t.textContentOrEmpty()
        val o = offset.coerceIn(0, s.length)
        if (text.none { it == '\t' || it == '\n' }) {
            setT(t, s.substring(0, o) + text + s.substring(o))
            return
        }
        val run = t.parentNode as Element
        val seq = createSequence(t, s.substring(0, o) + text + s.substring(o))
        var ref: org.w3c.dom.Node = t
        for (e in seq) { run.insertAfter(e, ref); ref = e }
        t.remove()
    }

    /** Convierte texto con \t y \n en <w:t>, <w:tab/> y <w:br/>. */
    private fun createSequence(ctx: Element, text: String): List<Element> {
        val out = ArrayList<Element>()
        val sb = StringBuilder()
        fun flush() {
            if (sb.isNotEmpty()) { val t = ctx.wNew("t"); setT(t, sb.toString()); out.add(t); sb.clear() }
        }
        for (ch in text) when (ch) {
            '\t' -> { flush(); out.add(ctx.wNew("tab")) }
            '\n' -> { flush(); out.add(ctx.wNew("br")) }
            OBJECT -> {}
            else -> sb.append(ch)
        }
        flush()
        return out
    }

    /** Propiedades de la "marca de párrafo": el formato que Word usa para texto nuevo en un párrafo vacío. */
    private fun markRunProperties(p: Element): Element? {
        val mark = p.childW("pPr")?.childW("rPr") ?: return null
        val c = mark.cloneNode(true) as Element
        c.childElements().filter { it.namespaceURI == Ns.W && it.localName in setOf("ins", "del", "moveFrom", "moveTo", "rPrChange") }
            .forEach { it.remove() }
        return c
    }

    // ------------------------------------------------------------------ formato por rango

    /** Garantiza que haya un límite de run en [pos] (divide runs si hace falta). */
    fun splitAt(p: Element, pos: Int) {
        var toks = tokens(p)
        toks.firstOrNull { it.kind == Kind.TEXT && it.start < pos && pos < it.end }?.let { t ->
            val k = pos - t.start
            val s = t.text
            setT(t.el, s.substring(0, k))
            val t2 = p.wNew("t"); setT(t2, s.substring(k))
            t.run!!.insertAfter(t2, t.el)
            toks = tokens(p)
        }
        val before = toks.lastOrNull { it.run != null && it.end == pos && it.text.isNotEmpty() }
        val after = toks.firstOrNull { it.run != null && it.start == pos && it.text.isNotEmpty() }
        if (before != null && after != null && before.run === after.run) splitRunBefore(after.run!!, after.el)
    }

    private fun splitRunBefore(run: Element, child: Element) {
        val newRun = run.cloneNode(false) as Element
        run.childW("rPr")?.let { newRun.appendChild(it.cloneNode(true)) }
        var n: org.w3c.dom.Node? = child
        while (n != null) {
            val next = n.nextSibling
            run.removeChild(n)
            newRun.appendChild(n)
            n = next
        }
        (run.parentNode as Element).insertAfter(newRun, run)
    }

    /** Runs que cubren el rango (tras dividir en los bordes). */
    fun runsInRange(p: Element, start: Int, end: Int, split: Boolean): List<Element> {
        if (split) { splitAt(p, start); splitAt(p, end) }
        return tokens(p).filter { it.run != null && it.text.isNotEmpty() && it.start < end && it.end > start }
            .mapNotNull { it.run }.distinct()
    }
}
