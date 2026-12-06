package com.docufusion.app.ui.pdf

import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.AppColors
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.app.ui.theme.forDocument
import com.docufusion.app.ui.theme.highlightFor
import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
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
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.PasswordDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.common.parsePageRanges
import com.docufusion.app.ui.merge.SwitchRow
import com.docufusion.app.ui.theme.DocColors
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfTools
import com.docufusion.core.pdf.StampPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ToolViewModel(app: Application) : AndroidViewModel(app) {
    val files = app.fileStore
    val tools = PdfTools(files.tempDir)

    var input by mutableStateOf<LocalFile?>(null); private set
    var pageCount by mutableStateOf(0); private set
    var password by mutableStateOf<String?>(null); private set
    var needsPassword by mutableStateOf(false)
    var busy by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    val results = mutableStateListOf<File>()
    val images = mutableStateListOf<LocalFile>()

    fun setInput(f: LocalFile, pw: String? = null) {
        input = f; results.clear()
        viewModelScope.launch {
            try {
                pageCount = withContext(Dispatchers.IO) { tools.pageCount(f.file, pw) }
                password = pw; needsPassword = false
            } catch (e: PdfPasswordRequiredException) {
                if (pw != null) error = "Contraseña incorrecta"
                needsPassword = true
            } catch (e: Exception) { error = e.message }
        }
    }

    fun pick(uri: Uri) = viewModelScope.launch {
        busy = true
        try {
            val f = files.import(uri)
            if (f.type != DocType.PDF) error = "Elige un archivo PDF" else setInput(f)
        } catch (e: Exception) { error = e.message } finally { busy = false }
    }

    /** Documento a convertir a PDF (Escribe, Calcula, Presenta u otro formato compatible). */
    var docInput by mutableStateOf<LocalFile?>(null)

    fun pickDocument(uri: Uri) = viewModelScope.launch {
        busy = true
        try {
            val f = files.import(uri)
            if (f.type == DocType.PDF || f.type == DocType.IMAGE || f.type == DocType.UNKNOWN) error = "Elige un documento de texto, una hoja de cálculo o una presentación"
            else { docInput = f; results.clear() }
        } catch (e: Exception) { error = e.message } finally { busy = false }
    }

    fun addImages(uris: List<Uri>) = viewModelScope.launch {
        busy = true
        try { for (u in uris) images.add(files.import(u)) } catch (e: Exception) { error = e.message } finally { busy = false }
    }

    fun run(outName: String, onDone: (List<File>) -> Unit, op: suspend (File?) -> List<File>) {
        viewModelScope.launch {
            busy = true; progress = 0f
            try {
                val out = withContext(Dispatchers.IO) { op(input?.file) }
                results.clear(); results.addAll(out)
                onDone(out)
            } catch (e: PdfPasswordRequiredException) {
                needsPassword = true
            } catch (e: OutOfMemoryError) {
                error = "Memoria insuficiente."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally { busy = false }
        }
    }

    fun out(name: String) = files.newExportFile(name)
    fun baseName() = input?.name?.substringBeforeLast('.') ?: "documento"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreen(app: AppViewModel, screen: Screen.Tool) {
    com.docufusion.app.ui.common.WhiteStatusBarIcons()
    val vm: ToolViewModel = viewModel(key = "tool:${screen.tool}:${screen.input?.file?.absolutePath}")
    val tool = screen.tool
    LaunchedEffect(screen) {
        if (tool == PdfTool.TO_PDF) { if (screen.input != null && vm.docInput == null) vm.docInput = screen.input }
        else if (vm.input == null && screen.input != null) {
            if (screen.input.type == DocType.IMAGE) { if (vm.images.isEmpty()) vm.images.add(screen.input) } else vm.setInput(screen.input)
        }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.pick(uri) }
    val record: (List<File>) -> Unit = { list ->
        list.take(1).forEach { app.record(it, it.name, DocType.PDF, tool.done) }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = DocType.PDF.bar(), titleContentColor = Color.White,
                navigationIconContentColor = Color.White),
            navigationIcon = { IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            title = { Text(tool.title) },
        )
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tool.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tool == PdfTool.IMAGES_TO_PDF) {
                ImagesToPdf(vm, record)
            } else if (tool == PdfTool.TO_PDF) {
                DocToPdf(vm, record)
            } else {
                val input = vm.input
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(DocType.PDF, size = 36)
                    Text(input?.name?.let { "$it · ${vm.pageCount} pág." } ?: "Ningún PDF elegido",
                        Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OutlinedButton(onClick = { pickPdf.launch(arrayOf(Mime.PDF)) }) { Text(if (input == null) "Elegir PDF" else "Cambiar") }
                }
                if (input != null && !vm.needsPassword) {
                    when (tool) {
                        PdfTool.ORGANIZE -> LaunchedEffect(input) { app.back(); app.openLocal(input) }
                        PdfTool.FILL_SIGN -> LaunchedEffect(input) { app.back(); app.push(Screen.PdfSign(input.file, input.name, input.sourceUri)) }
                        PdfTool.PAGE_NUMBERS -> PageNumbers(vm, record)
                        PdfTool.WATERMARK -> Watermark(vm, record)
                        PdfTool.SIGNATURE -> Signature(vm, record)
                        PdfTool.EXTRACT -> Extract(vm, record)
                        PdfTool.SPLIT -> Split(vm, record)
                        PdfTool.PROTECT -> Protect(vm, record)
                        PdfTool.UNLOCK -> Unlock(vm, record)
                        PdfTool.IMAGES_TO_PDF, PdfTool.TO_PDF -> {}
                    }
                }
            }
            Results(vm, app)
        }
        BusyOverlay(vm.busy)
    }
    ErrorDialog(vm.error) { vm.error = null }
    if (vm.needsPassword && vm.input != null) {
        PasswordDialog(vm.input!!.name, onConfirm = { vm.setInput(vm.input!!, it) }, onDismiss = { vm.needsPassword = false })
    }
}

