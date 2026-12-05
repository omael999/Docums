package com.docufusion.app.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.office.WordArtStyle
import java.util.Locale

private fun hexToColor(hex: String?): Color? = hex?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** Dibuja un WordArt: relleno (liso o degradado), contorno y sombra, como en Office. */
@Composable
fun WordArtText(
    text: String, fontSize: TextUnit, fill: String?, fill2: String?, outline: String?, outlineWidthPt: Float, shadow: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val c1 = hexToColor(fill) ?: Color(0xFF2F5597)
    val c2 = hexToColor(fill2)
    val base = TextStyle(fontSize = fontSize, lineHeight = fontSize * 1.15f, fontWeight = FontWeight.Black,
        fontFamily = FontFamily.SansSerif, textAlign = TextAlign.Center)
    Box(modifier, contentAlignment = Alignment.Center) {
        val fillStyle = if (c2 != null) base.copy(brush = Brush.verticalGradient(listOf(c1, c2))) else base.copy(color = c1)
        Text(text, style = if (shadow) fillStyle.copy(shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(4f, 4f), 6f)) else fillStyle)
        hexToColor(outline)?.let { oc ->
            val px = with(density) { (outlineWidthPt.coerceAtLeast(0.5f) * fontSize.toPx() / 40f).coerceAtLeast(1.5f) }
            Text(text, style = base.copy(color = oc, drawStyle = Stroke(width = px)))
        }
    }
}

@Composable
fun WordArtText(text: String, fontSize: TextUnit, style: WordArtStyle, modifier: Modifier = Modifier) =
    WordArtText(text, fontSize, style.fill, style.fill2, style.outline, style.outlineWidthPt, style.shadow, modifier)

/** Insertar o cambiar un WordArt: texto, estilo de la galería y tamaño de letra. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordArtDialog(
    initialText: String = "", initialStyle: WordArtStyle = WordArtStyle.AZUL, initialSize: Float = 40f,
    editing: Boolean = false, onDismiss: () -> Unit, onOk: (String, WordArtStyle, Float) -> Unit,
) {
    val c = AppTheme.colors
    var text by remember { mutableStateOf(initialText) }
    var style by remember { mutableStateOf(initialStyle) }
    var size by remember { mutableStateOf(initialSize) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) "Editar ArteLetra" else "Insertar ArteLetra") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Texto") }, minLines = 1, maxLines = 3)
                // Vista previa
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).background(Color.White, RoundedCornerShape(10.dp))
                    .border(1.dp, c.line, RoundedCornerShape(10.dp)).padding(10.dp), contentAlignment = Alignment.Center) {
                    WordArtText(text.ifBlank { "Tu texto" }, (size * 0.55f).coerceIn(14f, 34f).sp, style)
                }
                Text("Estilo", style = MaterialTheme.typography.labelLarge, color = c.muted)
                FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (st in WordArtStyle.entries) {
                        val sel = st == style
                        Box(Modifier.size(64.dp, 46.dp).background(Color.White, RoundedCornerShape(8.dp))
                            .border(if (sel) BorderStroke(2.dp, c.brand) else BorderStroke(1.dp, c.line), RoundedCornerShape(8.dp))
                            .clickable { style = st }, contentAlignment = Alignment.Center) {
                            WordArtText("Abc", 20.sp, st)
                        }
                    }
                }
                Text(style.label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.muted)
                Text("Tamaño de letra", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge, color = c.muted)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in listOf(24f, 32f, 40f, 54f, 72f, 96f)) FilterChip(selected = size == s, onClick = { size = s }, label = { Text("${s.toInt()}") })
                }
            }
        },
        confirmButton = { Button(onClick = { onOk(text.trim(), style, size) }, enabled = text.isNotBlank()) { Text(if (editing) "Aplicar" else "Insertar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Cambiar el nombre de un documento (la extensión se mantiene). */
@Composable
fun RenameDialog(currentName: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    val ext = currentName.substringAfterLast('.', "").takeIf { currentName.contains('.') && it.length in 2..5 }
    var base by remember { mutableStateOf(if (ext != null) currentName.substringBeforeLast('.') else currentName) }
    val invalid = base.isBlank() || base.any { it in "/\\:*?\"<>|" }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cambiar nombre") },
        text = {
            Column {
                OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), singleLine = true,
                    suffix = { ext?.let { Text(".$it") } }, isError = invalid && base.isNotEmpty(),
                    supportingText = { if (invalid && base.isNotEmpty()) Text("No uses / \\ : * ? \" < > |") })
            }
        },
        confirmButton = { Button(onClick = { onOk(base.trim()) }, enabled = !invalid) { Text("Cambiar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Lee centímetros escritos con coma o punto ("2,5" o "2.5"). */
fun parseCm(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

fun formatCm(v: Double): String = String.format(Locale("es", "ES"), "%.2f", v).trimEnd('0').trimEnd(',')

/** Campo numérico en centímetros. */
@Composable
fun CmField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, suffix = { Text("cm") }, singleLine = true, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = enabled && parseCm(value) == null)
}

/** Fila de casillas "Mantener proporción" reutilizable. */
@Composable
fun KeepRatio(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text("Mantener la proporción", style = MaterialTheme.typography.bodyMedium)
    }
}


/**
 * Título de la barra superior: nombre del documento y una línea de estado.
 * Con doble toque se cambia el nombre.
 */
@Composable
fun RenamableTitle(name: String, subtitle: String, onRename: (String) -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    Column(Modifier.pointerInput(name) { detectTapGestures(onDoubleTap = { renaming = true }) }) {
        Text(name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.82f), maxLines = 1)
    }
    if (renaming) RenameDialog(name, onDismiss = { renaming = false }) { renaming = false; onRename(it) }
}
