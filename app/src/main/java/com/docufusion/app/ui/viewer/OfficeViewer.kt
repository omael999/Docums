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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.foundation.verticalScroll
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
import com.docufusion.core.office.FormulaCatalog
import com.docufusion.core.office.NumberFormatKind
import com.docufusion.core.office.NewSlideLayout
import com.docufusion.core.office.Transition
import com.docufusion.core.office.TransitionType
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistRemove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import com.docufusion.app.ui.common.CmField
import com.docufusion.app.ui.common.KeepRatio
import com.docufusion.app.ui.common.RenamableTitle
import com.docufusion.app.ui.common.WordArtDialog
import com.docufusion.app.ui.common.WordArtText
import com.docufusion.app.ui.common.formatCm
import com.docufusion.app.ui.common.parseCm
import com.docufusion.core.office.Emu
import com.docufusion.core.office.Frac
import com.docufusion.core.office.WordArtStyle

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
    /** Nombre visible (cambia al renombrar con doble toque en el título). */
    var displayName by mutableStateOf(""); private set
    fun renamed(name: String, newUri: Uri?) { displayName = name; title = name; uri = newUri }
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
        this.title = name; this.type = type; this.uri = uri; displayName = name
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (type == DocType.PPTX) deck = PptxDeck.open(file) else book = XlsxBook.open(file)
                }
            } catch (e: Exception) { error = "No se pudo abrir: ${e.message}" }
        }
    }

    fun cachedSlide(i: Int): Slide? = slides.get(i)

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

    // Excel: celda seleccionada y barra de fórmulas
    var selCol by mutableIntStateOf(0)
    var selRow by mutableIntStateOf(0)
    var barText by mutableStateOf("")

    fun selectCell(sheet: Int, col: Int, row: Int) {
        selCol = col; selRow = row
        viewModelScope.launch { barText = cellInput(sheet, col, row) }
    }

    fun commitBar(sheet: Int) = setCell(sheet, selCol, selRow, barText)

    private fun bookEdit(sheet: Int, block: (XlsxBook) -> Unit) {
        edit { book?.let(block); sheets.evictAll() }
        viewModelScope.launch { kotlinx.coroutines.delay(150); barText = cellInput(sheet, selCol, selRow) }
    }

    fun toggleBold(sheet: Int) = bookEdit(sheet) { it.applyFormat(sheet, selCol, selRow, bold = !it.isBold(sheet, selCol, selRow)) }
    fun fill(sheet: Int, hex: String) = bookEdit(sheet) { it.applyFormat(sheet, selCol, selRow, fillHex = hex) }
    fun numberFormat(sheet: Int, kind: NumberFormatKind) = bookEdit(sheet) { it.applyFormat(sheet, selCol, selRow, numberFormat = kind) }
    fun sort(sheet: Int, ascending: Boolean) = bookEdit(sheet) { it.sortByColumn(sheet, selCol, ascending) }
    fun insertRow(sheet: Int, below: Boolean) = bookEdit(sheet) { it.insertRow(sheet, if (below) selRow + 1 else selRow) }
    fun deleteRow(sheet: Int) = bookEdit(sheet) { it.deleteRow(sheet, selRow) }

    /** Σ y funciones rápidas: propone la fórmula con el rango de números contiguo. */
    fun quickFunction(sheet: Int, es: String) {
        viewModelScope.launch {
            val sug = withContext(Dispatchers.IO) { lock.withLock { book?.suggestAutoSum(sheet, selCol, selRow) ?: "=SUMA()" } }
            barText = sug.replace("SUMA(", "$es(")
        }
    }

    fun insertFunction(es: String) {
        barText = if (barText.isBlank() || !barText.startsWith("=")) "=$es(" else barText + "$es("
    }

    // PowerPoint
    var currentSlide by mutableIntStateOf(0)
    fun setText(slide: Int, shapeId: String, text: String) = edit { deck?.setShapeText(slide, shapeId, text); slides.evictAll() }
    fun setTransition(slide: Int, t: Transition?, all: Boolean) = edit {
        val d = deck ?: return@edit
        if (all) for (i in 0 until d.slideCount) d.setTransition(i, t) else d.setTransition(slide, t)
        slides.evictAll()
    }
    fun addSlide(after: Int, layout: NewSlideLayout) = edit { deck?.addSlide(after, layout)?.let { currentSlide = it }; slides.evictAll() }
    fun addTextBox(slide: Int, onCreated: (String) -> Unit) = edit {
        val id = deck?.addTextBox(slide, "Texto") ?: return@edit
        slides.evictAll()
        viewModelScope.launch { onCreated(id) }
    }
    fun setBackground(slide: Int, hex: String?) = edit { deck?.setBackground(slide, hex); slides.evictAll() }
    fun setFrame(slide: Int, shapeId: String, f: Frac) = edit { deck?.setFrame(slide, shapeId, f); slides.evictAll() }
    fun deleteShape(slide: Int, shapeId: String) = edit { deck?.deleteShape(slide, shapeId); slides.evictAll() }
    fun addWordArt(slide: Int, text: String, style: WordArtStyle, size: Float) = edit {
        deck?.addWordArt(slide, text, style, size); slides.evictAll()
        message = "Mantén pulsado el WordArt para cambiar su tamaño y posición"
    }
    fun setWordArt(slide: Int, shapeId: String, text: String, style: WordArtStyle, size: Float) =
        edit { deck?.setWordArt(slide, shapeId, text, style, size); slides.evictAll() }
    fun addPicture(slide: Int, image: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            busy = true
            try {
                val data = withContext(Dispatchers.IO) { com.docufusion.app.io.ImageInput.read(ctx, image) }
                edit { deck?.addPicture(slide, data.bytes, data.ext, data.w, data.h); slides.evictAll() }
                message = "Mantén pulsada la imagen para cambiar su tamaño y posición"
            } catch (e: Exception) {
                message = "No se pudo insertar la imagen: ${e.message}"
            } finally { busy = false }
        }
    }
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
                val shown = vm.displayName.ifEmpty { screen.name }
                RenamableTitle(shown + if (vm.dirty) " •" else "",
                    deck?.let { "${it.slideCount} diapositivas" } ?: vm.book?.let { "${it.sheets.size} hojas" } ?: "Cargando…") { newBase ->
                    app.rename(screen.file, shown, vm.uri, newBase) { n, u -> vm.renamed(n, u) }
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
    }, snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
        when {
            deck != null -> PptRibbon(vm, deck) { presenting = vm.currentSlide }
            vm.book != null -> XlsxRibbon(vm)
        }
    }) { padding ->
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
            var framing by remember { mutableStateOf<SlideItem?>(null) }
            val selected = vm.currentSlide == i
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Diapositiva ${i + 1}" + (slide?.transition?.let { ", transición ${it.type.label.lowercase()}" } ?: ""), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) DocType.PPTX.tone() else AppTheme.colors.muted)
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
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect)
                    .border(if (selected) 3.dp else 1.dp, if (selected) DocType.PPTX.tone() else AppTheme.colors.line)
                    .pointerInput(i) { detectTapGestures { vm.currentSlide = i } }) {
                    slide?.let { SlideCanvas(vm, deck, it, onEditText = { t -> vm.currentSlide = i; editing = t },
                        onSelect = { item -> vm.currentSlide = i; framing = item }) } ?: Box(Modifier.fillMaxSize().background(Color.White))
                }
                editing?.let { t ->
                    val art = t.wordArt
                    if (art != null) WordArtDialog(art.text, art.style ?: WordArtStyle.AZUL, art.sizePt, editing = true,
                        onDismiss = { editing = null }) { txt, st, sz -> editing = null; t.shapeId?.let { vm.setWordArt(i, it, txt, st, sz) } }
                    else TextEditDialog("Editar texto", t.plainText, multiLine = true,
                        onDismiss = { editing = null }) { newText -> editing = null; t.shapeId?.let { vm.setText(i, it, newText) } }
                }
                framing?.let { item ->
                    val id = (item as? SlideItem.Text)?.shapeId ?: (item as? SlideItem.Picture)?.shapeId
                    if (id == null) framing = null
                    else FrameDialog(item.frame, deck.widthEmu, deck.heightEmu, isPicture = item is SlideItem.Picture,
                        onDismiss = { framing = null },
                        onApply = { f -> framing = null; vm.setFrame(i, id, f) },
                        onDelete = { framing = null; vm.deleteShape(i, id) })
                }
                slide?.notes?.takeIf { it.isNotBlank() }?.let {
                    Text("Notas: $it", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                }
            }
        }
    }
}

