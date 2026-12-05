package com.docufusion.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docufusion.R
import com.docufusion.app.io.DocType

// ---------------------------------------------------------------------- tipografía

/** Texto e interfaz: Fira Sans (humanista, muy legible en pantallas pequeñas). */
val Fira = FontFamily(
    Font(R.font.fira_sans_regular, FontWeight.Normal),
    Font(R.font.fira_sans_medium, FontWeight.Medium),
    Font(R.font.fira_sans_semibold, FontWeight.SemiBold),
    Font(R.font.fira_sans_bold, FontWeight.Bold),
)

/** Títulos: Bitter, una serif de imprenta que remite al papel. */
/** Letra del nombre de la app: Fraunces cursiva, suave y "wonky" (OFL). */
val DocumsDisplay = FontFamily(Font(R.font.docums_display, FontWeight.Bold, androidx.compose.ui.text.font.FontStyle.Italic))

/** Estilo del logotipo "Docums": una mayúscula y el resto en minúscula, con letra caligráfica. */
val WordmarkStyle = TextStyle(
    fontFamily = DocumsDisplay, fontWeight = FontWeight.Bold, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
    fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp,
)

val Bitter = FontFamily(
    Font(R.font.bitter_semibold, FontWeight.SemiBold),
    Font(R.font.bitter_bold, FontWeight.Bold),
)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = Bitter, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = Bitter, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = Bitter, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = Bitter, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontFamily = Fira, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Fira, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Fira, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Fira, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Fira, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = Fira, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Fira, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Fira, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * La "hoja": cuadrado redondeado con la esquina superior derecha doblada.
 * Es la seña de identidad de la app (vistas previas de documentos).
 */
fun sheetShape(fold: Float = 0.26f, radius: Float = 0.18f) = GenericShape { size: Size, _ ->
    val w = size.width; val h = size.height
    val r = minOf(w, h) * radius
    val f = minOf(w, h) * fold
    moveTo(r, 0f)
    lineTo(w - f, 0f)
    lineTo(w, f)
    lineTo(w, h - r)
    quadraticBezierTo(w, h, w - r, h)
    lineTo(r, h)
    quadraticBezierTo(0f, h, 0f, h - r)
    lineTo(0f, r)
    quadraticBezierTo(0f, 0f, r, 0f)
    close()
}

/** El triángulo de la esquina doblada (se pinta encima de la hoja). */
fun foldShape(fold: Float = 0.26f) = GenericShape { size: Size, _ ->
    val f = minOf(size.width, size.height) * fold
    moveTo(size.width - f, 0f)
    lineTo(size.width - f, f * 0.82f)
    quadraticBezierTo(size.width - f, f, size.width - f * 0.82f, f)
    lineTo(size.width, f)
    close()
}

// ---------------------------------------------------------------------- colores

/** Colores a los que Office nos acostumbró. */
object DocColors {
    val Word = Color(0xFF2B579A)
    val Pdf = Color(0xFFD32F2F)
    val PowerPoint = Color(0xFFD35230)
    val Excel = Color(0xFF217346)
    val Image = Color(0xFF7B4FB8)
    val Other = Color(0xFF607D8B)
}

/** Paleta propia de la app (además de la de Material). */
@Immutable
data class AppColors(
    val isDark: Boolean,
    val brand: Color,          // tinta verde petróleo
    val onBrand: Color,
    val paper: Color,          // fondo general
    val card: Color,           // superficies elevadas
    val ink: Color,            // texto principal
    val muted: Color,          // texto secundario
    val line: Color,           // separadores
    val docPaper: Color,       // la hoja del editor de Word
    val docInk: Color,         // texto "automático" del documento
    val workspace: Color,      // fondo detrás de hojas, diapositivas y páginas
    val rowTint: Float,        // intensidad del color de tipo en las filas
)

private val LightApp = AppColors(
    isDark = false,
    brand = Color(0xFF0F6E5C), onBrand = Color.White,
    paper = Color(0xFFF3F5F8), card = Color.White,
    ink = Color(0xFF14212B), muted = Color(0xFF5D6B78), line = Color(0xFFDCE3EA),
    docPaper = Color.White, docInk = Color(0xFF1B1B1B), workspace = Color(0xFFE6EAF0),
    rowTint = 0.05f,
)

private val DarkApp = AppColors(
    isDark = true,
    brand = Color(0xFF3CC59E), onBrand = Color(0xFF00261D),
    paper = Color(0xFF0E151B), card = Color(0xFF172029),
    ink = Color(0xFFE4EAEF), muted = Color(0xFF8E9BA7), line = Color(0xFF26333D),
    docPaper = Color(0xFF1B232B), docInk = Color(0xFFE1E6EA), workspace = Color(0xFF0A1015),
    rowTint = 0.09f,
)

val LocalAppColors = staticCompositionLocalOf { LightApp }

object AppTheme {
    val colors: AppColors
        @Composable @ReadOnlyComposable get() = LocalAppColors.current
}

fun DocType.color(): Color = when (this) {
    DocType.DOCX -> DocColors.Word
    DocType.PDF -> DocColors.Pdf
    DocType.PPTX -> DocColors.PowerPoint
    DocType.XLSX -> DocColors.Excel
    DocType.IMAGE -> DocColors.Image
    DocType.LEGACY_OFFICE, DocType.UNKNOWN -> DocColors.Other
}

