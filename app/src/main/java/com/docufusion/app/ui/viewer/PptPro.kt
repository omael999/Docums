package com.docufusion.app.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.office.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Herramientas avanzadas de Presenta. */
enum class PptTool(val label: String, val hint: String, val icon: ImageVector) {
    DIAGRAM("Diagrama", "Proceso, ciclo, organigrama…", Icons.Filled.AccountTree),
    DRAW("Dibujar", "Con el dedo, sobre la diapositiva", Icons.Filled.Draw),
    SORTER("Ordenar diapositivas", "Todas a la vez, en miniatura", Icons.Filled.GridView),
    FROM_TEXT("Diapositivas desde texto", "Pega tu texto y se reparte solo", Icons.Filled.PostAdd),
    OUTLINE("Esquema", "Todo el texto, para copiarlo", Icons.Filled.Subject),
    FIND("Buscar y reemplazar", "En toda la presentación", Icons.Filled.FindReplace),
    STYLE("Efectos y línea", "Sombra, transparencia, degradado", Icons.Filled.AutoFixHigh),
    ROTATE("Girar", "A cualquier ángulo", Icons.Filled.ScreenRotation),
    CROP("Recortar", "La imagen seleccionada", Icons.Filled.Crop),
    TEXT_LAYOUT("Interlineado y columnas", "Del texto seleccionado", Icons.Filled.FormatLineSpacing),
}

private fun col(hex: String) = Color(0xFF000000 or hex.toLong(16))

@Composable
private fun Btn(icon: ImageVector, label: String, tone: Color = DocType.PPTX.tone(), onClick: () -> Unit) =
    Column(Modifier.width(80.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = tone)
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.ink, maxLines = 2, textAlign = TextAlign.Center)
    }

/** Barra de la selección múltiple. */
@Composable
internal fun MultiSelectBar(vm: ViewerViewModel, slide: Int) {
    val ids = vm.multi; val n = ids.size
    Column {
        Text(if (n == 0) "Toca los objetos que quieras seleccionar" else "$n ${if (n == 1) "objeto seleccionado" else "objetos seleccionados"}", Modifier.padding(start = 14.dp, top = 4.dp),
            style = MaterialTheme.typography.labelLarge, color = Color(0xFFE91E63))
        fun run(min: Int, block: (PptxDeck) -> Unit) { if (n < min) vm.message = "Selecciona al menos $min objetos" else vm.deckEdit { block(it); null } }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
            Btn(Icons.Filled.Check, "Listo") { vm.toggleMulti() }
            for ((k, ic) in listOf(AlignKind.LEFT to Icons.Filled.AlignHorizontalLeft, AlignKind.CENTER to Icons.Filled.AlignHorizontalCenter, AlignKind.RIGHT to Icons.Filled.AlignHorizontalRight,
                AlignKind.TOP to Icons.Filled.AlignVerticalTop, AlignKind.MIDDLE to Icons.Filled.AlignVerticalCenter, AlignKind.BOTTOM to Icons.Filled.AlignVerticalBottom))
                Btn(ic, k.label) { run(1) { it.align(slide, ids, k) } }
            Btn(Icons.Filled.HorizontalDistribute, "Distribuir a lo ancho") { run(3) { it.distribute(slide, ids, true) } }
            Btn(Icons.Filled.VerticalDistribute, "Distribuir a lo alto") { run(3) { it.distribute(slide, ids, false) } }
            Btn(Icons.Filled.AspectRatio, "Mismo tamaño que el 1") { run(2) { it.sameSize(slide, ids) } }
            for ((l, ic, d) in listOf(Triple("Mover a la izquierda", Icons.Filled.KeyboardArrowLeft, -0.02f to 0f), Triple("Mover a la derecha", Icons.Filled.KeyboardArrowRight, 0.02f to 0f),
                Triple("Mover arriba", Icons.Filled.KeyboardArrowUp, 0f to -0.02f), Triple("Mover abajo", Icons.Filled.KeyboardArrowDown, 0f to 0.02f))) Btn(ic, l) { run(1) { it.moveAll(slide, ids, d.first, d.second) } }
            Btn(Icons.Filled.Delete, "Eliminar") { run(1) { d -> ids.forEach { d.deleteShape(slide, it) } }; vm.multi = emptyList() }
        }
    }
}