/** Animación equivalente a cada transición de PowerPoint. */
private fun transitionSpec(t: Transition?, forward: Boolean): ContentTransform {
    val sign = (if (t?.dir == "r") -1 else 1) * (if (forward) 1 else -1)
    val vertical = t?.dir == "u" || t?.dir == "d"
    val vSign = (if (t?.dir == "d") -1 else 1) * (if (forward) 1 else -1)
    val ms = when (t?.speed) { "fast" -> 350; "slow" -> 900; else -> 600 }
    val inFrom = if (vertical) slideInVertically(tween(ms)) { it * vSign } else slideInHorizontally(tween(ms)) { it * sign }
    val outTo = if (vertical) slideOutVertically(tween(ms)) { -it * vSign } else slideOutHorizontally(tween(ms)) { -it * sign }
    // La diapositiva anterior se queda quieta hasta que la nueva termina de cubrirla
    val keep = fadeOut(tween(durationMillis = 1, delayMillis = ms))
    return when (t?.type) {
        null, TransitionType.CUT -> EnterTransition.None togetherWith ExitTransition.None
        TransitionType.FADE, TransitionType.DISSOLVE, TransitionType.RANDOM_BARS -> fadeIn(tween(ms)) togetherWith fadeOut(tween(ms))
        TransitionType.PUSH -> inFrom togetherWith outTo
        TransitionType.COVER -> inFrom togetherWith keep
        TransitionType.PULL -> (EnterTransition.None togetherWith outTo).apply { targetContentZIndex = -1f }
        TransitionType.WIPE -> expandHorizontally(tween(ms), expandFrom = if (sign > 0) Alignment.Start else Alignment.End) togetherWith keep
        TransitionType.SPLIT -> expandHorizontally(tween(ms), expandFrom = Alignment.CenterHorizontally) togetherWith keep
        TransitionType.ZOOM, TransitionType.CIRCLE -> (scaleIn(tween(ms), initialScale = 0.3f) + fadeIn(tween(ms))) togetherWith fadeOut(tween(ms))
    }
}

