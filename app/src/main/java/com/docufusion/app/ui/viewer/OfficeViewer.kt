package com.docufusion.app.ui.viewer

import androidx.compose.material.icons.filled.Print

import androidx.compose.material.icons.filled.PictureAsPdf

import com.docufusion.app.ui.common.pinchZoom

import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.docufusion.core.office.CellRange
import com.docufusion.core.office.ChartKind
import com.docufusion.core.office.CfKind
import com.docufusion.core.office.CfStyle
import com.docufusion.core.office.Animation
import com.docufusion.core.office.AnimEffect
import com.docufusion.core.office.AnimTrigger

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

    /** PDF con lo que se ve ahora (cambios sin guardar incluidos): una página por diapositiva u hojas impresas. */
    suspend fun renderPdf(): File? {
        busy = true
        return try {
            withContext(Dispatchers.IO) {
                lock.withLock {
                    val base = (displayName.ifEmpty { title }).substringBeforeLast('.').ifBlank { "Documento" }
                    val f = getApplication<Application>().fileStore.newExportFile("$base.pdf")
                    f.outputStream().buffered().use { o ->
                        deck?.let { com.docufusion.app.io.OfficePdf.slides(it, o) } ?: book?.let { com.docufusion.app.io.OfficePdf.sheets(it, o) }
                    }
                    f
                }
            }
        } catch (e: Exception) { error = "No se pudo crear el PDF: ${e.message}"; null }
        catch (e: OutOfMemoryError) { error = "El documento es demasiado grande para crear el PDF en este teléfono."; null }
        finally { busy = false }
    }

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

    // ---- funciones características de Excel
    suspend fun region(sheet: Int): CellRange = withContext(Dispatchers.IO) {
        lock.withLock { runCatching { book?.currentRegion(sheet, selCol, selRow) }.getOrNull() } ?: CellRange(selCol, selRow, selCol, selRow)
    }
    suspend fun distinctValues(sheet: Int, range: CellRange, col: Int): List<String> =
        withContext(Dispatchers.IO) { lock.withLock { book?.distinctValues(sheet, range, col).orEmpty() } }
    suspend fun filterSelection(sheet: Int): Map<Int, Set<String>> =
        withContext(Dispatchers.IO) { lock.withLock { book?.filterSelection(sheet).orEmpty() } }
    suspend fun headerText(sheet: Int, col: Int, row: Int): String = cellInput(sheet, col, row)
    fun applyFilter(sheet: Int, range: CellRange, col: Int, allowed: Set<String>?) = bookEdit(sheet) { it.applyFilter(sheet, range, col, allowed) }
    fun clearFilter(sheet: Int) = bookEdit(sheet) { it.clearFilter(sheet) }
    fun addChart(sheet: Int, range: CellRange, kind: ChartKind, title: String) = bookEdit(sheet) { it.addChart(sheet, range, kind, title) }
    fun updateChart(sheet: Int, part: String, kind: ChartKind, title: String) = bookEdit(sheet) { it.updateChart(sheet, part, kind, title) }
    fun deleteChart(sheet: Int, part: String) = bookEdit(sheet) { it.deleteChart(sheet, part) }
    fun addConditionalFormat(sheet: Int, range: CellRange, kind: CfKind, v1: String?, v2: String?, style: CfStyle) =
        bookEdit(sheet) { it.addConditionalFormat(sheet, range, kind, v1, v2, style) }
    fun clearConditionalFormats(sheet: Int, range: CellRange?) = bookEdit(sheet) { it.clearConditionalFormats(sheet, range) }
    fun setListValidation(sheet: Int, range: CellRange, items: List<String>) = bookEdit(sheet) { it.setListValidation(sheet, range, items) }
    fun removeValidation(sheet: Int, range: CellRange) = bookEdit(sheet) { it.removeValidation(sheet, range) }
    suspend fun listFor(sheet: Int, col: Int, row: Int): List<String>? =
        withContext(Dispatchers.IO) { lock.withLock { runCatching { book?.listValidation(sheet, col, row) }.getOrNull() } }
    fun freeze(sheet: Int, rows: Int, cols: Int) = bookEdit(sheet) { it.setFreeze(sheet, rows, cols) }
    fun merge(sheet: Int, range: CellRange) = bookEdit(sheet) { it.mergeAndCenter(sheet, range) }
    fun unmerge(sheet: Int) = bookEdit(sheet) { it.unmerge(sheet, CellRange(selCol, selRow, selCol, selRow)) }
    fun insertColumn(sheet: Int, right: Boolean) = bookEdit(sheet) { it.insertColumn(sheet, if (right) selCol + 1 else selCol) }
    fun deleteColumn(sheet: Int) = bookEdit(sheet) { it.deleteColumn(sheet, selCol) }
    fun setColumnWidth(sheet: Int, width: Float) = bookEdit(sheet) { it.setColumnWidth(sheet, selCol, width) }
    suspend fun find(sheet: Int, text: String): List<Pair<Int, Int>> =
        withContext(Dispatchers.IO) { lock.withLock { book?.find(sheet, text).orEmpty() } }
    fun replaceAll(sheet: Int, find: String, replacement: String) {
        viewModelScope.launch {
            try {
                val n = withContext(Dispatchers.IO) { lock.withLock { book?.replaceAll(sheet, find, replacement) ?: 0 } }
                sheets.evictAll(); changed()
                message = if (n == 0) "No se encontró \"$find\"" else "Reemplazado en $n ${if (n == 1) "celda" else "celdas"}"
            } catch (e: Exception) { error = e.message ?: e.toString() }
        }
    }

    // ---- animaciones, vídeo y audio de PowerPoint
    fun setAnimations(slide: Int, list: List<Animation>) = edit { deck?.setAnimations(slide, list); slides.evictAll() }

    fun addMedia(slide: Int, uri: Uri, video: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            busy = true
            try {
                val m = withContext(Dispatchers.IO) { com.docufusion.app.io.MediaInput.read(ctx, uri, video) }
                edit { deck?.addMedia(slide, m.bytes, m.ext, video, m.poster, m.posterW, m.posterH, m.name); slides.evictAll() }
                message = if (video) "Vídeo insertado. Tócalo para verlo; mantenlo pulsado para moverlo" else "Audio insertado. Tócalo para escucharlo"
            } catch (e: Exception) {
                message = e.message ?: "No se pudo insertar"
            } finally { busy = false }
        }
    }

    /** Copia el vídeo o audio de la presentación a un archivo temporal para reproducirlo. */
    suspend fun mediaFile(part: String): java.io.File = withContext(Dispatchers.IO) {
        val dir = java.io.File(getApplication<Application>().cacheDir, "media").apply { mkdirs() }
        val f = java.io.File(dir, "${part.hashCode().toUInt()}.${part.substringAfterLast('.', "mp4")}")
        if (!f.exists() || f.length() == 0L) {
            val bytes = lock.withLock { deck?.mediaBytes(part) } ?: ByteArray(0)
            f.writeBytes(bytes)
        }
        f
    }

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
        message = "Mantén pulsado el ArteLetra para cambiar su tamaño y posición"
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
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Mime.PDF)) { u ->
        if (u != null) scope.launch {
            val f = vm.renderPdf() ?: return@launch
            runCatching { store.exportTo(f, u) }
                .onSuccess {
                    vm.message = "PDF guardado"
                    app.record(f, (vm.displayName.ifEmpty { screen.name }).substringBeforeLast('.') + ".pdf", DocType.PDF, "Guardado como PDF", u)
                }
                .onFailure { vm.error = "No se pudo guardar el PDF: ${it.message}" }
        }
    }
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
                Box {
                    var pdfMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { pdfMenu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                    DropdownMenu(pdfMenu, { pdfMenu = false }) {
                        DropdownMenuItem(text = { Text("Guardar como PDF…") }, leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) }, onClick = {
                            pdfMenu = false
                            savePdf.launch((vm.displayName.ifEmpty { screen.name }).substringBeforeLast('.') + ".pdf")
                        })
                        DropdownMenuItem(text = { Text("Imprimir") }, leadingIcon = { Icon(Icons.Filled.Print, null) }, onClick = {
                            pdfMenu = false
                            scope.launch { vm.renderPdf()?.let { com.docufusion.app.io.Printing.printPdf(context, it, vm.displayName.ifEmpty { screen.name }) } }
                        })
                        DropdownMenuItem(text = { Text("Compartir como PDF") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = {
                            pdfMenu = false
                            scope.launch { vm.renderPdf()?.let { context.startActivity(store.shareIntent(listOf(it), Mime.PDF)) } }
                        })
                    }
                }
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
    // Zoom con dos dedos: las diapositivas se agrandan y se desplazan también de lado
    var z by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(AppTheme.colors.workspace).pinchZoom({ z }, 1f, 4f) { z = it }) {
    val baseW = minOf(maxWidth, 900.dp)
    val viewW = maxWidth
    Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
    Box(Modifier.width(maxOf(viewW, baseW * z)).fillMaxHeight()) {
    LazyColumn(Modifier.align(Alignment.TopCenter).width(baseW * z).fillMaxHeight(), contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items((0 until deck.slideCount).toList(), key = { "$it-${vm.version}" }) { i ->
            val slide by produceState<Slide?>(null, i, vm.version) { value = vm.slide(i) }
            var menu by remember { mutableStateOf(false) }
            var editing by remember { mutableStateOf<SlideItem.Text?>(null) }
            var framing by remember { mutableStateOf<SlideItem?>(null) }
            var playing by remember { mutableStateOf<SlideItem.Media?>(null) }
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
                        onSelect = { item -> vm.currentSlide = i; framing = item },
                        onMedia = { m -> vm.currentSlide = i; playing = m }) } ?: Box(Modifier.fillMaxSize().background(Color.White))
                }
                editing?.let { t ->
                    val art = t.wordArt
                    if (art != null) WordArtDialog(art.text, art.style ?: WordArtStyle.AZUL, art.sizePt, editing = true,
                        onDismiss = { editing = null }) { txt, st, sz -> editing = null; t.shapeId?.let { vm.setWordArt(i, it, txt, st, sz) } }
                    else TextEditDialog("Editar texto", t.plainText, multiLine = true,
                        onDismiss = { editing = null }) { newText -> editing = null; t.shapeId?.let { vm.setText(i, it, newText) } }
                }
                playing?.let { m -> MediaPlayerDialog(vm, m) { playing = null } }
                framing?.let { item ->
                    val id = (item as? SlideItem.Text)?.shapeId ?: (item as? SlideItem.Picture)?.shapeId ?: (item as? SlideItem.Media)?.shapeId
                    if (id == null) framing = null
                    else FrameDialog(item.frame, deck.widthEmu, deck.heightEmu, isPicture = item is SlideItem.Picture || (item as? SlideItem.Media)?.video == true,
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
    // Pasos de animación ya mostrados en cada diapositiva (cada clic muestra el siguiente)
    val revealed = remember { androidx.compose.runtime.mutableStateMapOf<Int, Int>() }
    var playing by remember { mutableStateOf<SlideItem.Media?>(null) }
    fun anims(i: Int) = vm.cachedSlide(i)?.animations.orEmpty()
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        detectTapGestures { p ->
            if (p.x > size.width / 2) {
                val a = anims(index)
                val shown = revealed[index] ?: SlidePlayback.initial(a)
                if (shown < SlidePlayback(a, shown).steps) revealed[index] = shown + 1
                else if (index < deck.slideCount - 1) { forward = true; index++; revealed[index] = SlidePlayback.initial(anims(index)) }
                else onExit()
            } else if (index > 0) { forward = false; index--; revealed[index] = SlidePlayback(anims(index), 0).steps }
        }
    }) {
        AnimatedContent(index, Modifier.fillMaxSize(), transitionSpec = {
            // La transición la define la diapositiva que entra
            transitionSpec(vm.cachedSlide(targetState)?.transition, forward)
        }, label = "presentacion") { i ->
            val slide by produceState(vm.cachedSlide(i), i) { value = vm.slide(i) }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect)) {
                    slide?.let { sl ->
                        val play = if (sl.animations.isEmpty()) null else SlidePlayback(sl.animations, revealed[i] ?: SlidePlayback.initial(sl.animations))
                        SlideCanvas(vm, deck, sl, onMedia = { playing = it }, play = play)
                    }
                }
            }
        }
        Text("${index + 1} / ${deck.slideCount}", Modifier.align(Alignment.BottomCenter).padding(12.dp), color = Color.White.copy(alpha = 0.7f))
        IconButton(onClick = onExit, Modifier.align(Alignment.TopStart).padding(8.dp)) { Icon(Icons.Filled.Close, "Salir", tint = Color.White) }
    }
    playing?.let { m -> MediaPlayerDialog(vm, m) { playing = null } }
    // Precarga las diapositivas para que las transiciones sean fluidas
    LaunchedEffect(Unit) { for (i in 0 until deck.slideCount) vm.slide(i) }
}