/** Pestaña "Tabla": filas, columnas y formato de la celda tocada. */
@Composable
internal fun TableRibbon(vm: ViewerViewModel, at: Triple<Int, String, Pair<Int, Int>>) {
    val (s, id, rc) = at; val (r, c) = rc
    var pick by remember { mutableStateOf<String?>(null) }
    fun run(block: (PptxDeck) -> Unit) = vm.deckEdit { block(it); null }
    Btn(Icons.Filled.TableRows, "Fila encima") { run { it.tableInsertRow(s, id, r) } }
    Btn(Icons.Filled.TableRows, "Fila debajo") { run { it.tableInsertRow(s, id, r + 1) } }
    Btn(Icons.Filled.ViewColumn, "Columna a la izquierda") { run { it.tableInsertColumn(s, id, c) } }
    Btn(Icons.Filled.ViewColumn, "Columna a la derecha") { run { it.tableInsertColumn(s, id, c + 1) } }
    Btn(Icons.Filled.PlaylistRemove, "Eliminar fila ${r + 1}") { run { it.tableDeleteRow(s, id, r) } }
    Btn(Icons.Filled.Delete, "Eliminar columna ${c + 1}") { run { it.tableDeleteColumn(s, id, c) } }
    Btn(Icons.Filled.FormatBold, "Negrita en la fila") { run { it.formatCells(s, id, r, null, TextFormat(bold = true), null) } }
    Btn(Icons.Filled.FormatColorText, "Letra de la celda") { pick = "ink" }
    Btn(Icons.Filled.FormatColorFill, "Relleno de la celda") { pick = "cell" }
    Btn(Icons.Filled.FormatColorFill, "Relleno de la fila") { pick = "row" }
    Btn(Icons.Filled.FormatAlignCenter, "Centrar la columna") { run { it.formatCells(s, id, null, c, TextFormat(align = "ctr"), null) } }
    Btn(Icons.Filled.FormatAlignRight, "Columna a la derecha") { run { it.formatCells(s, id, null, c, TextFormat(align = "r"), null) } }
    pick?.let { p -> ColorPickerDialog(if (p == "ink") "Color de letra" else "Color de relleno", if (p == "ink") null else "Sin relleno", onDismiss = { pick = null }) { h ->
        pick = null; run { when (p) { "ink" -> it.formatCells(s, id, r, c, TextFormat(colorHex = h), null); "cell" -> it.formatCells(s, id, r, c, null, h); else -> it.formatCells(s, id, r, null, null, h) } } } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PptProHost(vm: ViewerViewModel, deck: PptxDeck, slide: Int) {
    val tool = vm.pptTool ?: return
    val close = { vm.pptTool = null }
    val sel = vm.selShape
    @Composable fun <T> Chips(options: List<Pair<T, String>>, on: (T) -> Boolean, pick: (T) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((v, l) in options) FilterChip(on(v), { pick(v) }, label = { Text(l) }) }
    @Composable fun Label(t: String) = Text(t, Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)
    @Composable fun Help(t: String) = Text(t, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
    val item by produceState<SlideItem?>(null, sel, vm.version) { value = sel?.let { (s, id) -> vm.slide(s)?.items?.firstOrNull { itemShapeId(it) == id } } }
    val look = (item as? SlideItem.Text)?.look ?: (item as? SlideItem.Picture)?.look
    when (tool) {
        PptTool.DIAGRAM -> {
            var kind by remember { mutableStateOf(DiagramKind.PROCESS) }; var text by remember { mutableStateOf(kind.example) }
            AlertDialog(onDismissRequest = close, title = { Text("Diagrama") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Chips(DiagramKind.entries.map { it to it.label }, { it == kind }) { k -> if (text.isBlank() || DiagramKind.entries.any { it.example == text }) text = k.example; kind = k }
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Un elemento por línea") }, minLines = 4)
                    Help(when (kind) { DiagramKind.HIERARCHY -> "La primera línea es la de arriba. Empieza con un guion (- Norte) lo que cuelga del anterior."
                        DiagramKind.TIMELINE -> "Escribe fecha, dos puntos y qué pasó: 2024: Primer cliente."; else -> "Cada pieza queda suelta: luego puedes tocarla para cambiar su texto, color o tamaño." })
                }
            }, confirmButton = { Button(onClick = { val k = kind; val l = text.lines(); close(); vm.deckEdit { it.addDiagram(slide, k, l); null } }, enabled = text.isNotBlank()) { Text("Insertar") } },
                dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
        }
        PptTool.DRAW -> DrawDialog(vm, deck, slide, close)
        PptTool.CROP -> if (sel != null && item is SlideItem.Picture) CropDialog(vm, sel, item as SlideItem.Picture, close)
        PptTool.SORTER -> SorterDialog(vm, deck, close)
        PptTool.FROM_TEXT -> {
            var text by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = close, title = { Text("Diapositivas desde texto") }, text = {
                Column { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 340.dp), placeholder = { Text("Introducción\nQué es\nPara qué sirve\n\nHistoria\nPrimeros años\nHoy") })
                    Help("Separa cada diapositiva con una línea en blanco. La primera línea es el título; las demás, los puntos.") }
            }, confirmButton = { Button(onClick = { val t = text; close(); vm.deckEdit({ vm.currentSlide = slide + 1; vm.jumpTo = slide + 1 }) { val n = it.addSlidesFromText(slide, t); "$n ${if (n == 1) "diapositiva creada" else "diapositivas creadas"}" } }, enabled = text.isNotBlank()) { Text("Crear") } },
                dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
        }
        PptTool.OUTLINE -> {
            val text by produceState("", vm.version) { value = vm.readDeck { it.outline() } ?: "" }
            val clip = LocalClipboardManager.current
            AlertDialog(onDismissRequest = close, title = { Text("Esquema") }, text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { Button(onClick = { clip.setText(AnnotatedString(text)); close(); vm.message = "Esquema copiado" }) { Text("Copiar todo") } }, dismissButton = { TextButton(onClick = close) { Text("Cerrar") } })
        }
        PptTool.FIND -> {
            var find by remember { mutableStateOf("") }; var repl by remember { mutableStateOf("") }
            val hits by produceState(emptyMap<Int, Int>(), find, vm.version) { kotlinx.coroutines.delay(250); value = vm.readDeck { it.findText(find) } ?: emptyMap() }
            AlertDialog(onDismissRequest = close, title = { Text("Buscar y reemplazar") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), label = { Text("Buscar") }, singleLine = true)
                    OutlinedTextField(repl, { repl = it }, Modifier.fillMaxWidth(), label = { Text("Reemplazar con") }, singleLine = true)
                    if (find.isNotEmpty()) { Label(if (hits.isEmpty()) "Sin resultados" else "${hits.values.sum()} en ${hits.size} ${if (hits.size == 1) "diapositiva" else "diapositivas"}")
                        Chips(hits.keys.sorted().take(40).map { it to "Diapositiva ${it + 1}" }, { it == slide }) { vm.currentSlide = it; vm.jumpTo = it; close() } }
                }
            }, confirmButton = { Button(onClick = { val f = find; val r = repl; close(); vm.deckEdit { val n = it.replaceText(f, r); if (n == 0) "No se encontró \"$f\"" else "Reemplazado $n ${if (n == 1) "vez" else "veces"}" } }, enabled = find.isNotEmpty()) { Text("Reemplazar todo") } },
                dismissButton = { TextButton(onClick = close) { Text("Cerrar") } })
        }
        PptTool.STYLE -> if (sel != null && look != null) {
            val l0 = look.line; val pic = item as? SlideItem.Picture
            val startAlpha = pic?.alpha ?: (look.fill as? PFill.Solid)?.let { (it.argb ushr 24) / 255f } ?: 1f
            var alpha by remember(look) { mutableFloatStateOf(startAlpha) }; var width by remember(look) { mutableFloatStateOf(l0?.widthPt ?: 0f) }
            val (s, id) = sel
            fun set(st: ShapeStyle) = vm.deckEdit { it.setStyle(s, id, st); null }
            ModalSheet(close) {
                Text("Efectos y línea", style = MaterialTheme.typography.titleLarge)
                Label("Transparencia: ${((1 - alpha) * 100).roundToInt()} %")
                Slider(1 - alpha, { alpha = 1 - it }, valueRange = 0f..0.95f, onValueChangeFinished = { set(ShapeStyle(opacity = alpha)) })
                Label("Sombra"); Chips(ShadowKind.entries.map { it to it.label }, { k -> if (k == ShadowKind.NONE) look.shadow == null else look.shadow?.let { abs(it.blurPt - k.blur) < 0.5f && abs(it.distPt - k.dist) < 0.5f } == true }) { set(ShapeStyle(shadow = it)) }
                if (pic == null) {
                    Label("Degradado")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((a, b, n) in listOf(Triple("00B0F0", "7030A0", "Azul a morado"), Triple("FF512F", "F09819", "Atardecer"), Triple("11998E", "38EF7D", "Verde"), Triple("4472C4", "1F3864", "Azul"), Triple("F857A6", "FF5858", "Rosa"), Triple("FFD54F", "FF8F00", "Oro"), Triple("434343", "000000", "Negro"), Triple("FFFFFF", "D9D9D9", "Plata")))
                            Box(Modifier.size(46.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(col(a), col(b)))).border(1.dp, AppTheme.colors.line, CircleShape)
                                .semantics { contentDescription = "Degradado $n" }.clickable { set(ShapeStyle(gradient = Triple(a, b, 45f))) })
                    }
                }
                Label("Grosor de la línea: ${if (width < 0.1f) "sin línea" else "%.1f pt".format(width)}")
                Slider(width, { width = it }, valueRange = 0f..20f, onValueChangeFinished = { if (width < 0.1f) vm.shapeLine("") else set(ShapeStyle(lineWidthPt = width)) })
                Label("Tipo de línea"); Chips(DashKind.entries.map { it to it.label }, { (l0?.dashKind ?: "solid") == it.xml }) { set(ShapeStyle(dash = it)) }
                if (look.geom in setOf("line", "straightConnector1")) { Label("Puntas de flecha")
                    Chips(listOf(false to "Al principio", true to "Al final"), { if (it) l0?.endArrow == true else l0?.startArrow == true }) { end -> set(if (end) ShapeStyle(endArrow = l0?.endArrow != true) else ShapeStyle(startArrow = l0?.startArrow != true)) } }
            }
        }
        PptTool.ROTATE -> if (sel != null && look != null) {
            var deg by remember { mutableFloatStateOf(look.rotation.let { if (it > 180) it - 360 else it }) }
            AlertDialog(onDismissRequest = close, title = { Text("Girar") }, text = { Column {
                Text("${deg.roundToInt()}°", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMedium)
                Slider(deg, { deg = it }, valueRange = -180f..180f)
                Chips(listOf(-90f, -45f, -15f, 0f, 15f, 45f, 90f, 180f).map { it to "${it.toInt()}°" }, { abs(it - deg) < 0.5f }) { deg = it }
            } }, confirmButton = { Button(onClick = { val (s, id) = sel; val d = deg.roundToInt().toFloat(); close(); vm.deckEdit { it.setRotation(s, id, d); null } }) { Text("Aplicar") } }, dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
        }
        PptTool.TEXT_LAYOUT -> if (sel != null) {
            var line by remember { mutableIntStateOf(100) }; var after by remember { mutableFloatStateOf(0f) }; var cols by remember { mutableIntStateOf(1) }
            var anchor by remember { mutableStateOf((item as? SlideItem.Text)?.anchor ?: "t") }; var touched by remember { mutableStateOf(setOf<String>()) }
            AlertDialog(onDismissRequest = close, title = { Text("Texto") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Label("Interlineado"); Chips(listOf(80, 90, 100, 115, 150, 200).map { it to (if (it % 100 == 0) "${it / 100}" else "${it / 100.0}") }, { it == line && "l" in touched }) { line = it; touched = touched + "l" }
                Label("Espacio entre párrafos"); Chips(listOf(0f, 6f, 12f, 18f, 24f).map { it to "${it.toInt()} pt" }, { it == after && "a" in touched }) { after = it; touched = touched + "a" }
                Label("Columnas"); Chips(listOf(1, 2, 3).map { it to "$it" }, { it == cols && "c" in touched }) { cols = it; touched = touched + "c" }
                Label("Posición del texto"); Chips(listOf("t" to "Arriba", "ctr" to "Centro", "b" to "Abajo"), { it == anchor }) { anchor = it; touched = touched + "p" }
            } }, confirmButton = { Button(onClick = { val (s, id) = sel; val t = touched; close(); vm.deckEdit { it.setTextLayout(s, id, anchor.takeIf { "p" in t }, line.takeIf { "l" in t }, after.takeIf { "a" in t }, cols.takeIf { "c" in t }); null } }, enabled = touched.isNotEmpty()) { Text("Aplicar") } },
                dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
        }
    }
    // Una herramienta de objeto pedida sin objeto seleccionado
    if (sel == null && tool in setOf(PptTool.STYLE, PptTool.ROTATE, PptTool.CROP, PptTool.TEXT_LAYOUT)) LaunchedEffect(tool) { vm.message = "Primero selecciona un objeto (mantenlo pulsado)"; close() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModalSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AppTheme.colors.card, scrimColor = Color(0x33000000), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding().padding(bottom = 16.dp), content = content)
    }

