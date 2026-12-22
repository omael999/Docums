package com.docufusion.core.office

import com.docufusion.core.docx.DocxException
import com.docufusion.core.docx.Ns
import com.docufusion.core.docx.Xml
import com.docufusion.core.docx.childElements
import com.docufusion.core.docx.descendants
import org.w3c.dom.Element
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Herramientas avanzadas de Presenta: alinear y distribuir, recortar, girar libre, sombra, transparencia, degradado,
 * copiar formato y objetos, diagramas, dibujo a mano, filas y columnas de tablas, buscar y reemplazar, esquema…
 */

enum class AlignKind(val label: String) {
    LEFT("Alinear a la izquierda"), CENTER("Centrar horizontalmente"), RIGHT("Alinear a la derecha"),
    TOP("Alinear arriba"), MIDDLE("Centrar verticalmente"), BOTTOM("Alinear abajo"),
}

enum class DashKind(val label: String, val xml: String) { SOLID("Continua", "solid"), DOTS("Puntos", "sysDot"), DASH("Guiones", "dash"), LONG("Guiones largos", "lgDash"), DASH_DOT("Guion y punto", "dashDot") }

enum class ShadowKind(val label: String, val blur: Float, val dist: Float, val dir: Float, val alpha: Int) {
    NONE("Sin sombra", 0f, 0f, 0f, 0), SOFT("Suave", 10f, 3f, 90f, 35), DOWN("Abajo a la derecha", 5f, 4f, 45f, 45), STRONG("Marcada", 4f, 7f, 45f, 55), GLOW("Alrededor", 14f, 0f, 0f, 45),
}

enum class DiagramKind(val label: String, val example: String) {
    PROCESS("Proceso", "Idea\nDiseño\nPrueba\nEntrega"),
    LIST("Lista de bloques", "Objetivo\nPlan\nResultados"),
    CYCLE("Ciclo", "Planear\nHacer\nRevisar\nActuar"),
    PYRAMID("Pirámide", "Visión\nEstrategia\nTareas del día"),
    HIERARCHY("Organigrama", "Dirección\nVentas\n- Norte\n- Sur\nProducción\n- Taller\nFinanzas"),
    TIMELINE("Línea de tiempo", "2023: Inicio\n2024: Primer cliente\n2025: Equipo de 10\n2026: Expansión"),
    MATRIX("Matriz de 4", "Fortalezas\nOportunidades\nDebilidades\nAmenazas"),
}

/** Aspecto que se cambia de una forma; lo que es null no se toca. */
data class ShapeStyle(
    /** 0 = invisible, 1 = sólido. */
    val opacity: Float? = null,
    /** Colores del degradado (RRGGBB) y dirección en grados. */
    val gradient: Triple<String, String, Float>? = null,
    val lineWidthPt: Float? = null, val dash: DashKind? = null,
    val startArrow: Boolean? = null, val endArrow: Boolean? = null,
    val shadow: ShadowKind? = null,
)

/** Objeto copiado, con las imágenes que usa, para pegarlo en otra diapositiva u otra presentación. */
class ShapeClip internal constructor(internal val deck: PptxDeck, internal val part: String, internal val xml: ByteArray, val slide: Int,
                                     internal val rels: List<ClipRel>)
internal class ClipRel(val id: String, val type: String, val external: Boolean, val target: String, val bytes: ByteArray?, val contentType: String?)

private const val PM = "http://schemas.openxmlformats.org/presentationml/2006/main"
private const val A = Ns.A
private val NSX = """xmlns:a="$A" xmlns:p="$PM" xmlns:r="${Ns.R}""""
private val FILLS = setOf("noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill")

private fun PptxDeck.slideRoot(i: Int): Element = pkg.xml(slideParts[i]).documentElement
private fun PptxDeck.need(i: Int, id: String): Element = shapeById(i, id) ?: throw DocxException("No se encontró el objeto")
private fun PptxDeck.addXml(i: Int, xml: String): Element {
    val root = slideRoot(i)
    val el = root.ownerDocument.importNode(Xml.parse(xml.toByteArray()).documentElement, true) as Element
    spTree(i).appendChild(el); modified = true
    return el
}
private fun Element.child(n: String): Element? = childElements().firstOrNull { it.localName == n }
private fun Element.newA(n: String): Element = ownerDocument.createElementNS(A, "a:$n")
private fun Element.aColor(hex: String, alpha: Float? = null): Element = newA("srgbClr").also { c ->
    c.setAttribute("val", hex.uppercase())
    if (alpha != null && alpha < 0.999f) c.appendChild(newA("alpha").also { it.setAttribute("val", (alpha * 100000).toInt().toString()) })
}

private fun idOf(item: SlideItem): String? = when (item) {
    is SlideItem.Text -> item.shapeId; is SlideItem.Picture -> item.shapeId; is SlideItem.Media -> item.shapeId
    is SlideItem.Table -> item.shapeId; is SlideItem.Chart -> item.shapeId; is SlideItem.Placeholder -> null
}

/** Posición de cada objeto de la diapositiva que se puede mover. */
fun PptxDeck.frames(slide: Int): Map<String, Frac> = readSlide(slide).items.mapNotNull { i -> idOf(i)?.let { it to i.frame } }.toMap()

// ---------------------------------------------------------------------- colocar

/** Alinea: un solo objeto, con la diapositiva; varios, entre sí. */
fun PptxDeck.align(slide: Int, ids: Collection<String>, kind: AlignKind) {
    val f = frames(slide).filterKeys { it in ids }
    if (f.isEmpty()) return
    val one = f.size == 1
    val l = if (one) 0f else f.values.minOf { it.x }; val r = if (one) 1f else f.values.maxOf { it.x + it.w }
    val t = if (one) 0f else f.values.minOf { it.y }; val b = if (one) 1f else f.values.maxOf { it.y + it.h }
    for ((id, p) in f) setFrame(slide, id, when (kind) {
        AlignKind.LEFT -> p.copy(x = l); AlignKind.RIGHT -> p.copy(x = r - p.w); AlignKind.CENTER -> p.copy(x = (l + r - p.w) / 2)
        AlignKind.TOP -> p.copy(y = t); AlignKind.BOTTOM -> p.copy(y = b - p.h); AlignKind.MIDDLE -> p.copy(y = (t + b - p.h) / 2)
    })
}

/** Reparte el espacio por igual entre tres o más objetos (los de los extremos no se mueven). */
fun PptxDeck.distribute(slide: Int, ids: Collection<String>, horizontal: Boolean) {
    val f = frames(slide).filterKeys { it in ids }.entries.sortedBy { if (horizontal) it.value.x + it.value.w / 2 else it.value.y + it.value.h / 2 }
    if (f.size < 3) throw DocxException("Para distribuir hacen falta al menos tres objetos seleccionados")
    fun pos(p: Frac) = if (horizontal) p.x else p.y
    fun len(p: Frac) = if (horizontal) p.w else p.h
    val start = pos(f.first().value); val end = pos(f.last().value) + len(f.last().value)
    val gap = (end - start - f.sumOf { len(it.value).toDouble() }.toFloat()) / (f.size - 1)
    var at = start
    for ((id, p) in f) { setFrame(slide, id, if (horizontal) p.copy(x = at) else p.copy(y = at)); at += len(p) + gap }
}