@Composable
private fun PositionChips(value: StampPosition, onChange: (StampPosition) -> Unit) {
    val labels = mapOf(StampPosition.BOTTOM_CENTER to "Abajo centro", StampPosition.BOTTOM_RIGHT to "Abajo derecha",
        StampPosition.TOP_CENTER to "Arriba centro", StampPosition.TOP_RIGHT to "Arriba derecha", StampPosition.CENTER to "Centro")
    Row(Modifier.fillMaxWidth().horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((p, l) in labels) FilterChip(selected = value == p, onClick = { onChange(p) }, label = { Text(l) })
    }
}

@Composable
private fun Modifier.horizontalScrollCompat() = this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
private fun PageNumbers(vm: ToolViewModel, record: (List<File>) -> Unit) {
    var format by remember { mutableStateOf("Página {n} de {total}") }
    var pos by remember { mutableStateOf(StampPosition.BOTTOM_CENTER) }
    var size by remember { mutableFloatStateOf(10f) }
    var start by remember { mutableStateOf("1") }
    OutlinedTextField(format, { format = it }, label = { Text("Formato ({n} = página, {total} = total)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(start, { start = it.filter(Char::isDigit).take(4) }, label = { Text("Empezar en") })
    Text("Tamaño: ${size.toInt()} pt"); Slider(size, { size = it }, valueRange = 6f..24f)
    PositionChips(pos) { pos = it }
    Button(onClick = {
        vm.run("", record) { f -> listOf(vm.out("${vm.baseName()} (numerado).pdf").also {
            vm.tools.addPageNumbers(f!!, vm.password, it, format, pos, size, start.toIntOrNull() ?: 1) }) }
    }, Modifier.fillMaxWidth()) { Text("Añadir números") }
}

@Composable
private fun Watermark(vm: ToolViewModel, record: (List<File>) -> Unit) {
    var text by remember { mutableStateOf("CONFIDENCIAL") }
    var opacity by remember { mutableFloatStateOf(0.18f) }
    var color by remember { mutableStateOf(0xC00000) }
    OutlinedTextField(text, { text = it }, label = { Text("Texto") }, modifier = Modifier.fillMaxWidth())
    Text("Opacidad: ${(opacity * 100).toInt()} %"); Slider(opacity, { opacity = it }, valueRange = 0.05f..0.8f)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((c, l) in listOf(0xC00000 to "Rojo", 0x808080 to "Gris", 0x2B579A to "Azul", 0x000000 to "Negro")) {
            FilterChip(selected = color == c, onClick = { color = c }, label = { Text(l) })
        }
    }
    Button(onClick = {
        vm.run("", record) { f -> listOf(vm.out("${vm.baseName()} (marca de agua).pdf").also {
            vm.tools.addWatermark(f!!, vm.password, it, text, opacity, 45.0, color) }) }
    }, Modifier.fillMaxWidth(), enabled = text.isNotBlank()) { Text("Aplicar marca de agua") }
}

@Composable
private fun Signature(vm: ToolViewModel, record: (List<File>) -> Unit) {
    var image by remember { mutableStateOf<LocalFile?>(null) }
    var page by remember { mutableStateOf(vm.pageCount.toString()) }
    var pos by remember { mutableStateOf(StampPosition.BOTTOM_RIGHT) }
    var width by remember { mutableFloatStateOf(0.3f) }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { image = runCatching { vm.files.import(uri) }.getOrNull() }
    }
    Text("Consejo: usa una imagen PNG con fondo transparente para que la firma se vea natural.",
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
        Text(image?.name ?: "Elegir imagen de la firma")
    }
    OutlinedTextField(page, { page = it.filter(Char::isDigit).take(5) }, label = { Text("Página (1-${vm.pageCount})") })
    Text("Ancho: ${(width * 100).toInt()} % de la página"); Slider(width, { width = it }, valueRange = 0.1f..0.9f)
    PositionChips(pos) { pos = it }
    Button(onClick = {
        val img = image ?: return@Button
        vm.run("", record) { f -> listOf(vm.out("${vm.baseName()} (firmado).pdf").also {
            vm.tools.stampImage(f!!, vm.password, it, img.file, (page.toIntOrNull() ?: 1) - 1, pos, width) }) }
    }, Modifier.fillMaxWidth(), enabled = image != null) { Text("Estampar") }
}

@Composable
private fun Extract(vm: ToolViewModel, record: (List<File>) -> Unit) {
    var ranges by remember { mutableStateOf("1-${vm.pageCount.coerceAtLeast(1)}") }
    val parsed = parsePageRanges(ranges, vm.pageCount)
    OutlinedTextField(ranges, { ranges = it }, label = { Text("Páginas (ej. 1-3, 5, 8-9)") },
        isError = parsed == null, modifier = Modifier.fillMaxWidth())
    Button(onClick = {
        val pages = parsed ?: return@Button
        vm.run("", record) { f -> listOf(vm.out("${vm.baseName()} (páginas).pdf").also { vm.tools.extract(f!!, vm.password, pages, it) }) }
    }, Modifier.fillMaxWidth(), enabled = parsed != null) { Text("Extraer ${parsed?.size ?: 0} páginas") }
}

@Composable
private fun Split(vm: ToolViewModel, record: (List<File>) -> Unit) {
    Button(onClick = {
        vm.run("", record) { f ->
            val dir = vm.out("x").parentFile!!
            vm.tools.splitEachPage(f!!, vm.password, dir, vm.baseName())
        }
    }, Modifier.fillMaxWidth()) { Text("Crear ${vm.pageCount} archivos") }
}

@Composable
private fun Protect(vm: ToolViewModel, record: (List<File>) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var print by remember { mutableStateOf(true) }
    var copy by remember { mutableStateOf(false) }
    OutlinedTextField(pw, { pw = it }, label = { Text("Contraseña para abrir") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(pw2, { pw2 = it }, label = { Text("Repite la contraseña") }, singleLine = true, isError = pw2.isNotEmpty() && pw != pw2,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    SwitchRow("Permitir imprimir", print) { print = it }
    SwitchRow("Permitir copiar texto", copy) { copy = it }
    Button(onClick = {
        vm.run("", record) { f -> listOf(vm.out("${vm.baseName()} (protegido).pdf").also {
            vm.tools.protect(f!!, vm.password, it, pw, "", print, copy) }) }
    }, Modifier.fillMaxWidth(), enabled = pw.length >= 4 && pw == pw2) { Text("Proteger") }
    Text("Guarda bien la contraseña: sin ella no se podrá abrir el PDF.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Unlock(vm: ToolViewModel, record: (List<File>) -> Unit) {
    if (vm.password == null) {
        Text("Este PDF no tiene contraseña de apertura. Se guardará una copia sin restricciones de permisos.")
    }
    Button(onClick = {
        vm.run("", record) { f -> listOf(vm.out("${vm.baseName()} (sin contraseña).pdf").also {
            vm.tools.removePassword(f!!, vm.password ?: "", it) }) }
    }, Modifier.fillMaxWidth()) { Text("Quitar protección") }
}

@Composable
private fun ImagesToPdf(vm: ToolViewModel, record: (List<File>) -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) vm.addImages(uris)
    }
    for ((i, img) in vm.images.withIndex()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}.", Modifier.padding(end = 8.dp))
            TypeBadge(DocType.IMAGE, size = 30)
            Text(img.name, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { if (i > 0) { val t = vm.images[i]; vm.images[i] = vm.images[i - 1]; vm.images[i - 1] = t } }) {
                Icon(Icons.Filled.KeyboardArrowUp, "Subir")
            }
            IconButton(onClick = { if (i < vm.images.size - 1) { val t = vm.images[i]; vm.images[i] = vm.images[i + 1]; vm.images[i + 1] = t } }) {
                Icon(Icons.Filled.KeyboardArrowDown, "Bajar")
            }
            IconButton(onClick = { vm.images.removeAt(i) }) { Icon(Icons.Filled.Close, "Quitar") }
        }
    }
    OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
        Text("Añadir imágenes")
    }
    Button(onClick = {
        vm.run("", record) { _ ->
            listOf(vm.out("Imagenes_${System.currentTimeMillis() / 1000}.pdf").also { vm.tools.imagesToPdf(vm.images.map { i -> i.file }, it) })
        }
    }, Modifier.fillMaxWidth(), enabled = vm.images.isNotEmpty()) { Text("Crear PDF con ${vm.images.size} imágenes") }
}

