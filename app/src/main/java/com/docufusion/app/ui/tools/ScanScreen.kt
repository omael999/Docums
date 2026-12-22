package com.docufusion.app.ui.tools

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.pdf.OcrLine
import com.docufusion.core.pdf.PdfTools
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Una hoja escaneada: la foto original, su recorte (esquinas en fracciones; null = entera), filtro y giro. */
data class ScanPage(val id: Long, val photo: File, val quad: List<PointF>?, val filter: ScanFilter, val rotation: Int = 0)

class ScanViewModel(app: Application) : AndroidViewModel(app) {
    val files = app.fileStore
    private val tools = PdfTools(files.tempDir)
    val pages = mutableStateListOf<ScanPage>()
    val thumbs = mutableStateMapOf<Long, Bitmap>()
    var name by mutableStateOf("Escaneo " + SimpleDateFormat("d MMM yyyy HH.mm", Locale("es", "MX")).format(Date()))
    var readText by mutableStateOf(true)
    var busy by mutableStateOf(false); private set
    var busyText by mutableStateOf(""); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<File?>(null); private set
    var foundText by mutableStateOf(0); private set
    /** El escáner de Google no está en este teléfono: se usan fotos normales y recorte a mano. */
    var manual by mutableStateOf(false)
    private var nextId = 1L

    /** Esquinas iniciales de una foto normal: un poco hacia dentro, para que se vea que se pueden mover. */
    private fun defaultQuad() = listOf(PointF(0.06f, 0.05f), PointF(0.94f, 0.05f), PointF(0.94f, 0.95f), PointF(0.06f, 0.95f))

    fun addPhoto(f: File, fromScanner: Boolean) {
        val p = ScanPage(nextId++, f, if (fromScanner) null else defaultQuad(), if (fromScanner) ScanFilter.ORIGINAL else ScanFilter.ENHANCED)
        pages += p; result = null
        refreshThumb(p)
    }

    fun importUris(uris: List<Uri>, fromScanner: Boolean) = viewModelScope.launch {
        try { for (u in uris) addPhoto(files.import(u).file, fromScanner) } catch (e: Exception) { error = e.message }
    }

    fun update(p: ScanPage) {
        val i = pages.indexOfFirst { it.id == p.id }
        if (i >= 0) { pages[i] = p; result = null; refreshThumb(p) }
    }

    fun remove(p: ScanPage) { pages.removeAll { it.id == p.id }; thumbs.remove(p.id); result = null }

    private fun refreshThumb(p: ScanPage) = viewModelScope.launch {
        val b = withContext(Dispatchers.Default) { runCatching { process(p, 520) }.getOrNull() }
        if (b != null) thumbs[p.id] = b
    }

    /** La hoja final: girada, enderezada y con su filtro. */
    fun process(p: ScanPage, maxSide: Int): Bitmap {
        val base = rotate(decodePhoto(p.photo, maxSide) ?: error("No se pudo leer la foto"), p.rotation)
        val cut = p.quad?.takeIf { q -> q.any { it.x > 0.005f && it.x < 0.995f || it.y > 0.005f && it.y < 0.995f } }
            ?.let { warpQuad(base, it) } ?: base
        return applyFilter(cut, p.filter)
    }

    fun build() = viewModelScope.launch {
        if (pages.isEmpty()) return@launch
        busy = true; progress = 0f; result = null
        try {
            val jpgs = ArrayList<File>(); val sizes = ArrayList<Pair<Int, Int>>()
            val lines = HashMap<Int, List<OcrLine>>()
            var chars = 0
            for ((i, p) in pages.withIndex()) {
                busyText = "Preparando la página ${i + 1} de ${pages.size}…"
                val bmp = withContext(Dispatchers.Default) { process(p, 2400) }
                jpgs += withContext(Dispatchers.IO) { saveJpeg(bmp, files.newTempFile(".jpg")) }
                sizes += bmp.width to bmp.height
                if (readText) {
                    busyText = "Leyendo el texto de la página ${i + 1}…"
                    runCatching { TextReader.read(bmp) }.getOrNull()?.let { r -> lines[i] = r.lines; chars += r.text.length }
                }
                progress = (i + 1f) / pages.size * 0.85f
            }
            busyText = "Creando el PDF…"
            val base = name.trim().ifBlank { "Escaneo" }.replace(Regex("[/\\\\:*?\"<>|]"), "")
            val out = files.newExportFile("$base.pdf")
            withContext(Dispatchers.IO) {
                if (lines.isEmpty()) tools.imagesToPdf(jpgs, out)
                else {
                    val plain = files.newTempFile(".pdf")
                    tools.imagesToPdf(jpgs, plain)
                    tools.addTextLayer(plain, null, out, lines.mapValues { (i, ls) -> ls.map { photoLineOnA4(it, sizes[i]) } })
                    plain.delete()
                }
                jpgs.forEach { it.delete() }
            }
            foundText = chars
            progress = 1f
            result = out
        } catch (e: Exception) {
            error = e.message ?: "No se pudo crear el PDF"
        } catch (e: OutOfMemoryError) {
            error = "Memoria insuficiente: prueba con menos páginas."
        } finally { busy = false }
    }

}

