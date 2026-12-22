package com.docufusion.core.pdf

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer

/** Pone en una fuente TrueType una tabla "cmap" nueva (letra Unicode -> dibujo). */
object TtfCmap {
    fun withCmap(font: ByteArray, map: java.util.SortedMap<Int, Int>): ByteArray {
        val b = ByteBuffer.wrap(font)
        val n = b.getShort(4).toInt() and 0xFFFF
        val tables = java.util.TreeMap<String, ByteArray>()
        for (i in 0 until n) {
            val p = 12 + i * 16
            val tag = String(font, p, 4, Charsets.ISO_8859_1)
            val off = b.getInt(p + 8); val len = b.getInt(p + 12)
            if (off < 0 || len < 0 || off + len > font.size) continue
            // Sin reglas de ligaduras: apuntan a dibujos que el PDF no trae
            if (tag == "GSUB" || tag == "GPOS" || tag == "GDEF" || tag == "kern") continue
            tables[tag] = font.copyOfRange(off, off + len)
        }
        tables["cmap"] = cmap(map)
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        val k = tables.size
        var pow = 1; var log = 0
        while (pow * 2 <= k) { pow *= 2; log++ }
        d.write(font, 0, 4); d.writeShort(k); d.writeShort(pow * 16); d.writeShort(log); d.writeShort((k - pow) * 16)
        var off = 12 + k * 16
        for ((tag, t) in tables) {
            d.writeBytes(tag); d.writeInt(sum(t)); d.writeInt(off); d.writeInt(t.size)
            off += (t.size + 3) and 3.inv()
        }
        for (t in tables.values) { d.write(t); repeat(((t.size + 3) and 3.inv()) - t.size) { d.write(0) } }
        return out.toByteArray()
    }

    private fun sum(t: ByteArray): Int {
        var s = 0
        for (i in t.indices) s += (t[i].toInt() and 0xFF) shl (24 - 8 * (i and 3))
        return s
    }

    /** Subtabla de formato 12 (Unicode completo) y de formato 4 (compatibilidad). */
    private fun cmap(map: java.util.SortedMap<Int, Int>): ByteArray {
        val f12 = ByteArrayOutputStream().also { o ->
            val d = DataOutputStream(o)
            d.writeShort(12); d.writeShort(0); d.writeInt(16 + map.size * 12); d.writeInt(0); d.writeInt(map.size)
            for ((c, g) in map) { d.writeInt(c); d.writeInt(c); d.writeInt(g) }
        }.toByteArray()
        val bmp = map.entries.filter { it.key < 0xFFFF }
        val f4 = ByteArrayOutputStream().also { o ->
            val d = DataOutputStream(o)
            val seg = bmp.size + 1
            var pow = 1; var log = 0
            while (pow * 2 <= seg) { pow *= 2; log++ }
            d.writeShort(4); d.writeShort(16 + seg * 8); d.writeShort(0); d.writeShort(seg * 2)
            d.writeShort(pow * 2); d.writeShort(log); d.writeShort((seg - pow) * 2)
            for (e in bmp) d.writeShort(e.key); d.writeShort(0xFFFF); d.writeShort(0)
            for (e in bmp) d.writeShort(e.key); d.writeShort(0xFFFF)
            for (e in bmp) d.writeShort(e.value - e.key); d.writeShort(1)
            repeat(seg) { d.writeShort(0) }
        }.toByteArray()
        val o = ByteArrayOutputStream(); val d = DataOutputStream(o)
        d.writeShort(0); d.writeShort(2)
        d.writeShort(3); d.writeShort(1); d.writeInt(20)
        d.writeShort(3); d.writeShort(10); d.writeInt(20 + f4.size)
        d.write(f4); d.write(f12)
        return o.toByteArray()
    }
}
