package com.docufusion.core.docx

import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Paquete OPC (ZIP de Office). Las partes binarias (imágenes, fuentes…) no se cargan en memoria:
 * se copian directamente desde el ZIP de origen al guardar. Así se pueden unir documentos grandes
 * sin agotar la memoria del teléfono.
 */
class OoxmlPackage private constructor(private val zip: ZipFile?) : Closeable {

    private sealed class Src {
        class Bytes(val data: ByteArray) : Src()
        class Entry(val zip: ZipFile, val name: String) : Src()
        object Dom : Src()
    }

    private val parts = LinkedHashMap<String, Src>()
    private val dom = HashMap<String, Document>()
    private val relsCache = HashMap<String, Relationships>()

    companion object {
        const val CONTENT_TYPES = "[Content_Types].xml"

        fun open(file: File): OoxmlPackage {
            val z = try { ZipFile(file) } catch (e: IOException) {
                throw DocxException("El archivo no es un documento .docx válido.", e)
            }
            val p = OoxmlPackage(z)
            val en = z.entries()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                if (!e.isDirectory) p.parts[e.name.trimStart('/')] = Src.Entry(z, e.name)
            }
            if (p.resolve(CONTENT_TYPES) == null) {
                z.close()
                throw DocxException("El archivo no es un paquete OOXML (falta [Content_Types].xml). ¿Es un .doc antiguo?")
            }
            return p
        }

