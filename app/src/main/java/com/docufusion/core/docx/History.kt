package com.docufusion.core.docx

/** Deshacer y rehacer de un documento de Office: guarda el estado después de cada cambio. */
class History(private val pkg: OoxmlPackage, private val maxSteps: Int = 40, private val maxBytes: Long = 40L * 1024 * 1024) {
    private val undo = ArrayDeque<OoxmlPackage.Snapshot>()
    private val redo = ArrayDeque<OoxmlPackage.Snapshot>()
    private var current: OoxmlPackage.Snapshot? = null

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    /** Antes del primer cambio: recuerda cómo estaba. */
    fun begin() { if (current == null) current = pkg.snapshot() }

    /** Después de un cambio. Si no cambió nada, no añade un paso. */
    fun commit() {
        val before = current ?: return
        val now = pkg.snapshot(before)
        if (now.sameAs(before)) return
        undo.addLast(before); redo.clear(); current = now
        while (undo.size > maxSteps || (undo.size > 1 && weight() > maxBytes)) undo.removeFirst()
    }

    private fun weight(): Long {
        var prev: OoxmlPackage.Snapshot? = null
        var sum = 0L
        for (s in undo) { sum += s.ownBytes(prev); prev = s }
        return sum
    }

    fun undo(): Boolean {
        val s = undo.removeLastOrNull() ?: return false
        current?.let { redo.addLast(it) }
        current = s; pkg.restore(s); return true
    }

    fun redo(): Boolean {
        val s = redo.removeLastOrNull() ?: return false
        current?.let { undo.addLast(it) }
        current = s; pkg.restore(s); return true
    }

    /** Vuelve al estado anterior a un cambio que falló a medias. */
    fun rollback() { current?.let { pkg.restore(it) } }
}
