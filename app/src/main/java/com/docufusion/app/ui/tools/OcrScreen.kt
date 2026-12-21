package com.docufusion.app.ui.tools

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.io.Mime
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.convert.DocxWriter
import com.docufusion.core.convert.RBlock
import com.docufusion.core.convert.RPara
import com.docufusion.core.convert.RRun
import com.docufusion.core.pdf.OcrLine
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Una página leída: una imagen pequeña para enseñarla y las líneas encontradas. */
class ReadPage(val preview: Bitmap, val lines: List<OcrLine>, val text: String, val size: Pair<Int, Int>)

class OcrViewModel(app: Application) : AndroidViewModel(app) {
    val files = app.fileStore
    private val tools = PdfTools(files.tempDir)
    var sourceName by mutableStateOf<String?>(null); private set
    /** El PDF leído (para añadirle la capa de texto) o las fotos. */
    private var sourcePdf: File? = null
    private val sourcePhotos = ArrayList<File>()
    val pages = mutableStateListOf<ReadPage>()
    var text by mutableStateOf("")
    var busy by mutableStateOf(false); private set
    var busyText by mutableStateOf(""); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    var output by mutableStateOf<Pair<File, DocType>?>(null); private set

    private fun reset(name: String) {
        sourceName = name; pages.clear(); text = ""; output = null; sourcePdf = null; sourcePhotos.clear()
    }

    fun readUris(uris: List<Uri>) = viewModelScope.launch {
        try {
            val first = files.import(uris.first())
            if (first.type == DocType.PDF) { readPdf(first); return@launch }
            val photos = listOf(first.file) + uris.drop(1).map { files.import(it).file }
            readPhotos(photos, if (photos.size == 1) first.name else "${photos.size} fotos")
        } catch (e: Exception) { error = e.message }
    }

    fun readPhotos(photos: List<File>, name: String) = viewModelScope.launch {
        reset(name); sourcePhotos.addAll(photos)
        run(photos.size) { i -> decodePhoto(photos[i], 2400) ?: error("No se pudo leer la foto") }
    }

    fun readPdf(f: LocalFile) = viewModelScope.launch {
        reset(f.name); sourcePdf = f.file
        val n = withContext(Dispatchers.IO) { pdfPageCount(f.file) }
        if (n == 0) { error = "No se pudo abrir \"${f.name}\" (¿tiene contraseña?)."; return@launch }
        // Una página cada vez, a unos 200 ppp: buena resolución para leer sin llenar la memoria
        run(n) { i -> withContext(Dispatchers.IO) { renderPdfPage(f.file, i, 1650) } }
    }

    private suspend fun run(count: Int, page: suspend (Int) -> Bitmap) {
        busy = true; progress = 0f
        try {
            for (i in 0 until count) {
                busyText = if (count == 1) "Leyendo el texto…" else "Leyendo la página ${i + 1} de $count…"
                val bmp = withContext(Dispatchers.Default) { page(i) }
                val r = TextReader.read(bmp)
                val k = 600f / maxOf(bmp.width, bmp.height)
                val small = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
                pages += ReadPage(small, r.lines, r.text, bmp.width to bmp.height)
                progress = (i + 1f) / count
            }
            text = pages.joinToString("\n\n") { it.text }.trim()
            if (text.isBlank()) error = "No se encontró texto. Prueba con una foto más nítida, bien iluminada y de frente."
        } catch (e: Exception) {
            error = "No se pudo leer el texto: ${e.message ?: e}"
        } finally { busy = false }
    }

    private fun base() = (sourceName ?: "Texto").substringBeforeLast('.').ifBlank { "Texto" }

    /** Documento de Escribe con el texto (un párrafo por bloque y una página por hoja). */
    fun toDocument(onDone: (File) -> Unit) = viewModelScope.launch {
        busy = true; busyText = "Creando el documento…"
        try {
            val out = files.newExportFile("${base()} (texto).docx")
            withContext(Dispatchers.IO) {
                val blocks = ArrayList<RBlock>()
                val parts = if (pages.size > 1 && text == pages.joinToString("\n\n") { it.text }.trim()) pages.map { it.text } else listOf(text)
                for ((i, part) in parts.withIndex()) {
                    if (i > 0) blocks += RBlock.PageBreak
                    for (para in part.split(Regex("\n\\s*\n"))) if (para.isNotBlank())
                        blocks += RBlock.P(RPara(listOf(RRun(para.trim().replace(Regex("\\s*\n\\s*"), " "), sizePt = 11f)), spaceAfterPt = 8f))
                }
                out.outputStream().use { DocxWriter.write(blocks, it) }
            }
            output = out to DocType.DOCX
            onDone(out)
        } catch (e: Exception) { error = e.message } finally { busy = false }
    }

    /** PDF con las mismas páginas y el texto invisible encima, para buscarlo y copiarlo. */
    fun toSearchablePdf(onDone: (File) -> Unit) = viewModelScope.launch {
        busy = true; busyText = "Creando el PDF con texto…"
        try {
            val out = files.newExportFile("${base()} (con texto).pdf")
            withContext(Dispatchers.IO) {
                val pdf = sourcePdf
                if (pdf != null) {
                    tools.addTextLayer(pdf, null, out, pages.withIndex().associate { (i, p) -> i to p.lines })
                } else {
                    val plain = files.newTempFile(".pdf")
                    tools.imagesToPdf(sourcePhotos, plain)
                    tools.addTextLayer(plain, null, out, pages.withIndex().associate { (i, p) -> i to p.lines.map { photoLineOnA4(it, p.size) } })
                    plain.delete()
                }
            }
            output = out to DocType.PDF
            onDone(out)
        } catch (e: Exception) { error = e.message } finally { busy = false }
    }
}