@Composable
private fun FullDialog(title: String, ok: String?, enabled: Boolean, onDismiss: () -> Unit, onOk: () -> Unit, body: @Composable ColumnScope.() -> Unit) =
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = AppTheme.colors.workspace) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Cancelar", tint = AppTheme.colors.ink) }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = AppTheme.colors.ink)
                    if (ok != null) Button(onClick = onOk, enabled = enabled, modifier = Modifier.padding(end = 8.dp)) { Text(ok) }
                }
                body()
            }
        }
    }

/** Dibujar con el dedo sobre la diapositiva; al guardar queda como un objeto que se puede mover. */
@Composable
private fun DrawDialog(vm: ViewerViewModel, deck: PptxDeck, slide: Int, close: () -> Unit) {
    val strokes = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
    var cur by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var color by remember { mutableStateOf("FF0000") }; var width by remember { mutableFloatStateOf(4f) }; var marker by remember { mutableStateOf(false) }
    val s by produceState<Slide?>(null, slide) { value = vm.slide(slide) }
    FullDialog("Dibujar", "Guardar", strokes.isNotEmpty(), close, { val l = strokes.toList(); val c = color; val w = width; val a = if (marker) 0.45f else 1f; close(); vm.deckEdit { it.addDrawing(slide, l, c, w, a); null } }) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().padding(8.dp).aspectRatio(deck.aspect).border(1.dp, AppTheme.colors.line)) {
                s?.let { SlideCanvas(vm, deck, it) }
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Zona de dibujo" }.pointerInput(Unit) {
                    detectDragGestures(onDragStart = { o -> cur = listOf(o.x / size.width to o.y / size.height) }, onDragEnd = { if (cur.isNotEmpty()) strokes.add(cur); cur = emptyList() },
                        onDragCancel = { if (cur.size > 1) strokes.add(cur); cur = emptyList() }) { ch, _ -> ch.consume(); cur = cur + ((ch.position.x / size.width).coerceIn(0f, 1f) to (ch.position.y / size.height).coerceIn(0f, 1f)) }
                }) {
                    val px = width * size.width / deck.slideWidthPt
                    for (st in strokes + listOf(cur)) drawInk(st, col(color).copy(alpha = if (marker) 0.45f else 1f), px)
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((h, n) in listOf("FF0000" to "Rojo", "0070C0" to "Azul", "00B050" to "Verde", "FFC000" to "Amarillo", "000000" to "Negro", "FFFFFF" to "Blanco", "7030A0" to "Morado"))
                Box(Modifier.size(38.dp).clip(CircleShape).background(col(h)).border(if (color == h) 3.dp else 1.dp, if (color == h) Color(0xFF1A73E8) else AppTheme.colors.line, CircleShape).semantics { contentDescription = n }.clickable { color = h })
            FilterChip(marker, { marker = !marker; width = if (marker) 16f else 4f }, label = { Text("Marcador") })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Grosor", color = AppTheme.colors.ink); Slider(width, { width = it }, Modifier.weight(1f).padding(horizontal = 10.dp), valueRange = 1f..30f)
            IconButton(onClick = { strokes.removeLastOrNull2() }, enabled = strokes.isNotEmpty()) { Icon(Icons.Filled.Undo, "Quitar el último trazo") }
        }
    }
}

