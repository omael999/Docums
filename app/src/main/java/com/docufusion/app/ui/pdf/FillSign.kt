package com.docufusion.app.ui.pdf

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Approval
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.PasswordDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.common.WhiteStatusBarIcons
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.pdf.PdfEdit
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SignTool(val label: String, val hint: String) {
    TEXT("Texto", "Toca la página donde quieras escribir"),
    SIGN("Firma", "Toca donde quieras poner tu firma"),
    HIGHLIGHT("Resaltar", "Arrastra el dedo sobre lo que quieras resaltar"),
    NOTE("Nota", "Toca donde quieras dejar un comentario"),
    STAMP("Sello", "Toca donde quieras poner el sello"),
}

class FillSignViewModel(app: Application) : AndroidViewModel(app) {
    private val files = app.fileStore
    val tools = PdfTools(files.tempDir)
    var file: File? = null; private set
    var name = ""; private set
    var uri: Uri? = null; private set
    var password: String? = null; private set
    var needsPassword by mutableStateOf(false)
    var thumbs by mutableStateOf<PdfThumbnailer?>(null); private set
    var pageCount by mutableIntStateOf(0); private set
    var tool by mutableStateOf(SignTool.TEXT)
    val edits = mutableStateListOf<PdfEdit>()
    var signature by mutableStateOf<File?>(null)
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<File?>(null)
    private var loaded: String? = null

    fun load(f: File, n: String, u: Uri?) {
        if (loaded == f.absolutePath) return
        loaded = f.absolutePath; file = f; name = n; uri = u
        open(null)
    }

    fun open(pw: String?) {
        val f = file ?: return
        viewModelScope.launch {
            try {
                pageCount = withContext(Dispatchers.IO) { tools.pageCount(f, pw) }
                password = pw; needsPassword = false
                thumbs?.close(); thumbs = PdfThumbnailer(f, pw, tools)
            } catch (e: PdfPasswordRequiredException) {
                if (pw != null) error = "Contraseña incorrecta"
                needsPassword = true
            } catch (e: Exception) { error = e.message }
        }
    }

    fun save(onDone: (File) -> Unit) {
        val f = file ?: return
        if (edits.isEmpty()) return
        viewModelScope.launch {
            busy = true
            try {
                val out = files.newExportFile(name.substringBeforeLast('.') + " (firmado).pdf")
                withContext(Dispatchers.IO) { tools.applyEdits(f, password, out, edits.toList()) }
                result = out; onDone(out)
            } catch (e: Exception) { error = e.message ?: e.toString() } finally { busy = false }
        }
    }

    /** Guarda el trazo de la firma como PNG transparente recortado. */
    fun saveSignature(strokes: List<List<Offset>>, widthPx: Int, heightPx: Int) {
        val pts = strokes.flatten()
        if (pts.isEmpty()) return
        val minX = pts.minOf { it.x } - 12; val maxX = pts.maxOf { it.x } + 12
        val minY = pts.minOf { it.y } - 12; val maxY = pts.maxOf { it.y } + 12
        val w = (maxX - minX).roundToInt().coerceIn(8, widthPx); val h = (maxY - minY).roundToInt().coerceIn(8, heightPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint().apply {
            color = 0xFF14275C.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = 7f
            strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; isAntiAlias = true
        }
        for (s in strokes) {
            val path = android.graphics.Path()
            s.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x - minX, p.y - minY) else path.lineTo(p.x - minX, p.y - minY) }
            if (s.size == 1) path.lineTo(s[0].x - minX + 0.5f, s[0].y - minY)
            c.drawPath(path, paint)
        }
        val out = files.newTempFile(".png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        signature = out
    }

