package com.docufusion.core.convert

/** Trozo de texto con formato, común a todos los formatos que se convierten al abrirlos. */
data class RRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val sizePt: Float? = null,
    val color: String? = null,
    val font: String? = null,
)

/** Párrafo: alineación (left, center, right, both), título de nivel [heading] (0 = normal) y lista. */
data class RPara(
    val runs: List<RRun>,
    val align: String? = null,
    val heading: Int = 0,
    /** null = sin lista; '•' viñetas; '1' numerada. */
    val list: Char? = null,
    val level: Int = 0,
    /** Sangría izquierda y de primera línea, espacio antes/después (puntos) e interlineado (1 = sencillo). */
    val indentLeftPt: Float = 0f,
    val firstLinePt: Float = 0f,
    val spaceBeforePt: Float? = null,
    val spaceAfterPt: Float? = null,
    val lineSpacing: Float? = null,
    /** Fondo del párrafo (hex RRGGBB) y línea debajo (hex), para títulos de plantillas. */
    val shade: String? = null,
    val borderBottom: String? = null,
) {
    val text: String get() = runs.joinToString("") { it.text }
}

sealed class RBlock {
    data class P(val para: RPara) : RBlock()
    /** Tabla: filas de celdas, cada celda con sus párrafos. */
    data class Table(val rows: List<List<List<RPara>>>, val colsTw: List<Int>? = null) : RBlock()
    /** Salto de página: el siguiente bloque empieza en una página nueva. */
    object PageBreak : RBlock()
    data class Image(val bytes: ByteArray, val ext: String, val widthEmu: Long, val heightEmu: Long) : RBlock()
}

/** Medidas de OpenDocument y otros formatos ("2.5cm", "1in", "12pt", "25mm") a EMU. */
object Units {
    fun toEmu(v: String?): Long? {
        val m = Regex("""^\s*(-?[0-9.]+)\s*(cm|mm|in|pt|pc|px)?\s*$""").find(v ?: return null) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: return null
        val emu = when (m.groupValues[2]) {
            "mm" -> n * 36000; "in" -> n * 914400; "pt" -> n * 12700; "pc" -> n * 152400; "px" -> n * 9525
            else -> n * 360000
        }
        return emu.toLong()
    }
    fun toPt(v: String?): Float? = toEmu(v)?.let { (it / 12700.0).toFloat() }
}

internal fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    .filter { it == '\t' || it == '\n' || it == '\r' || it >= ' ' }

/** Tamaño de la página y márgenes, en twips (567 = 1 cm). */
data class PageSpec(val widthTw: Int, val heightTw: Int, val top: Int, val bottom: Int, val left: Int, val right: Int)