/** Todos con el tamaño del primero. */
fun PptxDeck.sameSize(slide: Int, ids: List<String>) {
    val f = frames(slide); val ref = ids.firstNotNullOfOrNull { f[it] } ?: return
    for (id in ids) f[id]?.let { p -> setFrame(slide, id, Frac(p.x + (p.w - ref.w) / 2, p.y + (p.h - ref.h) / 2, ref.w, ref.h)) }
}

/** Mueve varios objetos a la vez. */
fun PptxDeck.moveAll(slide: Int, ids: Collection<String>, dx: Float, dy: Float) {
    for ((id, p) in frames(slide)) if (id in ids) setFrame(slide, id, p.copy(x = p.x + dx, y = p.y + dy))
}

private fun PptxDeck.xfrm(sh: Element): Element? = if (sh.localName == "graphicFrame") sh.child("xfrm") else spPrOf(sh).child("xfrm") ?: run {
    // Hereda la posición del diseño: se escribe para poder girarla
    val i = slideParts.indices.firstOrNull { k -> spTree(k) === sh.parentNode } ?: return null
    val id = sh.descendants(PM, "cNvPr").firstOrNull()?.getAttribute("id") ?: return null
    frames(i)[id]?.let { setFrame(i, id, it) }
    spPrOf(sh).child("xfrm")
}

/** Gira hasta [deg] grados exactos. */
fun PptxDeck.setRotation(slide: Int, id: String, deg: Float) {
    val sh = need(slide, id)
    if (sh.localName == "graphicFrame") throw DocxException("Las tablas y los gráficos no se pueden girar")
    val x = xfrm(sh) ?: return
    val n = ((deg % 360f) + 360f) % 360f
    if (abs(n) < 0.01f) x.removeAttribute("rot") else x.setAttribute("rot", (n * 60000).toInt().toString())
    modified = true
}

fun PptxDeck.flip(slide: Int, id: String, horizontal: Boolean) {
    val sh = need(slide, id)
    if (sh.localName == "graphicFrame") throw DocxException("Las tablas y los gráficos no se pueden voltear")
    val x = xfrm(sh) ?: return
    val a = if (horizontal) "flipH" else "flipV"
    if (x.getAttribute(a) == "1") x.removeAttribute(a) else x.setAttribute(a, "1")
    modified = true
}

/** Un nivel hacia delante o hacia atrás. */
fun PptxDeck.step(slide: Int, id: String, forward: Boolean) {
    val sh = need(slide, id); val tree = sh.parentNode as Element
    val kids = tree.childElements().filter { it.localName !in setOf("nvGrpSpPr", "grpSpPr", "extLst") }
    val i = kids.indexOf(sh); val j = if (forward) i + 1 else i - 1
    if (j !in kids.indices) return
    if (forward) tree.insertBefore(sh, kids[j].nextSibling) else tree.insertBefore(sh, kids[j])
    modified = true
}

// ---------------------------------------------------------------------- aspecto

private val SPPR_ORDER = listOf("xfrm", "custGeom", "prstGeom", "noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill", "ln", "effectLst", "effectDag", "scene3d", "sp3d", "extLst")
private fun placeIn(parent: Element, el: Element, order: List<String>) {
    val k = order.indexOf(el.localName)
    val next = parent.childElements().firstOrNull { order.indexOf(it.localName) > k }
    if (next != null) parent.insertBefore(el, next) else parent.appendChild(el)
}
private val LN_ORDER = listOf("noFill", "solidFill", "gradFill", "pattFill", "prstDash", "custDash", "round", "bevel", "miter", "headEnd", "tailEnd", "extLst")

fun PptxDeck.setStyle(slide: Int, id: String, s: ShapeStyle) {
    val sh = need(slide, id)
    if (sh.localName == "graphicFrame") throw DocxException("Este cambio solo vale para formas, textos e imágenes")
    val spPr = spPrOf(sh)
    val item = readSlide(slide).items.firstOrNull { idOf(it) == id }
    val look = (item as? SlideItem.Text)?.look ?: (item as? SlideItem.Picture)?.look
    s.gradient?.let { (c1, c2, deg) ->
        spPr.childElements().filter { it.localName in FILLS }.forEach { spPr.removeChild(it) }
        val g = spPr.newA("gradFill").also { it.setAttribute("rotWithShape", "1") }
        val gs = spPr.newA("gsLst")
        for ((pos, c) in listOf("0" to c1, "100000" to c2)) gs.appendChild(spPr.newA("gs").also { e -> e.setAttribute("pos", pos); e.appendChild(spPr.aColor(c)) })
        g.appendChild(gs)
        g.appendChild(spPr.newA("lin").also { it.setAttribute("ang", (deg * 60000).toInt().toString()); it.setAttribute("scaled", "0") })
        placeIn(spPr, g, SPPR_ORDER)
    }
    s.opacity?.let { o ->
        val alpha = o.coerceIn(0f, 1f)
        if (sh.localName == "pic") {
            // Las imágenes guardan su transparencia en la propia imagen
            val blip = sh.descendants(A, "blip").firstOrNull() ?: return@let
            blip.childElements().filter { it.localName == "alphaModFix" }.forEach { blip.removeChild(it) }
            if (alpha < 0.999f) blip.insertBefore(blip.newA("alphaModFix").also { it.setAttribute("amt", (alpha * 100000).toInt().toString()) }, blip.firstChild)
        } else {
            var fill = spPr.childElements().firstOrNull { it.localName in FILLS }
            if (fill == null || fill.localName == "grpFill") {
                // El relleno viene del tema: se escribe para poder hacerlo transparente
                val argb = (look?.fill as? PFill.Solid)?.argb ?: throw DocxException("La forma no tiene relleno. Ponle un color primero")
                fill?.let { spPr.removeChild(it) }
                fill = spPr.newA("solidFill").also { it.appendChild(spPr.aColor(PColor.hex(argb))) }
                placeIn(spPr, fill, SPPR_ORDER)
            }
            if (fill.localName == "noFill") throw DocxException("La forma no tiene relleno. Ponle un color primero")
            val colors = listOf("srgbClr", "schemeClr", "sysClr", "prstClr").flatMap { fill.descendants(A, it) }
            for (c in colors) {
                c.childElements().filter { it.localName.startsWith("alpha") }.forEach { c.removeChild(it) }
                if (alpha < 0.999f) c.appendChild(c.newA("alpha").also { it.setAttribute("val", (alpha * 100000).toInt().toString()) })
            }
        }
    }
    if (s.lineWidthPt != null || s.dash != null || s.startArrow != null || s.endArrow != null) {
        val ln = spPr.child("ln") ?: spPr.newA("ln").also { placeIn(spPr, it, SPPR_ORDER) }
        if (ln.childElements().none { it.localName in FILLS } || ln.child("noFill") != null) {
            ln.child("noFill")?.let { ln.removeChild(it) }
            placeIn(ln, ln.newA("solidFill").also { it.appendChild(ln.aColor(look?.line?.let { l -> PColor.hex(l.argb) } ?: "404040")) }, LN_ORDER)
        }
        s.lineWidthPt?.let { ln.setAttribute("w", (it * 12700).toInt().toString()) }
        fun put(name: String, attr: String, v: String?) {
            ln.childElements().filter { it.localName == name }.forEach { ln.removeChild(it) }
            if (v != null) placeIn(ln, ln.newA(name).also { it.setAttribute(attr, v) }, LN_ORDER)
        }
        s.dash?.let { put("prstDash", "val", if (it == DashKind.SOLID) null else it.xml) }
        s.startArrow?.let { put("headEnd", "type", if (it) "triangle" else null) }
        s.endArrow?.let { put("tailEnd", "type", if (it) "triangle" else null) }
    }
    s.shadow?.let { k ->
        spPr.childElements().filter { it.localName == "effectLst" }.forEach { spPr.removeChild(it) }
        val e = spPr.newA("effectLst")
        if (k != ShadowKind.NONE) e.appendChild(spPr.newA("outerShdw").also { o ->
            o.setAttribute("blurRad", (k.blur * 12700).toInt().toString()); o.setAttribute("dist", (k.dist * 12700).toInt().toString())
            o.setAttribute("dir", (k.dir * 60000).toInt().toString()); o.setAttribute("algn", if (k == ShadowKind.GLOW) "ctr" else "tl"); o.setAttribute("rotWithShape", "0")
            o.appendChild(spPr.aColor("000000", k.alpha / 100f))
        })
        placeIn(spPr, e, SPPR_ORDER)
    }
    modified = true
}