    override fun onCleared() { thumbs?.close() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillSignScreen(app: AppViewModel, screen: Screen.PdfSign) {
    WhiteStatusBarIcons()
    val vm: FillSignViewModel = viewModel(key = "sign:" + screen.file.absolutePath)
    LaunchedEffect(screen) { vm.load(screen.file, screen.name, screen.uri) }
    val c = AppTheme.colors
    var pending by remember { mutableStateOf<Pair<Int, Offset>?>(null) }   // página y punto (fracciones) a la espera de texto
    var askSignature by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    BackHandler { if (vm.edits.isNotEmpty() && vm.result == null) confirmExit = true else app.back() }

    Scaffold(
        containerColor = c.workspace,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DocType.PDF.bar(), titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                navigationIcon = { IconButton(onClick = { if (vm.edits.isNotEmpty() && vm.result == null) confirmExit = true else app.back() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                title = {
                    Column {
                        Text("Rellenar y firmar", style = MaterialTheme.typography.titleMedium)
                        Text(vm.name, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    IconButton(onClick = { if (vm.edits.isNotEmpty()) vm.edits.removeAt(vm.edits.size - 1) }, enabled = vm.edits.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.Undo, "Deshacer")
                    }
                    IconButton(onClick = { vm.save { app.record(it, it.name, DocType.PDF, "Firmado") } }, enabled = vm.edits.isNotEmpty()) {
                        Icon(Icons.Filled.Save, "Guardar")
                    }
                },
            )
        },
        bottomBar = { SignToolbar(vm) { askSignature = true } },
    ) { padding ->
        val thumbs = vm.thumbs
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(vm.tool.hint, Modifier.fillMaxWidth().background(c.card, RoundedCornerShape(12.dp)).padding(12.dp),
                    color = c.muted, style = MaterialTheme.typography.bodyMedium)
            }
            items((0 until vm.pageCount).toList()) { index ->
                SignPage(vm, thumbs, index,
                    onTap = { pos ->
                        when (vm.tool) {
                            SignTool.SIGN -> if (vm.signature == null) { askSignature = true } else {
                                vm.edits.add(PdfEdit.Image(index, (pos.x - 0.15f).coerceIn(0f, 0.7f), (pos.y - 0.03f).coerceIn(0f, 0.95f), 0.3f, vm.signature!!))
                            }
                            SignTool.HIGHLIGHT -> {}
                            else -> pending = index to pos
                        }
                    })
            }
        }
        BusyOverlay(vm.busy, "Guardando el PDF…")
    }

    pending?.let { (page, pos) ->
        when (vm.tool) {
            SignTool.STAMP -> StampDialog(onDismiss = { pending = null }) { label, rgb ->
                vm.edits.add(PdfEdit.Stamp(page, pos.x, pos.y, label, rgb)); pending = null
            }
            else -> TextDialog(if (vm.tool == SignTool.NOTE) "Comentario" else "Texto", onDismiss = { pending = null }) { text, size ->
                if (vm.tool == SignTool.NOTE) vm.edits.add(PdfEdit.Note(page, pos.x, pos.y, text))
                else vm.edits.add(PdfEdit.Text(page, pos.x, pos.y, text, size))
                pending = null
            }
        }
    }
    if (askSignature) SignaturePad(onDismiss = { askSignature = false }) { strokes, w, h ->
        vm.saveSignature(strokes, w, h); askSignature = false; vm.tool = SignTool.SIGN
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("¿Salir sin guardar?") },
        text = { Text("Perderás el texto, las firmas y las marcas que añadiste.") },
        confirmButton = { TextButton(onClick = { confirmExit = false; app.back() }) { Text("Salir sin guardar") } },
        dismissButton = { Button(onClick = { confirmExit = false; vm.save { app.record(it, it.name, DocType.PDF, "Firmado") } }) { Text("Guardar") } },
    )
    ErrorDialog(vm.error) { vm.error = null }
    if (vm.needsPassword) PasswordDialog(vm.name, onConfirm = { vm.open(it) }, onDismiss = { vm.needsPassword = false; app.back() })
    vm.result?.let { f ->
        Dialog(onDismissRequest = { vm.result = null; vm.edits.clear() }) {
            Surface(shape = RoundedCornerShape(20.dp)) { ResultCard(f, DocType.PDF, "PDF firmado") }
        }
    }
}

@Composable
private fun SignToolbar(vm: FillSignViewModel, onDrawSignature: () -> Unit) {
    val c = AppTheme.colors
    Surface(color = c.card, shadowElevation = 6.dp) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (t in SignTool.entries) {
                val selected = vm.tool == t
                val icon = when (t) {
                    SignTool.TEXT -> Icons.Filled.TextFields; SignTool.SIGN -> Icons.Filled.Draw
                    SignTool.HIGHLIGHT -> Icons.Filled.BorderColor; SignTool.NOTE -> Icons.Filled.StickyNote2
                    SignTool.STAMP -> Icons.Filled.Approval
                }
                Column(
                    Modifier.width(76.dp)
                        .background(if (selected) DocType.PDF.tone().copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(14.dp))
                        .pointerInput(t) { detectTapGestures { vm.tool = t; if (t == SignTool.SIGN && vm.signature == null) onDrawSignature() } }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, null, tint = if (selected) DocType.PDF.tone() else c.muted)
                    Text(t.label, style = MaterialTheme.typography.labelMedium, color = if (selected) DocType.PDF.tone() else c.muted)
                }
            }
            if (vm.signature != null) TextButton(onClick = onDrawSignature) { Text("Nueva firma") }
        }
    }
}