        /** Crea un paquete en memoria a partir de partes de texto (plantillas). */
        fun fromParts(texts: Map<String, String>): OoxmlPackage {
            val p = OoxmlPackage(null)
            for ((k, v) in texts) p.parts[k] = Src.Bytes(v.toByteArray(Charsets.UTF_8))
            return p
        }
    }

    /** Búsqueda tolerante a mayúsculas (las partes OPC no distinguen mayúsculas). */
    fun resolve(name: String): String? {
        val n = name.trimStart('/')
        if (parts.containsKey(n)) return n
        return parts.keys.firstOrNull { it.equals(n, ignoreCase = true) }
    }

    fun has(name: String) = resolve(name) != null

    fun names(): List<String> = parts.keys.toList()

    fun stream(name: String): InputStream {
        val n = resolve(name) ?: throw DocxException("Falta la parte $name")
        dom[n]?.let { return ByteArrayInputStream(Xml.toBytes(it)) }
        return when (val s = parts[n]!!) {
            is Src.Bytes -> ByteArrayInputStream(s.data)
            is Src.Entry -> s.zip.getInputStream(s.zip.getEntry(s.name))
            Src.Dom -> ByteArrayInputStream(Xml.toBytes(dom[n]!!))
        }
    }

    fun bytes(name: String): ByteArray = stream(name).use { it.readBytes() }

    /** DOM de una parte XML (se cachea y se guarda automáticamente al salvar). */
    fun xml(name: String): Document {
        val n = resolve(name) ?: throw DocxException("Falta la parte $name")
        return dom.getOrPut(n) { stream(n).use { Xml.parse(it) } }
    }

    fun xmlOrNull(name: String): Document? = if (has(name)) xml(name) else null

    fun putXml(name: String, doc: Document) {
        val n = resolve(name) ?: name.trimStart('/')
        parts[n] = Src.Dom
        dom[n] = doc
    }

    fun putBytes(name: String, data: ByteArray) {
        val n = resolve(name) ?: name.trimStart('/')
        dom.remove(n)
        parts[n] = Src.Bytes(data)
    }

    /** Copia una parte de otro paquete sin cargarla (el otro paquete debe seguir abierto al guardar). */
    fun copyPartFrom(other: OoxmlPackage, srcName: String, dstName: String) {
        val s = other.resolve(srcName) ?: throw DocxException("Falta la parte $srcName")
        val d = dstName.trimStart('/')
        val otherDom = other.dom[s]
        if (otherDom != null) {
            putBytes(d, Xml.toBytes(otherDom))
        } else {
            dom.remove(d)
            parts[d] = other.parts[s]!!
        }
    }

    fun remove(name: String) {
        val n = resolve(name) ?: return
        parts.remove(n); dom.remove(n); relsCache.remove(n)
    }

    // ------------------------------------------------------------------ relaciones

    fun relsPartName(partName: String): String {
        val p = partName.trimStart('/')
        val dir = p.substringBeforeLast('/', "")
        val file = p.substringAfterLast('/')
        return if (dir.isEmpty()) "_rels/$file.rels" else "$dir/_rels/$file.rels"
    }

    /** Relaciones de una parte ("" = relaciones del paquete). Se crean si no existen. */
    fun rels(partName: String): Relationships {
        val key = partName.trimStart('/')
        relsCache[key]?.let { return it }
        val relsName = relsPartName(key)
        val doc = if (has(relsName)) xml(relsName) else {
            val d = Xml.newDocument()
            val root = d.createElementNS(Ns.PKG_REL, "Relationships")
            d.appendChild(root)
            putXml(relsName, d)
            d
        }
        return Relationships(doc, key).also { relsCache[key] = it }
    }

    fun hasRels(partName: String) = has(relsPartName(partName))

    fun mainDocumentPart(): String {
        val rel = rels("").all().firstOrNull { RelType.matches(it.type, RelType.OFFICE_DOCUMENT) }
            ?: throw DocxException("El archivo no contiene un documento válido (.docx, .xlsx o .pptx).")
        if (rel.type.contains("purl.oclc.org")) {
            throw DocxException("Formato \"Strict Open XML\" no soportado. Guárdalo como .docx normal.")
        }
        return resolve(rel.targetPart) ?: throw DocxException("Falta ${rel.targetPart}")
    }

    /** Parte destino de la primera relación de [type] que sale de [partName]. */
    fun relatedPart(partName: String, type: String): String? =
        rels(partName).all().firstOrNull { !it.external && RelType.matches(it.type, type) }
            ?.let { resolve(it.targetPart) }

    // ------------------------------------------------------------------ tipos de contenido

    private val ct: Document get() = xml(CONTENT_TYPES)

    fun contentType(partName: String): String? {
        val pn = "/" + partName.trimStart('/')
        val root = ct.documentElement
        for (e in root.childElements()) {
            if (e.localName == "Override" && e.getAttribute("PartName").equals(pn, ignoreCase = true)) {
                return e.getAttribute("ContentType")
            }
        }
        return defaultContentType(partName.substringAfterLast('.', ""))
    }

    fun defaultContentType(ext: String): String? {
        for (e in ct.documentElement.childElements()) {
            if (e.localName == "Default" && e.getAttribute("Extension").equals(ext, ignoreCase = true)) {
                return e.getAttribute("ContentType")
            }
        }
        return null
    }

    fun removeOverride(partName: String) {
        val pn = "/" + partName.trimStart('/')
        ct.documentElement.childElements().filter {
            it.localName == "Override" && it.getAttribute("PartName").equals(pn, ignoreCase = true)
        }.forEach { it.parentNode.removeChild(it) }
    }

    /** Elimina una parte junto con su archivo de relaciones y su tipo de contenido. */
    fun deletePart(name: String) {
        val n = resolve(name) ?: return
        remove(n)
        remove(relsPartName(n))
        removeOverride(n)
    }

    fun hasOverride(partName: String): Boolean {
        val pn = "/" + partName.trimStart('/')
        return ct.documentElement.childElements().any {
            it.localName == "Override" && it.getAttribute("PartName").equals(pn, ignoreCase = true)
        }
    }

    fun setOverride(partName: String, type: String) {
        val pn = "/" + partName.trimStart('/')
        val root = ct.documentElement
        root.childElements().firstOrNull {
            it.localName == "Override" && it.getAttribute("PartName").equals(pn, ignoreCase = true)
        }?.let { it.setAttribute("ContentType", type); return }
        val e = ct.createElementNS(Ns.CT, "Override")
        e.setAttribute("PartName", pn)
        e.setAttribute("ContentType", type)
        root.appendChild(e)
    }

    fun ensureDefault(ext: String, type: String) {
        if (defaultContentType(ext) != null) return
        val root = ct.documentElement
        val e = ct.createElementNS(Ns.CT, "Default")
        e.setAttribute("Extension", ext.lowercase())
        e.setAttribute("ContentType", type)
        // Los Default deben ir antes que los Override.
        val firstOverride = root.childElements().firstOrNull { it.localName == "Override" }
        if (firstOverride != null) root.insertBefore(e, firstOverride) else root.appendChild(e)
    }

    /** Registra el tipo de contenido de una parte nueva, usando Default o Override según convenga. */
    fun registerContentType(partName: String, type: String) {
        val ext = partName.substringAfterLast('.', "")
        val def = defaultContentType(ext)
        when {
            def == null && ext.isNotEmpty() && !type.endsWith("+xml") -> ensureDefault(ext, type)
            def == type -> {}
            else -> setOverride(partName, type)
        }
    }

    /** Nombre libre en el paquete, basado en [desired]. */
    fun uniqueName(desired: String): String {
        val d = desired.trimStart('/')
        if (!has(d)) return d
        val dir = d.substringBeforeLast('/', "")
        val file = d.substringAfterLast('/')
        val base = file.substringBeforeLast('.', file)
        val ext = file.substringAfterLast('.', "")
        var i = 2
        while (true) {
            val name = (if (dir.isEmpty()) "" else "$dir/") + base + "_" + i + (if (ext.isEmpty()) "" else ".$ext")
            if (!has(name)) return name
            i++
        }
    }

    // ------------------------------------------------------------------ deshacer

    /** Estado completo del paquete en un momento dado. Las partes que no cambian se comparten entre estados. */
    class Snapshot internal constructor(internal val parts: Map<String, Any>, internal val domBytes: Map<String, ByteArray>) {
        fun sameAs(o: Snapshot): Boolean = parts.keys == o.parts.keys &&
            parts.all { (k, v) -> o.parts[k] === v || (domBytes[k] != null && domBytes[k] === o.domBytes[k]) }
        /** Memoria que ocupa sin contar lo que ya comparte con [prev]. */
        fun ownBytes(prev: Snapshot?): Long = domBytes.entries.sumOf { (k, b) -> if (prev?.domBytes?.get(k) === b) 0L else b.size.toLong() }
    }

    /** Guarda el estado actual; [prev] es el último estado guardado (para no repetir lo que sigue igual). */
    fun snapshot(prev: Snapshot? = null): Snapshot {
        val bytes = HashMap<String, ByteArray>()
        val out = LinkedHashMap<String, Any>()
        for ((name, src) in parts) {
            val d = dom[name]
            if (d == null) { out[name] = src; continue }
            val now = Xml.toBytes(d)
            val before = prev?.domBytes?.get(name)
            val b = if (before != null && before.contentEquals(now)) before else now
            bytes[name] = b
            out[name] = (prev?.parts?.get(name) as? Src.Bytes)?.takeIf { it.data === b } ?: Src.Bytes(b)
        }
        return Snapshot(out, bytes)
    }

    fun restore(s: Snapshot) {
        parts.clear(); dom.clear(); relsCache.clear()
        for ((k, v) in s.parts) parts[k] = v as Src
    }

    // ------------------------------------------------------------------ guardar

    fun save(out: OutputStream) {
        val zos = ZipOutputStream(out)
        zos.setLevel(6)
        val order = ArrayList<String>()
        resolve(CONTENT_TYPES)?.let { order.add(it) }
        parts.keys.filter { it.startsWith("_rels/") && it !in order }.forEach { order.add(it) }
        parts.keys.filter { it !in order }.forEach { order.add(it) }
        val buf = ByteArray(64 * 1024)
        for (name in order) {
            zos.putNextEntry(ZipEntry(name))
            val d = dom[name]
            if (d != null) {
                Xml.serialize(d, NonClosing(zos))
            } else when (val s = parts[name]!!) {
                is Src.Bytes -> zos.write(s.data)
                is Src.Entry -> s.zip.getInputStream(s.zip.getEntry(s.name)).use { input ->
                    while (true) { val r = input.read(buf); if (r < 0) break; zos.write(buf, 0, r) }
                }
                Src.Dom -> Xml.serialize(dom[name]!!, NonClosing(zos))
            }
            zos.closeEntry()
        }
        zos.finish()
        zos.flush()
    }

    override fun close() { runCatching { zip?.close() } }

    private class NonClosing(private val o: OutputStream) : OutputStream() {
        override fun write(b: Int) = o.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len)
        override fun flush() = o.flush()
        override fun close() { flush() }
    }
}

