package com.docufusion.app.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.docufusion.app.ui.theme.AppTheme

/** Colores de la paleta de Office (letra, relleno, formas). */
internal val OFFICE_COLORS = listOf(
    "000000" to "Negro", "FFFFFF" to "Blanco", "44546A" to "Azul grisáceo", "4472C4" to "Azul", "ED7D31" to "Naranja",
    "A5A5A5" to "Gris", "FFC000" to "Oro", "5B9BD5" to "Azul claro", "70AD47" to "Verde", "C00000" to "Rojo oscuro",
    "FF0000" to "Rojo", "FFFF00" to "Amarillo", "92D050" to "Verde claro", "00B050" to "Verde intenso", "00B0F0" to "Celeste",
    "0070C0" to "Azul intenso", "002060" to "Azul marino", "7030A0" to "Morado", "FFF2CC" to "Amarillo claro", "E2EFDA" to "Verde pálido",
    "DDEBF7" to "Azul pálido", "FCE4D6" to "Naranja pálido", "D9D9D9" to "Gris claro", "F2F2F2" to "Gris muy claro",
)

internal val FONT_SIZES = listOf(8f, 9f, 10f, 11f, 12f, 14f, 16f, 18f, 20f, 24f, 28f, 32f, 36f, 40f, 44f, 48f, 54f, 60f, 72f)

/** Paleta de colores; [automatic] añade una opción para quitar el color ("Automático", "Sin relleno"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPickerDialog(title: String, automatic: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (automatic != null) TextButton(onClick = { onPick("") }) { Text(automatic) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((hexColor, name) in OFFICE_COLORS) {
                        Box(Modifier.size(36.dp).background(Color(0xFF000000 or hexColor.toLong(16)), CircleShape)
                            .border(1.dp, AppTheme.colors.line, CircleShape)
                            .semantics { contentDescription = name }
                            .clickable { onPick(hexColor) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/** Un valor de texto (nombre de hoja, alto de fila…). */
@Composable
internal fun ValueDialog(title: String, label: String, initial: String, number: Boolean = false, help: String? = null,
                         onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(v, { v = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default)
                help?.let { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted) }
            }
        },
        confirmButton = { Button(onClick = { onOk(v) }, enabled = v.isNotBlank()) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Insertar > Vínculo: dirección web, correo o teléfono y el texto que se ve. */
@Composable
internal fun HyperlinkDialog(currentUrl: String?, onDismiss: () -> Unit, onRemove: (() -> Unit)?, onOk: (String, String) -> Unit) {
    var url by remember { mutableStateOf(currentUrl ?: "") }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vínculo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text("Dirección (web, correo o teléfono)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(text, { text = it }, label = { Text("Texto que se muestra (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onOk(url.trim(), text) }, enabled = url.isNotBlank()) { Text("Insertar") } },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Quitar vínculo") }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}

/** Datos > Texto en columnas: elegir el separador. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TextToColumnsDialog(onDismiss: () -> Unit, onOk: (String) -> Unit) {
    val options = listOf("," to "Coma", ";" to "Punto y coma", " " to "Espacio", "\t" to "Tabulación", "-" to "Guion", "/" to "Barra")
    var sel by remember { mutableStateOf(",") }
    var other by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Texto en columnas") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Separa el texto de la columna seleccionada en varias columnas, a la derecha.", color = AppTheme.colors.muted,
                    style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((d, name) in options) FilterChip(sel == d && other.isEmpty(), onClick = { sel = d; other = "" }, label = { Text(name) })
                }
                OutlinedTextField(other, { other = it.take(3) }, label = { Text("Otro separador") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onOk(other.ifEmpty { sel }) }) { Text("Separar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Datos > Quitar duplicados. */
@Composable
internal fun RemoveDuplicatesDialog(rangeRef: String, onDismiss: () -> Unit, onOk: (Boolean) -> Unit) {
    var header by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quitar duplicados") },
        text = {
            Column {
                Text("Se quitarán las filas repetidas de $rangeRef (comparando todas sus columnas). Se queda la primera de cada grupo.",
                    style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(header, { header = it }); Text("Mis datos tienen encabezados") }
            }
        },
        confirmButton = { Button(onClick = { onOk(header) }) { Text("Quitar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
