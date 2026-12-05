package com.docufusion.app.ui.viewer

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.office.CellRange
import com.docufusion.core.office.CfKind
import com.docufusion.core.office.CfStyle
import com.docufusion.core.office.ChartInfo
import com.docufusion.core.office.ChartKind
import com.docufusion.core.office.XlsxBook

internal val CHART_PALETTE = listOf(0xFF4472C4, 0xFFED7D31, 0xFFA5A5A5, 0xFFFFC000, 0xFF5B9BD5, 0xFF70AD47, 0xFF264478, 0xFF9E480E).map { Color(it) }

/** Herramientas de Excel que abren un cuadro de diálogo. */
enum class ExcelTool { CHART, CONDITIONAL, FILTER, LIST, FIND, WIDTH }

@Composable
private fun RangeField(value: String, onChange: (String) -> Unit) {
    val ok = CellRange.parse(value) != null
    OutlinedTextField(value, { onChange(it.uppercase()) }, Modifier.fillMaxWidth(), label = { Text("Rango") }, singleLine = true,
        isError = !ok, supportingText = { Text(if (ok) "Las celdas a las que se aplica (p. ej. A1:D20)" else "Escribe un rango como A1:D20") })
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)

// ------------------------------------------------------------------ gráficos

/** Dibujo de un gráfico de Excel (columnas, barras, líneas, área o circular). */
@Composable
fun ChartView(chart: ChartInfo, modifier: Modifier = Modifier, showLegend: Boolean = true) {
    val ink = Color(0xFF404040)
    val grid = Color(0xFFD9D9D9)
    Column(modifier.background(Color.White, RoundedCornerShape(10.dp)).border(1.dp, grid, RoundedCornerShape(10.dp)).padding(8.dp)) {
        if (chart.title.isNotBlank()) Text(chart.title, Modifier.fillMaxWidth(), color = ink, style = MaterialTheme.typography.labelLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Canvas(Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)) {
            val series = if (chart.kind == ChartKind.PIE) chart.series.take(1) else chart.series
            val n = series.maxOfOrNull { it.values.size } ?: 0
            if (n == 0) return@Canvas
            val paint = android.graphics.Paint().apply { color = ink.toArgb(); textSize = 9.dp.toPx(); isAntiAlias = true }
            if (chart.kind == ChartKind.PIE) {
                val vals = series.first().values.map { (it ?: 0.0).coerceAtLeast(0.0) }
                val total = vals.sum().takeIf { it > 0 } ?: return@Canvas
                val d = minOf(size.width, size.height) * 0.92f
                val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                var start = -90f
                vals.forEachIndexed { i, v ->
                    val sweep = (v / total * 360).toFloat()
                    drawArc(CHART_PALETTE[i % CHART_PALETTE.size], start, sweep, true, tl, Size(d, d))
                    drawArc(Color.White, start, sweep, true, tl, Size(d, d), style = Stroke(1.5f))
                    start += sweep
                }
                return@Canvas
            }
            val all = series.flatMap { it.values.filterNotNull() }
            val maxV = maxOf(all.maxOrNull() ?: 1.0, 0.0).let { if (it == 0.0) 1.0 else it }
            val minV = minOf(all.minOrNull() ?: 0.0, 0.0)
            val left = 30.dp.toPx(); val bottom = size.height - 14.dp.toPx()
            val w = size.width - left; val h = bottom
            fun y(v: Double) = (bottom - (v - minV) / (maxV - minV) * h * 0.95).toFloat()
            // Líneas de división y valores
            for (k in 0..4) {
                val v = minV + (maxV - minV) * k / 4
                val yy = y(v)
                drawLine(grid, Offset(left, yy), Offset(size.width, yy), 1f)
                drawContext.canvas.nativeCanvas.drawText(compact(v), 0f, yy + 3.dp.toPx(), paint)
            }
            val slot = w / n
            when (chart.kind) {
                ChartKind.COLUMN -> {
                    val bw = slot * 0.7f / series.size
                    val zero = y(0.0)
                    series.forEachIndexed { si, s -> s.values.forEachIndexed { i, v ->
                        if (v != null) {
                            val yy = y(v)
                            drawRect(CHART_PALETTE[si % CHART_PALETTE.size], Offset(left + i * slot + slot * 0.15f + si * bw, minOf(yy, zero)),
                                Size(bw, kotlin.math.abs(zero - yy).coerceAtLeast(1f)))
                        }
                    } }
                }
                ChartKind.BAR -> {
                    val bh = (bottom / n) * 0.7f / series.size
                    val maxW = w * 0.95f
                    series.forEachIndexed { si, s -> s.values.forEachIndexed { i, v ->
                        if (v != null) drawRect(CHART_PALETTE[si % CHART_PALETTE.size],
                            Offset(left, i * (bottom / n) + (bottom / n) * 0.15f + si * bh), Size(((maxOf(v, 0.0) / maxV) * maxW).toFloat().coerceAtLeast(1f), bh))
                    } }
                }
                ChartKind.LINE, ChartKind.AREA -> series.forEachIndexed { si, s ->
                    val color = CHART_PALETTE[si % CHART_PALETTE.size]
                    val pts = s.values.mapIndexedNotNull { i, v -> v?.let { Offset(left + i * slot + slot / 2, y(it)) } }
                    if (pts.isEmpty()) return@forEachIndexed
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                    if (chart.kind == ChartKind.AREA) {
                        val area = Path().apply { addPath(path); lineTo(pts.last().x, y(0.0)); lineTo(pts.first().x, y(0.0)); close() }
                        drawPath(area, color.copy(alpha = 0.45f))
                    }
                    drawPath(path, color, style = Stroke(2.dp.toPx()))
                    if (chart.kind == ChartKind.LINE) pts.forEach { drawCircle(color, 3.dp.toPx(), it) }
                }
                else -> {}
            }
            // Etiquetas de categoría
            if (chart.kind != ChartKind.BAR) chart.categories.take(n).forEachIndexed { i, cat ->
                val t = if (cat.length > 8) cat.take(7) + "…" else cat
                drawContext.canvas.nativeCanvas.drawText(t, left + i * slot + 2f, size.height - 2f, paint)
            }
        }
        if (showLegend) {
            val names = if (chart.kind == ChartKind.PIE) chart.categories else chart.series.map { it.name }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                names.take(12).forEachIndexed { i, nme ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(CHART_PALETTE[i % CHART_PALETTE.size], CircleShape))
                        Text(nme.ifBlank { "Serie ${i + 1}" }, Modifier.padding(start = 3.dp), color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun compact(v: Double): String = when {
    kotlin.math.abs(v) >= 1_000_000 -> "%.1f M".format(v / 1_000_000)
    kotlin.math.abs(v) >= 1_000 -> "%.1f k".format(v / 1_000)
    v == kotlin.math.floor(v) -> v.toLong().toString()
    else -> "%.1f".format(v)
}

@Composable
private fun KindChips(kind: ChartKind, onChange: (ChartKind) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (k in ChartKind.entries) FilterChip(kind == k, { onChange(k) }, label = { Text(k.label) })
    }
}

@Composable
fun InsertChartDialog(initialRange: String, onDismiss: () -> Unit, onOk: (CellRange, ChartKind, String) -> Unit) {
    var range by remember { mutableStateOf(initialRange) }
    var kind by remember { mutableStateOf(ChartKind.COLUMN) }
    var title by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Insertar gráfico") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            RangeField(range) { range = it }
            SectionLabel("Tipo de gráfico")
            KindChips(kind) { kind = it }
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Título del gráfico") }, singleLine = true)
            Text("Como en Excel: la primera fila son los nombres de las series y la primera columna, si es texto, las categorías.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
        }
    }, confirmButton = {
        Button(onClick = { CellRange.parse(range)?.let { onOk(it, kind, title.trim()) } }, enabled = CellRange.parse(range) != null) { Text("Insertar") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
fun ChartDetailDialog(chart: ChartInfo, onDismiss: () -> Unit, onChange: (ChartKind, String) -> Unit, onDelete: () -> Unit) {
    var kind by remember(chart) { mutableStateOf(chart.kind) }
    var title by remember(chart) { mutableStateOf(chart.title) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Gráfico") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ChartView(chart.copy(kind = kind, title = title), Modifier.fillMaxWidth().height(240.dp))
            SectionLabel("Cambiar tipo de gráfico")
            KindChips(kind) { kind = it }
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Título") }, singleLine = true)
            Text("Está junto a la celda ${XlsxBook.columnName(chart.anchorCol)}${chart.anchorRow + 1}. Sus valores cambian al cambiar las celdas.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
            TextButton(onClick = onDelete) { Text("Eliminar gráfico", color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { Button(onClick = { onChange(kind, title.trim()) }) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
}

// ------------------------------------------------------------------ formato condicional

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConditionalFormatDialog(initialRange: String, onDismiss: () -> Unit, onOk: (CellRange, CfKind, String?, String?, CfStyle) -> Unit,
                            onClear: (CellRange) -> Unit) {
    var range by remember { mutableStateOf(initialRange) }
    var kind by remember { mutableStateOf(CfKind.GREATER) }
    var v1 by remember { mutableStateOf("") }
    var v2 by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(CfStyle.RED) }
    val valid = CellRange.parse(range) != null && (kind.values < 1 || v1.isNotBlank()) && (kind.values < 2 || v2.isNotBlank())
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Formato condicional") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            RangeField(range) { range = it }
            SectionLabel("Resaltar celdas")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in CfKind.entries) FilterChip(kind == k, { kind = k }, label = { Text(k.label) })
            }
            if (kind.values >= 1) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(v1, { v1 = it }, Modifier.weight(1f), label = { Text(if (kind == CfKind.CONTAINS) "Texto" else if (kind.values == 2) "Desde" else "Valor") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = if (kind == CfKind.CONTAINS) KeyboardType.Text else KeyboardType.Decimal))
                if (kind.values == 2) OutlinedTextField(v2, { v2 = it }, Modifier.weight(1f), label = { Text("Hasta") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            if (kind != CfKind.COLOR_SCALE && kind != CfKind.DATA_BAR) {
                SectionLabel("Con")
                for (st in CfStyle.entries) Row(Modifier.fillMaxWidth().clickable { style = st }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(style == st, { style = st })
                    Text("Abc", Modifier.background(Color(0xFF000000 or st.fill.toLong(16)), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                        color = Color(0xFF000000 or st.font.toLong(16)))
                    Text(st.label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            } else Text(if (kind == CfKind.COLOR_SCALE) "Rojo para los valores bajos, amarillo para los medios y verde para los altos."
                else "Una barra azul en cada celda, más larga cuanto mayor es el número.", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
            TextButton(onClick = { CellRange.parse(range)?.let(onClear) }, Modifier.padding(top = 6.dp)) { Text("Borrar las reglas de este rango") }
        }
    }, confirmButton = {
        Button(onClick = { CellRange.parse(range)?.let { onOk(it, kind, v1.ifBlank { null }, v2.ifBlank { null }, style) } }, enabled = valid) { Text("Aplicar") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

// ------------------------------------------------------------------ filtro

/** Filtro como el de Excel: se elige la columna y se marcan los valores que se quieren ver. */
@Composable
fun FilterDialog(vm: ViewerViewModel, sheet: Int, range: CellRange, initialCol: Int, onDismiss: () -> Unit) {
    var col by remember { mutableStateOf(initialCol.coerceIn(range.c1, range.c2)) }
    var headers by remember { mutableStateOf<List<String>>(emptyList()) }
    var values by remember { mutableStateOf<List<String>?>(null) }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(range) { headers = (range.c1..range.c2).map { vm.headerText(sheet, it, range.r1).ifBlank { "Columna ${XlsxBook.columnName(it)}" } } }
    LaunchedEffect(col) {
        val v = vm.distinctValues(sheet, range, col)
        val sel = vm.filterSelection(sheet)[col]
        values = v; checked = sel?.intersect(v.toSet()) ?: v.toSet()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Filtrar ${range.ref}") }, text = {
        Column {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                headers.forEachIndexed { i, h -> FilterChip(col == range.c1 + i, { col = range.c1 + i }, label = { Text(h, maxLines = 1) }) }
            }
            val vs = values
            if (vs == null) Text("Cargando…", Modifier.padding(12.dp)) else {
                Row(Modifier.fillMaxWidth().clickable { checked = if (checked.size == vs.size) emptySet() else vs.toSet() }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked.size == vs.size, { checked = if (it) vs.toSet() else emptySet() })
                    Text("(Seleccionar todo)", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(vs) { v ->
                        Row(Modifier.fillMaxWidth().clickable { checked = if (v in checked) checked - v else checked + v }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(v in checked, { checked = if (it) checked + v else checked - v })
                            Text(v.ifEmpty { "(Vacías)" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            TextButton(onClick = { vm.clearFilter(sheet); onDismiss() }) { Text("Quitar el filtro de toda la tabla") }
        }
    }, confirmButton = {
        Button(onClick = {
            val vs = values.orEmpty()
            vm.applyFilter(sheet, range, col, if (checked.size == vs.size) null else checked); onDismiss()
        }, enabled = checked.isNotEmpty()) { Text("Aceptar") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

// ------------------------------------------------------------------ lista desplegable

@Composable
fun ListValidationDialog(initialRange: String, onDismiss: () -> Unit, onOk: (CellRange, List<String>) -> Unit, onRemove: (CellRange) -> Unit) {
    var range by remember { mutableStateOf(initialRange) }
    var items by remember { mutableStateOf("Sí\nNo") }
    val list = items.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Lista desplegable") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            RangeField(range) { range = it }
            OutlinedTextField(items, { items = it }, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Opciones (una por línea)") }, minLines = 3)
            Text("En esas celdas solo se podrá elegir una de las opciones (Datos > Validación de datos de Excel).",
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
            TextButton(onClick = { CellRange.parse(range)?.let(onRemove) }) { Text("Quitar la lista de este rango") }
        }
    }, confirmButton = {
        Button(onClick = { CellRange.parse(range)?.let { onOk(it, list) } }, enabled = CellRange.parse(range) != null && list.isNotEmpty()) { Text("Aplicar") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

/** Elegir un valor de la lista desplegable de la celda. */
@Composable
fun ListPickDialog(options: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Elige un valor") }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(options) { o -> Text(o, Modifier.fillMaxWidth().clickable { onPick(o) }.padding(vertical = 12.dp, horizontal = 4.dp)) }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

// ------------------------------------------------------------------ buscar y reemplazar, ancho de columna

@Composable
fun FindReplaceDialog(vm: ViewerViewModel, sheet: Int, onDismiss: () -> Unit) {
    var find by remember { mutableStateOf("") }
    var repl by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }
    LaunchedEffect(find) { kotlinx.coroutines.delay(250); results = vm.find(sheet, find) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Buscar y reemplazar") }, text = {
        Column {
            OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), label = { Text("Buscar") }, singleLine = true)
            OutlinedTextField(repl, { repl = it }, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Reemplazar con") }, singleLine = true)
            if (find.isNotEmpty()) Text(if (results.isEmpty()) "Sin resultados" else "${results.size} ${if (results.size == 1) "celda" else "celdas"}",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)
            LazyColumn(Modifier.heightIn(max = 220.dp)) {
                items(results.take(200)) { (c, r) ->
                    Text("${XlsxBook.columnName(c)}${r + 1}", Modifier.fillMaxWidth().clickable { vm.selectCell(sheet, c, r); onDismiss() }
                        .padding(vertical = 8.dp), color = DocType.XLSX.tone())
                }
            }
        }
    }, confirmButton = {
        Button(onClick = { vm.replaceAll(sheet, find, repl); onDismiss() }, enabled = find.isNotEmpty()) { Text("Reemplazar todo") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
}

@Composable
fun ColumnWidthDialog(column: String, current: Float, onDismiss: () -> Unit, onOk: (Float) -> Unit) {
    var w by remember { mutableStateOf(current.toInt().toString()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Ancho de la columna $column") }, text = {
        Column {
            OutlinedTextField(w, { w = it }, Modifier.fillMaxWidth(), label = { Text("Ancho (caracteres)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((label, v) in listOf("Estrecha" to 6, "Normal" to 11, "Ancha" to 20, "Muy ancha" to 35)) FilterChip(false, { w = v.toString() }, label = { Text(label) })
            }
        }
    }, confirmButton = {
        Button(onClick = { w.replace(',', '.').toFloatOrNull()?.let(onOk) }, enabled = (w.replace(',', '.').toFloatOrNull() ?: 0f) in 1f..255f) { Text("Aplicar") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