/** Presentación a pantalla completa con las transiciones de cada diapositiva. Toca a la derecha para avanzar. */
@Composable
private fun PresentMode(vm: ViewerViewModel, deck: PptxDeck, start: Int, onExit: () -> Unit) {
    var index by remember { mutableIntStateOf(start.coerceIn(0, deck.slideCount - 1)) }
    var forward by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        detectTapGestures { p ->
            if (p.x > size.width / 2) { if (index < deck.slideCount - 1) { forward = true; index++ } else onExit() }
            else if (index > 0) { forward = false; index-- }
        }
    }) {
        AnimatedContent(index, Modifier.fillMaxSize(), transitionSpec = {
            // La transición la define la diapositiva que entra
            transitionSpec(vm.cachedSlide(targetState)?.transition, forward)
        }, label = "presentacion") { i ->
            val slide by produceState(vm.cachedSlide(i), i) { value = vm.slide(i) }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect)) { slide?.let { SlideCanvas(vm, deck, it) } }
            }
        }
        Text("${index + 1} / ${deck.slideCount}", Modifier.align(Alignment.BottomCenter).padding(12.dp), color = Color.White.copy(alpha = 0.7f))
        IconButton(onClick = onExit, Modifier.align(Alignment.TopStart).padding(8.dp)) { Icon(Icons.Filled.Close, "Salir", tint = Color.White) }
    }
    // Precarga las diapositivas para que las transiciones sean fluidas
    LaunchedEffect(Unit) { for (i in 0 until deck.slideCount) vm.slide(i) }
}