/** Convierte la forma (o el recorte de una imagen) en otra forma. */
fun PptxDeck.changeShape(slide: Int, id: String, kind: ShapeKind) {
    val sh = need(slide, id)
    if (sh.localName !in setOf("sp", "pic") || kind in setOf(ShapeKind.LINE, ShapeKind.ARROW, ShapeKind.DOUBLE_ARROW)) throw DocxException("Aquí no se puede usar esa forma")
    val spPr = spPrOf(sh)
    spPr.childElements().filter { it.localName == "prstGeom" || it.localName == "custGeom" }.forEach { spPr.removeChild(it) }
    placeIn(spPr, spPr.newA("prstGeom").also { it.setAttribute("prst", kind.prst); it.appendChild(spPr.newA("avLst")) }, SPPR_ORDER)
    modified = true
}

/** Copia el aspecto (relleno, contorno, efectos y letra) de una forma a otra. */
fun PptxDeck.copyStyle(fromSlide: Int, fromId: String, toSlide: Int, toId: String) {
    val a = need(fromSlide, fromId); val b = need(toSlide, toId)
    if (a === b) return
    if (a.localName == "graphicFrame" || b.localName == "graphicFrame") throw DocxException("El formato se copia entre formas, textos e imágenes")
    val pa = spPrOf(a); val pb = spPrOf(b); val doc = b.ownerDocument
    val names = if (a.localName == "pic" || b.localName == "pic") setOf("ln", "effectLst") else FILLS + setOf("ln", "effectLst")
    // Un relleno con imagen depende de la diapositiva de origen: no se copia
    val kids = pa.childElements().filter { it.localName in names && it.localName != "blipFill" }
    pb.childElements().filter { it.localName in names }.forEach { pb.removeChild(it) }
    for (k in kids) placeIn(pb, doc.importNode(k, true) as Element, SPPR_ORDER)
    if (a.localName == "sp" && b.localName == "sp") {
        val st = a.child("style")
        b.child("style")?.let { b.removeChild(it) }
        if (st != null) b.insertBefore(doc.importNode(st, true), pb.nextSibling)
        else if (pb.childElements().none { it.localName in FILLS }) placeIn(pb, pb.newA("noFill"), SPPR_ORDER)
        val run = a.descendants(A, "rPr").firstOrNull() ?: a.descendants(A, "endParaRPr").firstOrNull()
        val align = a.descendants(A, "pPr").firstOrNull()?.getAttribute("algn")?.ifEmpty { null }
        val body = b.child("txBody")
        if (body != null) for (p in body.childElements().filter { it.localName == "p" }) {
            if (align != null) (p.child("pPr") ?: p.newA("pPr").also { p.insertBefore(it, p.firstChild) }).setAttribute("algn", align)
            if (run != null) for (r in p.childElements().filter { it.localName in setOf("r", "fld", "endParaRPr") }) {
                val isEnd = r.localName == "endParaRPr"
                val old = if (isEnd) r else r.child("rPr")
                val n = doc.createElementNS(A, if (isEnd) "a:endParaRPr" else "a:rPr")
                for (i in 0 until run.attributes.length) run.attributes.item(i).let { n.setAttribute(it.nodeName, it.nodeValue) }
                run.childElements().filter { !it.localName.startsWith("hlink") }.forEach { n.appendChild(doc.importNode(it, true)) }
                if (old != null) { old.childElements().filter { it.localName.startsWith("hlink") }.forEach { n.appendChild(it.cloneNode(true)) }; old.parentNode.replaceChild(n, old) } else r.insertBefore(n, r.firstChild)
            }
        }
        val va = a.child("txBody")?.child("bodyPr")?.getAttribute("anchor").orEmpty()
        body?.child("bodyPr")?.let { if (va.isNotEmpty()) it.setAttribute("anchor", va) }
    }
    modified = true
}

/** Posición vertical del texto (t, ctr, b), interlineado en % y columnas. */
fun PptxDeck.setTextLayout(slide: Int, id: String, anchor: String? = null, linePercent: Int? = null, spaceAfterPt: Float? = null, columns: Int? = null) {
    val sh = need(slide, id); val body = sh.child("txBody") ?: throw DocxException("Este objeto no tiene texto")
    val bp = body.child("bodyPr") ?: body.newA("bodyPr").also { body.insertBefore(it, body.firstChild) }
    anchor?.let { bp.setAttribute("anchor", it) }
    columns?.let { if (it <= 1) { bp.removeAttribute("numCol"); bp.removeAttribute("spcCol") } else { bp.setAttribute("numCol", it.toString()); bp.setAttribute("spcCol", "182880") } }
    if (linePercent != null || spaceAfterPt != null) for (p in body.childElements().filter { it.localName == "p" }) {
        val pPr = p.child("pPr") ?: p.newA("pPr").also { p.insertBefore(it, p.firstChild) }
        fun put(name: String, inner: Element) {
            pPr.childElements().filter { it.localName == name }.forEach { pPr.removeChild(it) }
            placeIn(pPr, pPr.newA(name).also { it.appendChild(inner) }, listOf("lnSpc", "spcBef", "spcAft", "buClrTx", "buClr", "buSzTx", "buSzPct", "buSzPts", "buFontTx", "buFont", "buNone", "buAutoNum", "buChar", "buBlip", "tabLst", "defRPr", "extLst"))
        }
        linePercent?.let { v -> put("lnSpc", pPr.newA("spcPct").also { it.setAttribute("val", (v * 1000).toString()) }) }
        spaceAfterPt?.let { v -> put("spcAft", pPr.newA("spcPts").also { it.setAttribute("val", (v * 100).toInt().toString()) }) }
    }
    modified = true
}

// ---------------------------------------------------------------------- recortar imágenes

fun PptxDeck.cropOfPicture(slide: Int, id: String): FloatArray =
    (readSlide(slide).items.firstOrNull { idOf(it) == id } as? SlideItem.Picture)?.crop ?: floatArrayOf(0f, 0f, 0f, 0f)