private fun hex(h: String?): Color? = h?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** Dibuja una diapositiva escalando posiciones y tamaños de letra al ancho disponible. */
@Composable
private fun SlideCanvas(vm: ViewerViewModel, deck: PptxDeck, slide: Slide, onEditText: ((SlideItem.Text) -> Unit)? = null,
                        onSelect: ((SlideItem) -> Unit)? = null, onMedia: ((SlideItem.Media) -> Unit)? = null,
                        play: SlidePlayback? = null) {
    BoxWithConstraints(Modifier.fillMaxSize().background(hex(slide.backgroundHex) ?: Color.White)) {
        val density = LocalDensity.current
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val pxPerPt = wPx / deck.slideWidthPt
        for (item in slide.items) {
            val f = item.frame
            val pos = Modifier
                .offset { IntOffset((f.x * wPx).roundToInt(), (f.y * hPx).roundToInt()) }
                .size(with(density) { (f.w * wPx).toDp() }, with(density) { (f.h * hPx).toDp() })
            val ctl = play?.control(itemShapeId(item))
            if (ctl == null) SlideItemView(vm, item, pos, pxPerPt, onEditText, onSelect, onMedia)
            else Box(pos) {
                // Animación de la presentación: entrada/salida y énfasis (pulso, giro)
                val scale = remember { androidx.compose.animation.core.Animatable(1f) }
                val rot = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(ctl.emphasisKey) {
                    val e = ctl.emphasis ?: return@LaunchedEffect
                    val half = (e.durationMs / 2).coerceAtLeast(100)
                    when (e.effect) {
                        AnimEffect.SPIN -> { rot.snapTo(0f); rot.animateTo(360f, tween(e.durationMs)); rot.snapTo(0f) }
                        AnimEffect.GROW -> { scale.animateTo(1.5f, tween(half)); scale.animateTo(1f, tween(half)) }
                        else -> { scale.animateTo(1.1f, tween(half)); scale.animateTo(1f, tween(half)) }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(ctl.visible, Modifier.fillMaxSize(), enter = ctl.enter, exit = ctl.exit) {
                    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value; rotationZ = rot.value }) {
                        SlideItemView(vm, item, Modifier.fillMaxSize(), pxPerPt, onEditText, onSelect, onMedia)
                    }
                }
            }
        }
    }
}

