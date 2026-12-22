package com.docufusion.app.ui.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.office.*
import java.text.DecimalFormat

/** Herramientas avanzadas de Calcula. Todas trabajan con la selección o, si no la hay, con la tabla de la celda activa. */
enum class ProTool(val label: String, val hint: String, val icon: ImageVector) {
    PIVOT("Tabla dinámica", "Resume tus datos en segundos", Icons.Filled.PivotTableChart),
    SUBTOTAL("Subtotales", "Un total por cada grupo", Icons.Filled.Summarize),
    STATS("Estadística", "Promedio, mediana, desviación…", Icons.Filled.QueryStats),
    GOAL("Buscar objetivo", "Qué dato da el resultado que quieres", Icons.Filled.TrackChanges),
    SPARK("Minigráficos", "Un gráfico dentro de cada celda", Icons.Filled.ShowChart),
    TABLE("Dar formato como tabla", "Colores, filtro y totales", Icons.Filled.TableView),
    SORT("Ordenar por varias columnas", "Hasta tres criterios", Icons.Filled.Sort),
    VALIDATION("Validar datos", "Solo admite valores correctos", Icons.Filled.Rule),
    TEXT("Limpiar texto", "Mayúsculas, espacios, acentos…", Icons.Filled.TextFormat),
    PASTE("Pegado especial", "Valores, formatos o trasponer", Icons.Filled.ContentPasteGo),
    ERRORS("Comprobar errores", "Encuentra y explica los errores", Icons.Filled.ErrorOutline),
    NAMES("Nombres", "Usa Ventas en vez de B2:B50", Icons.Filled.Label),
    NOTE("Nota", "Un comentario en la celda", Icons.Filled.StickyNote2),
    NUMBER_FORMAT("Formato propio", "kg, m², teléfonos, miles…", Icons.Filled.Pin),
}

private fun nice(v: Double): String = DecimalFormat("#,##0.####", OfficeLocale.symbols()).format(v)

/** Barra de estado como la de Excel: cuenta, suma, promedio… de lo seleccionado. */
@Composable
internal fun SelectionStats(vm: ViewerViewModel, sheet: Int, range: CellRange) {
    val st by produceState<RangeStats?>(null, sheet, range, vm.version) { value = vm.readBook { it.stats(sheet, range) } }
    val s = st ?: return
    if (s.count < 2) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val parts = if (s.numbers > 0) listOf("Suma" to nice(s.sum), "Promedio" to nice(s.average), "Cuenta" to "${s.count}", "Mín." to nice(s.min), "Máx." to nice(s.max)) else listOf("Cuenta" to "${s.count}")
        for ((l, v) in parts) Text("$l: $v", style = MaterialTheme.typography.labelLarge, color = if (l == "Suma") DocType.XLSX.tone() else AppTheme.colors.ink)
    }
}

/** Minigráfico dentro de una celda. */
@Composable
internal fun SparkView(s: Spark, modifier: Modifier) {
    val color = Color(0xFF000000 or s.colorHex.toLong(16)); val red = Color(0xFFD00000)
    Canvas(modifier) {
        val v = s.values; val nums = v.filterNotNull(); if (nums.isEmpty()) return@Canvas
        val hi = if (s.kind == SparkKind.LINE) nums.max() else maxOf(nums.max(), 0.0); val lo = if (s.kind == SparkKind.LINE) nums.min() else minOf(nums.min(), 0.0)
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(x: Double) = if (hi == lo) size.height / 2 else (size.height * (1 - (x - lo) / span)).toFloat()
        val slot = size.width / v.size
        when (s.kind) {
            SparkKind.LINE -> {
                val step = if (v.size > 1) size.width / (v.size - 1) else 0f
                val p = Path(); var open = false
                v.forEachIndexed { i, x -> if (x == null) open = false else { if (open) p.lineTo(i * step, y(x)) else p.moveTo(i * step, y(x)); open = true } }
                drawPath(p, color, style = Stroke(1.6.dp.toPx()))
                if (hi > lo) for ((x, c) in listOf(hi to Color(0xFF00B050), lo to red)) drawCircle(c, 2.2.dp.toPx(), Offset(v.indexOf(x) * step, y(x)))
            }
            SparkKind.COLUMN -> v.forEachIndexed { i, x -> if (x != null) { val a = y(x); val b = y(0.0)
                drawRect(if (x < 0) red else color, Offset(i * slot + slot * 0.12f, minOf(a, b)), Size(slot * 0.76f, kotlin.math.abs(a - b).coerceAtLeast(1f))) } }
            SparkKind.WIN_LOSS -> v.forEachIndexed { i, x -> if (x != null && x != 0.0) drawRect(if (x < 0) red else color,
                Offset(i * slot + slot * 0.12f, if (x > 0) 0f else size.height / 2), Size(slot * 0.76f, size.height / 2)) }
        }
    }
}