/** Recorta la imagen (fracciones que se quitan por la izquierda, arriba, derecha y abajo); lo que queda no se deforma ni se mueve. */
fun PptxDeck.setCrop(slide: Int, id: String, l: Float, t: Float, r: Float, b: Float) {
    val sh = need(slide, id)
    if (sh.localName != "pic") throw DocxException("Solo se pueden recortar imágenes")
    val c = cropOfPicture(slide, id); val f = frames(slide)[id] ?: return
    val n = floatArrayOf(l, t, r, b).map { it.coerceIn(0f, 0.95f) }
    if (n[0] + n[2] > 0.97f || n[1] + n[3] > 0.97f) throw DocxException("El recorte dejaría la imagen vacía")
    val fw = f.w / (1 - c[0] - c[2]); val fh = f.h / (1 - c[1] - c[3])
    val fx = f.x - c[0] * fw; val fy = f.y - c[1] * fh
    val bf = sh.child("blipFill") ?: return
    bf.childElements().filter { it.localName == "srcRect" }.forEach { bf.removeChild(it) }
    if (n.any { it > 0.0005f }) {
        val s = bf.newA("srcRect")
        for ((a, v) in listOf("l" to n[0], "t" to n[1], "r" to n[2], "b" to n[3])) if (v > 0.0005f) s.setAttribute(a, (v * 100000).toInt().toString())
        val blip = bf.child("blip"); if (blip != null) bf.insertBefore(s, blip.nextSibling) else bf.insertBefore(s, bf.firstChild)
    }
    setFrame(slide, id, Frac(fx + n[0] * fw, fy + n[1] * fh, fw * (1 - n[0] - n[2]), fh * (1 - n[1] - n[3])))
}

/** Imagen de fondo de la diapositiva (o de todas). */
fun PptxDeck.setPictureBackground(slide: Int, bytes: ByteArray, extension: String, all: Boolean) {
    val ext = extension.lowercase().removePrefix(".").let { if (it == "jpeg") "jpg" else it }
    val media = pkg.uniqueName("ppt/media/fondo_${System.currentTimeMillis()}.$ext")
    pkg.putBytes(media, bytes)
    pkg.ensureDefault(ext, com.docufusion.core.docx.ContentTypes.forImageExtension(ext))
    for (i in if (all) slideParts.indices.toList() else listOf(slide)) {
        val rid = pkg.rels(slideParts[i]).addToPart(com.docufusion.core.docx.RelType.IMAGE, media)
        val cSld = slideRoot(i).descendants(PM, "cSld").first()
        cSld.childElements().filter { it.localName == "bg" }.forEach { cSld.removeChild(it) }
        val xml = """<p:bg $NSX><p:bgPr><a:blipFill dpi="0" rotWithShape="1"><a:blip r:embed="$rid"/><a:srcRect/><a:stretch><a:fillRect/></a:stretch></a:blipFill><a:effectLst/></p:bgPr></p:bg>"""
        cSld.insertBefore(cSld.ownerDocument.importNode(Xml.parse(xml.toByteArray()).documentElement, true), cSld.firstChild)
    }
    modified = true
}

// ---------------------------------------------------------------------- copiar y pegar objetos

private fun relIds(e: Element): Set<String> {
    val out = LinkedHashSet<String>()
    fun walk(x: Element) {
        for (i in 0 until x.attributes.length) x.attributes.item(i).let { if (it.namespaceURI == Ns.R && it.nodeValue.isNotEmpty()) out += it.nodeValue }
        x.childElements().forEach { walk(it) }
    }
    walk(e); return out
}

fun PptxDeck.copyShape(slide: Int, id: String): ShapeClip {
    val sh = need(slide, id).cloneNode(true) as Element
    // Un marcador que hereda su posición o su letra del diseño se guarda con su posición
    val part = slideParts[slide]
    if (sh.descendants(PM, "ph").isNotEmpty()) {
        frames(slide)[id]?.let { setFrame(slide, id, it) }
        val again = need(slide, id).cloneNode(true) as Element
        return ShapeClip(this, part, wrap(again), slide, clipRels(part, again))
    }
    return ShapeClip(this, part, wrap(sh), slide, clipRels(part, sh))
}

private fun wrap(e: Element): ByteArray {
    val doc = Xml.parse("""<p:cSld $NSX/>""".toByteArray())
    doc.documentElement.appendChild(doc.importNode(e, true))
    return Xml.toBytes(doc)
}

private fun PptxDeck.clipRels(part: String, e: Element): List<ClipRel> = relIds(e).mapNotNull { rid ->
    val r = pkg.rels(part).byId(rid) ?: return@mapNotNull null
    if (r.external) ClipRel(rid, r.type, true, r.target, null, null) else {
        val p = pkg.resolve(r.targetPart) ?: return@mapNotNull null
        ClipRel(rid, r.type, false, p, if (r.type.endsWith("/chart")) null else pkg.bytes(p), pkg.contentType(p))
    }
}

/** Pega el objeto copiado; devuelve su id. En la misma diapositiva queda un poco desplazado. */
fun PptxDeck.pasteShape(slide: Int, clip: ShapeClip): String {
    val same = clip.deck === this
    val root = slideRoot(slide); val rels = pkg.rels(slideParts[slide])
    val el = root.ownerDocument.importNode(Xml.parse(clip.xml).documentElement.childElements().first(), true) as Element
    val map = HashMap<String, String>()
    for (r in clip.rels) map[r.id] = when {
        r.external -> rels.add(r.type, r.target, external = true)
        r.type.endsWith("/chart") -> {
            if (!same) throw DocxException("Los gráficos solo se pueden pegar en la misma presentación")
            rels.addToPart(r.type, clonePart(r.target))
        }
        same && pkg.has(r.target) -> rels.addToPart(r.type, r.target)
        else -> {
            val ext = r.target.substringAfterLast('.', "bin")
            val name = pkg.uniqueName("ppt/media/pegado_${System.currentTimeMillis()}.$ext")
            pkg.putBytes(name, r.bytes ?: ByteArray(0)); r.contentType?.let { pkg.registerContentType(name, it) }
            rels.addToPart(r.type, name)
        }
    }
    fun fix(x: Element) {
        for (i in 0 until x.attributes.length) x.attributes.item(i).let { a -> if (a.namespaceURI == Ns.R) map[a.nodeValue]?.let { a.nodeValue = it } }
        x.childElements().forEach { fix(it) }
    }
    fix(el)
    var id = nextShapeId(root); val first = id
    el.descendants(PM, "cNvPr").forEach { it.setAttribute("id", (id++).toString()) }
    el.descendants(PM, "ph").forEach { it.parentNode.removeChild(it) }
    if (same && clip.slide == slide) el.descendants(A, "off").firstOrNull()?.let { o ->
        o.setAttribute("x", ((o.getAttribute("x").toLongOrNull() ?: 0) + widthEmu / 40).toString()); o.setAttribute("y", ((o.getAttribute("y").toLongOrNull() ?: 0) + heightEmu / 40).toString())
    }
    spTree(slide).appendChild(el); modified = true
    return first.toString()
}

// ---------------------------------------------------------------------- desagrupar