private fun hex(h: String?): Color? = h?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** Dibuja una diapositiva escalando posiciones y tamaños de letra al ancho disponible. */
@Composable
private fun SlideCanvas(vm: ViewerViewModel, deck: PptxDeck, slide: Slide, onEditText: ((SlideItem.Text) -> Unit)? = null,
                        onSelect: ((SlideItem) -> Unit)? = null) {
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
                    val pm = if (onSelect != null && item.shapeId != null)
                        mod.pointerInput(item.shapeId) { detectTapGestures(onTap = { onSelect(item) }, onLongPress = { onSelect(item) }) } else mod
                    bmp?.let { Image(it.asImageBitmap(), null, pm, contentScale = ContentScale.FillBounds) }
                }
                is SlideItem.Text -> {
                    var m = mod
                    if (onEditText != null && item.shapeId != null) m = m.pointerInput(item.shapeId, item.plainText) {
                        detectTapGestures(onTap = { onEditText(item) }, onLongPress = { onSelect?.invoke(item) })
                    }
                    hex(item.fillHex)?.let { m = m.background(it) }
                    hex(item.lineHex)?.let { m = m.border(1.dp, it) }
                    val art = item.wordArt
                    if (art != null) {
                        WordArtText(art.text, ptToSp(art.sizePt), art.fillHex, art.fill2Hex, art.outlineHex,
                            art.style?.outlineWidthPt ?: 0.75f, art.shadow, m)
                    } else if (item.hint != null) {
                        if (onEditText != null) Box(m.border(1.dp, Color(0x55808080)), contentAlignment = Alignment.Center) {
                            Text(item.hint, color = Color(0xFF8A8A8A), fontSize = ptToSp(18f))
                        }
                    } else Column(m.padding(horizontal = with(density) { (7f * pxPerPt).toDp() }),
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
                Tab(selected = vm.sheetIndex == i, onClick = { vm.sheetIndex = i; vm.selectCell(i, 0, 0) }, text = { Text(name) })
            }
        }
        val idx = vm.sheetIndex
        FormulaBar(vm, idx)
        val data by produceState<SheetData?>(null, idx, vm.version) { value = vm.sheet(idx) }
        val sheet = data
        if (sheet == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else SheetGrid(vm, idx, sheet)
    }
}

/** Barra de fórmulas como la de Excel: celda activa, "fx" y lo que contiene (editable). */
@Composable
private fun FormulaBar(vm: ViewerViewModel, sheetIdx: Int) {
    val ac = AppTheme.colors
    var catalog by remember { mutableStateOf(false) }
    LaunchedEffect(sheetIdx, vm.book) { if (vm.book != null) vm.selectCell(sheetIdx, vm.selCol, vm.selRow) }
    Row(Modifier.fillMaxWidth().background(ac.card).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${XlsxBook.columnName(vm.selCol)}${vm.selRow + 1}", Modifier.width(52.dp), style = MaterialTheme.typography.labelLarge,
            color = DocType.XLSX.tone(), fontWeight = FontWeight.SemiBold)
        Text("fx", Modifier.clip(RoundedCornerShape(8.dp)).clickable { catalog = true }.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = DocType.XLSX.tone(), fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        BasicTextField(
            vm.barText, { vm.barText = it }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = ac.ink),
            cursorBrush = SolidColor(DocType.XLSX.tone()),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.commitBar(sheetIdx) }),
            modifier = Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
        IconButton(onClick = { vm.commitBar(sheetIdx) }) { Icon(Icons.Filled.Check, "Aceptar", tint = DocType.XLSX.tone()) }
    }
    HorizontalDivider(color = ac.line)
    if (catalog) FunctionCatalogDialog(onDismiss = { catalog = false }) { catalog = false; vm.insertFunction(it) }
}