@Composable
private fun SignPage(vm: FillSignViewModel, thumbs: PdfThumbnailer?, index: Int, onTap: (Offset) -> Unit) {
    val bmp by produceState<Bitmap?>(null, thumbs, index) { value = thumbs?.renderLarge(index, 1200) }
    val sizePt by produceState<Pair<Float, Float>?>(null, thumbs, index) { value = thumbs?.pageSizePt(index) }
    val aspect = bmp?.let { it.width.toFloat() / it.height } ?: sizePt?.let { it.first / it.second } ?: 0.707f
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    val signatureBmp by produceState<Bitmap?>(null, vm.signature) {
        value = vm.signature?.let { f -> withContext(Dispatchers.IO) { BitmapFactory.decodeFile(f.absolutePath) } }
    }
    Column {
        Text("Página ${index + 1}", style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.muted,
            modifier = Modifier.padding(bottom = 4.dp))
        BoxWithConstraints(
            Modifier.fillMaxWidth().aspectRatio(aspect).background(Color.White).border(1.dp, AppTheme.colors.line)
                .pointerInput(vm.tool) {
                    if (vm.tool == SignTool.HIGHLIGHT) {
                        detectDragGestures(
                            onDragStart = { dragStart = it; dragNow = it },
                            onDrag = { change, _ -> dragNow = change.position },
                            onDragEnd = {
                                val a = dragStart; val b = dragNow
                                if (a != null && b != null && size.width > 0) {
                                    val x = minOf(a.x, b.x) / size.width; val y = minOf(a.y, b.y) / size.height
                                    val w = abs(a.x - b.x) / size.width; val h = abs(a.y - b.y) / size.height
                                    if (w > 0.01f) vm.edits.add(PdfEdit.Highlight(index, x, y, w, h.coerceAtLeast(0.012f)))
                                }
                                dragStart = null; dragNow = null
                            },
                        )
                    } else detectTapGestures { p -> onTap(Offset(p.x / size.width, p.y / size.height)) }
                },
        ) {
            val density = LocalDensity.current
            val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
            val ptToPx = sizePt?.let { wPx / it.first } ?: (wPx / 595f)
            bmp?.let { Image(it.asImageBitmap(), "Página ${index + 1}", Modifier.fillMaxSize()) }
            // Vista previa de lo que se va a añadir
            for (e in vm.edits.filter { it.page == index }) {
                when (e) {
                    is PdfEdit.Highlight -> Box(Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                        .size(with(density) { (e.w * wPx).toDp() }, with(density) { (e.h * hPx).toDp() })
                        .background(Color(0x61FFE34D)))
                    is PdfEdit.Text -> Text(e.text, Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) },
                        color = Color(0xFF1A1A1A), fontSize = with(density) { (e.sizePt * ptToPx).toSp() },
                        lineHeight = with(density) { (e.sizePt * ptToPx * 1.25f).toSp() })
                    is PdfEdit.Image -> signatureBmp?.let { s ->
                        Image(s.asImageBitmap(), "Firma", Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                            .width(with(density) { (e.w * wPx).toDp() }))
                    }
                    is PdfEdit.Note -> Box(Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                        .size(with(density) { (24 * ptToPx).toDp() }).background(Color(0xFFFFD84D), RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center) { Icon(Icons.Filled.StickyNote2, e.text, tint = Color(0xFF6B4E00)) }
                    is PdfEdit.Stamp -> Text(e.label, Modifier.offset { IntOffset((e.x * wPx).roundToInt(), (e.y * hPx).roundToInt()) }
                        .border(2.dp, Color(0xFF000000 or e.rgb.toLong()), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                        color = Color(0xFF000000 or e.rgb.toLong()), fontWeight = FontWeight.Bold,
                        fontSize = with(density) { (18f * ptToPx).toSp() })
                }
            }
            val a = dragStart; val b = dragNow
            if (a != null && b != null) Box(Modifier.offset { IntOffset(minOf(a.x, b.x).roundToInt(), minOf(a.y, b.y).roundToInt()) }
                .size(with(density) { abs(a.x - b.x).toDp() }, with(density) { abs(a.y - b.y).toDp() }).background(Color(0x61FFE34D)))
        }
    }
}

