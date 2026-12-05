package com.docufusion.core.office

/**
 * Estilos de WordArt básicos, parecidos a la galería de Office.
 * Los mismos valores se escriben en Word (w14), PowerPoint (DrawingML) y PDF.
 */
enum class WordArtStyle(
    val label: String,
    /** Relleno: un color, o dos para un degradado de arriba abajo. */
    val fill: String,
    val fill2: String? = null,
    /** Contorno de las letras (null = sin contorno) y su grosor en puntos. */
    val outline: String? = null,
    val outlineWidthPt: Float = 0f,
    val shadow: Boolean = false,
) {
    AZUL("Degradado azul", "2F5597", "8FAADC", shadow = true),
    CONTORNO("Contorno negro", "FFFFFF", outline = "1F1F1F", outlineWidthPt = 1.25f),
    NARANJA("Naranja con sombra", "ED7D31", shadow = true),
    DORADO("Dorado", "BF9000", "FFD966", outline = "7F6000", outlineWidthPt = 0.75f, shadow = true),
    ROJO("Rojo intenso", "C00000", outline = "600000", outlineWidthPt = 0.75f, shadow = true),
    VERDE("Degradado verde", "385723", "A9D18E", shadow = true),
    MORADO("Morado y blanco", "7030A0", outline = "FFFFFF", outlineWidthPt = 1f, shadow = true),
    NEGRO("Negro elegante", "262626", "7F7F7F"),
    ;

    companion object {
        const val FONT = "Arial Black"
        fun byName(n: String?): WordArtStyle? = entries.firstOrNull { it.name == n }
    }
}

/** WordArt leído de un documento: texto, tamaño de letra y estilo reconocido (si es uno de los nuestros). */
data class WordArtInfo(val text: String, val sizePt: Float, val style: WordArtStyle?, val fillHex: String?, val fill2Hex: String?,
                       val outlineHex: String?, val shadow: Boolean)

/** Convierte centímetros a EMU (unidades de Office) y viceversa. */
object Emu {
    const val PER_CM = 360000L
    const val PER_PT = 12700L
    fun cm(v: Double): Long = (v * PER_CM).toLong()
    fun toCm(emu: Long): Double = emu.toDouble() / PER_CM
}