class DocxException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Archivo .rels de una parte. */
class Relationships(val doc: Document, val sourcePart: String) {

    data class Rel(val id: String, val type: String, val target: String, val external: Boolean, val targetPart: String)

    private val root: Element get() = doc.documentElement

    fun all(): List<Rel> = root.childElements().filter { it.localName == "Relationship" }.map { toRel(it) }

    fun byId(id: String): Rel? = root.childElements()
        .firstOrNull { it.localName == "Relationship" && it.getAttribute("Id") == id }?.let { toRel(it) }

    private fun toRel(e: Element): Rel {
        val target = e.getAttribute("Target")
        val external = e.getAttribute("TargetMode").equals("External", ignoreCase = true)
        val part = if (external) "" else PartPaths.resolve(PartPaths.dirOf(sourcePart), target)
        return Rel(e.getAttribute("Id"), e.getAttribute("Type"), target, external, part)
    }

    fun ids(): Set<String> = root.childElements().map { it.getAttribute("Id") }.toSet()

    fun remove(id: String) {
        root.childElements().filter { it.localName == "Relationship" && it.getAttribute("Id") == id }
            .forEach { root.removeChild(it) }
    }

    fun newId(): String {
        val used = ids()
        var i = used.size + 1
        while ("rId$i" in used) i++
        return "rId$i"
    }