/** Saca de sus grupos los objetos de la diapositiva para poder moverlos sueltos. Devuelve cuántos objetos quedaron sueltos. */
fun PptxDeck.ungroupAll(slide: Int): Int {
    var n = 0; var guard = 0
    while (guard++ < 200) {
        val g = spTree(slide).childElements().firstOrNull { it.localName == "grpSp" } ?: break
        val x = g.child("grpSpPr")?.child("xfrm")
        fun num(e: String, a: String) = x?.child(e)?.getAttribute(a)?.toDoubleOrNull()
        val ox = num("off", "x"); val oy = num("off", "y"); val ex = num("ext", "cx"); val ey = num("ext", "cy")
        val cx = num("chOff", "x"); val cy = num("chOff", "y"); val cex = num("chExt", "cx"); val cey = num("chExt", "cy")
        val ok = ox != null && oy != null && ex != null && ey != null && cx != null && cy != null && cex != null && cey != null && cex > 0 && cey > 0
        val sx = if (ok) ex!! / cex!! else 1.0; val sy = if (ok) ey!! / cey!! else 1.0
        val rot = (x?.getAttribute("rot")?.toDoubleOrNull() ?: 0.0) / 60000
        val groupFill = g.child("grpSpPr")?.childElements()?.firstOrNull { it.localName in FILLS }
        for (k in g.childElements().filter { it.localName !in setOf("nvGrpSpPr", "grpSpPr", "extLst") }) {
            val kx = when (k.localName) { "graphicFrame" -> k.child("xfrm"); "grpSp" -> k.child("grpSpPr")?.child("xfrm"); else -> k.child("spPr")?.child("xfrm") }
            val off = kx?.child("off"); val ext = kx?.child("ext")
            if (off != null && ext != null && ok) {
                val w = (ext.getAttribute("cx").toDoubleOrNull() ?: 0.0) * sx; val h = (ext.getAttribute("cy").toDoubleOrNull() ?: 0.0) * sy
                var px = ox!! + ((off.getAttribute("x").toDoubleOrNull() ?: 0.0) - cx!!) * sx; var py = oy!! + ((off.getAttribute("y").toDoubleOrNull() ?: 0.0) - cy!!) * sy
                if (rot != 0.0) {
                    // El giro del grupo pasa a cada objeto, alrededor del centro del grupo
                    val gcx = ox + ex!! / 2; val gcy = oy + ey!! / 2; val r = rot * PI / 180
                    val dx = px + w / 2 - gcx; val dy = py + h / 2 - gcy
                    px = gcx + dx * cos(r) - dy * sin(r) - w / 2; py = gcy + dx * sin(r) + dy * cos(r) - h / 2
                    if (k.localName != "graphicFrame") kx.setAttribute("rot", (((((kx.getAttribute("rot").toDoubleOrNull() ?: 0.0) / 60000 + rot) % 360) + 360) % 360 * 60000).toLong().toString())
                }
                off.setAttribute("x", px.toLong().toString()); off.setAttribute("y", py.toLong().toString())
                ext.setAttribute("cx", w.toLong().toString()); ext.setAttribute("cy", h.toLong().toString())
            }
            if (groupFill != null) k.child("spPr")?.let { sp -> sp.child("grpFill")?.let { sp.replaceChild(groupFill.cloneNode(true), it) } }
            g.parentNode.insertBefore(k, g)
            if (k.localName != "grpSp") n++
        }
        val gid = g.descendants(PM, "cNvPr").firstOrNull()?.getAttribute("id")
        g.parentNode.removeChild(g)
        pruneTiming(slideRoot(slide)) { id, _ -> id == gid }
        modified = true
    }
    return n
}

fun PptxDeck.hasGroups(slide: Int): Boolean = spTree(slide).childElements().any { it.localName == "grpSp" }

// ---------------------------------------------------------------------- buscar y reemplazar

/** Diapositivas donde aparece el texto y cuántas veces. */
fun PptxDeck.findText(find: String): Map<Int, Int> {
    if (find.isEmpty()) return emptyMap()
    return slideParts.indices.associateWith { i ->
        slideRoot(i).descendants(A, "p").sumOf { p -> Regex(Regex.escape(find), RegexOption.IGNORE_CASE).findAll(textOf(p)).count() }
    }.filterValues { it > 0 }
}

private fun textOf(p: Element) = p.childElements().filter { it.localName == "r" || it.localName == "fld" }.joinToString("") { it.child("t")?.textContent ?: "" }

/** Reemplaza en todas las diapositivas (cuadros, formas y tablas) conservando el formato. Devuelve cuántas veces. */
fun PptxDeck.replaceText(find: String, replacement: String): Int {
    if (find.isEmpty()) return 0
    val rx = Regex(Regex.escape(find), RegexOption.IGNORE_CASE); var n = 0
    for (i in slideParts.indices) for (p in slideRoot(i).descendants(A, "p")) {
        val runs = p.childElements().filter { it.localName == "r" }.mapNotNull { it.child("t") }
        val full = runs.joinToString("") { it.textContent ?: "" }
        val hits = rx.findAll(full).toList()
        if (hits.isEmpty()) continue
        n += hits.size
        // De atrás hacia delante: lo nuevo va en el fragmento donde empezaba lo encontrado
        for (h in hits.asReversed()) {
            var pos = 0; var written = false
            for (t in runs) {
                val s = t.textContent ?: ""; val a = maxOf(h.range.first, pos); val b = minOf(h.range.last + 1, pos + s.length)
                val len = s.length
                if (b > a) { t.textContent = s.substring(0, a - pos) + (if (!written) replacement else "") + s.substring(b - pos); written = true }
                pos += len
            }
        }
    }
    if (n > 0) modified = true
    return n
}

// ---------------------------------------------------------------------- tablas

private fun PptxDeck.table(slide: Int, id: String): Element = need(slide, id).descendants(A, "tbl").firstOrNull() ?: throw DocxException("Selecciona una tabla")
private fun blank(tc: Element) {
    val ps = tc.descendants(A, "p"); ps.drop(1).forEach { it.parentNode.removeChild(it) }
    ps.firstOrNull()?.let { p ->
        val r = p.child("r")?.child("rPr")
        p.childElements().filter { it.localName in setOf("r", "br", "fld") }.forEach { p.removeChild(it) }
        if (p.child("endParaRPr") == null) p.appendChild(p.newA("endParaRPr").also { e -> if (r != null) for (i in 0 until r.attributes.length) r.attributes.item(i).let { a -> e.setAttribute(a.nodeName, a.nodeValue) } })
    }
    for (a in listOf("gridSpan", "rowSpan", "hMerge", "vMerge")) tc.removeAttribute(a)
}

/** Ajusta el marco al tamaño real de la tabla. */
private fun PptxDeck.fitFrame(slide: Int, id: String) {
    val tbl = table(slide, id); val ext = need(slide, id).child("xfrm")?.child("ext") ?: return
    ext.setAttribute("cx", (tbl.child("tblGrid")?.childElements()?.sumOf { it.getAttribute("w").toLongOrNull() ?: 0 } ?: return).toString())
    ext.setAttribute("cy", tbl.childElements().filter { it.localName == "tr" }.sumOf { it.getAttribute("h").toLongOrNull() ?: 0 }.toString())
    modified = true
}

fun PptxDeck.tableInsertRow(slide: Int, id: String, at: Int) {
    val tbl = table(slide, id); val rows = tbl.childElements().filter { it.localName == "tr" }
    if (rows.size >= 75) throw DocxException("La tabla ya es muy larga")
    val i = at.coerceIn(0, rows.size)
    // Copia la fila de al lado (la de arriba, salvo que sea la del encabezado y haya otra)
    val model = rows.getOrNull(if (i >= 2 || rows.size == 1) i - 1 else i) ?: rows.last()
    val n = model.cloneNode(true) as Element
    n.childElements().filter { it.localName == "extLst" }.forEach { n.removeChild(it) }
    n.childElements().filter { it.localName == "tc" }.forEach { blank(it) }
    if (i < rows.size) tbl.insertBefore(n, rows[i]) else tbl.insertBefore(n, rows.last().nextSibling)
    fitFrame(slide, id)
}

fun PptxDeck.tableDeleteRow(slide: Int, id: String, row: Int) {
    val tbl = table(slide, id); val rows = tbl.childElements().filter { it.localName == "tr" }
    if (rows.size <= 1) throw DocxException("La tabla necesita al menos una fila")
    tbl.removeChild(rows.getOrNull(row) ?: return); fitFrame(slide, id)
}

