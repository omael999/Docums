package com.docufusion.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.docufusion.app.io.DocType

/** Colores a los que Office nos acostumbró. */
object DocColors {
    val Word = Color(0xFF2B579A)
    val Pdf = Color(0xFFD32F2F)
    val PowerPoint = Color(0xFFD35230)
    val Excel = Color(0xFF217346)
    val Image = Color(0xFF7B1FA2)
    val Other = Color(0xFF607D8B)
}

fun DocType.color(): Color = when (this) {
    DocType.DOCX -> DocColors.Word
    DocType.PDF -> DocColors.Pdf
    DocType.PPTX -> DocColors.PowerPoint
    DocType.XLSX -> DocColors.Excel
    DocType.IMAGE -> DocColors.Image
    DocType.LEGACY_OFFICE, DocType.UNKNOWN -> DocColors.Other
}

fun DocType.icon(): ImageVector = when (this) {
    DocType.DOCX -> Icons.Filled.Description
    DocType.PDF -> Icons.Filled.PictureAsPdf
    DocType.PPTX -> Icons.Filled.Slideshow
    DocType.XLSX -> Icons.Filled.TableChart
    DocType.IMAGE -> Icons.Filled.Image
    else -> Icons.Filled.InsertDriveFile
}

fun DocType.label(): String = when (this) {
    DocType.DOCX -> "Word"
    DocType.PDF -> "PDF"
    DocType.PPTX -> "PowerPoint"
    DocType.XLSX -> "Excel"
    DocType.IMAGE -> "Imagen"
    DocType.LEGACY_OFFICE -> "Office antiguo"
    DocType.UNKNOWN -> "Archivo"
}

/** Letra corta del tipo (como el logotipo de cada app de Office). */
fun DocType.badge(): String = when (this) {
    DocType.DOCX -> "W"
    DocType.PDF -> "PDF"
    DocType.PPTX -> "P"
    DocType.XLSX -> "X"
    DocType.IMAGE -> "IMG"
    else -> "?"
}

private val Light = lightColorScheme(
    primary = Color(0xFF1A56DB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFF00A884),          // verde "WhatsApp" para acentos
    secondaryContainer = Color(0xFFD8FDD2),
    background = Color.White,
    surface = Color.White,
    surfaceVariant = Color(0xFFF0F2F5),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    secondary = Color(0xFF00A884),
    background = Color(0xFF0B141A),
    surface = Color(0xFF111B21),
    surfaceVariant = Color(0xFF202C33),
)

@Composable
fun DocuFusionTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