@Composable
private fun SheetGrid(vm: ViewerViewModel, sheetIdx: Int, sheet: SheetData) {
    // Filas y columnas extra vacías para poder escribir fuera de los datos existentes.
    val colCount = maxOf(sheet.columnCount, vm.selCol + 1) + 3
    val lastRow = maxOf(sheet.rows.lastOrNull()?.index ?: -1, vm.selRow)
    val byIndex = remember(sheet) { sheet.rows.associateBy { it.index } }
    Column(Modifier.fillMaxSize()) {
        val hScroll = rememberScrollState()
        val widths = (0 until colCount).map { c -> ((sheet.columnWidths[c] ?: 11f) * 7.5f).coerceIn(48f, 320f).dp }
        val ac = AppTheme.colors
        val header = if (ac.isDark) Color(0xFF1E2A33) else Color(0xFFF1F3F4)
        val headerSel = DocType.XLSX.tone().copy(alpha = 0.22f)
        val line = if (ac.isDark) Color(0xFF2E3B46) else Color(0xFFD0D4D9)
        val cellBg = if (ac.isDark) ac.docPaper else Color.White
        Row(Modifier.horizontalScroll(hScroll)) {
            Box(Modifier.width(44.dp).height(26.dp).background(header).border(0.5.dp, line))
            widths.forEachIndexed { c, w ->
                Box(Modifier.width(w).height(26.dp).background(if (c == vm.selCol) headerSel else header).border(0.5.dp, line), contentAlignment = Alignment.Center) {
                    Text(XlsxBook.columnName(c), fontSize = 12.sp, color = if (c == vm.selCol) DocType.XLSX.tone() else ac.muted)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(lastRow + 21) { rowIndex ->
                val row = byIndex[rowIndex]
                Row(Modifier.horizontalScroll(hScroll)) {
                    Box(Modifier.width(44.dp).height(30.dp).background(if (rowIndex == vm.selRow) headerSel else header).border(0.5.dp, line),
                        contentAlignment = Alignment.Center) {
                        Text("${rowIndex + 1}", fontSize = 12.sp, color = if (rowIndex == vm.selRow) DocType.XLSX.tone() else ac.muted)
                    }
                    widths.forEachIndexed { c, w ->
                        val cell = row?.cells?.get(c)
                        val selected = c == vm.selCol && rowIndex == vm.selRow
                        Box(Modifier.width(w).height(30.dp)
                            .background(hex(cell?.fillHex)?.let { if (ac.isDark) it.copy(alpha = 0.5f).compositeOver(ac.docPaper) else it } ?: cellBg)
                            .border(if (selected) 2.dp else 0.5.dp, if (selected) DocType.XLSX.tone() else line)
                            .clickable { vm.selectCell(sheetIdx, c, rowIndex) }.padding(horizontal = 4.dp),
                            contentAlignment = if (cell?.numeric == true) Alignment.CenterEnd else Alignment.CenterStart) {
                            if (cell != null) Text(cell.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (cell.bold) FontWeight.Bold else FontWeight.Normal,
                                color = if (cell.isError) Color(0xFFD32F2F) else ac.docInk)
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

// ---------------------------------------------------------------------- cintas de opciones

@Composable
private fun RibbonButton(icon: ImageVector, label: String, tone: Color, onClick: () -> Unit) {
    Column(
        Modifier.width(80.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tone)
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.ink, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun RibbonTabs(tabs: List<String>, selected: Int, tone: Color, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        tabs.forEachIndexed { i, t ->
            val sel = i == selected
            Text(t, Modifier.clip(RoundedCornerShape(10.dp)).clickable { onSelect(i) }
                .background(if (sel) tone.copy(alpha = 0.14f) else Color.Transparent).padding(horizontal = 14.dp, vertical = 6.dp),
                color = if (sel) tone else AppTheme.colors.muted, style = MaterialTheme.typography.labelLarge,
                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

private val FILL_COLORS = listOf("" to "Sin relleno", "FFF2CC" to "Amarillo", "E2EFDA" to "Verde", "DDEBF7" to "Azul",
    "FCE4D6" to "Naranja", "F8CBAD" to "Rojo claro", "D9D9D9" to "Gris")

/** Cinta de Excel: Inicio, Fórmulas e Insertar. */
@Composable
private fun XlsxRibbon(vm: ViewerViewModel) {
    val tone = DocType.XLSX.tone()
    val sheet = vm.sheetIndex
    var tab by remember { mutableIntStateOf(0) }
    var fillMenu by remember { mutableStateOf(false) }
    var formatMenu by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf(false) }
    Surface(color = AppTheme.colors.card, shadowElevation = 8.dp, modifier = Modifier.imePadding()) {
        Column {
            HorizontalDivider(color = AppTheme.colors.line)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                when (tab) {
                    0 -> {
                        RibbonButton(Icons.Filled.FormatBold, "Negrita", tone) { vm.toggleBold(sheet) }
                        Box {
                            RibbonButton(Icons.Filled.FormatColorFill, "Relleno", tone) { fillMenu = true }
                            DropdownMenu(fillMenu, { fillMenu = false }) {
                                for ((hexColor, name) in FILL_COLORS) DropdownMenuItem(
                                    text = { Text(name) },
                                    leadingIcon = { Box(Modifier.size(18.dp).background(hex(hexColor) ?: Color.Transparent, CircleShape).border(1.dp, AppTheme.colors.line, CircleShape)) },
                                    onClick = { fillMenu = false; vm.fill(sheet, hexColor) })
                            }
                        }
                        Box {
                            RibbonButton(Icons.Filled.Numbers, "Formato de número", tone) { formatMenu = true }
                            DropdownMenu(formatMenu, { formatMenu = false }) {
                                for (k in NumberFormatKind.entries) DropdownMenuItem(text = { Text(k.label) }, onClick = { formatMenu = false; vm.numberFormat(sheet, k) })
                            }
                        }
                        RibbonButton(Icons.Filled.ArrowUpward, "Ordenar A → Z", tone) { vm.sort(sheet, true) }
                        RibbonButton(Icons.Filled.ArrowDownward, "Ordenar Z → A", tone) { vm.sort(sheet, false) }
                    }
                    1 -> {
                        RibbonButton(Icons.Filled.Functions, "Autosuma", tone) { vm.quickFunction(sheet, "SUMA") }
                        RibbonButton(Icons.Filled.Calculate, "Insertar función", tone) { catalog = true }
                        RibbonButton(Icons.Filled.Functions, "Promedio", tone) { vm.quickFunction(sheet, "PROMEDIO") }
                        RibbonButton(Icons.Filled.Functions, "Contar", tone) { vm.quickFunction(sheet, "CONTAR") }
                        RibbonButton(Icons.Filled.Functions, "Máximo", tone) { vm.quickFunction(sheet, "MAX") }
                        RibbonButton(Icons.Filled.Functions, "Mínimo", tone) { vm.quickFunction(sheet, "MIN") }
                    }
                    else -> {
                        RibbonButton(Icons.Filled.PlaylistAdd, "Fila arriba", tone) { vm.insertRow(sheet, below = false) }
                        RibbonButton(Icons.Filled.PlaylistAdd, "Fila abajo", tone) { vm.insertRow(sheet, below = true) }
                        RibbonButton(Icons.Filled.PlaylistRemove, "Eliminar fila", tone) { vm.deleteRow(sheet) }
                    }
                }
            }
            RibbonTabs(listOf("Inicio", "Fórmulas", "Insertar"), tab, tone) { tab = it }
        }
    }
    if (catalog) FunctionCatalogDialog(onDismiss = { catalog = false }) { catalog = false; vm.insertFunction(it) }
}

@Composable
private fun FunctionCatalogDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Insertar función") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Buscar función") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.height(360.dp).padding(top = 8.dp)) {
                    items(FormulaCatalog.functions.filter { q.isBlank() || it.es.contains(q, true) || it.help.contains(q, true) }) { f ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(f.es) }.padding(8.dp)) {
                            Text(f.es, style = MaterialTheme.typography.titleSmall, color = DocType.XLSX.tone())
                            Text(f.help, style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.ink)
                            Text(f.syntax, style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

private val SLIDE_BACKGROUNDS = listOf<Pair<String?, String>>(null to "Del diseño", "FFFFFF" to "Blanco", "F2F2F2" to "Gris claro",
    "1F2A44" to "Azul noche", "FFF2CC" to "Crema", "E2F0D9" to "Verde suave", "000000" to "Negro")

/** Cinta de PowerPoint: diapositiva nueva, cuadro de texto, transiciones, fondo y presentar. */
@Composable
private fun PptRibbon(vm: ViewerViewModel, deck: PptxDeck, onPresent: () -> Unit) {
    val tone = DocType.PPTX.tone()
    var layoutMenu by remember { mutableStateOf(false) }
    var bgMenu by remember { mutableStateOf(false) }
    var transitions by remember { mutableStateOf(false) }
    var editNewBox by remember { mutableStateOf<String?>(null) }
    var wordArt by remember { mutableStateOf(false) }
    val cur = vm.currentSlide.coerceIn(0, (deck.slideCount - 1).coerceAtLeast(0))
    val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.addPicture(cur, u) }
    Surface(color = AppTheme.colors.card, shadowElevation = 8.dp) {
        Column {
            HorizontalDivider(color = AppTheme.colors.line)
            Text("Diapositiva ${cur + 1} seleccionada", Modifier.padding(start = 14.dp, top = 6.dp),
                style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.muted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                Box {
                    RibbonButton(Icons.Filled.Add, "Nueva diapositiva", tone) { layoutMenu = true }
                    DropdownMenu(layoutMenu, { layoutMenu = false }) {
                        for (l in NewSlideLayout.entries) DropdownMenuItem(text = { Text(l.label) }, onClick = { layoutMenu = false; vm.addSlide(cur, l) })
                    }
                }
                RibbonButton(Icons.Filled.TextFields, "Cuadro de texto", tone) { vm.addTextBox(cur) { editNewBox = it } }
                RibbonButton(Icons.Filled.Image, "Imagen", tone) {
                    pickImage.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                RibbonButton(Icons.Filled.FormatColorText, "WordArt", tone) { wordArt = true }
                RibbonButton(Icons.Filled.AutoAwesomeMotion, "Transiciones", tone) { transitions = true }
                Box {
                    RibbonButton(Icons.Filled.Wallpaper, "Fondo", tone) { bgMenu = true }
                    DropdownMenu(bgMenu, { bgMenu = false }) {
                        for ((hexColor, name) in SLIDE_BACKGROUNDS) DropdownMenuItem(
                            text = { Text(name) },
                            leadingIcon = { Box(Modifier.size(18.dp).background(hex(hexColor) ?: Color.Transparent, CircleShape).border(1.dp, AppTheme.colors.line, CircleShape)) },
                            onClick = { bgMenu = false; vm.setBackground(cur, hexColor) })
                    }
                }
                RibbonButton(Icons.Filled.PlayArrow, "Presentar", tone) { onPresent() }
            }
        }
    }
    if (transitions) TransitionDialog(onDismiss = { transitions = false }) { t, all -> transitions = false; vm.setTransition(cur, t, all) }
    if (wordArt) WordArtDialog(initialSize = 54f, onDismiss = { wordArt = false }) { t, st, sz -> wordArt = false; vm.addWordArt(cur, t, st, sz) }
    editNewBox?.let { id ->
        TextEditDialog("Texto del cuadro", "Texto", multiLine = true, onDismiss = { editNewBox = null }) { txt ->
            editNewBox = null; vm.setText(cur, id, txt)
        }
    }
}

@Composable
private fun TransitionDialog(onDismiss: () -> Unit, onApply: (Transition?, Boolean) -> Unit) {
    var type by remember { mutableStateOf<TransitionType?>(TransitionType.FADE) }
    var dir by remember { mutableStateOf("l") }
    var speed by remember { mutableStateOf("med") }
    var all by remember { mutableStateOf(false) }
    val dirs = listOf("l" to "Desde la derecha", "r" to "Desde la izquierda", "u" to "Desde abajo", "d" to "Desde arriba")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transición") },
        text = {
            Column(Modifier.height(420.dp)) {
                LazyColumn(Modifier.weight(1f)) {
                    items(listOf<TransitionType?>(null) + TransitionType.entries) { t ->
                        val sel = type == t
                        Text(t?.label ?: "Ninguna", Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .background(if (sel) DocType.PPTX.tone().copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { type = t }.padding(10.dp),
                            color = if (sel) DocType.PPTX.tone() else AppTheme.colors.ink, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                if (type?.hasDirection == true) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((d, label) in dirs) androidx.compose.material3.FilterChip(selected = dir == d, onClick = { dir = d }, label = { Text(label) })
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((sp, label) in listOf("fast" to "Rápida", "med" to "Media", "slow" to "Lenta"))
                        androidx.compose.material3.FilterChip(selected = speed == sp, onClick = { speed = sp }, label = { Text(label) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, { all = it }); Text("Aplicar a todas las diapositivas")
                }
            }
        },
        confirmButton = { Button(onClick = { onApply(type?.let { Transition(it, dir, speed) }, all) }) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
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


/** Posición y tamaño exactos de un objeto de la diapositiva, en centímetros. */
@Composable
private fun FrameDialog(frame: Frac, slideWEmu: Long, slideHEmu: Long, isPicture: Boolean,
                        onDismiss: () -> Unit, onApply: (Frac) -> Unit, onDelete: () -> Unit) {
    val wCm = Emu.toCm(slideWEmu); val hCm = Emu.toCm(slideHEmu)
    val ratio = if (frame.w > 0) (frame.h * hCm) / (frame.w * wCm) else 1.0
    var x by remember { mutableStateOf(formatCm(frame.x * wCm)) }
    var y by remember { mutableStateOf(formatCm(frame.y * hCm)) }
    var w by remember { mutableStateOf(formatCm(frame.w * wCm)) }
    var h by remember { mutableStateOf(formatCm(frame.h * hCm)) }
    var keep by remember { mutableStateOf(isPicture) }
    fun result(): Frac? {
        val xv = parseCm(x) ?: return null; val yv = parseCm(y) ?: return null
        val wv = parseCm(w)?.takeIf { it > 0.1 } ?: return null; val hv = parseCm(h)?.takeIf { it > 0.1 } ?: return null
        return Frac((xv / wCm).toFloat(), (yv / hCm).toFloat(), (wv / wCm).toFloat(), (hv / hCm).toFloat())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isPicture) "Imagen: tamaño y posición" else "Tamaño y posición") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Diapositiva de ${formatCm(wCm)} × ${formatCm(hCm)} cm. La posición se mide desde la esquina superior izquierda.",
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CmField("Ancho", w, { v -> w = v; if (keep) parseCm(v)?.let { h = formatCm(it * ratio) } }, Modifier.weight(1f))
                    CmField("Alto", h, { v -> h = v; if (keep && ratio > 0) parseCm(v)?.let { w = formatCm(it / ratio) } }, Modifier.weight(1f))
                }
                KeepRatio(keep) { keep = it }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CmField("Horizontal", x, { x = it }, Modifier.weight(1f))
                    CmField("Vertical", y, { y = it }, Modifier.weight(1f))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.FilterChip(false, onClick = { parseCm(w)?.let { x = formatCm((wCm - it) / 2) } }, label = { Text("Centrar horizontal") })
                    androidx.compose.material3.FilterChip(false, onClick = { parseCm(h)?.let { y = formatCm((hCm - it) / 2) } }, label = { Text("Centrar vertical") })
                    androidx.compose.material3.FilterChip(false, onClick = { x = "0"; y = "0"; w = formatCm(wCm); h = formatCm(hCm) }, label = { Text("Toda la diapositiva") })
                }
                TextButton(onClick = onDelete, Modifier.padding(top = 6.dp)) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(onClick = { result()?.let(onApply) }, enabled = result() != null) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