@Composable
private fun TextDialog(title: String, onDismiss: () -> Unit, onOk: (String, Float) -> Unit) {
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(12f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (title == "Texto") Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tamaño", Modifier.weight(1f))
                    for (s in listOf(9f, 12f, 16f, 22f)) TextButton(onClick = { size = s }) {
                        Text("${s.toInt()}", fontWeight = if (size == s) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onOk(text, size) }, enabled = text.isNotBlank()) { Text("Añadir") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun StampDialog(onDismiss: () -> Unit, onOk: (String, Int) -> Unit) {
    val stamps = listOf("APROBADO" to 0x2E7D32, "RECIBIDO" to 0x1565C0, "PAGADO" to 0x2E7D32, "CONFIDENCIAL" to 0xC62828,
        "RECHAZADO" to 0xC62828, "BORRADOR" to 0x6D6D6D, "REVISADO" to 0x6A1B9A)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Elige un sello") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, rgb) in stamps) {
                    val col = Color(0xFF000000 or rgb.toLong())
                    Text(label, Modifier.border(2.dp, col, RoundedCornerShape(3.dp))
                        .pointerInput(label) { detectTapGestures { onOk(label, rgb) } }
                        .padding(horizontal = 10.dp, vertical = 4.dp), color = col, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Panel para firmar con el dedo. */
@Composable
private fun SignaturePad(onDismiss: () -> Unit, onDone: (List<List<Offset>>, Int, Int) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(1 to 1) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = AppTheme.colors.card) {
            Column(Modifier.padding(16.dp)) {
                Text("Dibuja tu firma", style = MaterialTheme.typography.titleLarge, color = AppTheme.colors.ink)
                Canvas(
                    Modifier.padding(vertical = 12.dp).fillMaxWidth().height(200.dp)
                        .background(Color.White, RoundedCornerShape(12.dp)).border(1.dp, AppTheme.colors.line, RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            padSize = size.width to size.height
                            detectDragGestures(
                                onDragStart = { current = listOf(it) },
                                onDrag = { change, _ -> current = current + change.position },
                                onDragEnd = { strokes.add(current); current = emptyList() },
                            )
                        },
                ) {
                    // Línea de firma
                    drawLine(Color(0xFFB0B8C1), Offset(24f, size.height * 0.75f), Offset(size.width - 24f, size.height * 0.75f), 2f)
                    for (s in strokes + listOf(current)) {
                        if (s.size < 2) continue
                        val path = Path().apply { moveTo(s[0].x, s[0].y); s.drop(1).forEach { lineTo(it.x, it.y) } }
                        drawPath(path, Color(0xFF14275C), style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { strokes.clear() }) { Text("Borrar") }
                    Box(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancelar") }
                    Button(onClick = { onDone(strokes.toList(), padSize.first, padSize.second) }, enabled = strokes.isNotEmpty()) { Text("Usar firma") }
                }
            }
        }
    }
}