private fun itemShapeId(item: SlideItem): String? = when (item) {
    is SlideItem.Text -> item.shapeId; is SlideItem.Picture -> item.shapeId; is SlideItem.Media -> item.shapeId; else -> null
}

@Composable
private fun SlideItemView(vm: ViewerViewModel, item: SlideItem, mod: Modifier, pxPerPt: Float,
                          onEditText: ((SlideItem.Text) -> Unit)?, onSelect: ((SlideItem) -> Unit)?, onMedia: ((SlideItem.Media) -> Unit)?) {
    val density = LocalDensity.current
    fun ptToSp(pt: Float) = with(density) { (pt * pxPerPt).toSp() }
    when (item) {
        is SlideItem.Media -> {
            val bmp by produceState<Bitmap?>(null, item.poster) { value = item.poster?.let { vm.bitmap(it) } }
            val m = mod.pointerInput(item.shapeId) {
                detectTapGestures(onTap = { onMedia?.invoke(item) }, onLongPress = { onSelect?.invoke(item) })
            }
            Box(m.background(Color.Black), contentAlignment = Alignment.Center) {
                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                Icon(if (item.video) Icons.Filled.PlayCircle else Icons.Filled.VolumeUp, if (item.video) "Reproducir vídeo" else "Reproducir audio",
                    tint = Color.White, modifier = Modifier.fillMaxSize(0.4f).background(Color(0x55000000), CircleShape))
            }
        }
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
    val colCount = maxOf(sheet.columnCount, vm.selCol + 1, sheet.charts.maxOfOrNull { it.anchorCol } ?: 0) + 3
    val lastRow = maxOf(sheet.rows.lastOrNull()?.index ?: -1, vm.selRow)
    val byIndex = remember(sheet) { sheet.rows.associateBy { it.index } }
    val ac = AppTheme.colors
    val header = if (ac.isDark) Color(0xFF1E2A33) else Color(0xFFF1F3F4)
    val headerSel = DocType.XLSX.tone().copy(alpha = 0.22f)
    val line = if (ac.isDark) Color(0xFF2E3B46) else Color(0xFFD0D4D9)
    val cellBg = if (ac.isDark) ac.docPaper else Color.White
    // Zoom con dos dedos: celdas y letra más grandes o más pequeñas
    var z by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val widths = (0 until colCount).map { c -> (((sheet.columnWidths[c] ?: 11f) * 7.5f).coerceIn(48f, 320f) * z).dp }
    val frozenCols = sheet.freezeCols.coerceIn(0, colCount - 1)
    val frozenRows = sheet.freezeRows
    val hScroll = rememberScrollState()
    var filterCol by remember { mutableStateOf<Int?>(null) }
    var chartSel by remember { mutableStateOf<com.docufusion.core.office.ChartInfo?>(null) }
    var pickList by remember { mutableStateOf<List<String>?>(null) }
    val listOptions by produceState<List<String>?>(null, sheetIdx, vm.selCol, vm.selRow, vm.version) { value = vm.listFor(sheetIdx, vm.selCol, vm.selRow) }
    // Celdas combinadas: la primera ocupa todo el ancho; el resto se dibuja vacío
    val mergeStart = remember(sheet) { sheet.merges.associateBy { it.c1 to it.r1 } }
    val mergedInner = remember(sheet) { sheet.merges.flatMap { m -> (m.r1..m.r2).flatMap { r -> (m.c1..m.c2).map { c -> c to r } }.filter { it != (m.c1 to m.r1) } }.toSet() }

    @Composable
    fun CellBox(c: Int, rowIndex: Int, w: androidx.compose.ui.unit.Dp) {
        if ((c to rowIndex) in mergedInner) {
            // Parte de una combinación: si es la fila de inicio ya la dibujó la primera celda
            val m = sheet.merges.first { (c to rowIndex) in it }
            if (rowIndex != m.r1) Box(Modifier.width(w).height(30.dp * z).background(cellBg))
            return
        }
        val cell = byIndex[rowIndex]?.cells?.get(c)
        val merge = mergeStart[c to rowIndex]
        val width = if (merge != null) (merge.c1..merge.c2).fold(0.dp) { acc, k -> acc + (widths.getOrNull(k) ?: (82 * z).dp) } else w
        val selected = c == vm.selCol && rowIndex == vm.selRow
        val isFilterHeader = sheet.filter?.let { rowIndex == it.r1 && c in it.c1..it.c2 } == true
        Box(Modifier.width(width).height(30.dp * z)
            .background(hex(cell?.fillHex)?.let { if (ac.isDark) it.copy(alpha = 0.5f).compositeOver(ac.docPaper) else it } ?: cellBg)
            .border(if (selected) 2.dp else 0.5.dp, if (selected) DocType.XLSX.tone() else line)
            .clickable { vm.selectCell(sheetIdx, c, rowIndex) },
            contentAlignment = when { cell?.centered == true || merge != null -> Alignment.Center; cell?.numeric == true -> Alignment.CenterEnd; else -> Alignment.CenterStart }) {
            cell?.bar?.let { f ->
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(f).height(22.dp * z).padding(start = 2.dp)
                    .background(hex(cell.barHex)?.copy(alpha = 0.55f) ?: Color(0x88638EC6), RoundedCornerShape(2.dp)))
            }
            if (cell != null) Text(cell.text, Modifier.padding(horizontal = 4.dp).padding(end = if (isFilterHeader) 18.dp else 0.dp),
                fontSize = (13 * z).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (cell.bold) FontWeight.Bold else FontWeight.Normal,
                color = when { cell.isError -> Color(0xFFD32F2F); cell.fontHex != null -> hex(cell.fontHex) ?: ac.docInk; else -> ac.docInk })
            if (isFilterHeader) {
                val active = vm.version >= 0 && sheet.hiddenRows.isNotEmpty()
                Icon(if (active) Icons.Filled.FilterAlt else Icons.Filled.ArrowDropDown, "Filtrar", tint = DocType.XLSX.tone(),
                    modifier = Modifier.align(Alignment.CenterEnd).size(22.dp).clip(RoundedCornerShape(4.dp)).clickable { filterCol = c })
            }
            if (selected && listOptions != null) Icon(Icons.Filled.ArrowDropDownCircle, "Elegir de la lista", tint = DocType.XLSX.tone(),
                modifier = Modifier.align(Alignment.CenterEnd).size(22.dp).clickable { pickList = listOptions })
        }
    }

    @Composable
    fun GridRow(rowIndex: Int) {
        Row {
            Box(Modifier.width(44.dp).height(30.dp * z).background(if (rowIndex == vm.selRow) headerSel else header).border(0.5.dp, line),
                contentAlignment = Alignment.Center) {
                Text("${rowIndex + 1}", fontSize = (12 * z).sp, color = if (rowIndex == vm.selRow) DocType.XLSX.tone() else ac.muted)
            }
            for (c in 0 until frozenCols) CellBox(c, rowIndex, widths[c])
            Row(Modifier.horizontalScroll(hScroll)) { for (c in frozenCols until colCount) CellBox(c, rowIndex, widths[c]) }
        }
    }

    Column(Modifier.fillMaxSize().pinchZoom({ z }, 0.5f, 2.5f) { z = it }) {
        Row {
            Box(Modifier.width(44.dp).height(26.dp * z).background(header).border(0.5.dp, line))
            @Composable fun Head(c: Int) = Box(Modifier.width(widths[c]).height(26.dp * z).background(if (c == vm.selCol) headerSel else header)
                .border(if (c == frozenCols - 1) 1.5.dp else 0.5.dp, line), contentAlignment = Alignment.Center) {
                Text(XlsxBook.columnName(c), fontSize = (12 * z).sp, color = if (c == vm.selCol) DocType.XLSX.tone() else ac.muted)
            }
            for (c in 0 until frozenCols) Head(c)
            Row(Modifier.horizontalScroll(hScroll)) { for (c in frozenCols until colCount) Head(c) }
        }
        // Filas inmovilizadas: siempre visibles arriba
        for (r in 0 until frozenRows) if (r !in sheet.hiddenRows) GridRow(r)
        if (frozenRows > 0) HorizontalDivider(thickness = 1.5.dp, color = DocType.XLSX.tone().copy(alpha = 0.5f))
        val visible = remember(sheet, lastRow, frozenRows) { (frozenRows until lastRow + 21).filter { it !in sheet.hiddenRows } }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(visible, key = { it }) { rowIndex -> GridRow(rowIndex) }
            if (sheet.truncated) item {
                Text("Se muestran las primeras ${sheet.rows.size} filas.", Modifier.padding(12.dp), color = AppTheme.colors.muted)
            }
        }
        if (sheet.hiddenRows.isNotEmpty() || sheet.charts.isNotEmpty()) {
            HorizontalDivider(color = line)
            Row(Modifier.fillMaxWidth().background(ac.card).horizontalScroll(rememberScrollState()).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (sheet.hiddenRows.isNotEmpty()) AssistChip(onClick = { vm.clearFilter(sheetIdx) },
                    label = { Text("${sheet.hiddenRows.size} filas ocultas por el filtro. Quitar") },
                    leadingIcon = { Icon(Icons.Filled.FilterAltOff, null) })
                for (ch in sheet.charts) ChartView(ch, Modifier.width(220.dp).height(150.dp).clickable { chartSel = ch }, showLegend = false)
            }
        }
    }
    filterCol?.let { c -> sheet.filter?.let { r -> FilterDialog(vm, sheetIdx, r, c, onDismiss = { filterCol = null }) } }
    chartSel?.let { ch ->
        ChartDetailDialog(ch, onDismiss = { chartSel = null }, onChange = { k, t -> chartSel = null; vm.updateChart(sheetIdx, ch.part, k, t) },
            onDelete = { chartSel = null; vm.deleteChart(sheetIdx, ch.part) })
    }
    pickList?.let { opts -> ListPickDialog(opts, onDismiss = { pickList = null }) { v -> pickList = null; vm.setCell(sheetIdx, vm.selCol, vm.selRow, v) } }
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
private fun RibbonTabs(tabs: List<String>, selected: Int, tone: Color, onTools: (() -> Unit)? = null, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        // El botón que abre la lista completa de herramientas va primero, siempre a la vista
        if (onTools != null) com.docufusion.app.ui.common.ToolsButton(tone, onTools)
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
    var tools by remember { mutableStateOf(false) }
    Surface(color = AppTheme.colors.card, shadowElevation = 8.dp, modifier = Modifier.imePadding()) {
        // Pestañas arriba y botones debajo, por encima de los botones del teléfono
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = AppTheme.colors.line)
            RibbonTabs(listOf("Inicio", "Fórmulas", "Insertar"), tab, tone, onTools = { tools = true }) { tab = it }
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
        }
    }
    if (catalog) FunctionCatalogDialog(onDismiss = { catalog = false }) { catalog = false; vm.insertFunction(it) }
    ExcelToolsHost(vm, tools, onCloseTools = { tools = false }, onCatalog = { catalog = true })
}