fun PptxDeck.tableInsertColumn(slide: Int, id: String, at: Int) {
    val tbl = table(slide, id); val grid = tbl.child("tblGrid") ?: return; val cols = grid.childElements()
    if (cols.size >= 25) throw DocxException("La tabla ya tiene muchas columnas")
    val i = at.coerceIn(0, cols.size); val m = (i - 1).coerceAtLeast(0)
    fun ins(parent: Element, list: List<Element>, clear: Boolean) {
        val n = (list.getOrNull(m) ?: return).cloneNode(true) as Element
        n.childElements().filter { it.localName == "extLst" && !clear }.forEach { n.removeChild(it) }
        if (clear) blank(n)
        if (i < list.size) parent.insertBefore(n, list[i]) else parent.insertBefore(n, list.last().nextSibling)
    }
    ins(grid, cols, false)
    for (tr in tbl.childElements().filter { it.localName == "tr" }) ins(tr, tr.childElements().filter { it.localName == "tc" }, true)
    // Mantiene el ancho total
    val all = grid.childElements(); val total = cols.sumOf { it.getAttribute("w").toLongOrNull() ?: 0 }; val now = all.sumOf { it.getAttribute("w").toLongOrNull() ?: 0 }
    if (now > 0) all.forEach { it.setAttribute("w", ((it.getAttribute("w").toLongOrNull() ?: 0) * total / now).toString()) }
    fitFrame(slide, id)
}

fun PptxDeck.tableDeleteColumn(slide: Int, id: String, col: Int) {
    val tbl = table(slide, id); val grid = tbl.child("tblGrid") ?: return; val cols = grid.childElements()
    if (cols.size <= 1) throw DocxException("La tabla necesita al menos una columna")
    val total = cols.sumOf { it.getAttribute("w").toLongOrNull() ?: 0 }
    grid.removeChild(cols.getOrNull(col) ?: return)
    for (tr in tbl.childElements().filter { it.localName == "tr" }) tr.childElements().filter { it.localName == "tc" }.getOrNull(col)?.let { tr.removeChild(it) }
    val all = grid.childElements(); val now = all.sumOf { it.getAttribute("w").toLongOrNull() ?: 0 }
    if (now > 0) all.forEach { it.setAttribute("w", ((it.getAttribute("w").toLongOrNull() ?: 0) * total / now).toString()) }
    fitFrame(slide, id)
}

// ---------------------------------------------------------------------- dibujo a mano

/** Trazos hechos con el dedo (puntos en fracciones de la diapositiva) como una sola forma libre. Devuelve su id. */
fun PptxDeck.addDrawing(slide: Int, strokes: List<List<Pair<Float, Float>>>, hex: String, widthPt: Float, opacity: Float = 1f): String {
    val pts = strokes.filter { it.isNotEmpty() }
    if (pts.isEmpty()) throw DocxException("No hay nada dibujado")
    val all = pts.flatten()
    fun ex(v: Float) = (v * widthEmu).toLong()
    fun ey(v: Float) = (v * heightEmu).toLong()
    val x0 = ex(all.minOf { it.first }); val y0 = ey(all.minOf { it.second })
    val w = (ex(all.maxOf { it.first }) - x0).coerceAtLeast(12700); val h = (ey(all.maxOf { it.second }) - y0).coerceAtLeast(12700)
    fun p(q: Pair<Float, Float>) = """<a:pt x="${ex(q.first) - x0}" y="${ey(q.second) - y0}"/>"""
    val path = pts.joinToString("") { s ->
        val sb = StringBuilder("<a:moveTo>${p(s[0])}</a:moveTo>")
        if (s.size == 1) sb.append("<a:lnTo>${p(s[0].copy(first = s[0].first + 0.001f))}</a:lnTo>")
        else if (s.size == 2) sb.append("<a:lnTo>${p(s[1])}</a:lnTo>")
        else {
            // Curvas suaves que pasan por los puntos medios
            for (i in 1 until s.size - 1) { val m = (s[i].first + s[i + 1].first) / 2 to (s[i].second + s[i + 1].second) / 2; sb.append("<a:quadBezTo>${p(s[i])}${p(m)}</a:quadBezTo>") }
            sb.append("<a:lnTo>${p(s.last())}</a:lnTo>")
        }
        sb.toString()
    }
    val id = nextShapeId(slideRoot(slide))
    val alpha = if (opacity < 0.999f) """<a:alpha val="${(opacity * 100000).toInt()}"/>""" else ""
    addXml(slide, """<p:sp $NSX><p:nvSpPr><p:cNvPr id="$id" name="Dibujo $id"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="$x0" y="$y0"/><a:ext cx="$w" cy="$h"/></a:xfrm>""" +
        """<a:custGeom><a:avLst/><a:gdLst/><a:ahLst/><a:cxnLst/><a:rect l="0" t="0" r="r" b="b"/><a:pathLst><a:path w="$w" h="$h" fill="none">$path</a:path></a:pathLst></a:custGeom><a:noFill/>""" +
        """<a:ln w="${(widthPt * 12700).toInt()}" cap="rnd"><a:solidFill><a:srgbClr val="${hex.uppercase()}">$alpha</a:srgbClr></a:solidFill><a:round/></a:ln></p:spPr>""" +
        """<p:txBody><a:bodyPr rtlCol="0" anchor="ctr"/><a:lstStyle/><a:p><a:endParaRPr lang="es-MX" dirty="0"/></a:p></p:txBody></p:sp>""")
    return id.toString()
}

// ---------------------------------------------------------------------- diagramas

private val ACCENTS = listOf("accent1", "accent2", "accent3", "accent4", "accent5", "accent6")

/** Tamaño de letra con el que [text] cabe en una caja de [wPt] × [hPt] puntos. */
internal fun fitSize(text: String, wPt: Float, hPt: Float, max: Float = 24f, min: Float = 9f): Float {
    var s = max
    val longest = text.split(' ', '\n').maxOfOrNull { it.length } ?: 1
    while (s > min) {
        val perLine = (wPt / (s * 0.62f)).toInt().coerceAtLeast(1)
        val lines = text.split('\n').sumOf { l -> ((l.length + perLine - 1) / perLine).coerceAtLeast(1) }
        if (lines * s * 1.2f <= hPt && longest <= perLine) return s
        s -= 1f
    }
    return min
}

