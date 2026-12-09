package com.docufusion.app.ui.viewer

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.office.ChartKind
import com.docufusion.core.office.ChartSeries
import com.docufusion.core.office.ThemePreset

/** Editar el texto de las celdas de una tabla de la diapositiva. */
@Composable
internal fun TableEditDialog(vm: ViewerViewModel, slide: Int, id: String, onDismiss: () -> Unit) {
    val cells = remember { mutableStateListOf<MutableList<String>>() }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        val t = vm.tableText(slide, id)
        cells.clear(); cells.addAll(t.split('\n').map { it.split('\t').toMutableList() }); loaded = true
    }
    var version by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar tabla") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (version >= 0 && loaded) for ((r, row) in cells.withIndex()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((c, v) in row.withIndex()) OutlinedTextField(v, { nv -> cells[r][c] = nv; version++ }, Modifier.width(130.dp).padding(bottom = 6.dp),
                            singleLine = true, label = { Text(if (r == 0) "Encabezado ${c + 1}" else "Fila $r, col. ${c + 1}") })
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { vm.setTableText(slide, id, cells.joinToString("\n") { it.joinToString("\t") }); onDismiss() }, enabled = loaded) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Insertar > Tabla: número de filas y columnas. */
@Composable
internal fun InsertTableDialog(onDismiss: () -> Unit, onOk: (Int, Int) -> Unit) {
    var rows by remember { mutableIntStateOf(4) }
    var cols by remember { mutableIntStateOf(3) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Insertar tabla") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun Stepper(label: String, v: Int, set: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    TextButton(onClick = { set((v - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("$v", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { set((v + 1).coerceAtMost(20)) }) { Text("+") }
                }
                Stepper("Filas", rows) { rows = it }
                Stepper("Columnas", cols) { cols = it }
                // Vista previa de la cuadrícula
                Column(Modifier.border(1.dp, AppTheme.colors.line)) {
                    repeat(minOf(rows, 8)) { r -> Row { repeat(minOf(cols, 8)) {
                        Box(Modifier.size(22.dp).background(if (r == 0) DocType.PPTX.tone() else if (r % 2 == 1) Color(0xFFCFD5EA) else Color(0xFFE9EBF5)).border(0.5.dp, Color.White))
                    } } }
                }
            }
        },
        confirmButton = { Button(onClick = { onOk(rows, cols) }) { Text("Insertar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Insertar > Gráfico: tipo, título y datos (una fila por categoría: "Norte; 120; 135"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InsertSlideChartDialog(onDismiss: () -> Unit, onOk: (ChartKind, String, List<String>, List<ChartSeries>) -> Unit) {
    var kind by remember { mutableStateOf(ChartKind.COLUMN) }
    var title by remember { mutableStateOf("Ventas") }
    var series by remember { mutableStateOf("2025; 2026") }
    var data by remember { mutableStateOf("Norte; 1100; 1200\nCentro; 820; 950\nSur; 700; 780") }
    fun parse(): Triple<List<String>, List<ChartSeries>, Boolean> {
        val names = series.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }
        val rows = data.lines().map { l -> l.split(';').map { it.trim() } }.filter { it.size >= 2 && it[0].isNotEmpty() }
        val cats = rows.map { it[0] }
        val n = maxOf(1, rows.maxOfOrNull { it.size - 1 } ?: 1)
        val ser = (0 until n).map { k -> ChartSeries(names.getOrNull(k) ?: "Serie ${k + 1}", rows.map { it.getOrNull(k + 1)?.replace(',', '.')?.toDoubleOrNull() }) }
        return Triple(cats, ser, cats.isNotEmpty() && ser.any { s -> s.values.any { it != null } })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Insertar gráfico") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in ChartKind.entries) FilterChip(kind == k, onClick = { kind = k }, label = { Text(k.label) })
                }
                OutlinedTextField(title, { title = it }, label = { Text("Título") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(series, { series = it }, label = { Text("Nombres de las series (separados por ;)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(data, { data = it }, label = { Text("Datos: categoría; valor; valor…") }, minLines = 4, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            val (cats, ser, ok) = parse()
            Button(onClick = { onOk(kind, title, cats, ser) }, enabled = ok) { Text("Insertar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Insertar > Encabezado y pie de página. */
@Composable
internal fun SlideFooterDialog(onDismiss: () -> Unit, onOk: (String?, Boolean, Boolean) -> Unit) {
    var footer by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var number by remember { mutableStateOf(true) }
    var date by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Encabezado y pie de página") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(date, { date = it }); Text("Fecha (hoy)") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(number, { number = it }); Text("Número de diapositiva") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(footer, { footer = it }); Text("Pie de página") }
                if (footer) OutlinedTextField(text, { text = it }, label = { Text("Texto del pie") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Se aplica a todas las diapositivas.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
            }
        },
        confirmButton = { Button(onClick = { onOk(if (footer) text else null, number, date) }) { Text("Aplicar a todas") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Diseño > Temas: cada tema con sus colores de énfasis y su letra. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeDialog(onDismiss: () -> Unit, onPick: (ThemePreset) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Temas") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (t in ThemePreset.entries) {
                    val bg = Color(0xFF000000 or t.colors[1].toLong(16))
                    val ink = Color(0xFF000000 or t.colors[0].toLong(16))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg).border(1.dp, AppTheme.colors.line, RoundedCornerShape(12.dp))
                        .semantics { contentDescription = "Tema ${t.label}" }.clickable { onPick(t) }.padding(12.dp)) {
                        Text("Aa  ${t.label}", color = ink, style = MaterialTheme.typography.titleMedium)
                        Text(t.major, color = ink.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (c in t.colors.drop(4)) Box(Modifier.size(width = 34.dp, height = 12.dp).background(Color(0xFF000000 or c.toLong(16))))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/** Insertar > Formas: galería con el dibujo de cada forma. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShapeGalleryDialog(onDismiss: () -> Unit, onPick: (com.docufusion.core.office.ShapeKind) -> Unit) {
    val tone = DocType.PPTX.tone()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Formas") },
        text = {
            FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in com.docufusion.core.office.ShapeKind.entries) {
                    Column(Modifier.width(72.dp).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = k.label }.clickable { onPick(k) }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        androidx.compose.foundation.Canvas(Modifier.size(width = 56.dp, height = 40.dp)) {
                            val look = com.docufusion.core.office.ShapeLook(geom = k.prst)
                            val h = if (k == com.docufusion.core.office.ShapeKind.LINE) 0f else size.height
                            for (ops in com.docufusion.core.office.Geometry.path(look, size.width, h)) {
                                val path = androidx.compose.ui.graphics.Path()
                                for (op in ops) when (op) {
                                    is com.docufusion.core.office.PathOp.Move -> path.moveTo(op.x, op.y + (size.height - h) / 2)
                                    is com.docufusion.core.office.PathOp.Line -> path.lineTo(op.x, op.y + (size.height - h) / 2)
                                    is com.docufusion.core.office.PathOp.Cubic -> path.cubicTo(op.x1, op.y1, op.x2, op.y2, op.x, op.y)
                                    is com.docufusion.core.office.PathOp.Quad -> path.quadraticTo(op.x1, op.y1, op.x, op.y)
                                    com.docufusion.core.office.PathOp.Close -> path.close()
                                }
                                if (k != com.docufusion.core.office.ShapeKind.LINE) drawPath(path, tone)
                                drawPath(path, Color(0xFF1F3864), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
                            }
                        }
                        Text(k.label, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/** Galería de estilos de ArteLetra: se elige un estilo y el texto se escribe después directamente en la diapositiva. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordArtGalleryDialog(current: com.docufusion.core.office.WordArtStyle? = null, onDismiss: () -> Unit,
                                  onPick: (com.docufusion.core.office.WordArtStyle) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (current == null) "ArteLetra" else "Estilo de ArteLetra") },
        text = {
            FlowRow(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (st in com.docufusion.core.office.WordArtStyle.entries) {
                    Box(Modifier.size(72.dp, 52.dp).background(Color.White, RoundedCornerShape(8.dp))
                        .border(if (st == current) 2.dp else 1.dp, if (st == current) Color(0xFF1A73E8) else Color(0xFFDADCE0), RoundedCornerShape(8.dp))
                        .clickable { onPick(st) }.semantics { contentDescription = st.label }, contentAlignment = Alignment.Center) {
                        com.docufusion.app.ui.common.WordArtText("Abc", 22.sp, st)
                    }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

/** Notas del orador escritas directamente bajo la diapositiva (se guardan como el resto del texto, al terminar). */
@Composable
internal fun NotesField(vm: ViewerViewModel, slide: Int, notes: String, focus: Boolean) {
    val editing = vm.inline?.let { it.slide == slide && it.shapeId == ViewerViewModel.NOTES } == true
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    val shown = if (editing) vm.inlineText else androidx.compose.ui.text.input.TextFieldValue(notes)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(Color(0xFFF8F9FA), RoundedCornerShape(6.dp))
        .border(if (editing) 1.5.dp else 1.dp, if (editing) Color(0xFF1A73E8) else Color(0xFFDADCE0), RoundedCornerShape(6.dp)).padding(8.dp)) {
        Text("Notas", style = MaterialTheme.typography.labelSmall, color = Color(0xFF5F6368))
        androidx.compose.foundation.text.BasicTextField(shown, { if (editing) vm.inlineText = it },
            Modifier.fillMaxWidth().heightIn(min = 22.dp).focusRequester(fr).onFocusChanged { f ->
                if (f.isFocused && !editing) vm.startInline(slide, ViewerViewModel.NOTES, notes)
            },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = Color(0xFF202124)),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFF1A73E8)),
            decorationBox = { inner -> Box { if (shown.text.isEmpty()) Text("Toca para añadir notas", fontSize = 14.sp, color = Color(0xFF9AA0A6)); inner() } })
    }
    if (focus || editing) LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}
