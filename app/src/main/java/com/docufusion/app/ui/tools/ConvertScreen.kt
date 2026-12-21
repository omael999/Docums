package com.docufusion.app.ui.tools

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.PdfTool
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.io.Mime
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfToDocx
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Conversiones que se hacen dentro de esta pantalla (las demás abren su herramienta). */
enum class ConvertMode { PDF_TO_WORD, PDF_TO_IMAGES }

class ConvertViewModel(app: Application) : AndroidViewModel(app) {
    val files = app.fileStore
    private val tools = PdfTools(files.tempDir)
    var mode by mutableStateOf<ConvertMode?>(null)
    var input by mutableStateOf<LocalFile?>(null); private set
    var pages by mutableStateOf(0); private set
    var hiRes by mutableStateOf(false)
    var busy by mutableStateOf(false); private set
    var busyText by mutableStateOf(""); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    var word by mutableStateOf<File?>(null); private set
    val images = mutableStateListOf<File>()
    val thumbs = mutableStateListOf<Bitmap>()
    var savedMsg by mutableStateOf<String?>(null)

    fun open(m: ConvertMode) { mode = m; input = null; word = null; images.clear(); thumbs.clear(); savedMsg = null }

    fun pick(uri: Uri) = viewModelScope.launch {
        try {
            val f = files.import(uri)
            if (f.type != DocType.PDF) { error = "Elige un archivo PDF"; return@launch }
            input = f; word = null; images.clear(); thumbs.clear(); savedMsg = null
            pages = withContext(Dispatchers.IO) { pdfPageCount(f.file) }
        } catch (e: Exception) { error = e.message }
    }

    fun toWord(onDone: (File) -> Unit) = viewModelScope.launch {
        val f = input ?: return@launch
        busy = true; busyText = "Convirtiendo a Word…"; progress = 0f
        try {
            val out = files.newExportFile(f.name.substringBeforeLast('.') + ".docx")
            val r = withContext(Dispatchers.IO) { PdfToDocx.convert(tools, f.file, null, out) }
            if (!r.hasText) error = "Este PDF parece escaneado: sus páginas se pasaron como imágenes. Usa «Leer texto» para sacar el texto."
            word = out; onDone(out)
        } catch (e: PdfPasswordRequiredException) {
            error = "Este PDF tiene contraseña. Quítala primero con «Quitar contraseña»."
        } catch (e: Exception) { error = e.message ?: "No se pudo convertir" } finally { busy = false }
    }

    fun toImages() = viewModelScope.launch {
        val f = input ?: return@launch
        busy = true; progress = 0f; images.clear(); thumbs.clear(); savedMsg = null
        try {
            val n = pages.coerceAtLeast(1)
            val base = f.name.substringBeforeLast('.')
            val width = if (hiRes) 1820 else 1240          // ~220 o ~150 ppp en una hoja A4
            for (i in 0 until n) {
                busyText = "Creando la imagen ${i + 1} de $n…"
                val (file, thumb) = withContext(Dispatchers.IO) {
                    val bmp = renderPdfPage(f.file, i, width)
                    val out = saveJpeg(bmp, files.newExportFile("$base - página ${i + 1}.jpg"), 90)
                    val k = 360f / bmp.width
                    val t = Bitmap.createScaledBitmap(bmp, 360, (bmp.height * k).toInt().coerceAtLeast(1), true)
                    bmp.recycle(); out to t
                }
                images += file; thumbs += thumb
                progress = (i + 1f) / n
            }
        } catch (e: Exception) {
            error = "No se pudo convertir: ${e.message ?: "¿el PDF tiene contraseña?"}"
        } catch (e: OutOfMemoryError) { error = "Memoria insuficiente." } finally { busy = false }
    }

    fun saveAll() = viewModelScope.launch {
        val album = input?.name?.substringBeforeLast('.') ?: "PDF"
        val ok = withContext(Dispatchers.IO) { images.count { saveToGallery(getApplication(), it, album) } }
        savedMsg = if (ok == images.size) "$ok imágenes guardadas en Galería › Imágenes › Docums › $album"
        else "Se guardaron $ok de ${images.size} imágenes."
    }
}