// removeLast() de Kotlin choca con el de Java 21 en Android antiguos
private fun <T> MutableList<T>.removeLastOrNull2() { if (isNotEmpty()) removeAt(size - 1) }

private fun DrawScope.drawInk(pts: List<Pair<Float, Float>>, color: Color, px: Float) {
    if (pts.isEmpty()) return
    val p = Path(); fun o(q: Pair<Float, Float>) = Offset(q.first * size.width, q.second * size.height)
    p.moveTo(o(pts[0]).x, o(pts[0]).y)
    for (i in 1 until pts.size - 1) { val a = o(pts[i]); val b = o(pts[i + 1]); p.quadraticBezierTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2) }
    o(pts.last()).let { p.lineTo(it.x + 0.1f, it.y) }
    drawPath(p, color, style = Stroke(px, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Recortar arrastrando las esquinas y los lados del marco. */
@Composable
private fun CropDialog(vm: ViewerViewModel, sel: Pair<Int, String>, pic: SlideItem.Picture, close: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, pic.part) { value = vm.bitmap(pic.part) }
    val c0 = pic.crop ?: floatArrayOf(0f, 0f, 0f, 0f)
    // Bordes del recorte en fracciones de la imagen: izquierda, arriba, derecha, abajo
    var l by remember { mutableFloatStateOf(c0[0]) }; var t by remember { mutableFloatStateOf(c0[1]) }; var r by remember { mutableFloatStateOf(1 - c0[2]) }; var b by remember { mutableFloatStateOf(1 - c0[3]) }
    val b0 = bmp
    FullDialog("Recortar", "Aplicar", b0 != null, close, { val (s, id) = sel; close(); vm.deckEdit { it.setCrop(s, id, l, t, 1 - r, 1 - b); null } }) {
        Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
            if (b0 != null) BoxWithConstraints(contentAlignment = Alignment.Center) {
                val ratio = b0.width.toFloat() / b0.height
                val m = if (maxWidth / maxHeight > ratio) Modifier.height(maxHeight).width(maxHeight * ratio) else Modifier.width(maxWidth).height(maxWidth / ratio)
                Box(m) {
                    Image(b0.asImageBitmap(), "Imagen", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Marco de recorte" }.pointerInput(Unit) {
                        var grab = 0      // 1 izquierda, 2 arriba, 4 derecha, 8 abajo; 16 mover
                        val reach = 34.dp.toPx()
                        detectDragGestures(onDragStart = { o ->
                            val x0 = l * size.width; val x1 = r * size.width; val y0 = t * size.height; val y1 = b * size.height
                            grab = 0
                            if (abs(o.x - x0) < reach && abs(o.x - x0) <= abs(o.x - x1)) grab = grab or 1 else if (abs(o.x - x1) < reach) grab = grab or 4
                            if (abs(o.y - y0) < reach && abs(o.y - y0) <= abs(o.y - y1)) grab = grab or 2 else if (abs(o.y - y1) < reach) grab = grab or 8
                            if (grab == 0) grab = 16
                        }) { ch, d ->
                            ch.consume(); val dx = d.x / size.width; val dy = d.y / size.height; val k = 0.06f
                            if (grab == 16) { val mx = dx.coerceIn(-l, 1 - r); val my = dy.coerceIn(-t, 1 - b); l += mx; r += mx; t += my; b += my }
                            if (grab and 1 != 0) l = (l + dx).coerceIn(0f, r - k); if (grab and 4 != 0) r = (r + dx).coerceIn(l + k, 1f)
                            if (grab and 2 != 0) t = (t + dy).coerceIn(0f, b - k); if (grab and 8 != 0) b = (b + dy).coerceIn(t + k, 1f)
                        }
                    }) {
                        val x0 = l * size.width; val x1 = r * size.width; val y0 = t * size.height; val y1 = b * size.height; val dim = Color(0x99000000)
                        drawRect(dim, Offset.Zero, Size(size.width, y0)); drawRect(dim, Offset(0f, y1), Size(size.width, size.height - y1))
                        drawRect(dim, Offset(0f, y0), Size(x0, y1 - y0)); drawRect(dim, Offset(x1, y0), Size(size.width - x1, y1 - y0))
                        drawRect(Color.White, Offset(x0, y0), Size(x1 - x0, y1 - y0), style = Stroke(2.dp.toPx()))
                        for (i in 1..2) { drawLine(Color(0x88FFFFFF), Offset(x0 + (x1 - x0) * i / 3, y0), Offset(x0 + (x1 - x0) * i / 3, y1)); drawLine(Color(0x88FFFFFF), Offset(x0, y0 + (y1 - y0) * i / 3), Offset(x1, y0 + (y1 - y0) * i / 3)) }
                        for (p in listOf(Offset(x0, y0), Offset(x1, y0), Offset(x0, y1), Offset(x1, y1))) { drawCircle(Color.White, 9.dp.toPx(), p); drawCircle(Color(0xFF1A73E8), 6.dp.toPx(), p) }
                    }
                }
            } else CircularProgressIndicator()
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun ratio(want: Float) { val im = (b0 ?: return).let { it.width.toFloat() / it.height }; val k = want / im; if (k < 1) { l = (1 - k) / 2; r = 1 - l; t = 0f; b = 1f } else { t = (1 - 1 / k) / 2; b = 1 - t; l = 0f; r = 1f } }
            AssistChip({ l = 0f; t = 0f; r = 1f; b = 1f }, { Text("Imagen entera") })
            for ((n, v) in listOf("Cuadrado" to 1f, "4:3" to 4 / 3f, "16:9" to 16 / 9f, "3:4" to 0.75f, "9:16" to 9 / 16f)) AssistChip({ ratio(v) }, { Text(n) })
        }
    }
}

