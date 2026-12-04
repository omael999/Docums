package com.docufusion.core.docx

import org.w3c.dom.Element

/**
 * Fuentes y colores del tema de un documento. Los estilos de Word suelen decir
 * "usa la fuente menor del tema" en vez de "Calibri"; si dos documentos tienen temas
 * distintos (p. ej. Calibri vs Aptos) hay que "congelar" esas referencias al unir,
 * o el texto cambiaría de tipografía.
 */
class ThemeInfo(
    private val major: Map<String, String>,
    private val minor: Map<String, String>,
    val fingerprint: String,
) {
    /** Resuelve valores como "minorHAnsi" o "majorEastAsia" a un nombre de fuente. */
    fun resolve(themeValue: String): String? {
        val set = when {
            themeValue.startsWith("major") -> major
            themeValue.startsWith("minor") -> minor
            else -> return null
        }
        val script = when {
            themeValue.endsWith("EastAsia") -> "ea"
            themeValue.endsWith("Bidi") -> "cs"
            else -> "latin"
        }
        return set[script]?.takeIf { it.isNotBlank() }
    }

    val minorLatin: String? get() = minor["latin"]?.takeIf { it.isNotBlank() }
    val majorLatin: String? get() = major["latin"]?.takeIf { it.isNotBlank() }

    companion object {
        fun read(pkg: OoxmlPackage, mainPart: String): ThemeInfo? {
            val part = pkg.relatedPart(mainPart, RelType.THEME) ?: return null
            val doc = runCatching { pkg.xml(part) }.getOrNull() ?: return null
            val root = doc.documentElement
            fun fonts(local: String): Map<String, String> {
                val f = root.descendants(Ns.A, local).firstOrNull() ?: return emptyMap()
                val m = HashMap<String, String>()
                for (k in listOf("latin", "ea", "cs")) {
                    f.childElements().firstOrNull { it.localName == k }?.let { m[k] = it.getAttribute("typeface") }
                }
                return m
            }
            val major = fonts("majorFont")
            val minor = fonts("minorFont")
            val clr = root.descendants(Ns.A, "clrScheme").firstOrNull()?.let { Xml.canonical(it) } ?: ""
            val fp = "$major|$minor|" + clr.replace(Regex("""name="[^"]*""""), "")
            return ThemeInfo(major, minor, fp)
        }
    }
}

object ThemeFreezer {
    private val fontAttrs = listOf(
        "ascii" to "asciiTheme", "hAnsi" to "hAnsiTheme", "eastAsia" to "eastAsiaTheme", "cs" to "cstheme"
    )
    private val colorThemeAttrs = listOf("themeColor", "themeTint", "themeShade", "themeFill", "themeFillTint", "themeFillShade")

    /** Sustituye fuentes y colores de tema por valores explícitos en todo el subárbol. */
    fun freeze(root: Element, theme: ThemeInfo?) {
        if (theme == null) return
        for (e in root.allDescendants(includeSelf = true)) {
            if (e.namespaceURI != Ns.W) continue
            if (e.localName == "rFonts") freezeFonts(e, theme)
            for (a in colorThemeAttrs) {
                if (e.hasAttributeNS(Ns.W, a)) {
                    // Sólo quitamos el atributo de tema si hay un valor explícito de respaldo.
                    val hasFallback = e.hasAttributeNS(Ns.W, "val") || e.hasAttributeNS(Ns.W, "color") ||
                        e.hasAttributeNS(Ns.W, "fill")
                    if (hasFallback) e.removeAttributeNS(Ns.W, a)
                }
            }
        }
    }

    fun freezeFonts(rFonts: Element, theme: ThemeInfo) {
        for ((plain, themed) in fontAttrs) {
            val v = rFonts.wAttr(themed) ?: continue
            val font = theme.resolve(v) ?: continue
            rFonts.setW(plain, font)
            rFonts.removeW(themed)
        }
    }
}