@Composable
fun OcrScreen(app: AppViewModel, screen: Screen.Ocr) {
    val vm: OcrViewModel = viewModel()
    val context = LocalContext.current
    val c = AppTheme.colors
    val color = ToolColors.Ocr
    LaunchedEffect(screen.input) {
        val f = screen.input
        if (f != null && vm.sourceName == null) {
            if (f.type == DocType.PDF) vm.readPdf(f) else vm.readPhotos(listOf(f.file), f.name)
        }
    }
    var pendingPhoto by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingPhoto
        if (ok && f != null && f.length() > 0) vm.readPhotos(listOf(f), "Foto de la cámara")
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { if (it.isNotEmpty()) vm.readUris(it) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.readUris(listOf(u)) }

    ToolPage("Leer texto", color, Icons.Filled.TextSnippet, "Leer texto de fotos",
        "Saca el texto de una foto o de un PDF escaneado para copiarlo o editarlo.", onBack = { app.back() },
        busy = vm.busy, busyText = vm.busyText, progress = vm.progress.takeIf { it > 0f && vm.pages.isNotEmpty() }) {

        if (vm.pages.isEmpty()) {
            Text("¿De dónde quieres leer?", style = MaterialTheme.typography.titleMedium, color = c.ink)
            SourceOption(Icons.Filled.PhotoLibrary, "Fotos de la galería", "Capturas, apuntes, carteles, recibos…", color) { photos.launch("image/*") }
            SourceOption(Icons.Filled.CameraAlt, "Tomar una foto", "Apunta a la hoja con buena luz y de frente", color) {
                val f = vm.files.newExportFile("foto.jpg"); pendingPhoto = f
                runCatching { camera.launch(vm.files.uriFor(f)) }.onFailure { vm.error = "No se encontró una app de cámara." }
            }
            SourceOption(Icons.Filled.PictureAsPdf, "Un PDF escaneado", "Lee cada página y puede hacerlo buscable", color) { pdf.launch(arrayOf(Mime.PDF)) }
            Text("Funciona sin internet. Lee letras latinas (español, inglés, portugués, francés…).",
                style = MaterialTheme.typography.bodySmall, color = c.muted)
        } else {
            // Las páginas con las líneas encontradas marcadas
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((i, p) in vm.pages.withIndex()) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(if (vm.pages.size == 1) 300.dp else 180.dp)
                        .aspectRatio(p.preview.width.toFloat() / p.preview.height)
                        .border(1.dp, c.line, RoundedCornerShape(10.dp)).background(Color.White, RoundedCornerShape(10.dp))) {
                        Image(p.preview.asImageBitmap(), "Página ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Canvas(Modifier.fillMaxSize()) {
                            for (l in p.lines) drawRect(color.copy(alpha = 0.22f), Offset(l.x * size.width, l.y * size.height),
                                Size(l.w * size.width, l.h * size.height))
                        }
                    }
                    if (vm.pages.size > 1) Text("Página ${i + 1}", style = MaterialTheme.typography.labelMedium, color = c.muted)
                }
            }
            val words = remember(vm.text) { vm.text.split(Regex("\\s+")).count { it.isNotBlank() } }
            ToolCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Texto encontrado", style = MaterialTheme.typography.titleMedium, color = c.ink)
                        Text("$words palabras · ${vm.sourceName ?: ""}", style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1)
                    }
                    TextButton(onClick = { copy(context, vm.text) }) { Icon(Icons.Filled.ContentCopy, null); Text(" Copiar") }
                }
                OutlinedTextField(vm.text, { vm.text = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 420.dp),
                    textStyle = MaterialTheme.typography.bodyMedium)
                Text("Puedes corregir el texto aquí antes de copiarlo o guardarlo.", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { vm.toDocument { app.record(it, it.name, DocType.DOCX, "Texto leído") } }, Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Filled.Description, null); Text(" Documento")
                }
                FilledTonalButton(onClick = { vm.toSearchablePdf { app.record(it, it.name, DocType.PDF, "Con texto") } },
                    Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Filled.ManageSearch, null); Text(" PDF buscable")
                }
            }
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.text), "Compartir texto")) }
            }, Modifier.fillMaxWidth()) { Icon(Icons.Filled.Share, null, tint = color); Text(" Compartir el texto", color = c.ink) }
            vm.output?.let { (f, t) ->
                ResultCard(f, t, title = if (t == DocType.DOCX) "Documento creado" else "PDF con texto creado",
                    onOpenHere = { app.openLocal(LocalFile(f, f.name, t), if (t == DocType.DOCX) "Texto leído" else "Con texto") },
                    openHereLabel = if (t == DocType.DOCX) "Editar en Escribe" else "Abrir")
            }
            TextButton(onClick = { photos.launch("image/*") }) { Text("Leer otra foto o PDF", color = color) }
        }
    }
    ErrorDialog(vm.error) { vm.error = null }
}

@Composable
private fun SourceOption(icon: ImageVector, title: String, detail: String, color: Color, onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, color = c.card, shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(color.copy(alpha = if (c.isDark) 0.3f else 0.1f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color)
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Texto", text))
    android.widget.Toast.makeText(context, "Texto copiado", android.widget.Toast.LENGTH_SHORT).show()
}