/** Todas las diapositivas en miniatura: tocar una la elige y tocar otra la mueve allí. */
@Composable
private fun SorterDialog(vm: ViewerViewModel, deck: PptxDeck, close: () -> Unit) {
    var picked by remember { mutableStateOf<Int?>(null) }
    val count = if (vm.version >= 0) deck.slideCount else 0
    FullDialog("Ordenar diapositivas", null, true, close, {}) {
        Text(picked?.let { "Diapositiva ${it + 1} elegida. Toca el lugar donde quieres ponerla" } ?: "Toca la diapositiva que quieras mover", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = AppTheme.colors.muted)
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(count, key = { "$it-${vm.version}" }) { i ->
                val s by produceState<Slide?>(null, i, vm.version) { value = vm.slide(i) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect).background(Color.White).border(if (picked == i) 4.dp else 1.dp, if (picked == i) Color(0xFFE91E63) else AppTheme.colors.line)) {
                        s?.let { SlideCanvas(vm, deck, it) }
                        Box(Modifier.fillMaxSize().semantics { contentDescription = "Miniatura ${i + 1}" }.clickable {
                            val p = picked
                            if (p == null) picked = i else { picked = null; if (p != i) vm.deckEdit({ vm.currentSlide = i }) { it.moveSlideTo(p, i); null } }
                        })
                    }
                    Text("${i + 1}" + if (s?.hidden == true) " (oculta)" else "", color = AppTheme.colors.ink)
                }
            }
        }
        picked?.let { p -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp)) {
            Btn(Icons.Filled.FirstPage, "Al principio") { picked = null; vm.deckEdit { it.moveSlideTo(p, 0); null } }
            Btn(Icons.Filled.LastPage, "Al final") { picked = null; vm.deckEdit { it.moveSlideTo(p, it.slideCount - 1); null } }
            Btn(Icons.Filled.ContentCopy, "Duplicar") { picked = null; vm.duplicateSlide(p) }
            Btn(Icons.Filled.Delete, "Eliminar") { picked = null; vm.deleteSlide(p) }
            Btn(Icons.Filled.OpenInFull, "Abrir") { vm.currentSlide = p; vm.jumpTo = p; close() }
        } }
    }
}