/** Diagrama hecho con formas que se pueden editar una a una, con los colores del tema. Devuelve los ids. */
fun PptxDeck.addDiagram(slide: Int, kind: DiagramKind, lines: List<String>): List<String> {
    val items = lines.map { it.trim() }.filter { it.isNotEmpty() }
    if (items.isEmpty()) throw DocxException("Escribe al menos un elemento")
    if (items.size > 24) throw DocxException("Son demasiados elementos para una diapositiva (máximo 24)")
    var next = nextShapeId(slideRoot(slide)); val ids = ArrayList<String>()
    val W = widthEmu.toDouble(); val H = heightEmu.toDouble()
    // Deja libre el título si la diapositiva lo tiene
    val titleEnd = readSlide(slide).items.filterIsInstance<SlideItem.Text>().filter { it.frame.y < 0.25f && it.frame.w > 0.4f && it.frame.h < 0.35f && (it.plainText.isNotBlank() || it.hint?.contains("título") == true) }
        .maxOfOrNull { it.frame.y + it.frame.h } ?: 0.08f
    val top = H * (titleEnd + 0.03).coerceAtMost(0.35); val left = W * 0.06; val aw = W * 0.88; val ah = H * 0.94 - top
    fun shape(prst: String, x: Double, y: Double, w: Double, h: Double, text: String, accent: Int, adj: String = "", light: Boolean = false, textW: Double = 0.86, textH: Double = 0.8, line: Boolean = true, algn: String = "ctr") {
        val id = next++; ids += id.toString()
        val col = ACCENTS[accent % 6]
        val fill = when { prst == "text" -> "<a:noFill/>"; light -> """<a:solidFill><a:schemeClr val="$col"><a:lumMod val="20000"/><a:lumOff val="80000"/></a:schemeClr></a:solidFill>"""; else -> """<a:solidFill><a:schemeClr val="$col"/></a:solidFill>""" }
        val ink = if (light || prst == "text") "tx1" else "bg1"
        val sz = fitSize(text, (w * textW / 12700).toFloat() - 6f, (h * textH / 12700).toFloat())
        val ln = if (line && prst != "text") """<a:ln w="19050"><a:solidFill><a:schemeClr val="bg1"/></a:solidFill></a:ln>""" else "<a:ln><a:noFill/></a:ln>"
        val paras = text.split('\n').joinToString("") { l -> """<a:p><a:pPr algn="$algn"/><a:r><a:rPr lang="es-MX" sz="${(sz * 100).toInt()}"${if (prst != "text") " b=\"1\"" else ""} dirty="0"><a:solidFill><a:schemeClr val="$ink"/></a:solidFill></a:rPr><a:t>${escapeXml(l)}</a:t></a:r></a:p>""" }
        addXml(slide, """<p:sp $NSX><p:nvSpPr><p:cNvPr id="$id" name="${kind.label} $id"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="${x.toLong()}" y="${y.toLong()}"/><a:ext cx="${w.toLong()}" cy="${h.toLong()}"/></a:xfrm>""" +
            """<a:prstGeom prst="${if (prst == "text") "rect" else prst}"><a:avLst>$adj</a:avLst></a:prstGeom>$fill$ln</p:spPr><p:txBody><a:bodyPr wrap="square" lIns="36000" tIns="36000" rIns="36000" bIns="36000" rtlCol="0" anchor="ctr"/><a:lstStyle/>$paras</p:txBody></p:sp>""")
    }
    fun line(x1: Double, y1: Double, x2: Double, y2: Double, arrow: Boolean = false, w: Int = 22225) {
        val id = next++; ids += id.toString()
        val fh = if (x2 < x1) " flipH=\"1\"" else ""; val fv = if (y2 < y1) " flipV=\"1\"" else ""
        addXml(slide, """<p:cxnSp $NSX><p:nvCxnSpPr><p:cNvPr id="$id" name="Conector $id"/><p:cNvCxnSpPr/><p:nvPr/></p:nvCxnSpPr><p:spPr><a:xfrm$fh$fv><a:off x="${minOf(x1, x2).toLong()}" y="${minOf(y1, y2).toLong()}"/><a:ext cx="${abs(x2 - x1).toLong()}" cy="${abs(y2 - y1).toLong()}"/></a:xfrm>""" +
            """<a:prstGeom prst="line"><a:avLst/></a:prstGeom><a:ln w="$w"><a:solidFill><a:schemeClr val="tx1"><a:lumMod val="50000"/><a:lumOff val="50000"/></a:schemeClr></a:solidFill>${if (arrow) "<a:tailEnd type=\"triangle\"/>" else ""}</a:ln></p:spPr></p:cxnSp>""")
    }
    fun adj(v: Int, name: String = "adj") = """<a:gd name="$name" fmla="val $v"/>"""
    val n = items.size
    when (kind) {
        DiagramKind.PROCESS -> {
            // Hasta 5 por fila
            val perRow = if (n <= 5) n else (n + 1) / 2.coerceAtLeast(1); val per = minOf(perRow, 5); val rows = (n + per - 1) / per
            val rh = minOf(ah / rows * 0.82, H * 0.3); val gapY = (ah - rh * rows) / (rows + 1); val cw = aw / (per - (per - 1) * 0.04)
            items.forEachIndexed { i, t -> val r = i / per; val c = i % per
                shape(if (c == 0) "homePlate" else "chevron", left + c * cw * 0.96, top + gapY * (r + 1) + r * rh, cw, rh, t, i, adj(22000), textW = (cw - (if (c == 0) 1 else 2) * minOf(cw, rh) * 0.22) / cw * 0.95) }
        }
        DiagramKind.LIST -> {
            val cols = if (n > 6) 2 else 1; val rows = (n + cols - 1) / cols; val gap = ah * 0.03
            val h = minOf((ah - gap * (rows - 1)) / rows, H * 0.16); val w = (aw - (cols - 1) * W * 0.03) / cols; val y0 = top + (ah - rows * h - (rows - 1) * gap) / 2
            items.forEachIndexed { i, t -> val c = i / rows; val y = y0 + (i % rows) * (h + gap); val x = left + c * (w + W * 0.03)
                shape("roundRect", x + h * 0.5, y, w - h * 0.5, h, t, i, light = true, algn = "ctr"); shape("ellipse", x, y, h, h, "${i + 1}", i, textW = 0.7) }
        }
        DiagramKind.CYCLE -> {
            val cx = W / 2; val cy = top + ah / 2; val d = minOf(ah * (if (n <= 4) 0.36 else 0.29), aw * 0.22); val rx = minOf(aw / 2 - d * 0.75, ah * 0.9); val ry = ah / 2 - d / 2
            val w = d * 1.5
            fun at(i: Double) = Pair(cx + rx * sin(2 * PI * i / n), cy - ry * cos(2 * PI * i / n))
            if (n > 1) for (i in 0 until n) { val m = at(i + 0.5); val a = at(i + 0.42); val b = at(i + 0.58); val s = d * 0.3
                val deg = kotlin.math.atan2(b.second - a.second, b.first - a.first) * 180 / PI
                val before = ids.size
                shape("rightArrow", m.first - s / 2, m.second - s / 2, s, s, "", i, line = false)
                setRotation(slide, ids[before], deg.toFloat()) }
            items.forEachIndexed { i, t -> val p = at(i.toDouble()); shape("roundRect", p.first - w / 2, p.second - d / 2, w, d, t, i) }
        }
        DiagramKind.PYRAMID -> {
            val pw = minOf(aw, ah * 1.5); val x0 = (W - pw) / 2; val h = ah / n
            items.forEachIndexed { i, t ->
                val w1 = pw * (i + 1) / n
                if (i == 0) shape("triangle", x0 + (pw - w1) / 2, top, w1, h, "", 0)
                else { val slope = pw / n / 2; shape("trapezoid", x0 + (pw - w1) / 2, top + i * h, w1, h, t, i, adj((slope / minOf(w1, h) * 100000).toInt()), textW = 0.75) }
            }
            // El texto de la punta va encima, con más sitio
            val w1 = pw / n; shape("text", W / 2 - maxOf(w1, W * 0.12) / 2, top + h * 0.38, maxOf(w1, W * 0.12), h * 0.6, items[0], 0, textW = 0.7)
        }
        DiagramKind.HIERARCHY -> {
            class Node(val t: String, val kids: MutableList<String> = ArrayList())
            val root = items[0].trimStart('-', ' '); val kids = ArrayList<Node>()
            for (l in items.drop(1)) if (l.startsWith("-") && kids.isNotEmpty()) kids.last().kids += l.trimStart('-', ' ') else kids += Node(l.trimStart('-', ' '))
            val deep = kids.maxOfOrNull { it.kids.size } ?: 0; val levels = 1 + (if (kids.isEmpty()) 0 else 1) + deep
            val vh = ah / (levels + (levels - 1) * 0.45); val h = minOf(vh, H * 0.15); val gap = if (levels > 1) minOf((ah - h * levels) / (levels - 1), h * 0.7) else 0.0
            val m = maxOf(1, kids.size); val slot = aw / m; val w = minOf(slot * 0.88, W * 0.24); val rw = minOf(aw, W * 0.3)
            val y1 = top + h + gap; val mid = top + h + gap / 2
            if (kids.isNotEmpty()) {
                line(W / 2, top + h, W / 2, mid)
                if (kids.size > 1) line(left + slot / 2, mid, left + slot * (m - 0.5), mid)
                kids.forEachIndexed { i, k -> val x = left + slot * (i + 0.5); line(x, mid, x, y1)
                    k.kids.forEachIndexed { j, _ -> line(x, y1 + h + j * (h + gap), x, y1 + h + gap + j * (h + gap)) } }
            }
            shape("roundRect", W / 2 - rw / 2, top, rw, h, root, 0)
            kids.forEachIndexed { i, k -> val x = left + slot * (i + 0.5) - w / 2; shape("roundRect", x, y1, w, h, k.t, i + 1)
                k.kids.forEachIndexed { j, t -> shape("roundRect", x, y1 + (j + 1) * (h + gap), w, h, t, i + 1, light = true) } }
        }
        DiagramKind.TIMELINE -> {
            val y = top + ah / 2; line(left, y, left + aw, y, arrow = true, w = 38100)
            val slot = aw * 0.95 / n; val dot = minOf(W * 0.022, slot * 0.4); val w = minOf(slot * 1.7, W * 0.3); val h = ah * 0.3
            items.forEachIndexed { i, t ->
                val x = left + slot * (i + 0.5); val up = i % 2 == 0
                val head = t.substringBefore(':', "").trim(); val body = t.substringAfter(':').trim()
                line(x, y, x, if (up) y - ah * 0.1 else y + ah * 0.1)
                shape("ellipse", x - dot / 2, y - dot / 2, dot, dot, "", i)
                val bx = (x - w / 2).coerceIn(left, left + aw - w)
                shape("roundRect", bx, if (up) y - ah * 0.1 - h else y + ah * 0.1, w, h, if (head.isEmpty()) body else head + "\n" + body, i, light = true)
            }
        }
        DiagramKind.MATRIX -> {
            val g = W * 0.012; val w = (aw - g) / 2; val rows = maxOf(1, (n + 1) / 2); val h = (ah - g * (rows - 1)) / rows
            items.forEachIndexed { i, t -> shape("roundRect", left + (i % 2) * (w + g), top + (i / 2) * (h + g), w, h, t, i, adj(8000)) }
        }
    }
    // Los marcadores vacíos de contenido quedarían debajo del diagrama
    readSlide(slide).items.filterIsInstance<SlideItem.Text>().filter { it.hint != null && it.hint.contains("texto") }.mapNotNull { it.shapeId }.forEach { deleteShape(slide, it) }
    return ids
}