@Composable
private fun ProDialog(title: String, ok: String, enabled: Boolean, onDismiss: () -> Unit, onOk: () -> Unit, extra: @Composable () -> Unit = {}, body: @Composable () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { body() } },
        confirmButton = { Button(onClick = onOk, enabled = enabled) { Text(ok) } },
        dismissButton = { Row { extra(); TextButton(onClick = onDismiss) { Text("Cancelar") } } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<Pair<T, String>>, selected: (T) -> Boolean, onPick: (T) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((v, l) in options) FilterChip(selected(v), { onPick(v) }, label = { Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis) })
    }

@Composable
private fun Check(text: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, set); Text(text) }

@Composable
private fun Help(t: String) = Text(t, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)

@Composable
internal fun ExcelProHost(vm: ViewerViewModel) {
    val tool = vm.proTool ?: return
    val sheet = vm.sheetIndex
    val close = { vm.proTool = null }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(tool) { focus.clearFocus() }     // sin teclado, para que se vea el resultado
    // Rango de trabajo y títulos de sus columnas
    val base by produceState<CellRange?>(null, tool) { value = vm.selRange?.takeIf { it.rows > 1 || it.cols > 1 } ?: vm.region(sheet) }
    val r0 = base ?: return
    val single = vm.selRange ?: CellRange(vm.selCol, vm.selRow, vm.selCol, vm.selRow)
    when (tool) {
        ProTool.PIVOT -> PivotDialog(vm, sheet, r0, close)
        ProTool.SUBTOTAL -> SubtotalDialog(vm, sheet, r0, close)
        ProTool.SORT -> SortDialog(vm, sheet, r0, close)
        ProTool.TABLE -> TableDialog(vm, sheet, r0, close)
        ProTool.STATS -> {
            var range by remember { mutableStateOf(r0.ref) }
            ProDialog("Estadística", "Calcular", CellRange.parse(range) != null, close, { CellRange.parse(range)?.let { r -> close(); vm.proEdit(sheet, true) { it.describe(sheet, r); "Listo: está en una hoja nueva" } } }) {
                RangeField(range) { range = it }
                Help("Crea una hoja con la suma, el promedio, la mediana, la moda, la desviación, los cuartiles y más de cada columna de números.")
            }
        }
        ProTool.GOAL -> GoalDialog(vm, sheet, close)
        ProTool.SPARK -> {
            var range by remember { mutableStateOf(r0.ref) }
            var kind by remember { mutableStateOf(SparkKind.LINE) }
            // Por defecto: las columnas de números, sin títulos, y el dibujo a la derecha
            LaunchedEffect(Unit) { if (vm.selRange == null) vm.readBook { b ->
                val top = r0.r1 + if (b.hasHeader(sheet, r0)) 1 else 0
                val first = (r0.c1..r0.c2).firstOrNull { c -> b.stats(sheet, CellRange(c, top, c, r0.r2)).numbers > 0 } ?: r0.c1
                CellRange(first, top, r0.c2, r0.r2).ref }?.let { range = it } }
            val r = CellRange.parse(range)
            ProDialog("Minigráficos", "Insertar", r != null, close, { r?.let { x -> close(); vm.proEdit(sheet) { it.addSparklines(sheet, x, x.c2 + 1, kind); "Minigráficos en la columna ${XlsxBook.columnName(x.c2 + 1)}" } } },
                extra = { TextButton(onClick = { r?.let { x -> close(); vm.proEdit(sheet) { it.clearSparklines(sheet, CellRange(x.c1, x.r1, x.c2 + 1, x.r2)); null } } }) { Text("Quitar") } }) {
                RangeField(range) { range = it }
                SectionLabel("Tipo"); Chips(SparkKind.entries.map { it to it.label }, { it == kind }) { kind = it }
                r?.let { Help("Un gráfico pequeño por cada fila, en la columna ${XlsxBook.columnName(it.c2 + 1)}. Cambia solo cuando cambian los números.") }
            }
        }
        ProTool.VALIDATION -> ValidationDialog(vm, sheet, single, close)
        ProTool.TEXT -> {
            ProDialog("Limpiar texto de ${single.ref}", "Cerrar", true, close, close) {
                for (f in TextFix.entries) Row(Modifier.fillMaxWidth().clickable { close(); vm.proEdit(sheet) { b -> val n = b.fixTexts(sheet, single, f); if (n == 0) "No había nada que cambiar en ${single.ref}" else "$n ${if (n == 1) "celda cambiada" else "celdas cambiadas"}" } }.padding(vertical = 12.dp)) { Text(f.label) }
                if (single.rows == 1 && single.cols == 1) Help("Solo cambiará la celda activa. Para más, toca la letra de una columna o mantén pulsada otra celda para seleccionar varias.")
            }
        }
        ProTool.PASTE -> {
            val clip = CalcClipboard.clip
            ProDialog("Pegado especial en ${XlsxBook.columnName(vm.selCol)}${vm.selRow + 1}", "Cerrar", true, close, close) {
                if (clip == null) Text("Primero copia unas celdas con Copiar.")
                else for (m in PasteMode.entries) Row(Modifier.fillMaxWidth().clickable { close(); val c = vm.selCol; val r = vm.selRow; vm.proEdit(sheet) { it.paste(sheet, c, r, clip, m); null } }.padding(vertical = 12.dp)) { Text(m.label) }
            }
        }
        ProTool.ERRORS -> {
            val list by produceState<List<Triple<Int, Int, String>>?>(null, sheet, vm.version) { value = vm.readBook { it.formulaErrors(sheet) } }
            AlertDialog(onDismissRequest = close, title = { Text("Comprobar errores") }, text = {
                val l = list
                if (l == null) Text("Revisando…") else if (l.isEmpty()) Text("Todo bien: ninguna fórmula de esta hoja da error.")
                else LazyColumn(Modifier.heightIn(max = 380.dp)) { items(l) { (c, r, code) ->
                    Column(Modifier.fillMaxWidth().clickable { close(); vm.selectCell(sheet, c, r) }.padding(vertical = 8.dp)) {
                        Text("${XlsxBook.columnName(c)}${r + 1}   $code", color = Color(0xFFD32F2F), style = MaterialTheme.typography.titleSmall)
                        Text(explainError(code), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                    } } }
            }, confirmButton = { TextButton(onClick = close) { Text("Cerrar") } })
        }
        ProTool.NAMES -> NamesDialog(vm, sheet, single, close)
        ProTool.NOTE -> {
            val at = vm.selCol to vm.selRow
            var text by remember { mutableStateOf("") }; var had by remember { mutableStateOf(false) }
            LaunchedEffect(at) { vm.readBook { it.readSheet(sheet).notes[at] }?.let { text = it; had = true } }
            ProDialog("Nota en ${XlsxBook.columnName(at.first)}${at.second + 1}", "Guardar", text.isNotBlank(), close, { close(); vm.proEdit(sheet) { it.setNote(sheet, at.first, at.second, text); null } },
                extra = { if (had) TextButton(onClick = { close(); vm.proEdit(sheet) { it.setNote(sheet, at.first, at.second, ""); null } }) { Text("Eliminar") } }) {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Escribe la nota") }, minLines = 3)
                Help("La celda queda con una esquina roja. También se ve en Excel.")
            }
        }
        ProTool.NUMBER_FORMAT -> {
            var code by remember { mutableStateOf(vm.look.formatCode ?: "#,##0.00") }
            val presets = listOf("#,##0.00" to "Miles y decimales", "\"$\"#,##0.00;[Red]-\"$\"#,##0.00" to "Dinero, negativo en rojo", "#,##0.0 \"kg\"" to "Kilos", "#,##0 \"piezas\"" to "Piezas",
                "0.0,\" mil\"" to "En miles", "00000" to "Con ceros delante", "000 000 0000" to "Teléfono", "dd/mm/yyyy" to "Fecha", "d mmm yyyy" to "Fecha corta", "dddd d \"de\" mmmm" to "Día de la semana", "[h]:mm" to "Horas acumuladas", "hh:mm AM/PM" to "Hora con a. m. y p. m.")
            ProDialog("Formato propio", "Aplicar", code.isNotBlank(), close, { close(); vm.format(sheet, CellFormat(customFormat = code.trim())) }) {
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Código de formato") }, singleLine = true)
                SectionLabel("Ejemplos"); Chips(presets, { it == code }) { code = it }
                Help("El valor no cambia, solo cómo se ve. 0 es una cifra obligatoria, # una opcional y el texto va entre comillas.")
            }
        }
    }
}

@Composable
private fun headers(vm: ViewerViewModel, sheet: Int, r: CellRange): List<Pair<Int, String>> {
    val h by produceState(emptyList<Pair<Int, String>>(), sheet, r) { value = (r.c1..r.c2).map { c -> c to vm.headerText(sheet, c, r.r1).ifBlank { "Columna ${XlsxBook.columnName(c)}" } } }
    return h
}

/** Primera columna de números del rango (la más útil para sumar). */
@Composable
private fun numericColumns(vm: ViewerViewModel, sheet: Int, r: CellRange): List<Int>? {
    val n by produceState<List<Int>?>(null, sheet, r) { value = vm.readBook { b -> (r.c1..r.c2).filter { c -> b.stats(sheet, CellRange(c, r.r1 + 1, c, maxOf(r.r2, r.r1 + 1))).let { it.numbers > 0 && it.numbers * 2 >= it.count } && !b.isDateCell(sheet, c, r.r1 + 1) } } ?: emptyList() }
    return n
}

@Composable
private fun PivotDialog(vm: ViewerViewModel, sheet: Int, r0: CellRange, close: () -> Unit) {
    var range by remember { mutableStateOf(r0.ref) }
    val r = CellRange.parse(range) ?: r0
    val heads = headers(vm, sheet, r); val nums = numericColumns(vm, sheet, r)
    var row by remember { mutableStateOf<Int?>(null) }; var col by remember { mutableStateOf<Int?>(null) }; var value by remember { mutableStateOf<Int?>(null) }
    var fn by remember { mutableStateOf(PivotFn.SUM) }; var percent by remember { mutableStateOf(false) }
    LaunchedEffect(nums, r) { if (nums != null) { value = nums.lastOrNull() ?: r.c2; row = (r.c1..r.c2).firstOrNull { it !in nums && it != value } ?: r.c1; col = null; if (nums.isEmpty()) fn = PivotFn.COUNT } }
    val ok = row != null && value != null && CellRange.parse(range) != null && r.rows > 1
    ProDialog("Tabla dinámica", "Crear", ok, close, {
        val a = row!!; val v = value!!; val c = col?.takeIf { it != a }
        close(); vm.proEdit(sheet, true) { b -> val p = b.pivot(sheet, r, a, c, v, fn, percent)
            "Tabla dinámica creada" + if (p.skipped > 0) ". ${p.skipped} filas no tienen ${heads.firstOrNull { it.first == a }?.second ?: "categoría"} y no se cuentan" else "" }
    }) {
        RangeField(range) { range = it }
        SectionLabel("Una fila por cada…"); Chips(heads, { it == row }) { row = it }
        SectionLabel("Calcular"); Chips(PivotFn.entries.map { it to it.label }, { it == fn }) { fn = it }
        SectionLabel("de la columna"); Chips(heads, { it == value }) { value = it }
        SectionLabel("Una columna por cada… (opcional)"); Chips(listOf<Pair<Int?, String>>(null to "Ninguna") + heads.filter { it.first != row }, { it == col }) { col = it }
        if (fn == PivotFn.SUM || fn == PivotFn.COUNT) Check("Añadir % del total", percent) { percent = it }
        Help("Se crea en una hoja nueva, con fórmulas: si cambias un número, el resumen se actualiza solo. Si añades filas o categorías nuevas, vuelve a crearla.")
    }
}

@Composable
private fun SubtotalDialog(vm: ViewerViewModel, sheet: Int, r0: CellRange, close: () -> Unit) {
    var range by remember { mutableStateOf(r0.ref) }
    val r = CellRange.parse(range) ?: r0
    val heads = headers(vm, sheet, r); val nums = numericColumns(vm, sheet, r)
    var by by remember { mutableStateOf<Int?>(null) }; var vals by remember { mutableStateOf<Set<Int>>(emptySet()) }; var fn by remember { mutableStateOf(PivotFn.SUM) }
    LaunchedEffect(nums, r) { if (nums != null) { vals = nums.toSet(); by = (r.c1..r.c2).firstOrNull { it !in nums } ?: r.c1 } }
    ProDialog("Subtotales", "Añadir", by != null && vals.isNotEmpty() && CellRange.parse(range) != null, close, {
        val b0 = by!!; val v = vals.sorted(); close(); vm.proEdit(sheet) { val n = it.subtotals(sheet, r, b0, v, fn); "$n grupos con su total" }
    }) {
        RangeField(range) { range = it }
        SectionLabel("Un total cada vez que cambie…"); Chips(heads, { it == by }) { by = it }
        SectionLabel("Calcular"); Chips(PivotFn.entries.map { it to it.label }, { it == fn }) { fn = it }
        SectionLabel("en las columnas"); Chips(heads.filter { it.first != by }, { it in vals }) { vals = if (it in vals) vals - it else vals + it }
        Help("La tabla se ordena por el grupo y se añaden las filas de total. Si no te convence, toca Deshacer.")
    }
}

@Composable
private fun SortDialog(vm: ViewerViewModel, sheet: Int, r0: CellRange, close: () -> Unit) {
    var range by remember { mutableStateOf(r0.ref) }
    val r = CellRange.parse(range) ?: r0
    var header by remember { mutableStateOf(true) }
    LaunchedEffect(r) { vm.readBook { it.hasHeader(sheet, r) }?.let { header = it } }
    val named = headers(vm, sheet, r)
    val heads = if (header) named else named.map { it.first to "Columna ${XlsxBook.columnName(it.first)}" }
    var keys by remember { mutableStateOf(listOf(vm.selCol.coerceIn(r0.c1, r0.c2) to true)) }
    ProDialog("Ordenar", "Ordenar", CellRange.parse(range) != null && keys.isNotEmpty(), close, { val k = keys; val h = header; close(); vm.proEdit(sheet) { it.sortRange(sheet, r, h, k); null } }) {
        RangeField(range) { range = it }
        Check("La primera fila tiene títulos", header) { header = it }
        keys.forEachIndexed { i, (c, asc) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { SectionLabel(if (i == 0) "Ordenar por" else "Después por") }
                if (keys.size > 1) IconButton(onClick = { keys = keys.filterIndexed { k, _ -> k != i } }) { Icon(Icons.Filled.Close, "Quitar criterio") }
            }
            Chips(heads, { it == c }) { n -> keys = keys.mapIndexed { k, v -> if (k == i) n to v.second else v } }
            Chips(listOf(true to "Menor a mayor (A → Z)", false to "Mayor a menor (Z → A)"), { it == asc }) { n -> keys = keys.mapIndexed { k, v -> if (k == i) v.first to n else v } }
        }
        if (keys.size < 3 && r.cols > keys.size) TextButton(onClick = { keys = keys + ((r.c1..r.c2).first { c -> keys.none { it.first == c } } to true) }) { Text("Añadir otro criterio") }
    }
}