/** Color del tipo para textos e iconos: en modo oscuro se aclara para que se lea bien. */
@Composable
@ReadOnlyComposable
fun DocType.tone(): Color {
    val base = color()
    return if (AppTheme.colors.isDark) lerpColor(base, Color.White, 0.35f) else base
}

/** Color de la barra superior de cada tipo (más profundo en modo oscuro). */
@Composable
@ReadOnlyComposable
fun DocType.bar(): Color {
    val base = color()
    return if (AppTheme.colors.isDark) lerpColor(base, Color(0xFF0E151B), 0.45f) else base
}

fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)

/**
 * Adapta un color de texto del documento al modo oscuro: los colores casi negros se aclaran
 * (como hace Word en modo oscuro) y el resto se mantiene si se lee bien sobre la hoja.
 */
fun Color.forDocument(colors: AppColors): Color {
    if (!colors.isDark) return this
    val l = luminance()
    // Los colores con tono (azul, rojo, verde…) se aclaran conservando el tono; los grises oscuros pasan a tinta clara.
    val saturation = maxOf(red, green, blue) - minOf(red, green, blue)
    return when {
        l < 0.08f && saturation < 0.2f -> colors.docInk
        l < 0.08f -> lerpColor(this, Color.White, 0.55f)
        l < 0.25f -> lerpColor(this, Color.White, 0.45f)
        else -> this
    }
}

/** Fondo de resaltado legible en ambos modos. */
fun Color.highlightFor(colors: AppColors): Color =
    if (colors.isDark) this.copy(alpha = 0.45f).compositeOver(colors.docPaper) else this

fun DocType.icon(): ImageVector = when (this) {
    DocType.DOCX -> Icons.Filled.Description
    DocType.PDF -> Icons.Filled.PictureAsPdf
    DocType.PPTX -> Icons.Filled.Slideshow
    DocType.XLSX -> Icons.Filled.TableChart
    DocType.IMAGE -> Icons.Filled.Image
    else -> Icons.Filled.InsertDriveFile
}

fun DocType.label(): String = when (this) {
    DocType.DOCX -> "Escribe"
    DocType.PDF -> "PDF"
    DocType.PPTX -> "Presenta"
    DocType.XLSX -> "Calcula"
    DocType.IMAGE -> "Imagen"
    DocType.LEGACY_OFFICE -> "Se convierte"
    DocType.UNKNOWN -> "Archivo"
}

/** Letra corta del tipo: E (Escribe), C (Calcula), P (Presenta), PDF. */
fun DocType.badge(): String = when (this) {
    DocType.DOCX -> "E"
    DocType.PDF -> "PDF"
    DocType.PPTX -> "P"
    DocType.XLSX -> "C"
    DocType.IMAGE -> "IMG"
    else -> "?"
}

private fun scheme(c: AppColors) = if (c.isDark) darkColorScheme(
    primary = c.brand, onPrimary = c.onBrand,
    primaryContainer = Color(0xFF0F4A3E), onPrimaryContainer = Color(0xFFB6F2DE),
    secondary = c.brand, onSecondary = c.onBrand,
    secondaryContainer = Color(0xFF1D3A33), onSecondaryContainer = Color(0xFFB6F2DE),
    background = c.paper, onBackground = c.ink,
    surface = c.paper, onSurface = c.ink,
    surfaceVariant = Color(0xFF1E2A33), onSurfaceVariant = c.muted,
    surfaceContainer = c.card, surfaceContainerHigh = Color(0xFF1E2A33), surfaceContainerHighest = Color(0xFF24313B),
    surfaceContainerLow = Color(0xFF131B22), surfaceContainerLowest = c.paper,
    outline = Color(0xFF3A4955), outlineVariant = c.line,
    error = Color(0xFFFF8A80),
) else lightColorScheme(
    primary = c.brand, onPrimary = c.onBrand,
    primaryContainer = Color(0xFFCDEFE5), onPrimaryContainer = Color(0xFF00382D),
    secondary = c.brand, onSecondary = c.onBrand,
    secondaryContainer = Color(0xFFD6F1E8), onSecondaryContainer = Color(0xFF00382D),
    background = c.paper, onBackground = c.ink,
    surface = c.paper, onSurface = c.ink,
    surfaceVariant = Color(0xFFE6EBF0), onSurfaceVariant = c.muted,
    surfaceContainer = c.card, surfaceContainerHigh = Color(0xFFEEF1F5), surfaceContainerHighest = Color(0xFFE6EBF0),
    surfaceContainerLow = Color(0xFFF7F9FB), surfaceContainerLowest = Color.White,
    outline = Color(0xFFB4C0CB), outlineVariant = c.line,
)

/** Tema de la app: sigue automáticamente el modo claro/oscuro del teléfono. */
@Composable
fun DocumsTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkApp else LightApp
    CompositionLocalProvider(LocalAppColors provides colors) {
        MaterialTheme(colorScheme = scheme(colors), typography = AppTypography, shapes = AppShapes, content = content)
    }
}