/** Lista de herramientas de Excel (botón "Herramientas") y sus cuadros de diálogo. */
@Composable
private fun ExcelToolsHost(vm: ViewerViewModel, showTools: Boolean, onCloseTools: () -> Unit, onCatalog: () -> Unit) {
    val tone = DocType.XLSX.tone()
    val sheet = vm.sheetIndex
    val scope = rememberCoroutineScope()
    var tool by remember { mutableStateOf<ExcelTool?>(null) }
    var range by remember { mutableStateOf(CellRange(0, 0, 0, 0)) }
    var colWidth by remember { mutableStateOf(11f) }
    fun open(t: ExcelTool) {
        scope.launch {
            val data = vm.sheet(sheet)
            range = if (t == ExcelTool.FILTER) data?.filter ?: vm.region(sheet) else vm.region(sheet)
            colWidth = data?.columnWidths?.get(vm.selCol) ?: 8.43f
            tool = t
        }
    }
    if (showTools) {
        val I = Icons.Filled
        com.docufusion.app.ui.common.ToolsSheet("Herramientas de Docums Calcula", tone, listOf(
            com.docufusion.app.ui.common.ToolSection("Datos", listOf(
                com.docufusion.app.ui.common.ToolItem(I.FilterAlt, "Filtro", "Ver solo algunas filas") { open(ExcelTool.FILTER) },
                com.docufusion.app.ui.common.ToolItem(I.FilterAltOff, "Quitar filtro", "Mostrar todas las filas") { vm.clearFilter(sheet) },
                com.docufusion.app.ui.common.ToolItem(I.ArrowDropDownCircle, "Lista desplegable", "Validación de datos") { open(ExcelTool.LIST) },
                com.docufusion.app.ui.common.ToolItem(I.FindReplace, "Buscar y reemplazar", "En toda la hoja") { open(ExcelTool.FIND) },
                com.docufusion.app.ui.common.ToolItem(I.ArrowUpward, "Ordenar A → Z", "Por la columna activa") { vm.sort(sheet, true) },
                com.docufusion.app.ui.common.ToolItem(I.ArrowDownward, "Ordenar Z → A", "Por la columna activa") { vm.sort(sheet, false) },
            )),
            com.docufusion.app.ui.common.ToolSection("Insertar", listOf(
                com.docufusion.app.ui.common.ToolItem(I.BarChart, "Gráfico", "Columnas, barras, líneas, circular") { open(ExcelTool.CHART) },
                com.docufusion.app.ui.common.ToolItem(I.ViewColumn, "Columna a la izquierda", "Desplaza a la derecha") { vm.insertColumn(sheet, right = false) },
                com.docufusion.app.ui.common.ToolItem(I.ViewColumn, "Columna a la derecha", "Tras la activa") { vm.insertColumn(sheet, right = true) },
                com.docufusion.app.ui.common.ToolItem(I.PlaylistAdd, "Fila arriba", "Encima de la activa") { vm.insertRow(sheet, below = false) },
                com.docufusion.app.ui.common.ToolItem(I.PlaylistAdd, "Fila abajo", "Debajo de la activa") { vm.insertRow(sheet, below = true) },
                com.docufusion.app.ui.common.ToolItem(I.Delete, "Eliminar columna", "La columna activa") { vm.deleteColumn(sheet) },
                com.docufusion.app.ui.common.ToolItem(I.PlaylistRemove, "Eliminar fila", "La fila activa") { vm.deleteRow(sheet) },
            )),
            com.docufusion.app.ui.common.ToolSection("Formato", listOf(
                com.docufusion.app.ui.common.ToolItem(I.FormatPaint, "Formato condicional", "Resaltar, escalas y barras") { open(ExcelTool.CONDITIONAL) },
                com.docufusion.app.ui.common.ToolItem(I.CallMerge, "Combinar y centrar", "La tabla o selección") {
                    scope.launch { val r = vm.region(sheet); vm.merge(sheet, CellRange(r.c1, vm.selRow, r.c2, vm.selRow)) }
                },
                com.docufusion.app.ui.common.ToolItem(I.CallSplit, "Separar celdas", "Deshace la combinación") { vm.unmerge(sheet) },
                com.docufusion.app.ui.common.ToolItem(I.WidthNormal, "Ancho de columna", "De la columna activa") { open(ExcelTool.WIDTH) },
            )),
            com.docufusion.app.ui.common.ToolSection("Vista", listOf(
                com.docufusion.app.ui.common.ToolItem(I.ViewDay, "Inmovilizar fila superior", "Siempre visible al bajar") { vm.freeze(sheet, 1, 0) },
                com.docufusion.app.ui.common.ToolItem(I.ViewWeek, "Inmovilizar primera columna", "Siempre visible al desplazar") { vm.freeze(sheet, 0, 1) },
                com.docufusion.app.ui.common.ToolItem(I.GridOn, "Inmovilizar paneles", "Por encima y a la izquierda de la celda activa") { vm.freeze(sheet, vm.selRow, vm.selCol) },
                com.docufusion.app.ui.common.ToolItem(I.GridOff, "Movilizar paneles", "Quita la inmovilización") { vm.freeze(sheet, 0, 0) },
            )),
            com.docufusion.app.ui.common.ToolSection("Fórmulas", listOf(
                com.docufusion.app.ui.common.ToolItem(I.Functions, "Autosuma", "SUMA del rango contiguo") { vm.quickFunction(sheet, "SUMA") },
                com.docufusion.app.ui.common.ToolItem(I.Calculate, "Insertar función", "Las 33 funciones") { onCatalog() },
                com.docufusion.app.ui.common.ToolItem(I.Functions, "Promedio", "PROMEDIO") { vm.quickFunction(sheet, "PROMEDIO") },
                com.docufusion.app.ui.common.ToolItem(I.Functions, "Contar", "CONTAR") { vm.quickFunction(sheet, "CONTAR") },
            )),
        ), onDismiss = onCloseTools)
    }
    when (tool) {
        ExcelTool.CHART -> InsertChartDialog(range.ref, onDismiss = { tool = null }) { r, k, t -> tool = null; vm.addChart(sheet, r, k, t) }
        ExcelTool.CONDITIONAL -> ConditionalFormatDialog(range.ref, onDismiss = { tool = null },
            onOk = { r, k, a, b, st -> tool = null; vm.addConditionalFormat(sheet, r, k, a, b, st) },
            onClear = { r -> tool = null; vm.clearConditionalFormats(sheet, r) })
        ExcelTool.FILTER -> FilterDialog(vm, sheet, range, vm.selCol, onDismiss = { tool = null })
        ExcelTool.LIST -> ListValidationDialog(CellRange(vm.selCol, vm.selRow, vm.selCol, maxOf(vm.selRow, range.r2)).ref, onDismiss = { tool = null },
            onOk = { r, items -> tool = null; vm.setListValidation(sheet, r, items) },
            onRemove = { r -> tool = null; vm.removeValidation(sheet, r) })
        ExcelTool.FIND -> FindReplaceDialog(vm, sheet, onDismiss = { tool = null })
        ExcelTool.WIDTH -> ColumnWidthDialog(XlsxBook.columnName(vm.selCol), colWidth, onDismiss = { tool = null }) { w -> tool = null; vm.setColumnWidth(sheet, w) }
        null -> {}
    }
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
    var tools by remember { mutableStateOf(false) }
    var animPanel by remember { mutableStateOf<Boolean?>(null) }   // true = abrir añadiendo
    val cur = vm.currentSlide.coerceIn(0, (deck.slideCount - 1).coerceAtLeast(0))
    val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.addPicture(cur, u) }
    val pickVideo = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u -> if (u != null) vm.addMedia(cur, u, video = true) }
    val pickAudio = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u -> if (u != null) vm.addMedia(cur, u, video = false) }
    Surface(color = AppTheme.colors.card, shadowElevation = 8.dp) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = AppTheme.colors.line)
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Diapositiva ${cur + 1} seleccionada", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.muted)
                com.docufusion.app.ui.common.ToolsButton(tone) { tools = true }
            }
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
                RibbonButton(Icons.Filled.FormatColorText, "ArteLetra", tone) { wordArt = true }
                RibbonButton(Icons.Filled.Animation, "Animaciones", tone) { animPanel = false }
                RibbonButton(Icons.Filled.Movie, "Vídeo", tone) { pickVideo.launch("video/*") }
                RibbonButton(Icons.Filled.MusicNote, "Audio", tone) { pickAudio.launch("audio/*") }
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
    animPanel?.let { adding ->
        AnimationsDialog(vm, cur, startAdding = adding, onDismiss = { animPanel = null }, onPreview = { animPanel = null; onPresent() })
    }
    if (tools) {
        val I = Icons.Filled
        com.docufusion.app.ui.common.ToolsSheet("Herramientas de Docums Presenta", tone, listOf(
            com.docufusion.app.ui.common.ToolSection("Animaciones", listOf(
                com.docufusion.app.ui.common.ToolItem(I.Animation, "Añadir animación", "Entrada, énfasis o salida") { animPanel = true },
                com.docufusion.app.ui.common.ToolItem(I.FormatListNumbered, "Panel de animaciones", "Orden, inicio y duración") { animPanel = false },
                com.docufusion.app.ui.common.ToolItem(I.Slideshow, "Vista previa", "Presentar desde esta diapositiva") { onPresent() },
            )),
            com.docufusion.app.ui.common.ToolSection("Multimedia", listOf(
                com.docufusion.app.ui.common.ToolItem(I.Movie, "Vídeo", "MP4 del teléfono, incrustado") { pickVideo.launch("video/*") },
                com.docufusion.app.ui.common.ToolItem(I.MusicNote, "Audio", "MP3, M4A o WAV, incrustado") { pickAudio.launch("audio/*") },
                com.docufusion.app.ui.common.ToolItem(I.Image, "Imagen", "De la galería") {
                    pickImage.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                com.docufusion.app.ui.common.ToolItem(I.FormatColorText, "ArteLetra", "Texto decorado") { wordArt = true },
                com.docufusion.app.ui.common.ToolItem(I.TextFields, "Cuadro de texto", "Texto libre") { vm.addTextBox(cur) { editNewBox = it } },
            )),
            com.docufusion.app.ui.common.ToolSection("Diapositiva", listOf(
                com.docufusion.app.ui.common.ToolItem(I.Add, "Nueva diapositiva", "Título y contenido") { vm.addSlide(cur, NewSlideLayout.TITLE_AND_CONTENT) },
                com.docufusion.app.ui.common.ToolItem(I.AutoAwesomeMotion, "Transiciones", "Al pasar de diapositiva") { transitions = true },
                com.docufusion.app.ui.common.ToolItem(I.Wallpaper, "Fondo", "Color de la diapositiva") { bgMenu = true },
                com.docufusion.app.ui.common.ToolItem(I.PlayArrow, "Presentar", "Con animaciones y vídeos") { onPresent() },
            )),
        ), onDismiss = { tools = false })
    }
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