@Composable
private fun DocToPdf(vm: ToolViewModel, record: (List<File>) -> Unit) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.pickDocument(uri) }
    val input = vm.docInput
    Row(verticalAlignment = Alignment.CenterVertically) {
        TypeBadge(input?.type ?: DocType.DOCX, size = 36)
        Text(input?.name ?: "Ningún documento elegido", Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        OutlinedButton(onClick = {
            pick.launch(arrayOf(Mime.DOCX, Mime.of(DocType.XLSX), Mime.of(DocType.PPTX), *com.docufusion.app.io.Converter.MIMES))
        }) { Text(if (input == null) "Elegir documento" else "Cambiar") }
    }
    Button(onClick = {
        val f = vm.docInput ?: return@Button
        vm.run("", record) { _ -> listOf(com.docufusion.app.io.OfficePdf.convert(context.applicationContext, vm.files, f)) }
    }, Modifier.fillMaxWidth(), enabled = input != null) { Text("Convertir a PDF") }
}

@Composable
private fun Results(vm: ToolViewModel, app: AppViewModel) {
    val context = LocalContext.current
    val list = vm.results
    if (list.isEmpty()) return
    if (list.size == 1) {
        val f = list[0]
        ResultCard(f, DocType.PDF, onOpenHere = { app.openLocal(LocalFile(f, f.name, DocType.PDF)) }, openHereLabel = "Ver páginas")
        return
    }
    // Varios archivos (dividir): compartir todos o guardarlos en una carpeta.
    val store = (context.applicationContext as Application).fileStore
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<String?>(null) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            saved = runCatching {
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                for (f in list) {
                    val target = DocumentsContract.createDocument(context.contentResolver, parent, Mime.PDF, f.name) ?: continue
                    store.exportTo(f, target)
                }
                "${list.size} archivos guardados"
            }.getOrElse { "No se pudo guardar: ${it.message}" }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${list.size} archivos creados", style = MaterialTheme.typography.titleMedium)
        Button(onClick = { folder.launch(null) }, Modifier.fillMaxWidth()) { Text("Guardar en una carpeta…") }
        OutlinedButton(onClick = { context.startActivity(store.shareIntent(list, Mime.PDF)) }, Modifier.fillMaxWidth()) { Text("Compartir todos") }
        saved?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
    }
}
