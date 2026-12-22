package com.docufusion.core.office

import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Cómo se escriben los números en este teléfono: en España "1.234,50" y en México "1,234.50".
 * Se elige al abrir la app según la región; el archivo siempre guarda los números igual.
 */
object OfficeLocale {
    @Volatile var decimal: Char = ','
        private set
    val grouping: Char get() = if (decimal == ',') '.' else ','
    /** Separador de argumentos que se muestra en las fórmulas (al escribir valen los dos). */
    val listSeparator: Char get() = if (decimal == ',') ';' else ','

    fun use(decimalSeparator: Char) { decimal = if (decimalSeparator == '.') '.' else ',' }
    fun useSystem(locale: Locale = Locale.getDefault()) = use(DecimalFormatSymbols.getInstance(locale).decimalSeparator)

    fun symbols(): DecimalFormatSymbols = DecimalFormatSymbols(Locale("es", "ES")).apply {
        decimalSeparator = this@OfficeLocale.decimal; groupingSeparator = this@OfficeLocale.grouping
    }

    private val PLAIN = Regex("""[-+]?(\d+(\.\d*)?|\.\d+)([eE][-+]?\d+)?""")

    /**
     * Lee un número escrito por una persona: "1.234,5", "1,234.5", "1.5", "1,5"… El separador de miles solo se
     * acepta en grupos de tres; así "1.5" nunca se convierte en 15.
     */
    fun parse(text: String): Double? {
        val t = text.trim().replace("\u00A0", "").replace("\u202F", "")
        if (t.isEmpty() || t.none { it.isDigit() }) return null
        val g = Regex.escape(grouping.toString()); val d = Regex.escape(decimal.toString())
        val grouped = Regex("""[-+]?\d{1,3}($g\d{3})+($d\d*)?""")
        val clean = when {
            grouped.matches(t) -> t.replace(grouping.toString(), "").replace(decimal, '.')
            else -> {
                // Un solo separador, sea coma o punto: es el decimal. Con los dos, el último es el decimal.
                val lastDot = t.lastIndexOf('.'); val lastComma = t.lastIndexOf(',')
                when {
                    lastDot >= 0 && lastComma >= 0 -> {
                        val dec = if (lastDot > lastComma) '.' else ','
                        val grp = if (dec == '.') "," else "."
                        val head = t.substringBeforeLast(dec)
                        if (!Regex("""[-+]?\d{1,3}(${Regex.escape(grp)}\d{3})+""").matches(head)) return null
                        t.replace(grp, "").replace(dec, '.')
                    }
                    t.count { it == ',' } == 1 -> t.replace(',', '.')
                    else -> t
                }
            }
        }
        return clean.takeIf { PLAIN.matches(it) }?.toDoubleOrNull()
    }
}