// ---------------------------------------------------------------------- esquema

/** El texto de toda la presentación, para copiarlo o repasarlo. */
fun PptxDeck.outline(): String = slideParts.indices.joinToString("\n\n") { i ->
    val texts = readSlide(i).items.filterIsInstance<SlideItem.Text>().filter { it.shapeId != null && it.plainText.isNotBlank() }
    val t = texts.minByOrNull { if (it.frame.y < 0.3f) it.frame.y else 1f + it.frame.y }
    "${i + 1}. ${t?.plainText?.replace('\n', ' ') ?: "Sin título"}" + texts.filter { it !== t }.sortedBy { it.frame.y }.flatMap { it.plainText.lines() }.filter { it.isNotBlank() }.joinToString("") { "\n   • " + it.trim() }
}

/** Crea diapositivas a partir de texto: cada bloque separado por una línea en blanco es una (primera línea, el título). */
fun PptxDeck.addSlidesFromText(after: Int, text: String): Int {
    val blocks = text.replace("\r", "").split(Regex("\n\\s*\n")).map { b -> b.lines().map { it.trim() }.filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
    if (blocks.isEmpty()) throw DocxException("Escribe el texto de las diapositivas")
    if (blocks.size > 60) throw DocxException("Son demasiadas diapositivas de una vez (máximo 60)")
    var at = after
    for (b in blocks) {
        val title = b[0].trimStart('#', ' ').replace(Regex("""^\d+[.)]\s+"""), ""); val body = b.drop(1).map { it.replace(Regex("""^[-•*–]\s*"""), "") }
        at = addSlide(at, if (body.isEmpty()) NewSlideLayout.TITLE_ONLY else NewSlideLayout.TITLE_AND_CONTENT)
        val holders = readSlide(at).items.filterIsInstance<SlideItem.Text>().filter { it.hint != null && it.shapeId != null }
        val tb = holders.firstOrNull { it.hint!!.contains("un título") } ?: holders.minByOrNull { it.frame.y }
        val bb = holders.filter { it !== tb }.maxByOrNull { it.frame.w * it.frame.h }
        if (tb != null) setShapeText(at, tb.shapeId!!, title)
        if (body.isNotEmpty()) {
            if (bb != null) setShapeText(at, bb.shapeId!!, body.joinToString("\n"))
            else addRichText(at, Frac(0.08f, 0.28f, 0.84f, 0.6f), body.map { com.docufusion.core.convert.RPara(listOf(com.docufusion.core.convert.RRun(it))) })
        }
    }
    return blocks.size
}

/** Letra y relleno de una celda de la tabla ([row] o [col] null = toda la columna o toda la fila). */
fun PptxDeck.formatCells(slide: Int, id: String, row: Int?, col: Int?, f: TextFormat?, fillHex: String?) {
    val order = listOf("lnL", "lnR", "lnT", "lnB", "lnTlToBr", "lnBlToTr", "cell3D", "noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill", "headers", "extLst")
    table(slide, id).childElements().filter { it.localName == "tr" }.forEachIndexed { r, tr ->
        if (row == null || r == row) tr.childElements().filter { it.localName == "tc" }.forEachIndexed { c, tc ->
            if (col == null || c == col) {
                if (f != null) for (p in tc.descendants(A, "p")) {
                    f.align?.let { a -> (p.child("pPr") ?: p.newA("pPr").also { p.insertBefore(it, p.firstChild) }).setAttribute("algn", a) }
                    p.childElements().filter { it.localName in setOf("r", "fld", "endParaRPr") }.forEach { applyRunFormat(it, f, null) }
                }
                if (fillHex != null) {
                    val pr = tc.child("tcPr") ?: tc.newA("tcPr").also { n -> val b = tc.child("txBody"); if (b != null) tc.insertBefore(n, b.nextSibling) else tc.appendChild(n) }
                    pr.childElements().filter { it.localName in FILLS }.forEach { pr.removeChild(it) }
                    placeIn(pr, if (fillHex.isEmpty()) pr.newA("noFill") else pr.newA("solidFill").also { it.appendChild(pr.aColor(fillHex)) }, order)
                }
            }
        }
    }
    modified = true
}