    fun add(type: String, target: String, external: Boolean = false, id: String = newId()): String {
        val e = doc.createElementNS(Ns.PKG_REL, "Relationship")
        e.setAttribute("Id", id)
        e.setAttribute("Type", type)
        e.setAttribute("Target", target)
        if (external) e.setAttribute("TargetMode", "External")
        root.appendChild(e)
        return id
    }

    /** Añade una relación hacia [partName] (ruta absoluta en el paquete). */
    fun addToPart(type: String, partName: String): String =
        add(type, PartPaths.relativize(PartPaths.dirOf(sourcePart), partName))
}

object PartPaths {
    fun dirOf(part: String): String = part.trimStart('/').substringBeforeLast('/', "")

    fun resolve(baseDir: String, target: String): String {
        val t = percentDecode(target)
        val raw = if (t.startsWith("/")) t.drop(1) else (if (baseDir.isEmpty()) t else "$baseDir/$t")
        val out = ArrayList<String>()
        for (seg in raw.split('/')) when (seg) {
            "", "." -> {}
            ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
            else -> out.add(seg)
        }
        return out.joinToString("/")
    }

    fun relativize(fromDir: String, toPart: String): String {
        val from = fromDir.split('/').filter { it.isNotEmpty() }
        val to = toPart.trimStart('/').split('/').filter { it.isNotEmpty() }
        var i = 0
        while (i < from.size && i < to.size - 1 && from[i] == to[i]) i++
        val sb = StringBuilder()
        repeat(from.size - i) { sb.append("../") }
        sb.append(to.subList(i, to.size).joinToString("/"))
        return sb.toString()
    }

    private fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { bytes.write(v); i += 3; continue }
            }
            bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return bytes.toString("UTF-8")
    }

    fun sanitizeFileName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
