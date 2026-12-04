package com.docufusion.app.ui.viewer

import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.AppColors
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.app.ui.theme.forDocument
import com.docufusion.app.ui.theme.highlightFor
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import com.docufusion.app.recentStore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.Mime
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.theme.color
import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.SheetData
import com.docufusion.core.office.Slide
import com.docufusion.core.office.SlideItem
import com.docufusion.core.office.XlsxBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class ViewerViewModel(app: Application) : AndroidViewModel(app) {
    var deck by mutableStateOf<PptxDeck?>(null); private set
    var book by mutableStateOf<XlsxBook?>(null); private set
    var error by mutableStateOf<String?>(null)
    var sheetIndex by mutableIntStateOf(0)
    /** Sube con cada cambio para que la interfaz vuelva a leer. */
    var version by mutableIntStateOf(0); private set
    var dirty by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false); private set
    private var loaded: String? = null
    private var title = "documento"
    private var type = DocType.PPTX
    var uri: Uri? = null; private set
    private val lock = Mutex()   // los lectores no son seguros entre hilos
    private val slides = LruCache<Int, Slide>(40)
    private val sheets = LruCache<Int, SheetData>(4)
    private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(file: File, type: DocType, name: String, uri: Uri?) {
        if (loaded == file.absolutePath) return
        loaded = file.absolutePath
        this.title = name; this.type = type; this.uri = uri
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (type == DocType.PPTX) deck = PptxDeck.open(file) else book = XlsxBook.open(file)
                }
            } catch (e: Exception) { error = "No se pudo abrir: ${e.message}" }
        }
    }

    suspend fun slide(i: Int): Slide? = slides.get(i) ?: withContext(Dispatchers.IO) {
        lock.withLock { runCatching { deck?.readSlide(i) }.getOrNull()?.also { slides.put(i, it) } }
    }

    suspend fun sheet(i: Int): SheetData? = sheets.get(i) ?: withContext(Dispatchers.IO) {
        lock.withLock { runCatching { book?.readSheet(i) }.onFailure { error = it.message }.getOrNull()?.also { sheets.put(i, it) } }
    }

    suspend fun bitmap(part: String): Bitmap? = bitmaps.get(part) ?: withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching {
                val bytes = deck!!.readPart(part)
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1
                while (maxOf(o.outWidth, o.outHeight) / s > 1400) s *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()?.also { bitmaps.put(part, it) }
        }
    }

    private fun changed() { version++; dirty = true }

    private fun edit(block: () -> Unit) {
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { lock.withLock { block() } }; changed() }
            catch (e: Exception) { error = e.message ?: e.toString() }
        }
    }

    // Excel
    suspend fun cellInput(sheet: Int, col: Int, row: Int): String =
        withContext(Dispatchers.IO) { lock.withLock { book?.cellInput(sheet, col, row) ?: "" } }
    fun setCell(sheet: Int, col: Int, row: Int, input: String) = edit { book?.setCell(sheet, col, row, input); sheets.remove(sheet) }

    // PowerPoint
    fun setText(slide: Int, shapeId: String, text: String) = edit { deck?.setShapeText(slide, shapeId, text); slides.evictAll() }
    fun duplicateSlide(i: Int) = edit { deck?.duplicateSlide(i); slides.evictAll() }
    fun deleteSlide(i: Int) = edit { deck?.deleteSlide(i); slides.evictAll() }
    fun moveSlide(i: Int, d: Int) = edit { deck?.moveSlide(i, d); slides.evictAll() }

    /** Guarda en un archivo de la app y, si se indica, también en [target] (el original o "Guardar como"). */
    fun save(target: Uri?, onSaved: (File) -> Unit) {
        val store = getApplication<Application>().fileStore
        viewModelScope.launch {
            busy = true
            try {
                val f = withContext(Dispatchers.IO) {
                    lock.withLock {
                        val out = store.newExportFile(title)
                        out.outputStream().buffered().use { os -> deck?.save(os) ?: book?.save(os) }
                        out
                    }
                }
                if (target != null) { store.exportTo(f, target); uri = target; runCatching { store.tryPersistPermission(target) } }
                dirty = false
                message = if (target != null) "Guardado" else "Guardado en la app; usa \"Guardar como…\" para elegir dónde"
                onSaved(f)
            } catch (e: Exception) {
                error = "No se pudo guardar: ${e.message}"
            } finally { busy = false }
        }
    }

    override fun onCleared() { deck?.close(); book?.close(); bitmaps.evictAll() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeViewerScreen(app: AppViewModel, screen: Screen.Viewer) {
    com.docufusion.app.ui.common.WhiteStatusBarIcons()
    val vm: ViewerViewModel = viewModel(key = "viewer:" + screen.file.absolutePath)
    LaunchedEffect(screen) { vm.load(screen.file, screen.type, screen.name, screen.uri) }
    val context = LocalContext.current
    val store = (context.applicationContext as Application).fileStore
    var presenting by remember { mutableStateOf<Int?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) { vm.message?.let { snackbar.showSnackbar(it); vm.message = null } }
    val record: (File) -> Unit = { app.record(it, screen.name, screen.type, "Editado", vm.uri) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Mime.of(screen.type))) { u ->
        if (u != null) vm.save(u, record)
    }
    fun save() = if (vm.uri != null) vm.save(vm.uri, record) else saveAs.launch(screen.name)
    BackHandler {
        when {
            presenting != null -> presenting = null
            vm.dirty -> confirmExit = true
            else -> app.back()
        }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("¿Guardar los cambios?") },
        confirmButton = { Button(onClick = { confirmExit = false; save() }) { Text("Guardar") } },
        dismissButton = {
            Row {
                TextButton(onClick = { confirmExit = false; app.back() }) { Text("Descartar") }
                TextButton(onClick = { confirmExit = false }) { Text("Cancelar") }
            }
        },
    )

    val deck = vm.deck
    if (presenting != null && deck != null) {
        PresentMode(vm, deck, presenting!!) { presenting = null }
        return
    }
    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = screen.type.bar(), titleContentColor = Color.White,
                navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
            navigationIcon = { IconButton(onClick = { if (vm.dirty) confirmExit = true else app.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            title = {
                Column {
                    Text(screen.name + if (vm.dirty) " •" else "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(deck?.let { "${it.slideCount} diapositivas" } ?: vm.book?.let { "${it.sheets.size} hojas" } ?: "Cargando…",
                        style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
                }
            },
            actions = {
                if (deck != null) IconButton(onClick = { presenting = 0 }) { Icon(Icons.Filled.PlayArrow, "Presentar") }
                IconButton(onClick = { save() }) { Icon(Icons.Filled.Save, "Guardar") }
                IconButton(onClick = {
                    val f = store.newExportFile(screen.name); screen.file.copyTo(f, overwrite = true)
                    context.startActivity(store.shareIntent(listOf(f), Mime.of(screen.type)))
                }) { Icon(Icons.Filled.Share, "Compartir") }
            },
        )
    }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                deck != null -> SlideList(vm, deck) { presenting = it }
                vm.book != null -> SheetView(vm, vm.book!!)
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            if (vm.busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
    ErrorDialog(vm.error) { vm.error = null; app.back() }
}

// ---------------------------------------------------------------------- PowerPoint

@Composable
private fun SlideList(vm: ViewerViewModel, deck: PptxDeck, onPresent: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().background(AppTheme.colors.workspace), contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items((0 until deck.slideCount).toList(), key = { "$it-${vm.version}" }) { i ->
            val slide by produceState<Slide?>(null, i, vm.version) { value = vm.slide(i) }
            var menu by remember { mutableStateOf(false) }
            var editing by remember { mutableStateOf<SlideItem.Text?>(null) }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Diapositiva ${i + 1}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.muted)
                    IconButton(onClick = { onPresent(i) }) { Icon(Icons.Filled.PlayArrow, "Presentar desde aquí") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opciones de la diapositiva") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Duplicar") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                                onClick = { menu = false; vm.duplicateSlide(i) })
                            DropdownMenuItem(text = { Text("Subir") }, leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, null) },
                                enabled = i > 0, onClick = { menu = false; vm.moveSlide(i, -1) })
                            DropdownMenuItem(text = { Text("Bajar") }, leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, null) },
                                enabled = i < deck.slideCount - 1, onClick = { menu = false; vm.moveSlide(i, 1) })
                            DropdownMenuItem(text = { Text("Eliminar") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                enabled = deck.slideCount > 1, onClick = { menu = false; vm.deleteSlide(i) })
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect).border(1.dp, AppTheme.colors.line)) {
                    slide?.let { SlideCanvas(vm, deck, it, onEditText = { t -> editing = t }) } ?: Box(Modifier.fillMaxSize().background(Color.White))
                }
                editing?.let { t ->
                    TextEditDialog("Editar texto", t.plainText, multiLine = true,
                        onDismiss = { editing = null }) { newText -> editing = null; t.shapeId?.let { vm.setText(i, it, newText) } }
                }
                slide?.notes?.takeIf { it.isNotBlank() }?.let {
                    Text("Notas: $it", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                }
            }
        }
    }
}