@Composable
fun ScanScreen(app: AppViewModel) {
    val vm: ScanViewModel = viewModel()
    val context = LocalContext.current
    val c = AppTheme.colors
    var editing by remember { mutableStateOf<ScanPage?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    var pendingPhoto by remember { mutableStateOf<File?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingPhoto
        if (ok && f != null && f.length() > 0) vm.addPhoto(f, fromScanner = false)
    }
    fun takePhoto() {
        val f = vm.files.newExportFile("foto.jpg")
        pendingPhoto = f
        runCatching { camera.launch(vm.files.uriFor(f)) }.onFailure { vm.error = "No se encontró una app de cámara." }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.importUris(uris, fromScanner = false)
    }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK)
            GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pages?.map { it.imageUri }?.let { vm.importUris(it, fromScanner = true) }
    }
    fun scan() {
        val activity = context.findActivity()
        if (vm.manual || activity == null) { takePhoto(); return }
        val opts = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(40)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(opts).getStartScanIntent(activity)
            .addOnSuccessListener { s -> scanner.launch(IntentSenderRequest.Builder(s).build()) }
            .addOnFailureListener { vm.manual = true; takePhoto() }
    }

    val leave = { if (vm.pages.isNotEmpty() && vm.result == null) confirmExit = true else app.back() }
    BackHandler(onBack = { leave() })

    ToolPage("Escanear", ToolColors.Scan, Icons.Filled.DocumentScanner, "Escanear documento",
        "Fotografía hojas y conviértelas en un PDF nítido y enderezado.", onBack = { leave() },
        busy = vm.busy, busyText = vm.busyText, progress = vm.progress.takeIf { it > 0f }) {

        if (vm.pages.isEmpty()) {
            ToolCard("Cómo funciona") {
                HowStep(1, "Apunta la cámara a la hoja: se detectan sus bordes.", ToolColors.Scan)
                HowStep(2, "Recorta, endereza y elige un filtro para cada página.", ToolColors.Scan)
                HowStep(3, "Crea el PDF. Su texto se puede buscar y copiar.", ToolColors.Scan)
            }
            Button(onClick = { scan() }, Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ToolColors.Scan, contentColor = Color.White),
                shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Filled.CameraAlt, null); Spacer(Modifier.size(10.dp)); Text("Escanear con la cámara", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = { gallery.launch("image/*") }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Filled.PhotoLibrary, null, tint = ToolColors.Scan); Spacer(Modifier.size(10.dp)); Text("Elegir fotos de la galería", color = c.ink)
            }
        } else {
            ToolCard("${vm.pages.size} página${if (vm.pages.size == 1) "" else "s"}") {
                if (vm.pages.any { it.quad != null })
                    Text("Toca una página para recortarla, girarla o cambiar su filtro.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                val tiles = vm.pages.map { it as Any } + "add"
                for (row in tiles.chunked(3)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (t in row) Box(Modifier.weight(1f)) {
                        if (t is ScanPage) PageTile(vm.pages.indexOf(t) + 1, vm.thumbs[t.id], onOpen = { editing = t }, onDelete = { vm.remove(t) })
                        else AddTile(onCamera = { scan() }, onGallery = { gallery.launch("image/*") })
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            ToolCard("Opciones") {
                OutlinedTextField(vm.name, { vm.name = it }, label = { Text("Nombre del PDF") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Reconocer el texto", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        Text("El PDF se podrá buscar y copiar (sin internet).", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                    Switch(vm.readText, { vm.readText = it })
                }
            }
            Button(onClick = { vm.build() }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ToolColors.Scan, contentColor = Color.White)) {
                Text("Crear PDF", style = MaterialTheme.typography.titleMedium)
            }
            vm.result?.let { f ->
                ResultCard(f, DocType.PDF, title = if (vm.foundText > 0) "PDF listo, con texto que se puede buscar" else "PDF listo",
                    onOpenHere = { app.record(f, f.name, DocType.PDF, "Escaneado"); app.openLocal(LocalFile(f, f.name, DocType.PDF), "Escaneado") },
                    openHereLabel = "Abrir")
                LaunchedEffect(f) { app.record(f, f.name, DocType.PDF, "Escaneado") }
            }
        }
    }

    editing?.let { p -> CropDialog(vm, p, onDone = { vm.update(it); editing = null }, onDismiss = { editing = null }) }
    ErrorDialog(vm.error) { vm.error = null }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("¿Descartar el escaneo?") },
        text = { Text("Las ${vm.pages.size} páginas escaneadas se perderán si sales sin crear el PDF.") },
        confirmButton = { TextButton(onClick = { confirmExit = false; app.back() }) { Text("Descartar") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Seguir") } },
    )
}

@Composable
private fun PageTile(n: Int, thumb: Bitmap?, onOpen: () -> Unit, onDelete: () -> Unit) {
    val c = AppTheme.colors
    Box(Modifier.fillMaxWidth().aspectRatio(0.72f).background(c.paper, RoundedCornerShape(12.dp))
        .border(1.dp, c.line, RoundedCornerShape(12.dp)).clickable(onClick = onOpen)
        .semantics { contentDescription = "Página $n" }) {
        if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
        Box(Modifier.align(Alignment.BottomStart).padding(6.dp).size(22.dp).background(ToolColors.Scan, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(28.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
            .clickable(onClick = onDelete).semantics { contentDescription = "Quitar la página $n" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun AddTile(onCamera: () -> Unit, onGallery: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().aspectRatio(0.72f).border(1.5.dp, ToolColors.Scan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
        .clickable { menu = true }.semantics { contentDescription = "Añadir página" }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Add, null, tint = ToolColors.Scan, modifier = Modifier.size(30.dp))
            Text("Añadir", style = MaterialTheme.typography.labelMedium, color = ToolColors.Scan)
        }
        androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
            androidx.compose.material3.DropdownMenuItem(text = { Text("Con la cámara") }, leadingIcon = { Icon(Icons.Filled.CameraAlt, null) },
                onClick = { menu = false; onCamera() })
            androidx.compose.material3.DropdownMenuItem(text = { Text("De la galería") }, leadingIcon = { Icon(Icons.Filled.PhotoLibrary, null) },
                onClick = { menu = false; onGallery() })
        }
    }
}

/** Recortar (cuatro esquinas que se arrastran), girar y elegir filtro de una página. */
@Composable
private fun CropDialog(vm: ScanViewModel, page: ScanPage, onDone: (ScanPage) -> Unit, onDismiss: () -> Unit) {
    var rotation by remember { mutableStateOf(page.rotation) }
    var filter by remember { mutableStateOf(page.filter) }
    val full = listOf(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f))
    val quad = remember { mutableStateListOf<PointF>().apply { addAll(page.quad ?: full) } }
    val photo by produceState<Bitmap?>(null, page.photo, rotation) {
        value = withContext(Dispatchers.Default) { decodePhoto(page.photo, 1400)?.let { rotate(it, rotation) } }
    }
    val accent = Color(0xFF3CC59E)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0B1116)).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Cancelar", tint = Color.White) }
                Text("Recortar página", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = {
                    rotation = (rotation + 90) % 360
                    quad.clear(); quad.addAll(full)
                }) { Icon(Icons.Filled.RotateRight, "Girar", tint = Color.White) }
                IconButton(onClick = { quad.clear(); quad.addAll(full) }) { Icon(Icons.Filled.CropFree, "Toda la foto", tint = Color.White) }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                val bmp = photo
                if (bmp != null) {
                    val density = LocalDensity.current
                    val boxW = with(density) { maxWidth.toPx() }; val boxH = with(density) { maxHeight.toPx() }
                    val k = minOf(boxW / bmp.width, boxH / bmp.height)
                    val w = bmp.width * k; val h = bmp.height * k
                    val ox = (boxW - w) / 2; val oy = (boxH - h) / 2
                    val m = filter.matrix()
                    Box(Modifier.fillMaxSize()) {
                        Image(bmp.asImageBitmap(), null, Modifier.offset { IntOffset(ox.roundToInt(), oy.roundToInt()) }
                            .size(with(density) { w.toDp() }, with(density) { h.toDp() }),
                            colorFilter = m?.let { ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(it.array)) })
                        Canvas(Modifier.fillMaxSize()) {
                            val pts = quad.map { Offset(ox + it.x * w, oy + it.y * h) }
                            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                            drawPath(path, accent.copy(alpha = 0.07f))
                            drawPath(path, accent, style = Stroke(width = 2.dp.toPx()))
                        }
                        val handle = 44.dp
                        val hp = with(density) { handle.toPx() }
                        val names = listOf("arriba a la izquierda", "arriba a la derecha", "abajo a la derecha", "abajo a la izquierda")
                        for (i in 0 until 4) {
                            val pt = quad[i]
                            val cur by rememberUpdatedState(pt)
                            Box(Modifier.offset { IntOffset((ox + pt.x * w - hp / 2).roundToInt(), (oy + pt.y * h - hp / 2).roundToInt()) }
                                .size(handle)
                                .semantics { contentDescription = "Esquina ${names[i]}" }
                                .pointerInput(i, w, h) {
                                    detectDragGestures { ch, d ->
                                        ch.consume()
                                        quad[i] = PointF((cur.x + d.x / w).coerceIn(0f, 1f), (cur.y + d.y / h).coerceIn(0f, 1f))
                                    }
                                }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(20.dp).background(Color.White, CircleShape).border(3.dp, accent, CircleShape))
                            }
                        }
                    }
                } else androidx.compose.material3.CircularProgressIndicator(color = Color.White)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in ScanFilter.entries) FilterChip(
                    selected = filter == f, onClick = { filter = f }, label = { Text(f.label) },
                    colors = FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = accent,
                        selectedLabelColor = Color(0xFF00261D)),
                )
            }
            Button(onClick = { onDone(page.copy(quad = quad.toList(), filter = filter, rotation = rotation)) },
                Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(0xFF00261D))) {
                Text("Listo", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