@Composable
fun ConvertScreen(app: AppViewModel) {
    val vm: ConvertViewModel = viewModel()
    val context = LocalContext.current
    val c = AppTheme.colors
    val color = ToolColors.Convert
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.pick(u) }
    BackHandler(enabled = vm.mode != null) { vm.mode = null }

    val mode = vm.mode
    ToolPage(
        when (mode) { ConvertMode.PDF_TO_WORD -> "PDF a Word"; ConvertMode.PDF_TO_IMAGES -> "PDF a imágenes"; null -> "Convertir" },
        color, Icons.Filled.SwapHoriz,
        when (mode) { ConvertMode.PDF_TO_WORD -> "De PDF a Word"; ConvertMode.PDF_TO_IMAGES -> "De PDF a imágenes"; null -> "Convertir archivos" },
        when (mode) {
            ConvertMode.PDF_TO_WORD -> "Recupera el texto, las tablas y las imágenes para editarlo en Escribe."
            ConvertMode.PDF_TO_IMAGES -> "Una imagen JPG por página, para compartir o subir a redes."
            null -> "Pasa tus documentos de un formato a otro en segundos."
        },
        onBack = { if (mode != null) vm.mode = null else app.back() },
        busy = vm.busy, busyText = vm.busyText, progress = vm.progress.takeIf { it > 0f },
    ) {
        when (mode) {
            null -> {
                ConvertOption(listOf(DocType.DOCX, DocType.XLSX, DocType.PPTX), DocType.PDF, "Word, Excel o PowerPoint a PDF",
                    "También .odt, .doc, .xls y .ppt") { app.push(Screen.Tool(PdfTool.TO_PDF)) }
                ConvertOption(listOf(DocType.PDF), DocType.DOCX, "PDF a Word", "Para cambiar el texto libremente") { vm.open(ConvertMode.PDF_TO_WORD) }
                ConvertOption(listOf(DocType.PDF), DocType.IMAGE, "PDF a imágenes", "Una foto JPG por página") { vm.open(ConvertMode.PDF_TO_IMAGES) }
                ConvertOption(listOf(DocType.IMAGE), DocType.PDF, "Imágenes a PDF", "Fotos o capturas en un solo PDF") { app.push(Screen.Tool(PdfTool.IMAGES_TO_PDF)) }
                ConvertOption(listOf(DocType.IMAGE), DocType.DOCX, "Foto a texto", "Saca el texto de una foto (OCR)") { app.push(Screen.Ocr()) }
                ConvertOption(listOf(DocType.PDF), DocType.PDF, "PDF más ligero", "Comprime las fotos del PDF") { app.push(Screen.Compress()) }
            }
            else -> {
                val f = vm.input
                ChosenFile(f?.name, DocType.PDF, f?.let { fileDetail(it.file, vm.pages) }, "Ningún PDF elegido", "Elegir PDF") {
                    pick.launch(arrayOf(Mime.PDF))
                }
                if (f != null) when (mode) {
                    ConvertMode.PDF_TO_WORD -> {
                        Button(onClick = { vm.toWord { app.record(it, it.name, DocType.DOCX, "De PDF") } }, Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
                            Text("Convertir a Word", style = MaterialTheme.typography.titleMedium)
                        }
                        vm.word?.let { w ->
                            ResultCard(w, DocType.DOCX, title = "Documento de Word listo",
                                onOpenHere = { app.openLocal(LocalFile(w, w.name, DocType.DOCX), "De PDF") }, openHereLabel = "Editar en Escribe")
                        }
                    }
                    ConvertMode.PDF_TO_IMAGES -> {
                        ToolCard("Calidad") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!vm.hiRes, { vm.hiRes = false }, label = { Text("Normal · 150 ppp") })
                                FilterChip(vm.hiRes, { vm.hiRes = true }, label = { Text("Alta · 220 ppp") })
                            }
                        }
                        Button(onClick = { vm.toImages() }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
                            Text("Crear ${vm.pages} imagen${if (vm.pages == 1) "" else "es"}", style = MaterialTheme.typography.titleMedium)
                        }
                        if (vm.images.isNotEmpty() && !vm.busy) {
                            ToolCard("${vm.images.size} imágenes creadas") {
                                for (row in vm.thumbs.chunked(3)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (t in row) Image(t.asImageBitmap(), null, Modifier.weight(1f).aspectRatio(t.width.toFloat() / t.height)
                                        .border(1.dp, c.line, RoundedCornerShape(8.dp)), contentScale = ContentScale.Fit)
                                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                                Button(onClick = { vm.saveAll() }, Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
                                    Icon(Icons.Filled.PhotoLibrary, null); Text(" Guardar en la Galería")
                                }
                                OutlinedButton(onClick = { runCatching { context.startActivity(vm.files.shareIntent(vm.images.toList(), "image/jpeg")) } },
                                    Modifier.fillMaxWidth()) { Icon(Icons.Filled.Share, null, tint = color); Text(" Compartir todas", color = c.ink) }
                                vm.savedMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = color) }
                            }
                        }
                    }
                }
            }
        }
    }
    ErrorDialog(vm.error) { vm.error = null }
}

/** Opción de conversión: insignias de origen → destino, título y detalle. */
@Composable
private fun ConvertOption(from: List<DocType>, to: DocType, title: String, detail: String, onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, color = c.card, shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(118.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(if (from.size > 1) 58.dp else 34.dp).height(34.dp)) {
                    for ((i, t) in from.withIndex()) TypeBadge(t, Modifier.padding(start = (i * 12).dp), size = 34)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = c.muted, modifier = Modifier.padding(horizontal = 6.dp).size(18.dp))
                TypeBadge(to, size = 34)
            }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
    }
}