@Composable
private fun PresentMode(vm: ViewerViewModel, deck: PptxDeck, start: Int, onExit: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { deck.slideCount }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable { onExit() }) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            val slide by produceState<Slide?>(null, i) { value = vm.slide(i) }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect)) { slide?.let { SlideCanvas(vm, deck, it) } }
            }
        }
        Text("${pager.currentPage + 1} / ${deck.slideCount}", Modifier.align(Alignment.BottomCenter).padding(12.dp), color = Color.White)
    }
}

private fun hex(h: String?): Color? = h?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** Dibuja una diapositiva escalando posiciones y tamaños de letra al ancho disponible. */
@Composable
private fun SlideCanvas(vm: ViewerViewModel, deck: PptxDeck, slide: Slide, onEditText: ((SlideItem.Text) -> Unit)? = null) {
    BoxWithConstraints(Modifier.fillMaxSize().background(hex(slide.backgroundHex) ?: Color.White)) {
        val density = LocalDensity.current
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val pxPerPt = wPx / deck.slideWidthPt
        fun ptToSp(pt: Float) = with(density) { (pt * pxPerPt).toSp() }
        for (item in slide.items) {
            val f = item.frame
            val mod = Modifier
                .offset { IntOffset((f.x * wPx).roundToInt(), (f.y * hPx).roundToInt()) }
                .size(with(density) { (f.w * wPx).toDp() }, with(density) { (f.h * hPx).toDp() })
            when (item) {
                is SlideItem.Picture -> {
                    val bmp by produceState<Bitmap?>(null, item.part) { value = vm.bitmap(item.part) }
                    bmp?.let { Image(it.asImageBitmap(), null, mod, contentScale = ContentScale.FillBounds) }
                }
                is SlideItem.Text -> {
                    var m = mod
                    if (onEditText != null && item.shapeId != null) m = m.clickable { onEditText(item) }
                    hex(item.fillHex)?.let { m = m.background(it) }
                    hex(item.lineHex)?.let { m = m.border(1.dp, it) }
                    Column(m.padding(horizontal = with(density) { (7f * pxPerPt).toDp() }),
                        verticalArrangement = when (item.anchor) { "ctr" -> Arrangement.Center; "b" -> Arrangement.Bottom; else -> Arrangement.Top }) {
                        for (p in item.paragraphs) {
                            val text = buildAnnotatedString {
                                p.bullet?.let { append("$it ") }
                                for (r in p.runs) withStyle(SpanStyle(
                                    fontSize = ptToSp(r.sizePt),
                                    fontWeight = if (r.bold) FontWeight.Bold else FontWeight.Normal,
                                    fontStyle = if (r.italic) FontStyle.Italic else FontStyle.Normal,
                                    textDecoration = if (r.underline) TextDecoration.Underline else null,
                                    color = hex(r.colorHex) ?: Color.Black,
                                )) { append(r.text) }
                                if (p.runs.isEmpty()) append(" ")
                            }
                            val size = p.runs.firstOrNull()?.sizePt ?: 18f
                            Text(text, Modifier.fillMaxWidth().padding(start = with(density) { (p.level * 24f * pxPerPt).toDp() }),
                                fontSize = ptToSp(size), lineHeight = ptToSp(size * 1.15f),
                                textAlign = when (p.align) { "ctr" -> TextAlign.Center; "r" -> TextAlign.End; "just" -> TextAlign.Justify; else -> TextAlign.Start })
                        }
                    }
                }
                is SlideItem.Table -> Column(mod.border(1.dp, Color.Gray)) {
                    for (row in item.rows) Row(Modifier.fillMaxWidth().weight(1f)) {
                        for (cell in row) Text(cell, Modifier.weight(1f).fillMaxSize().border(0.5.dp, Color.Gray).padding(2.dp),
                            fontSize = ptToSp(14f), overflow = TextOverflow.Clip)
                    }
                }
                is SlideItem.Placeholder -> Box(mod.background(Color(0x11000000)).border(1.dp, Color(0x33000000)), contentAlignment = Alignment.Center) {
                    Text(item.label, color = Color.Gray, fontSize = ptToSp(14f))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- Excel

@Composable
private fun SheetView(vm: ViewerViewModel, book: XlsxBook) {
    Column(Modifier.fillMaxSize()) {
        if (book.sheets.size > 1) ScrollableTabRow(selectedTabIndex = vm.sheetIndex, edgePadding = 8.dp) {
            book.sheets.forEachIndexed { i, (name, _) ->
                Tab(selected = vm.sheetIndex == i, onClick = { vm.sheetIndex = i }, text = { Text(name) })
            }
        }
        val idx = vm.sheetIndex
        val data by produceState<SheetData?>(null, idx, vm.version) { value = vm.sheet(idx) }
        val sheet = data
        if (sheet == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else SheetGrid(vm, idx, sheet)
    }
}

@Composable
private fun SheetGrid(vm: ViewerViewModel, sheetIdx: Int, sheet: SheetData) {
    var editing by remember { mutableStateOf<Pair<Int, Int>?>(null) }   // columna, fila
    editing?.let { (c, r) ->
        val initial by produceState<String?>(null, c, r) { value = vm.cellInput(sheetIdx, c, r) }
        initial?.let { init ->
            TextEditDialog("Celda ${XlsxBook.columnName(c)}${r + 1}", init, multiLine = false,
                hint = "Texto, número o fórmula (=SUMA(A1:A5))", onDismiss = { editing = null }) { v ->
                editing = null; vm.setCell(sheetIdx, c, r, v)
            }
        }
    }
    // Filas y columnas extra vacías para poder escribir fuera de los datos existentes.
    val colCount = sheet.columnCount + 3
    val lastRow = sheet.rows.lastOrNull()?.index ?: -1
    val byIndex = remember(sheet) { sheet.rows.associateBy { it.index } }
    Column(Modifier.fillMaxSize()) {
        val hScroll = rememberScrollState()
        val widths = (0 until colCount).map { c -> ((sheet.columnWidths[c] ?: 11f) * 7.5f).coerceIn(48f, 320f).dp }
        val ac = AppTheme.colors
        val header = if (ac.isDark) Color(0xFF1E2A33) else Color(0xFFF1F3F4)
        val line = if (ac.isDark) Color(0xFF2E3B46) else Color(0xFFD0D4D9)
        val cellBg = if (ac.isDark) ac.docPaper else Color.White
        // Encabezado con letras de columna
        Row(Modifier.horizontalScroll(hScroll)) {
            Box(Modifier.width(44.dp).height(26.dp).background(header).border(0.5.dp, line))
            widths.forEachIndexed { c, w ->
                Box(Modifier.width(w).height(26.dp).background(header).border(0.5.dp, line), contentAlignment = Alignment.Center) {
                    Text(XlsxBook.columnName(c), fontSize = 12.sp, color = ac.muted)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(lastRow + 21) { rowIndex ->
                val row = byIndex[rowIndex]
                Row(Modifier.horizontalScroll(hScroll)) {
                    Box(Modifier.width(44.dp).height(30.dp).background(header).border(0.5.dp, line), contentAlignment = Alignment.Center) {
                        Text("${rowIndex + 1}", fontSize = 12.sp, color = ac.muted)
                    }
                    widths.forEachIndexed { c, w ->
                        val cell = row?.cells?.get(c)
                        Box(Modifier.width(w).height(30.dp).background(hex(cell?.fillHex)?.let { if (ac.isDark) it.copy(alpha = 0.5f).compositeOver(ac.docPaper) else it } ?: cellBg).border(0.5.dp, line)
                            .clickable { editing = c to rowIndex }.padding(horizontal = 4.dp),
                            contentAlignment = if (cell?.numeric == true) Alignment.CenterEnd else Alignment.CenterStart) {
                            if (cell != null) Text(cell.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (cell.bold) FontWeight.Bold else FontWeight.Normal, color = ac.docInk)
                        }
                    }
                }
            }
            if (sheet.truncated) item {
                Text("Se muestran las primeras ${sheet.rows.size} filas.", Modifier.padding(12.dp), color = AppTheme.colors.muted)
            }
        }
    }
}


@Composable
private fun TextEditDialog(title: String, initial: String, multiLine: Boolean, hint: String? = null,
                           onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, singleLine = !multiLine, minLines = if (multiLine) 3 else 1,
                    modifier = Modifier.fillMaxWidth())
                if (multiLine) Text("Cada línea es un párrafo; se conserva el formato.", Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                hint?.let { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted) }
            }
        },
        confirmButton = { Button(onClick = { onSave(text) }) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
