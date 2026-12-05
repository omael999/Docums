package com.docufusion.app.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.docufusion.app.ui.common.CmField
import com.docufusion.app.ui.common.KeepRatio
import com.docufusion.app.ui.common.formatCm
import com.docufusion.app.ui.common.parseCm
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.docx.DocxDocument.DrawingLayout
import com.docufusion.core.docx.DocxDocument.HAlign
import com.docufusion.core.docx.DocxDocument.WrapMode
import com.docufusion.core.office.Emu

/**
 * Tamaño y posición de una imagen o WordArt de Word, como en "Diseño" de Office:
 * ancho y alto exactos, ajuste del texto y posición horizontal y vertical.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrawingLayoutDialog(
    initial: DrawingLayout, isWordArt: Boolean, textWidthEmu: Long,
    onDismiss: () -> Unit, onApply: (DrawingLayout) -> Unit, onDelete: () -> Unit, onEditWordArt: (() -> Unit)?,
) {
    val c = AppTheme.colors
    val ratio = if (initial.widthEmu > 0) initial.heightEmu.toDouble() / initial.widthEmu else 1.0
    var w by remember { mutableStateOf(formatCm(Emu.toCm(initial.widthEmu))) }
    var h by remember { mutableStateOf(formatCm(Emu.toCm(initial.heightEmu))) }
    var keep by remember { mutableStateOf(true) }
    var wrap by remember { mutableStateOf(initial.wrap) }
    var align by remember { mutableStateOf(initial.hAlign) }
    var x by remember { mutableStateOf(formatCm(Emu.toCm(initial.xEmu))) }
    var y by remember { mutableStateOf(formatCm(Emu.toCm(initial.yEmu))) }
    val inline = wrap == WrapMode.INLINE
    val maxCm = Emu.toCm(textWidthEmu)

    fun result(): DrawingLayout? {
        val wc = parseCm(w)?.takeIf { it > 0.1 } ?: return null
        val hc = parseCm(h)?.takeIf { it > 0.1 } ?: return null
        val a = if (inline && align == HAlign.CUSTOM) HAlign.LEFT else align
        return DrawingLayout(Emu.cm(wc), Emu.cm(hc), wrap, a,
            if (a == HAlign.CUSTOM) Emu.cm(parseCm(x) ?: 0.0) else 0L,
            if (inline) 0L else Emu.cm(parseCm(y) ?: 0.0))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isWordArt) "ArteLetra: tamaño y posición" else "Imagen: tamaño y posición") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Tamaño", style = MaterialTheme.typography.labelLarge, color = c.muted)
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CmField("Ancho", w, { v -> w = v; if (keep) parseCm(v)?.let { h = formatCm(it * ratio) } }, Modifier.weight(1f))
                    CmField("Alto", h, { v -> h = v; if (keep) parseCm(v)?.let { if (ratio > 0) w = formatCm(it / ratio) } }, Modifier.weight(1f))
                }
                KeepRatio(keep) { keep = it }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (pct in listOf(25, 50, 75, 100)) FilterChip(selected = false, onClick = {
                        val wc = maxCm * pct / 100.0
                        w = formatCm(wc); h = formatCm(wc * ratio)
                    }, label = { Text("$pct % del ancho") })
                }

                Text("Ajuste del texto", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge, color = c.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in WrapMode.entries) FilterChip(selected = wrap == m, onClick = { wrap = m }, label = { Text(m.label) })
                }

                Text("Posición horizontal", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge, color = c.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (a in HAlign.entries) if (!(inline && a == HAlign.CUSTOM))
                        FilterChip(selected = align == a, onClick = { align = a }, label = { Text(a.label) })
                }
                if (!inline) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CmField("Desde el margen", x, { x = it }, Modifier.weight(1f), enabled = align == HAlign.CUSTOM)
                        CmField("Bajo el párrafo", y, { y = it }, Modifier.weight(1f))
                    }
                    Text("Horizontal: desde el margen izquierdo. Vertical: desde el comienzo de su párrafo.",
                        style = MaterialTheme.typography.bodySmall, color = c.muted)
                } else Text("En línea, el objeto va con el texto como una letra más; usa otro ajuste para colocarlo con medidas exactas.",
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.muted)

                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onEditWordArt != null) OutlinedButton(onClick = onEditWordArt) { Text("Texto y estilo") }
                    TextButton(onClick = onDelete) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { Button(onClick = { result()?.let(onApply) }, enabled = result() != null) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