@Composable
private fun TableDialog(vm: ViewerViewModel, sheet: Int, r0: CellRange, close: () -> Unit) {
    var range by remember { mutableStateOf(r0.ref) }; var style by remember { mutableStateOf(TableStyle.GREEN) }
    var header by remember { mutableStateOf(true) }; var total by remember { mutableStateOf(false) }; var filter by remember { mutableStateOf(true) }
    val r = CellRange.parse(range)
    ProDialog("Dar formato como tabla", "Aplicar", r != null, close, { val s = style; val h = header; val t = total; val f = filter; close(); vm.proEdit(sheet) { it.formatAsTable(sheet, r!!, s, h, t, f); null } }) {
        RangeField(range) { range = it }
        SectionLabel("Estilo")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in TableStyle.entries) Column(Modifier.clickable { style = s }, horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.padding(2.dp).size(64.dp, 44.dp)) {
                    val h = size.height / 5
                    for (i in 0 until 5) drawRect(if (i == 0) Color(0xFF000000 or s.header.toLong(16)) else if (i % 2 == 1) Color(0xFF000000 or s.band.toLong(16)) else Color.White, Offset(0f, i * h), Size(size.width, h))
                    drawRect(if (style == s) Color(0xFF1A73E8) else Color(0xFFBDBDBD), style = Stroke(if (style == s) 3.dp.toPx() else 1f))
                }
                Text(s.label, style = MaterialTheme.typography.labelSmall)
            }
        }
        Check("La primera fila tiene títulos", header) { header = it }
        Check("Añadir fila de totales", total) { total = it }
        Check("Poner filtro en los títulos", filter) { filter = it }
    }
}
@Composable
private fun GoalDialog(vm: ViewerViewModel, sheet: Int, close: () -> Unit) {
    var target by remember { mutableStateOf("${XlsxBook.columnName(vm.selCol)}${vm.selRow + 1}") }
    var goal by remember { mutableStateOf("") }; var change by remember { mutableStateOf("") }
    val t = CellRange.parse(target); val c = CellRange.parse(change); val g = OfficeLocale.parse(goal)
    ProDialog("Buscar objetivo", "Buscar", t != null && c != null && g != null, close, {
        close(); vm.proEdit(sheet) { b ->
            val x = b.goalSeek(sheet, t!!.c1, t.r1, g!!, c!!.c1, c.r1) ?: return@proEdit "No se encontró ningún valor de ${change.uppercase()} que dé ese resultado"
            b.setCell(sheet, c.c1, c.r1, b.trimNumber(x)); "${change.uppercase()} tiene que valer ${b.trimNumber(x)}"
        }
    }) {
        OutlinedTextField(target, { target = it.uppercase() }, Modifier.fillMaxWidth(), label = { Text("Celda con la fórmula") }, singleLine = true)
        OutlinedTextField(goal, { goal = it }, Modifier.fillMaxWidth(), label = { Text("Quiero que dé") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
        OutlinedTextField(change, { change = it.uppercase() }, Modifier.fillMaxWidth(), label = { Text("Cambiando la celda") }, singleLine = true)
        Help("Ejemplo: ¿a qué precio (B1) tengo que vender para ganar 5000 (B4)? Escribe B4, 5000 y B1.")
    }
}

@Composable
private fun ValidationDialog(vm: ViewerViewModel, sheet: Int, r0: CellRange, close: () -> Unit) {
    var range by remember { mutableStateOf(r0.ref) }; var kind by remember { mutableStateOf(ValidationKind.WHOLE) }; var op by remember { mutableStateOf(ValidationOp.BETWEEN) }
    var a by remember { mutableStateOf("1") }; var b by remember { mutableStateOf("100") }; var msg by remember { mutableStateOf("") }
    val r = CellRange.parse(range)
    ProDialog("Validar datos", "Aplicar", r != null && a.isNotBlank() && (op.values < 2 || b.isNotBlank()), close,
        { val k = kind; val o = op; close(); vm.proEdit(sheet) { it.setValidation(sheet, r!!, k, o, a, b, msg); "Ahora ${r.ref} solo admite valores válidos" } },
        extra = { TextButton(onClick = { r?.let { x -> close(); vm.removeValidation(sheet, x) } }) { Text("Quitar") } }) {
        RangeField(range) { range = it }
        SectionLabel("Solo se puede escribir"); Chips(ValidationKind.entries.map { it to it.label }, { it == kind }) { k -> if ((k == ValidationKind.DATE) != (kind == ValidationKind.DATE)) { if (k == ValidationKind.DATE) { a = "01/01/2026"; b = "31/12/2026" } else { a = "1"; b = "100" } }; kind = k }
        Chips(ValidationOp.entries.map { it to it.label }, { it == op }) { op = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(a, { a = it }, Modifier.weight(1f), singleLine = true, label = { Text(if (op.values == 2) "Desde" else "Valor") })
            if (op.values == 2) OutlinedTextField(b, { b = it }, Modifier.weight(1f), singleLine = true, label = { Text("Hasta") })
        }
        OutlinedTextField(msg, { msg = it }, Modifier.fillMaxWidth(), label = { Text("Aviso si no es válido (opcional)") })
        Help(validationText(kind, op, a, b))
    }
}

@Composable
private fun NamesDialog(vm: ViewerViewModel, sheet: Int, r0: CellRange, close: () -> Unit) {
    var name by remember { mutableStateOf("") }; var range by remember { mutableStateOf(r0.ref) }
    val list by produceState(emptyList<Pair<String, String>>(), vm.version) { value = vm.readBook { it.names() } ?: emptyList() }
    val r = CellRange.parse(range); val n = name.trim().replace(' ', '_')
    ProDialog("Nombres", "Crear nombre", r != null && validName(n), close, { vm.proEdit(sheet, true) { it.setName(n, sheet, r!!); "Ya puedes escribir =SUMA($n)" }; close() }) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Nombre (p. ej. Ventas)") }, singleLine = true, isError = name.isNotBlank() && !validName(n))
        RangeField(range) { range = it }
        if (list.isNotEmpty()) SectionLabel("Nombres del libro")
        for ((nm, ref) in list) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) { Text(nm); Text(ref.replace("$", ""), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted) }
            IconButton(onClick = { vm.proEdit(sheet, true) { it.deleteName(nm); null } }) { Icon(Icons.Filled.Delete, "Eliminar $nm") }
        }
    }
}
