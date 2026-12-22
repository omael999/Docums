@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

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
import android.graphics.RectF
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.docufusion.app.io.SlideRenderer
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
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.wrapContentWidth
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
import com.docufusion.core.office.*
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
import androidx.compose.foundation.gestures.detectDragGestures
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
import com.docufusion.core.office.CellFormat
import com.docufusion.core.office.TextFormat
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

    private fun changed() { version++; dirty = true; refreshUndo() }

    // ---- deshacer y rehacer
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    private val history get() = deck?.history ?: book?.history
    private fun refreshUndo() { canUndo = history?.canUndo == true; canRedo = history?.canRedo == true }

    /** Ejecuta un cambio y lo guarda como un paso que se puede deshacer; si falla, el documento queda como estaba. */
    private suspend fun <T> mutate(block: () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            val h = history
            h?.begin()
            try { block().also { h?.commit() } } catch (e: Exception) {
                if (h != null) { h.rollback(); deck?.reload(); book?.reload() }
                throw e
            } finally { slides.evictAll(); sheets.evictAll() }
        }
    }

    fun undo() = travel { deck?.undo() ?: book?.undo() }
    fun redo() = travel { deck?.redo() ?: book?.redo() }
    private fun travel(step: () -> Boolean?) {
        val pending = takeInline()
        viewModelScope.launch {
            try {
                if (pending != null) mutate(pending)
                withContext(Dispatchers.IO) { lock.withLock { step(); slides.evictAll(); sheets.evictAll() } }
                selShape = null; multi = emptyList(); selRange = null
                deck?.let { currentSlide = currentSlide.coerceIn(0, it.slideCount - 1) }
                book?.let { sheetIndex = sheetIndex.coerceIn(0, it.sheets.size - 1) }
                changed()
                if (book != null) { barText = cellInput(sheetIndex, selCol, selRow); refreshLook(sheetIndex) }
            } catch (e: Exception) { error = e.message ?: e.toString() }
        }
    }

    /** Copia del documento con los cambios hechos hasta ahora (para compartir). */
    suspend fun exportCopy(name: String): File? {
        val pending = takeInline()
        return try {
            if (pending != null) { mutate(pending); changed() }
            withContext(Dispatchers.IO) { lock.withLock {
                val f = getApplication<Application>().fileStore.newExportFile(name)
                f.outputStream().buffered().use { o -> deck?.save(o) ?: book?.save(o) }
                f
            } }
        } catch (e: Exception) { error = "No se pudo preparar el archivo: ${e.message}"; null }
    }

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

    /**
     * Cambia el documento. Si se estaba escribiendo en una diapositiva, primero se guarda lo escrito (salvo con
     * [keepInline], para dar formato mientras se escribe).
     */
    private fun edit(keepInline: Boolean = false, block: () -> Unit) {
        val pending = if (keepInline) null else takeInline()
        viewModelScope.launch {
            try { mutate { pending?.invoke(); block() }; changed() }
            catch (e: Exception) { error = e.message ?: e.toString() }
        }
    }

    // Excel
    suspend fun cellInput(sheet: Int, col: Int, row: Int): String =
        withContext(Dispatchers.IO) { lock.withLock { book?.cellInput(sheet, col, row) ?: "" } }
    fun setCell(sheet: Int, col: Int, row: Int, input: String) {
        if (blocked(sheet)) return
        viewModelScope.launch {
            val bad = withContext(Dispatchers.IO) { lock.withLock { runCatching { book?.validationError(sheet, col, row, input) }.getOrNull() } }
            if (bad != null) { message = bad; barText = cellInput(sheet, selCol, selRow); return@launch }
            edit { book?.setCell(sheet, col, row, input) }
        }
    }

    /** ¿La hoja está protegida? Entonces no se cambia y se avisa. */
    private fun blocked(sheet: Int): Boolean {
        val p = runCatching { book?.isProtected(sheet) }.getOrNull() == true
        if (p) message = "La hoja está protegida. Desprotégela en Revisar > Desproteger hoja."
        return p
    }

    // Excel: celda seleccionada y barra de fórmulas
    var selCol by mutableIntStateOf(0)
    var selRow by mutableIntStateOf(0)
    private var barState by mutableStateOf("")
    /** Texto de la barra de fórmulas. Al asignarlo desde fuera se toma como "sin cambios". */
    var barText: String
        get() = barState
        set(v) { barState = v; barDirty = false }
    var barDirty = false; private set
    fun typeInBar(t: String) { barState = t; barDirty = true }

    /**
     * Toque en una celda mientras se escribe, como en Excel: en una fórmula a medias ("=SUMA(") añade la celda;
     * si no, guarda lo escrito y pasa a la celda tocada.
     */
    fun tapCell(sheet: Int, col: Int, row: Int) {
        val t = barText
        if (barDirty && !(col == selCol && row == selRow)) {
            if (t.startsWith("=") && t.trimEnd().last() in "=(+-*/;,:<>&^") { typeInBar(t + XlsxBook.columnName(col) + (row + 1)); return }
            commitBar(sheet)
        }
        selectCell(sheet, col, row)
    }

    fun selectCell(sheet: Int, col: Int, row: Int) {
        selCol = col; selRow = row; selRange = null
        brush?.let { (bs, from) ->
            brush = null
            if (bs == sheet) {
                bookEdit(sheet) { it.copyFormat(sheet, from, CellRange(col, row, col, row)) }
                message = "Formato aplicado"
                return
            }
        }
        viewModelScope.launch { barText = cellInput(sheet, col, row); refreshLook(sheet) }
    }

    /** Rango seleccionado (null = solo la celda activa) y modo "seleccionar rango" (cada toque amplía). */
    var selRange by mutableStateOf<CellRange?>(null)
    var rangeMode by mutableStateOf(false)
    val selection: CellRange get() = selRange ?: CellRange(selCol, selRow, selCol, selRow)
    /** Formato de la celda activa (para marcar Negrita, Cursiva… en la cinta). */
    var look by mutableStateOf(com.docufusion.core.office.Cell(""))
    /** Herramienta pedida desde la cinta (la abre la lista de herramientas). */
    var pendingTool by mutableStateOf<ExcelTool?>(null)

    fun extendTo(col: Int, row: Int) {
        selRange = CellRange(minOf(selCol, col), minOf(selRow, row), maxOf(selCol, col), maxOf(selRow, row))
    }
    fun selectRows(r1: Int, r2: Int, lastCol: Int) { selRow = r1; selCol = 0; selRange = CellRange(0, r1, lastCol, r2) }
    fun selectCols(c1: Int, c2: Int, lastRow: Int) { selCol = c1; selRow = 0; selRange = CellRange(c1, 0, c2, lastRow) }

    private suspend fun refreshLook(sheet: Int) {
        look = withContext(Dispatchers.IO) { lock.withLock { runCatching { book?.cellLook(sheet, selCol, selRow) }.getOrNull() } } ?: com.docufusion.core.office.Cell("")
    }

    fun commitBar(sheet: Int) { barDirty = false; setCell(sheet, selCol, selRow, barText) }

    private fun bookEdit(sheet: Int, allowProtected: Boolean = false, block: (XlsxBook) -> Unit) {
        if (!allowProtected && blocked(sheet)) return
        edit { book?.let(block); sheets.evictAll() }
        viewModelScope.launch { kotlinx.coroutines.delay(150); barText = cellInput(sheet, selCol, selRow); refreshLook(sheet) }
    }

    // ---- Inicio: formato del rango seleccionado
    fun format(sheet: Int, f: com.docufusion.core.office.CellFormat) { val r = selection; bookEdit(sheet) { it.formatRange(sheet, r, f) } }
    fun toggleBold(sheet: Int) = format(sheet, com.docufusion.core.office.CellFormat(bold = !look.bold))
    fun toggleItalic(sheet: Int) = format(sheet, com.docufusion.core.office.CellFormat(italic = !look.italic))
    fun toggleUnderline(sheet: Int) = format(sheet, com.docufusion.core.office.CellFormat(underline = !look.underline))
    fun toggleStrike(sheet: Int) = format(sheet, com.docufusion.core.office.CellFormat(strike = !look.strike))
    fun toggleWrap(sheet: Int) = format(sheet, com.docufusion.core.office.CellFormat(wrap = !look.wrap))
    fun fill(sheet: Int, hex: String) = format(sheet, com.docufusion.core.office.CellFormat(fill = hex))
    fun numberFormat(sheet: Int, kind: NumberFormatKind) = format(sheet, com.docufusion.core.office.CellFormat(numberFormat = kind))
    /** Copiar formato: guarda el formato de la selección; el siguiente toque en una celda lo aplica allí. */
    var brush by mutableStateOf<Pair<Int, CellRange>?>(null)
    fun toggleBrush(sheet: Int) {
        if (brush != null) { brush = null; message = "Copiar formato cancelado"; return }
        brush = sheet to selection
        message = "Formato de ${selection.ref} copiado. Toca la celda donde quieras aplicarlo"
    }
    fun clear(sheet: Int, kind: com.docufusion.core.office.ClearKind) { val r = selection; bookEdit(sheet) { it.clearRange(sheet, r, kind) } }

    // ---- copiar, cortar y pegar celdas
    fun copyCells(sheet: Int, cut: Boolean) {
        if (cut && blocked(sheet)) return
        val r = selection
        viewModelScope.launch {
            val c = withContext(Dispatchers.IO) { lock.withLock { runCatching { book?.copy(sheet, r, cut) }.getOrNull() } } ?: return@launch
            CalcClipboard.clip = c
            val n = (r.r2 - r.r1 + 1) * (r.c2 - r.c1 + 1)
            message = (if (cut) "Cortado" else "Copiado") + ": ${r.ref} ($n ${if (n == 1) "celda" else "celdas"}). Elige dónde y toca Pegar"
        }
    }
    fun pasteCells(sheet: Int) {
        val c = CalcClipboard.clip ?: run { message = "Primero copia o corta unas celdas"; return }
        bookEdit(sheet) { it.paste(sheet, selCol, selRow, c) }
        if (c.cut) CalcClipboard.clip = null
        selRange = CellRange(selCol, selRow, selCol + c.range.c2 - c.range.c1, selRow + c.range.r2 - c.range.r1)
    }

    // ---- Datos
    fun fillCells(sheet: Int, down: Boolean, series: Boolean) {
        val r = selRange ?: run { message = "Selecciona primero el rango a rellenar (la primera celda y hasta dónde)"; return }
        bookEdit(sheet) { it.fill(sheet, r, down, series) }
    }
    fun removeDuplicates(sheet: Int, header: Boolean) {
        if (blocked(sheet)) return
        viewModelScope.launch {
            val r = selRange ?: region(sheet)
            try {
                val n = mutate { book?.removeDuplicates(sheet, r, header) ?: 0 }
                changed()
                message = if (n == 0) "No había filas repetidas en ${r.ref}" else "Se quitaron $n ${if (n == 1) "fila repetida" else "filas repetidas"}"
            } catch (e: Exception) { error = e.message }
        }
    }
    fun textToColumns(sheet: Int, delimiter: String) {
        if (blocked(sheet)) return
        val r = selRange ?: CellRange(selCol, selRow, selCol, selRow)
        viewModelScope.launch {
            try {
                val n = mutate { book?.textToColumns(sheet, r.c1, r.r1, r.r2, delimiter) ?: 0 }
                changed()
                message = if (n < 2) "No se encontró el separador en la selección" else "Texto separado en $n columnas"
            } catch (e: Exception) { error = e.message }
        }
    }

    // ---- hojas
    fun addSheet() = bookEdit(sheetIndex, allowProtected = true) { b -> val i = b.addSheet(); viewModelScope.launch { sheetIndex = i; selectCell(i, 0, 0) } }
    fun duplicateSheet(i: Int) = bookEdit(i, allowProtected = true) { b -> val n = b.duplicateSheet(i); viewModelScope.launch { sheetIndex = n; selectCell(n, 0, 0) } }
    fun renameSheet(i: Int, name: String) = bookEdit(i, allowProtected = true) { it.renameSheet(i, name) }
    fun deleteSheet(i: Int) = bookEdit(i, allowProtected = true) { b -> b.deleteSheet(i); viewModelScope.launch { sheetIndex = 0; selectCell(0, 0, 0) } }

    // ---- filas y columnas
    fun hideRows(sheet: Int, hidden: Boolean) { val r = selection; bookEdit(sheet) { it.setRowsHidden(sheet, r.r1, r.r2, hidden) } }
    fun hideCols(sheet: Int, hidden: Boolean) { val r = selection; bookEdit(sheet) { it.setColsHidden(sheet, r.c1, r.c2, hidden) } }
    fun showAll(sheet: Int, lastRow: Int, lastCol: Int) = bookEdit(sheet) {
        it.setRowsHidden(sheet, 0, lastRow, false); it.setColsHidden(sheet, 0, lastCol, false)
    }
    fun rowHeight(sheet: Int, pt: Float?) { val r = selection; bookEdit(sheet) { it.setRowHeight(sheet, r.r1, r.r2, pt) } }
    fun autoFit(sheet: Int) { val r = selection; bookEdit(sheet) { it.autoFitColumns(sheet, r.c1, r.c2) } }

    // ---- hipervínculos y protección
    fun setHyperlink(sheet: Int, url: String, text: String?) = bookEdit(sheet) { it.setHyperlink(sheet, selCol, selRow, url, text) }
    fun removeHyperlink(sheet: Int) = bookEdit(sheet) { it.removeHyperlink(sheet, selCol, selRow) }
    fun setProtected(sheet: Int, on: Boolean) {
        bookEdit(sheet, allowProtected = true) { it.setProtected(sheet, on) }
        message = if (on) "Hoja protegida: no se puede cambiar hasta que la desprotejas" else "Hoja desprotegida"
    }
    fun sort(sheet: Int, ascending: Boolean) { val c = selCol; val r = selRow; bookEdit(sheet) { it.sortByColumn(sheet, c, ascending, r) } }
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
    fun merge(sheet: Int, range: CellRange) = bookEdit(sheet) { it.mergeAndCenter(sheet, selRange ?: range) }
    fun unmerge(sheet: Int) = bookEdit(sheet) { it.unmerge(sheet, CellRange(selCol, selRow, selCol, selRow)) }
    fun insertColumn(sheet: Int, right: Boolean) = bookEdit(sheet) { it.insertColumn(sheet, if (right) selCol + 1 else selCol) }
    fun deleteColumn(sheet: Int) = bookEdit(sheet) { it.deleteColumn(sheet, selCol) }
    fun setColumnWidth(sheet: Int, width: Float) = bookEdit(sheet) { it.setColumnWidth(sheet, selCol, width) }
    suspend fun find(sheet: Int, text: String): List<Pair<Int, Int>> =
        withContext(Dispatchers.IO) { lock.withLock { book?.find(sheet, text).orEmpty() } }
    fun replaceAll(sheet: Int, find: String, replacement: String) {
        if (blocked(sheet)) return
        viewModelScope.launch {
            try {
                val n = mutate { book?.replaceAll(sheet, find, replacement) ?: 0 }
                changed()
                message = if (n == 0) "No se encontró \"$find\"" else "Reemplazado en $n ${if (n == 1) "celda" else "celdas"}"
            } catch (e: Exception) { error = e.message ?: e.toString() }
        }
    }

    // ---- herramientas avanzadas de Excel
    var proTool by mutableStateOf<ProTool?>(null)
    /** Cambia el libro, espera a que termine y avisa con el texto que devuelva [block]. */
    fun proEdit(sheet: Int, allowProtected: Boolean = false, block: (XlsxBook) -> String?) {
        if (!allowProtected && blocked(sheet)) return
        viewModelScope.launch {
            busy = true
            try {
                val b = book ?: return@launch
                val before = b.sheets.size
                val msg = mutate { block(b) }
                changed(); msg?.let { message = it }
                // Si se creó una hoja, se abre
                if (b.sheets.size > before) { sheetIndex = b.sheets.size - 1; selectCell(sheetIndex, 0, 0) }
                else { barText = cellInput(sheet, selCol, selRow); refreshLook(sheet) }
            } catch (e: Exception) { error = e.message ?: e.toString() } finally { busy = false }
        }
    }
    suspend fun <T> readBook(block: (XlsxBook) -> T): T? = withContext(Dispatchers.IO) { lock.withLock { book?.let { b -> runCatching { block(b) }.getOrNull() } } }

    // ---- herramientas avanzadas de PowerPoint
    var pptTool by mutableStateOf<PptTool?>(null)
    /** Selección de varios objetos de la diapositiva actual. */
    var multiMode by mutableStateOf(false)
    var multi by mutableStateOf<List<String>>(emptyList())
    /** Objeto del que se está copiando el formato. */
    var styleBrush by mutableStateOf<Pair<Int, String>?>(null)
    var tableCell by mutableStateOf<Triple<Int, String, Pair<Int, Int>>?>(null)
    fun toggleMulti() {
        commitInline(); multiMode = !multiMode; if (multiMode) jumpTo = currentSlide
        multi = if (multiMode) selShape?.takeIf { it.first == currentSlide }?.let { listOf(it.second) } ?: emptyList() else emptyList()
        selShape = null
    }
    /** Toque en un objeto: devuelve true si se usó para la selección múltiple o para pegar formato. */
    fun tapped(slide: Int, id: String): Boolean {
        styleBrush?.let { (s, from) ->
            styleBrush = null
            deckEdit { it.copyStyle(s, from, slide, id); "Formato aplicado" }
            return true
        }
        if (!multiMode) return false
        if (slide != currentSlide) { currentSlide = slide; multi = emptyList() }
        multi = if (id in multi) multi - id else multi + id
        return true
    }
    fun deckEdit(then: () -> Unit = {}, block: (PptxDeck) -> String?) {
        val pending = takeInline()
        viewModelScope.launch {
            try { val d = deck ?: return@launch; val msg = mutate { pending?.invoke(); block(d) }; changed(); msg?.let { message = it }; jumpTo = currentSlide; then() }
            catch (e: Exception) { error = e.message ?: e.toString() }
        }
    }
    suspend fun <T> readDeck(block: (PptxDeck) -> T): T? = withContext(Dispatchers.IO) { lock.withLock { deck?.let { d -> runCatching { block(d) }.getOrNull() } } }
    fun copyObject(slide: Int, id: String) {
        viewModelScope.launch { SlideClipboard.clip = readDeck { it.copyShape(slide, id) }; message = "Objeto copiado. Ve a otra diapositiva y toca Pegar objeto" }
    }
    fun pasteObject(slide: Int) {
        val c = SlideClipboard.clip ?: run { message = "Primero copia un objeto (Formato > Copiar objeto)"; return }
        var id = ""
        deckEdit({ selShape = slide to id }) { id = it.pasteShape(slide, c); null }
    }
    fun pictureBackground(slide: Int, image: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try { val data = withContext(Dispatchers.IO) { com.docufusion.app.io.ImageInput.read(ctx, image) }; deckEdit { it.setPictureBackground(slide, data.bytes, data.ext, false); null } }
            catch (e: Exception) { message = "No se pudo poner la imagen: ${e.message}" }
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
            typeInBar(sug.replace("SUMA(", "$es("))
        }
    }

    fun insertFunction(es: String) {
        typeInBar(if (barText.isBlank() || !barText.startsWith("=")) "=$es(" else barText + "$es(")
    }

    // PowerPoint
    var currentSlide by mutableIntStateOf(0)
    /** Diapositiva a la que hay que desplazar la lista. */
    var jumpTo by mutableStateOf<Int?>(null)
    fun setText(slide: Int, shapeId: String, text: String) = edit { deck?.setShapeText(slide, shapeId, text); slides.evictAll() }

    // ---- edición directa del texto sobre la diapositiva (sin cuadros de diálogo)
    /** Qué se está escribiendo: una forma o una celda (fila, columna) de una tabla. */
    data class InlineEdit(val slide: Int, val shapeId: String, val cell: Pair<Int, Int>? = null)
    companion object { /** "Forma" que representa las notas del orador de la diapositiva. */ const val NOTES = "#notas" }
    var inline by mutableStateOf<InlineEdit?>(null)
    var inlineText by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    private var inlineOriginal = ""

    /** Empieza a escribir en una forma o celda (guardando antes lo que se estuviera escribiendo). */
    fun startInline(slide: Int, shapeId: String, text: String, cell: Pair<Int, Int>? = null, selectAll: Boolean = false, caret: Int? = null) {
        val same = inline == InlineEdit(slide, shapeId, cell)
        if (same) return
        commitInline()
        tableCell = cell?.let { Triple(slide, shapeId, it) }
        inlineOriginal = text
        inlineText = androidx.compose.ui.text.input.TextFieldValue(text,
            if (selectAll) androidx.compose.ui.text.TextRange(0, text.length) else androidx.compose.ui.text.TextRange((caret ?: text.length).coerceIn(0, text.length)))
        inline = InlineEdit(slide, shapeId, cell)
        currentSlide = slide
        if (cell == null && shapeId != NOTES) selShape = slide to shapeId
    }

    /** Guarda lo escrito y deja de editar. */
    fun commitInline() { takeInline()?.let { op -> edit(keepInline = true) { op(); slides.evictAll() } } }

    /** Deja de editar y devuelve el cambio pendiente (para aplicarlo dentro del cerrojo del documento). */
    private fun takeInline(): (() -> Unit)? {
        val e = inline ?: return null
        inline = null
        val t = inlineText.text
        if (t == inlineOriginal) return null
        val d = deck ?: return null
        val cell = e.cell
        return when {
            e.shapeId == NOTES -> { { d.setNotes(e.slide, t) } }
            cell != null -> { { d.setTableCell(e.slide, e.shapeId, cell.first, cell.second, t) } }
            else -> { { d.setShapeText(e.slide, e.shapeId, t) } }
        }
    }

    /** Guarda el texto sin dejar de editar (antes de dar formato a una selección). */
    private fun flushInline() {
        val e = inline ?: return
        val t = inlineText.text
        if (t == inlineOriginal) return
        inlineOriginal = t
        val cell = e.cell
        if (e.shapeId == NOTES) return
        edit(keepInline = true) {
            if (cell != null) deck?.setTableCell(e.slide, e.shapeId, cell.first, cell.second, t) else deck?.setShapeText(e.slide, e.shapeId, t)
            slides.evictAll()
        }
    }
    fun setTransition(slide: Int, t: Transition?, all: Boolean) = edit {
        val d = deck ?: return@edit
        if (all) for (i in 0 until d.slideCount) d.setTransition(i, t) else d.setTransition(slide, t)
        slides.evictAll()
    }
    fun addSlide(after: Int, layout: NewSlideLayout) = edit { deck?.addSlide(after, layout)?.let { currentSlide = it; viewModelScope.launch { jumpTo = it } }; slides.evictAll() }
    fun addTextBox(slide: Int, onCreated: (String) -> Unit) = edit {
        val id = deck?.addTextBox(slide, "Texto") ?: return@edit
        slides.evictAll()
        // Se empieza a escribir enseguida en el cuadro nuevo, con "Texto" seleccionado para reemplazarlo
        viewModelScope.launch { onCreated(id); startInline(slide, id, "Texto", selectAll = true) }
    }
    fun setBackground(slide: Int, hex: String?) = edit { deck?.setBackground(slide, hex); slides.evictAll() }

    // ---- forma seleccionada (mantener pulsada) y su formato
    var selShape by mutableStateOf<Pair<Int, String>?>(null)
    /** Presentar con la vista del moderador (notas, siguiente diapositiva y cronómetro). */
    var presenterView by mutableStateOf(false)
    /** Pide abrir "Posición y tamaño" de la forma seleccionada. */
    var frameRequest by mutableStateOf(false)
    private fun withShape(block: (PptxDeck, Int, String) -> Unit) {
        val (s, id) = selShape ?: run { message = "Toca un texto o mantén pulsada una forma o una imagen para seleccionarla"; return }
        val same = inline?.shapeId == id && inline?.slide == s
        if (same) flushInline()
        edit(keepInline = same) { deck?.let { block(it, s, id) }; slides.evictAll() }
    }
    /** Formato del texto: si se está escribiendo con texto seleccionado, solo a la selección (como en PowerPoint). */
    fun textFormat(f: com.docufusion.core.office.TextFormat) {
        val e = inline
        val sel = inlineText.selection
        if (e != null && e.cell == null && e.shapeId != NOTES && !sel.collapsed) {
            flushInline()
            edit(keepInline = true) { deck?.setTextFormatRange(e.slide, e.shapeId, sel.min, sel.max, f); slides.evictAll() }
        } else withShape { d, s, id -> d.setTextFormat(s, id, f) }
    }
    fun shapeFill(hex: String) = withShape { d, s, id -> d.setShapeFill(s, id, hex) }
    fun shapeLine(hex: String) = withShape { d, s, id -> d.setShapeLine(s, id, hex) }
    fun rotateShape(deg: Float) = withShape { d, s, id -> d.rotateShape(s, id, deg) }
    fun arrange(front: Boolean) = withShape { d, s, id -> d.arrange(s, id, front) }
    fun duplicateShape() = withShape { d, s, id -> val n = d.duplicateShape(s, id); viewModelScope.launch { selShape = s to n } }
    fun deleteSelected() = withShape { d, s, id -> d.deleteShape(s, id); viewModelScope.launch { selShape = null } }
    fun addShape(slide: Int, kind: com.docufusion.core.office.ShapeKind) = edit {
        val id = deck?.addShape(slide, kind) ?: return@edit; slides.evictAll()
        viewModelScope.launch { selShape = slide to id; jumpTo = slide; message = "Forma insertada. Arrástrala para moverla y usa las esquinas para cambiar su tamaño" }
    }
    fun addTable(slide: Int, rows: Int, cols: Int) = edit {
        val id = deck?.addTable(slide, rows, cols) ?: return@edit; slides.evictAll()
        viewModelScope.launch { selShape = slide to id; jumpTo = slide; message = "Tabla insertada. Tócala para escribir en sus celdas" }
    }
    suspend fun tableText(slide: Int, id: String): String = withContext(Dispatchers.IO) { lock.withLock { deck?.tableText(slide, id) ?: "" } }
    fun setTableText(slide: Int, id: String, text: String) = edit { deck?.setTableText(slide, id, text); slides.evictAll() }
    fun addSlideChart(slide: Int, kind: ChartKind, title: String, cats: List<String>, series: List<com.docufusion.core.office.ChartSeries>) =
        edit { deck?.addChart(slide, kind, title, cats, series); slides.evictAll() }
    fun setHidden(slide: Int, hidden: Boolean) = edit { deck?.setHidden(slide, hidden); slides.evictAll() }
    fun setNotes(slide: Int, text: String) = edit { deck?.setNotes(slide, text); slides.evictAll() }
    fun setHeaderFooter(footer: String?, number: Boolean, date: Boolean) = edit { deck?.setHeaderFooter(footer, number, date); slides.evictAll() }
    fun applyTheme(t: com.docufusion.core.office.ThemePreset) = edit { deck?.applyTheme(t); slides.evictAll(); bitmaps.evictAll() }
    fun resizeSlides(wide: Boolean) = edit {
        val d = deck ?: return@edit
        if (wide) d.resizeSlides(12192000L, 6858000L) else d.resizeSlides(9144000L, 6858000L)
        slides.evictAll()
    }

    /** Cada diapositiva como imagen PNG (para compartirlas o guardarlas). */
    suspend fun renderSlideImages(): List<File> {
        busy = true
        return try {
            withContext(Dispatchers.IO) {
                lock.withLock {
                    val d = deck ?: return@withLock emptyList<File>()
                    val base = (displayName.ifEmpty { title }).substringBeforeLast('.').ifBlank { "Presentación" }
                    val store = getApplication<Application>().fileStore
                    (0 until d.slideCount).map { i ->
                        val sl = d.readSlide(i)
                        val cache = HashMap<String, Bitmap?>()
                        val bmp = com.docufusion.app.io.SlideRenderer.bitmap(sl, d.widthEmu / 12700f, d.heightEmu / 12700f, 1920) { part ->
                            cache.getOrPut(part) { runCatching { val b = d.readPart(part); BitmapFactory.decodeByteArray(b, 0, b.size) }.getOrNull() }
                        }
                        val f = store.newExportFile("$base ${i + 1}.png")
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        bmp.recycle(); cache.values.forEach { it?.recycle() }
                        f
                    }
                }
            }
        } catch (e: Exception) { error = "No se pudieron crear las imágenes: ${e.message}"; emptyList() }
        catch (e: OutOfMemoryError) { error = "No hay memoria suficiente para crear las imágenes."; emptyList() }
        finally { busy = false }
    }
    fun setFrame(slide: Int, shapeId: String, f: Frac) = edit { deck?.setFrame(slide, shapeId, f); slides.evictAll() }
    fun deleteShape(slide: Int, shapeId: String) = edit { deck?.deleteShape(slide, shapeId); slides.evictAll() }
    fun addWordArt(slide: Int, text: String, style: WordArtStyle, size: Float) = edit {
        val id = deck?.addWordArt(slide, text, style, size) ?: return@edit
        slides.evictAll()
        // Se escribe directamente encima, con el texto de ejemplo seleccionado
        viewModelScope.launch { startInline(slide, id, text, selectAll = true) }
    }
    /** Diapositiva cuyas notas se están escribiendo (abiertas desde la cinta o el menú). */
    var notesOpen by mutableStateOf<Int?>(null)
    fun setWordArt(slide: Int, shapeId: String, text: String, style: WordArtStyle, size: Float) =
        edit { deck?.setWordArt(slide, shapeId, text, style, size); slides.evictAll() }
    fun addPicture(slide: Int, image: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            busy = true
            try {
                val data = withContext(Dispatchers.IO) { com.docufusion.app.io.ImageInput.read(ctx, image) }
                edit { deck?.addPicture(slide, data.bytes, data.ext, data.w, data.h); slides.evictAll() }
                message = "Arrastra la imagen para moverla y usa las esquinas para cambiar su tamaño"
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
        val bar = if (barDirty && book != null) { barDirty = false; Triple(selCol, selRow, barText) } else null
        val pending = takeInline() ?: bar?.let { (c, r, t) -> { { book?.setCell(sheetIndex, c, r, t); Unit } } }
        val store = getApplication<Application>().fileStore
        viewModelScope.launch {
            busy = true
            try {
                val f = withContext(Dispatchers.IO) {
                    lock.withLock {
                        if (pending != null) { history?.begin(); pending(); history?.commit() }
                        val out = store.newExportFile(title)
                        out.outputStream().buffered().use { os -> deck?.save(os) ?: book?.save(os) }
                        out
                    }
                }
                if (pending != null) { slides.evictAll(); sheets.evictAll(); version++; refreshUndo() }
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
            vm.inline != null -> vm.commitInline()
            presenting != null -> presenting = null
            vm.dirty || (vm.barDirty && vm.book != null) -> confirmExit = true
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
            navigationIcon = { IconButton(onClick = { if (vm.dirty || (vm.barDirty && vm.book != null)) confirmExit = true else app.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            title = {
                val shown = vm.displayName.ifEmpty { screen.name }
                RenamableTitle(shown + if (vm.dirty) " •" else "",
                    deck?.takeIf { vm.version >= 0 }?.let { if (it.slideCount == 1) "1 diapositiva" else "${it.slideCount} diapositivas" } ?: vm.book?.takeIf { vm.version >= 0 }?.let { if (it.sheets.size == 1) "1 hoja" else "${it.sheets.size} hojas" } ?: "Cargando…") { newBase ->
                    app.rename(screen.file, shown, vm.uri, newBase) { n, u -> vm.renamed(n, u) }
                }
            },
            actions = {
                IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) { Icon(Icons.Filled.Undo, "Deshacer", tint = Color.White.copy(alpha = if (vm.canUndo) 1f else 0.35f)) }
                IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) { Icon(Icons.Filled.Redo, "Rehacer", tint = Color.White.copy(alpha = if (vm.canRedo) 1f else 0.35f)) }
                if (deck != null) IconButton(onClick = { presenting = 0 }) { Icon(Icons.Filled.PlayArrow, "Presentar") }
                IconButton(onClick = { save() }) { Icon(Icons.Filled.Save, "Guardar") }
                Box {
                    var pdfMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { pdfMenu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                    DropdownMenu(pdfMenu, { pdfMenu = false }) {
                        DropdownMenuItem(text = { Text("Compartir") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = {
                            pdfMenu = false
                            // Con los cambios hechos hasta ahora, aunque no se haya guardado todavía
                            scope.launch { vm.exportCopy(vm.displayName.ifEmpty { screen.name })?.let { context.startActivity(store.shareIntent(listOf(it), Mime.of(screen.type))) } }
                        })
                        DropdownMenuItem(text = { Text("Guardar como…") }, leadingIcon = { Icon(Icons.Filled.SaveAs, null) }, onClick = { pdfMenu = false; saveAs.launch(vm.displayName.ifEmpty { screen.name }) })
                        if (screen.type == DocType.XLSX) DropdownMenuItem(text = { Text("Compartir hoja como CSV") }, leadingIcon = { Icon(Icons.Filled.TableChart, null) }, onClick = {
                            pdfMenu = false
                            scope.launch {
                                val csv = vm.readBook { it.sheets[vm.sheetIndex].first to it.toCsv(vm.sheetIndex) } ?: return@launch
                                val f = store.newExportFile((vm.displayName.ifEmpty { screen.name }).substringBeforeLast('.') + " - " + csv.first.replace(Regex("[^\\p{L}\\d _.-]"), "") + ".csv")
                                f.writeText(csv.second)
                                context.startActivity(store.shareIntent(listOf(f), "text/csv"))
                            }
                        })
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
                        if (screen.type == DocType.PPTX) DropdownMenuItem(text = { Text("Exportar diapositivas como imágenes") }, leadingIcon = { Icon(Icons.Filled.Collections, null) }, onClick = {
                            pdfMenu = false
                            scope.launch { vm.renderSlideImages().takeIf { it.isNotEmpty() }?.let { context.startActivity(store.shareIntent(it, "image/png")) } }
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
    // Solo se sale si el documento no se pudo abrir: un error al editar no debe hacer perder el trabajo
    ErrorDialog(vm.error) { vm.error = null; if (vm.deck == null && vm.book == null) app.back() }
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
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // Lo que se acaba de insertar se ve entero, sin tener que buscarlo
    LaunchedEffect(vm.jumpTo) { vm.jumpTo?.let { j ->
        val i = j.coerceIn(0, deck.slideCount - 1); val info = list.layoutInfo
        val it0 = info.visibleItemsInfo.firstOrNull { it.index == i }
        if (it0 == null || it0.offset < 0 || it0.offset + it0.size > info.viewportEndOffset) list.animateScrollToItem(i)
        vm.jumpTo = null
    } }
    LazyColumn(Modifier.align(Alignment.TopCenter).width(baseW * z).fillMaxHeight(), state = list, contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items((0 until deck.slideCount).toList(), key = { "$it-${vm.version}" }) { i ->
            val slide by produceState<Slide?>(null, i, vm.version) { value = vm.slide(i) }
            var menu by remember { mutableStateOf(false) }
            var framing by remember { mutableStateOf<SlideItem?>(null) }
            var playing by remember { mutableStateOf<SlideItem.Media?>(null) }
            var notesEdit by remember { mutableStateOf(false) }
            val selected = vm.currentSlide == i
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Diapositiva ${i + 1}" + (if (slide?.hidden == true) " (oculta)" else "") +
                        (slide?.transition?.let { ", transición ${it.type.label.lowercase()}" } ?: ""), Modifier.weight(1f),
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
                            DropdownMenuItem(text = { Text(if (slide?.hidden == true) "Mostrar diapositiva" else "Ocultar diapositiva") },
                                leadingIcon = { Icon(if (slide?.hidden == true) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, null) },
                                onClick = { menu = false; vm.setHidden(i, slide?.hidden != true) })
                            DropdownMenuItem(text = { Text("Notas del orador") }, leadingIcon = { Icon(Icons.Filled.Notes, null) },
                                onClick = { menu = false; notesEdit = true })
                            DropdownMenuItem(text = { Text("Eliminar") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                enabled = deck.slideCount > 1, onClick = { menu = false; vm.deleteSlide(i) })
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect)
                    .border(if (selected) 3.dp else 1.dp, if (selected) DocType.PPTX.tone() else AppTheme.colors.line)
                    .pointerInput(i) { detectTapGestures { vm.commitInline(); if (vm.currentSlide != i) vm.multi = emptyList(); vm.currentSlide = i; vm.selShape = null } }) {
                    slide?.let { SlideCanvas(vm, deck, it, onEditText = { t -> t.shapeId?.let { id -> if (!vm.tapped(i, id)) vm.startInline(i, id, if (t.hint != null) "" else t.editText) } },
                        onSelect = { item -> itemShapeId(item)?.let { id -> if (!vm.tapped(i, id)) { vm.commitInline(); vm.currentSlide = i; vm.selShape = i to id } } },
                        marked = if (vm.multiMode && selected) vm.multi else emptyList(),
                        onMedia = { m -> if (m.shapeId == null || !vm.tapped(i, m.shapeId)) { vm.currentSlide = i; playing = m } },
                        selectedId = vm.selShape?.takeIf { it.first == i }?.second,
                        onFrame = { id, f -> vm.setFrame(i, id, f) }) } ?: Box(Modifier.fillMaxSize().background(Color.White))
                }
                // Posición y tamaño de la forma seleccionada (pedido desde la cinta)
                if (vm.frameRequest && vm.selShape?.first == i) LaunchedEffect(vm.frameRequest) {
                    val id = vm.selShape?.second
                    slide?.items?.firstOrNull { itemShapeId(it) == id }?.let { framing = it }
                    vm.frameRequest = false
                }
                playing?.let { m -> MediaPlayerDialog(vm, m) { playing = null } }
                framing?.let { item ->
                    val id = itemShapeId(item)
                    if (id == null) framing = null
                    else FrameDialog(item.frame, deck.widthEmu, deck.heightEmu, isPicture = item is SlideItem.Picture || (item as? SlideItem.Media)?.video == true,
                        onDismiss = { framing = null },
                        onApply = { f -> framing = null; vm.setFrame(i, id, f) },
                        onDelete = { framing = null; vm.deleteShape(i, id) })
                }
                // Notas del orador: se escriben aquí mismo, debajo de la diapositiva
                val notes = slide?.notes.orEmpty()
                val notesEditing = vm.inline?.let { it.slide == i && it.shapeId == ViewerViewModel.NOTES } == true
                if (slide != null && (notes.isNotBlank() || notesEdit || vm.notesOpen == i || notesEditing)) {
                    NotesField(vm, i, notes, focus = notesEdit || vm.notesOpen == i)
                    if (notesEditing) LaunchedEffect(Unit) { notesEdit = false; vm.notesOpen = null }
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

/**
 * Presentación a pantalla completa con las transiciones de cada diapositiva. Toca a la derecha para avanzar.
 * Herramientas: puntero láser, lápiz para marcar y vista del moderador (notas, siguiente diapositiva y cronómetro).
 * Las diapositivas ocultas se saltan.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun PresentMode(vm: ViewerViewModel, deck: PptxDeck, start: Int, onExit: () -> Unit) {
    // Pantalla completa, como al presentar en PowerPoint: se ocultan la barra de estado y la de navegación
    // (deslizando desde el borde vuelven a aparecer un momento)
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        var ctx = view.context
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
        val window = (ctx as? android.app.Activity)?.window
        val ctl = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        ctl?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    // Las herramientas quedan siempre por debajo de la zona de la barra de estado y de la cámara (aunque esté oculta),
    // para que al tocarlas no se abra la barra del teléfono
    val topSafe = androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility
        .union(androidx.compose.foundation.layout.WindowInsets.displayCutout)
        .union(androidx.compose.foundation.layout.WindowInsets.systemGestures.only(androidx.compose.foundation.layout.WindowInsetsSides.Top))
    val bottomSafe = androidx.compose.foundation.layout.WindowInsets.navigationBarsIgnoringVisibility
    fun visible(i: Int) = vm.cachedSlide(i)?.hidden != true
    fun nextVisible(from: Int, dir: Int): Int? { var i = from + dir; while (i in 0 until deck.slideCount) { if (visible(i)) return i; i += dir }; return null }
    var index by remember { mutableIntStateOf(start.coerceIn(0, deck.slideCount - 1)) }
    var forward by remember { mutableStateOf(true) }
    // Pasos de animación ya mostrados en cada diapositiva (cada clic muestra el siguiente)
    val revealed = remember { androidx.compose.runtime.mutableStateMapOf<Int, Int>() }
    var playing by remember { mutableStateOf<SlideItem.Media?>(null) }
    var pen by remember { mutableStateOf(0) }            // 0 = nada, 1 = láser, 2 = lápiz
    var laser by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val strokes = remember { androidx.compose.runtime.mutableStateMapOf<Int, List<List<androidx.compose.ui.geometry.Offset>>>() }
    var current by remember { mutableStateOf<List<androidx.compose.ui.geometry.Offset>>(emptyList()) }
    var blank by remember { mutableStateOf(false) }
    val startTime = remember { System.currentTimeMillis() }
    var now by remember { mutableStateOf(startTime) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    fun anims(i: Int) = vm.cachedSlide(i)?.animations.orEmpty()
    fun advance() {
        val a = anims(index)
        val shown = revealed[index] ?: SlidePlayback.initial(a)
        if (shown < SlidePlayback(a, shown).steps) revealed[index] = shown + 1
        else nextVisible(index, 1)?.let { forward = true; index = it; revealed[index] = SlidePlayback.initial(anims(index)) } ?: onExit()
    }
    fun back() { nextVisible(index, -1)?.let { forward = false; index = it; revealed[index] = SlidePlayback(anims(index), 0).steps } }
    @Composable fun Stage(mod: Modifier) {
        Box(mod.background(Color.Black).pointerInput(pen) {
            when (pen) {
                1 -> detectDragGestures(onDragStart = { laser = it }, onDragEnd = { laser = null }, onDragCancel = { laser = null }) { ch, _ -> laser = ch.position }
                2 -> detectDragGestures(onDragStart = { current = listOf(it) }, onDragEnd = {
                    strokes[index] = strokes[index].orEmpty() + listOf(current); current = emptyList()
                }) { ch, _ -> current = current + ch.position }
                else -> detectTapGestures { p -> if (blank) blank = false else if (p.x > size.width / 2) advance() else back() }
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
            // Marcas del lápiz y punto del láser
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                for (st in strokes[index].orEmpty() + listOf(current)) {
                    for (k in 1 until st.size) drawLine(Color(0xFFFF3B30), st[k - 1], st[k], strokeWidth = 5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
                laser?.let { p ->
                    drawCircle(Color(0x55FF0000), 22.dp.toPx(), p)
                    drawCircle(Color(0xFFFF1744), 7.dp.toPx(), p)
                }
            }
            if (blank) Box(Modifier.fillMaxSize().background(Color.Black))
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (vm.presenterView) {
            // Vista del moderador: diapositiva actual, siguiente, notas y tiempo
            Column(Modifier.fillMaxSize().windowInsetsPadding(topSafe).padding(top = 56.dp).windowInsetsPadding(bottomSafe)) {
                Stage(Modifier.fillMaxWidth().weight(1f))
                Row(Modifier.fillMaxWidth().height(170.dp).background(Color(0xFF1C1C1E)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.width(150.dp)) {
                        val secs = (now - startTime) / 1000
                        Text("%02d:%02d".format(secs / 60, secs % 60), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("Diapositiva ${index + 1} de ${deck.slideCount}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                        val next = nextVisible(index, 1)
                        Text(if (next != null) "Siguiente:" else "Última diapositiva", Modifier.padding(top = 6.dp), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                        if (next != null) {
                            val ns by produceState(vm.cachedSlide(next), next) { value = vm.slide(next) }
                            Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect).border(1.dp, Color.Gray)) { ns?.let { SlideCanvas(vm, deck, it) } }
                        }
                    }
                    val notes = vm.cachedSlide(index)?.notes.orEmpty()
                    Text(notes.ifBlank { "Esta diapositiva no tiene notas." }, Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        color = if (notes.isBlank()) Color.White.copy(alpha = 0.5f) else Color.White, style = MaterialTheme.typography.bodyLarge)
                }
            }
        } else Stage(Modifier.fillMaxSize())
        // Barra de herramientas de la presentación
        Row(Modifier.align(Alignment.TopStart).windowInsetsPadding(topSafe).padding(horizontal = 8.dp, vertical = 6.dp)
            .background(Color(0x99000000), RoundedCornerShape(24.dp)).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onExit) { Icon(Icons.Filled.Close, "Salir", tint = Color.White) }
            IconButton(onClick = { back() }) { Icon(Icons.Filled.ChevronLeft, "Anterior", tint = Color.White) }
            IconButton(onClick = { advance() }) { Icon(Icons.Filled.ChevronRight, "Siguiente", tint = Color.White) }
            IconButton(onClick = { pen = if (pen == 1) 0 else 1 }) { Icon(Icons.Filled.Adjust, "Puntero láser", tint = if (pen == 1) Color(0xFFFF5252) else Color.White) }
            IconButton(onClick = { pen = if (pen == 2) 0 else 2 }) { Icon(Icons.Filled.Edit, "Lápiz", tint = if (pen == 2) Color(0xFFFF5252) else Color.White) }
            if (strokes[index].orEmpty().isNotEmpty()) IconButton(onClick = { strokes.remove(index) }) { Icon(Icons.Filled.LayersClear, "Borrar marcas", tint = Color.White) }
            IconButton(onClick = { blank = !blank }) { Icon(Icons.Filled.DarkMode, "Pantalla negra", tint = Color.White) }
            IconButton(onClick = { vm.presenterView = !vm.presenterView }) { Icon(Icons.Filled.CoPresent, "Vista del moderador", tint = if (vm.presenterView) Color(0xFF64B5F6) else Color.White) }
        }
        if (!vm.presenterView) Text("${index + 1} / ${deck.slideCount}", Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottomSafe).padding(12.dp), color = Color.White.copy(alpha = 0.7f))
    }
    playing?.let { m -> MediaPlayerDialog(vm, m) { playing = null } }
    // Precarga las diapositivas para que las transiciones sean fluidas (y saber cuáles están ocultas)
    LaunchedEffect(Unit) {
        for (i in 0 until deck.slideCount) vm.slide(i)
        if (!visible(index)) nextVisible(index, 1)?.let { index = it }
    }
}

private fun hex(h: String?): Color? = h?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** Celdas copiadas (se pueden pegar en otra hoja del mismo libro o en otro libro). */
object SlideClipboard { var clip by mutableStateOf<com.docufusion.core.office.ShapeClip?>(null) }
object CalcClipboard { var clip by mutableStateOf<XlsxBook.Clip?>(null) }

/** Dibuja una diapositiva escalando posiciones y tamaños de letra al ancho disponible. */
@Composable
internal fun SlideCanvas(vm: ViewerViewModel, deck: PptxDeck, slide: Slide, onEditText: ((SlideItem.Text) -> Unit)? = null,
                        onSelect: ((SlideItem) -> Unit)? = null, onMedia: ((SlideItem.Media) -> Unit)? = null,
                        play: SlidePlayback? = null, onTable: ((String) -> Unit)? = null, selectedId: String? = null,
                        onFrame: ((String, Frac) -> Unit)? = null, marked: List<String> = emptyList()) {
    // Imágenes de la diapositiva (fondo, fotos, rellenos) cargadas antes de dibujar
    val imgs by produceState<Map<String, Bitmap?>>(emptyMap(), slide) { value = SlideRenderer.parts(slide).associateWith { vm.bitmap(it) } }
    val images = SlideRenderer.Images { imgs[it] }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().drawBehind {
        drawIntoCanvas { SlideRenderer.drawBackground(it.nativeCanvas, slide, RectF(0f, 0f, size.width, size.height), images) }
    }) {
        val density = LocalDensity.current
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val pxPerPt = wPx / deck.slideWidthPt
        // Posición mientras se arrastra la forma seleccionada (se guarda al soltar)
        var live by remember(slide, selectedId) { mutableStateOf<Frac?>(null) }
        for (item in slide.items) {
            val isSelected = selectedId != null && itemShapeId(item) == selectedId
            val f = live?.takeIf { isSelected } ?: item.frame
            val pos = Modifier
                .offset { IntOffset((f.x * wPx).roundToInt(), (f.y * hPx).roundToInt()) }
                .size(with(density) { (f.w * wPx).toDp() }, with(density) { (f.h * hPx).toDp() })
            val ctl = play?.control(itemShapeId(item))
            val isSel = isSelected && onFrame == null
            if (ctl == null) SlideItemView(vm, item, if (isSel) pos.border(2.dp, Color(0xFF1A73E8)) else pos, pxPerPt, onEditText, onSelect, onMedia, images, onTable, slide.index)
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
                        SlideItemView(vm, item, Modifier.fillMaxSize(), pxPerPt, onEditText, onSelect, onMedia, images)
                    }
                }
            }
        }
        // Objetos marcados en la selección múltiple (el número es el orden en que se tocaron)
        for ((n, id) in marked.withIndex()) slide.items.firstOrNull { itemShapeId(it) == id }?.frame?.let { f ->
            Box(Modifier.offset { IntOffset((f.x * wPx).roundToInt(), (f.y * hPx).roundToInt()) }
                .size(with(density) { (f.w * wPx).toDp() }, with(density) { (f.h * hPx).toDp() }).border(2.dp, Color(0xFFE91E63))) {
                Text("${n + 1}", Modifier.background(Color(0xFFE91E63), CircleShape).padding(horizontal = 6.dp), color = Color.White, fontSize = 11.sp)
            }
        }
        // Marco para mover y cambiar el tamaño con el dedo
        if (onFrame != null && selectedId != null && play == null) {
            val item = slide.items.firstOrNull { itemShapeId(it) == selectedId }
            val writing = vm.inline?.let { it.slide == slide.index && it.shapeId == selectedId } == true
            if (item != null && !writing) ShapeHandles(
                frame = live ?: item.frame, wPx = wPx, hPx = hPx,
                keepAspect = item is SlideItem.Picture || (item as? SlideItem.Media)?.video == true,
                onChange = { live = it },
                onDone = { live?.let { if (it != item.frame) onFrame(selectedId, it) } },
                onTap = {
                    when (item) {
                        is SlideItem.Text -> onEditText?.invoke(item)
                        is SlideItem.Media -> onMedia?.invoke(item)
                        else -> {}
                    }
                })
        }
    }
}

/**
 * Marco de la forma seleccionada: se arrastra por dentro para moverla y por las esquinas para cambiar su tamaño,
 * como en PowerPoint. Al acercarse al centro de la diapositiva se ajusta a él y aparece una guía rosa.
 */
@Composable
private fun ShapeHandles(frame: Frac, wPx: Float, hPx: Float, keepAspect: Boolean,
                         onChange: (Frac) -> Unit, onDone: () -> Unit, onTap: () -> Unit) {
    val density = LocalDensity.current
    val cur by androidx.compose.runtime.rememberUpdatedState(frame)
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val blue = Color(0xFF1A73E8)
    val touch = 44.dp
    val touchPx = with(density) { touch.toPx() }
    val snap = 0.015f
    val minSide = 0.03f
    var guideV by remember { mutableStateOf(false) }
    var guideH by remember { mutableStateOf(false) }
    fun Float.px() = with(density) { this@px.toDp() }

    if (guideV) Box(Modifier.offset { IntOffset((wPx / 2).roundToInt(), 0) }.width(1.dp).fillMaxHeight().background(Color(0xFFE91E63)))
    if (guideH) Box(Modifier.offset { IntOffset(0, (hPx / 2).roundToInt()) }.fillMaxWidth().height(1.dp).background(Color(0xFFE91E63)))

    // Cuerpo: tocar escribe; arrastrar mueve
    Box(Modifier
        .offset { IntOffset((cur.x * wPx).roundToInt(), (cur.y * hPx).roundToInt()) }
        .size((cur.w * wPx).px(), (cur.h * hPx).px())
        .border(2.dp, blue)
        .semantics { contentDescription = "Forma seleccionada. Arrástrala para moverla" }
        .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
        .pointerInput(Unit) {
            var start = cur; var dx = 0f; var dy = 0f
            detectDragGestures(
                onDragStart = { start = cur; dx = 0f; dy = 0f },
                onDragEnd = { guideV = false; guideH = false; done() },
                onDragCancel = { guideV = false; guideH = false; done() },
            ) { ch, d ->
                ch.consume()
                dx += d.x / wPx; dy += d.y / hPx
                var x = (start.x + dx).coerceIn(-start.w * 0.9f, 1f - start.w * 0.1f)
                var y = (start.y + dy).coerceIn(-start.h * 0.9f, 1f - start.h * 0.1f)
                guideV = kotlin.math.abs(x + start.w / 2 - 0.5f) < snap
                guideH = kotlin.math.abs(y + start.h / 2 - 0.5f) < snap
                if (guideV) x = 0.5f - start.w / 2
                if (guideH) y = 0.5f - start.h / 2
                change(Frac(x, y, start.w, start.h))
            }
        })

    // Esquinas: cambiar el tamaño (las fotos y los vídeos conservan su proporción)
    for ((sx, sy) in listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)) {
        val name = when (sx to sy) { 0 to 0 -> "superior izquierda"; 1 to 0 -> "superior derecha"; 0 to 1 -> "inferior izquierda"; else -> "inferior derecha" }
        Box(Modifier
            .offset { IntOffset(((cur.x + cur.w * sx) * wPx - touchPx / 2).roundToInt(), ((cur.y + cur.h * sy) * hPx - touchPx / 2).roundToInt()) }
            .size(touch)
            .semantics { contentDescription = "Cambiar tamaño desde la esquina $name" }
            .pointerInput(sx, sy) {
                var start = cur; var dx = 0f; var dy = 0f
                detectDragGestures(
                    onDragStart = { start = cur; dx = 0f; dy = 0f },
                    onDragEnd = { done() }, onDragCancel = { done() },
                ) { ch, d ->
                    ch.consume()
                    dx += d.x / wPx; dy += d.y / hPx
                    var w = (if (sx == 0) start.w - dx else start.w + dx).coerceAtLeast(minSide)
                    var h = (if (sy == 0) start.h - dy else start.h + dy).coerceAtLeast(minSide)
                    if (keepAspect && start.w > 0f) {
                        val k = maxOf(w / start.w, h / start.h).coerceAtLeast(minSide / minOf(start.w, start.h))
                        w = start.w * k; h = start.h * k
                    }
                    val x = if (sx == 0) start.x + start.w - w else start.x
                    val y = if (sy == 0) start.y + start.h - h else start.y
                    change(Frac(x, y, w, h))
                }
            },
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(16.dp).background(Color.White, CircleShape).border(2.dp, blue, CircleShape))
        }
    }
}

internal fun itemShapeId(item: SlideItem): String? = when (item) {
    is SlideItem.Text -> item.shapeId; is SlideItem.Picture -> item.shapeId; is SlideItem.Media -> item.shapeId
    is SlideItem.Table -> item.shapeId; is SlideItem.Chart -> item.shapeId; else -> null
}

@Composable
private fun SlideItemView(vm: ViewerViewModel, item: SlideItem, mod: Modifier, pxPerPt: Float,
                          onEditText: ((SlideItem.Text) -> Unit)?, onSelect: ((SlideItem) -> Unit)?, onMedia: ((SlideItem.Media) -> Unit)?,
                          images: SlideRenderer.Images = SlideRenderer.Images { null }, onTable: ((String) -> Unit)? = null, slideIndex: Int = -1) {
    val density = LocalDensity.current
    // Dibujo idéntico al de PowerPoint (el mismo que se usa al convertir a PDF)
    fun Modifier.slideDraw(geometryOnly: Boolean = false) = drawBehind {
        drawIntoCanvas {
            val r = RectF(0f, 0f, size.width, size.height)
            if (geometryOnly && item is SlideItem.Text) SlideRenderer.drawGeometryOf(it.nativeCanvas, item, r, pxPerPt, images)
            else SlideRenderer.drawItem(it.nativeCanvas, item, r, pxPerPt, images)
        }
    }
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
            val pm = if (onSelect != null && item.shapeId != null)
                mod.pointerInput(item.shapeId) { detectTapGestures(onTap = { onSelect(item) }, onLongPress = { onSelect(item) }) } else mod
            Box(pm.slideDraw())
        }
        is SlideItem.Text -> {
            var m = mod
            if (onEditText != null && item.shapeId != null) m = m.pointerInput(item.shapeId, item.plainText) {
                detectTapGestures(onTap = { onEditText(item) }, onLongPress = { onSelect?.invoke(item) })
            }.semantics { contentDescription = item.hint ?: item.plainText.substringBefore('\n').take(60) }
            val art = item.wordArt
            val editingThis = onEditText != null && vm.inline?.let { it.cell == null && it.slide == slideIndex && it.shapeId == item.shapeId } == true
            if (editingThis) {
                // Se escribe directamente sobre la diapositiva, en su sitio y con su formato
                InlineShapeEditor(vm, item, pxPerPt, mod.slideDraw(geometryOnly = true))
            } else if (art != null) {
                WordArtText(art.text, ptToSp(art.sizePt), art.fillHex, art.fill2Hex, art.outlineHex,
                    art.style?.outlineWidthPt ?: 0.75f, art.shadow, m.slideDraw(geometryOnly = true))
            } else if (item.hint != null) {
                if (onEditText != null) Box(m.border(1.dp, Color(0x55808080)), contentAlignment = Alignment.Center) {
                    Text(item.hint, color = Color(0xFF8A8A8A), fontSize = ptToSp(18f))
                }
            } else Box(m.slideDraw())
        }
        is SlideItem.Table -> Box((if (item.shapeId != null && onEditText != null) mod.pointerInput(item.shapeId, item.rows) {
            // Tocar una celda la edita en su sitio
            detectTapGestures(onTap = { o ->
                if (vm.multiMode || vm.styleBrush != null) { onSelect?.invoke(item); return@detectTapGestures }
                val (r, c) = tableCellAt(item, o.x, o.y, size.width.toFloat(), size.height.toFloat())
                vm.startInline(slideIndex, item.shapeId, item.rows.getOrNull(r)?.getOrNull(c) ?: "", cell = r to c)
            }, onLongPress = { onSelect?.invoke(item) })
        } else mod).semantics { contentDescription = "Tabla de la diapositiva" }.slideDraw()) {
            vm.inline?.takeIf { it.slide == slideIndex && it.shapeId == item.shapeId && it.cell != null }?.cell?.let { (r, c) ->
                InlineCellEditor(vm, item, r, c, pxPerPt)
            }
        }
        is SlideItem.Chart -> Box((if (item.shapeId != null && onSelect != null) mod.pointerInput(item.shapeId) {
            detectTapGestures(onTap = { onSelect(item) }, onLongPress = { onSelect(item) })
        } else mod).slideDraw())
        is SlideItem.Placeholder -> Box(mod.background(Color(0x11000000)).border(1.dp, Color(0x33000000)), contentAlignment = Alignment.Center) {
            Text(item.label, color = Color.Gray, fontSize = ptToSp(14f))
        }
    }
}

// ---------------------------------------------------------------------- Excel

@Composable
private fun SheetView(vm: ViewerViewModel, book: XlsxBook) {
    var sheetMenu by remember { mutableStateOf<Int?>(null) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize()) {
        // Pestañas de hojas: tocar para ver, mantener pulsada para cambiar nombre, duplicar o eliminar; "+" añade una hoja
        Row(verticalAlignment = Alignment.CenterVertically) {
            val names = if (vm.version >= 0) book.sheets.map { it.first } else emptyList()
            val selTab = vm.sheetIndex.coerceIn(0, maxOf(0, names.size - 1))
            ScrollableTabRow(selectedTabIndex = selTab, edgePadding = 8.dp, modifier = Modifier.weight(1f),
                // Al añadir una hoja, su pestaña tarda un instante en tener sitio: sin esta comprobación la app se cerraba
                indicator = { pos -> pos.getOrNull(selTab)?.let { androidx.compose.material3.TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(it)) } }) {
                names.forEachIndexed { i, name ->
                    Box {
                        Tab(selected = vm.sheetIndex == i, onClick = {}, text = {
                            Text(name, Modifier.combinedClickable(onClick = { if (vm.barDirty) vm.commitBar(vm.sheetIndex); vm.sheetIndex = i; vm.selectCell(i, 0, 0) }, onLongClick = { sheetMenu = i }))
                        })
                        DropdownMenu(sheetMenu == i, { sheetMenu = null }) {
                            DropdownMenuItem(text = { Text("Cambiar nombre") }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { sheetMenu = null; renaming = i })
                            DropdownMenuItem(text = { Text("Duplicar hoja") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) }, onClick = { sheetMenu = null; vm.duplicateSheet(i) })
                            DropdownMenuItem(text = { Text("Eliminar hoja") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, enabled = names.size > 1,
                                onClick = { sheetMenu = null; deleting = i })
                        }
                    }
                }
            }
            IconButton(onClick = { vm.addSheet() }) { Icon(Icons.Filled.Add, "Hoja nueva", tint = DocType.XLSX.tone()) }
        }
        renaming?.let { i ->
            ValueDialog("Cambiar nombre de la hoja", "Nombre", book.sheets.getOrNull(i)?.first ?: "", onDismiss = { renaming = null }) { n -> renaming = null; vm.renameSheet(i, n) }
        }
        deleting?.let { i ->
            AlertDialog(onDismissRequest = { deleting = null }, title = { Text("¿Eliminar la hoja \"${book.sheets.getOrNull(i)?.first}\"?") },
                text = { Text("Se borrará con todos sus datos. Puedes salir sin guardar si te arrepientes.") },
                confirmButton = { Button(onClick = { deleting = null; vm.deleteSheet(i) }) { Text("Eliminar") } },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } })
        }
        val idx = vm.sheetIndex
        FormulaBar(vm, idx)
        val data by produceState<SheetData?>(null, idx, vm.version) { value = vm.sheet(idx) }
        val sheet = data
        if (sheet == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else androidx.compose.runtime.key(sheet.name) { SheetGrid(vm, idx, sheet) }   // cada hoja empieza arriba del todo
    }
}

/** Barra de fórmulas como la de Excel: celda activa, "fx" y lo que contiene (editable). */
@Composable
private fun FormulaBar(vm: ViewerViewModel, sheetIdx: Int) {
    val ac = AppTheme.colors
    var catalog by remember { mutableStateOf(false) }
    LaunchedEffect(sheetIdx, vm.book) { if (vm.book != null) vm.selectCell(sheetIdx, vm.selCol, vm.selRow) }
    Row(Modifier.fillMaxWidth().background(ac.card).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(vm.selRange?.ref ?: "${XlsxBook.columnName(vm.selCol)}${vm.selRow + 1}", Modifier.width(if (vm.selRange != null) 76.dp else 52.dp),
            style = MaterialTheme.typography.labelLarge, maxLines = 1,
            color = DocType.XLSX.tone(), fontWeight = FontWeight.SemiBold)
        Text("fx", Modifier.clip(RoundedCornerShape(8.dp)).clickable { catalog = true }.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = DocType.XLSX.tone(), fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        // El cursor va al final cuando el texto cambia desde fuera (función insertada, celda tocada)
        var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
        if (field.text != vm.barText) field = androidx.compose.ui.text.input.TextFieldValue(vm.barText, androidx.compose.ui.text.TextRange(vm.barText.length))
        BasicTextField(
            field, { val changed = it.text != field.text; field = it; if (changed) vm.typeInBar(it.text) }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = ac.ink),
            cursorBrush = SolidColor(DocType.XLSX.tone()),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            // Intro guarda y baja a la celda siguiente, para escribir listas seguidas
            keyboardActions = KeyboardActions(onDone = { vm.commitBar(sheetIdx); vm.selectCell(sheetIdx, vm.selCol, vm.selRow + 1) }),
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
    val colCount = maxOf(sheet.columnCount, vm.selCol + 1, sheet.charts.maxOfOrNull { it.anchorCol } ?: 0, (sheet.sparks.keys.maxOfOrNull { it.first } ?: -1) + 1, (sheet.notes.keys.maxOfOrNull { it.first } ?: -1) + 1) + 3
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
    /** Alto de cada fila: el suyo propio (en puntos) o el normal. */
    fun rowH(r: Int): androidx.compose.ui.unit.Dp = (sheet.rowHeights[r]?.let { (it * 2f).coerceIn(10f, 300f) } ?: 30f).dp * z
    val shownCols = remember(sheet, colCount) { (0 until colCount).filter { it !in sheet.hiddenCols } }

    @Composable
    fun CellBox(c: Int, rowIndex: Int, w: androidx.compose.ui.unit.Dp) {
        if ((c to rowIndex) in mergedInner) {
            // Parte de una combinación: si es la fila de inicio ya la dibujó la primera celda
            val m = sheet.merges.first { (c to rowIndex) in it }
            if (rowIndex != m.r1) Box(Modifier.width(w).height(rowH(rowIndex)).background(cellBg))
            return
        }
        val cell = byIndex[rowIndex]?.cells?.get(c)
        val merge = mergeStart[c to rowIndex]
        val width = if (merge != null) (merge.c1..merge.c2).fold(0.dp) { acc, k -> acc + (widths.getOrNull(k) ?: (82 * z).dp) } else w
        val selected = c == vm.selCol && rowIndex == vm.selRow
        val inRange = vm.selRange?.let { c in it.c1..it.c2 && rowIndex in it.r1..it.r2 } == true
        val isFilterHeader = sheet.filter?.let { rowIndex == it.r1 && c in it.c1..it.c2 } == true
        val tone = DocType.XLSX.tone()
        val ink = if (ac.isDark) Color(0xFFE0E0E0) else Color(0xFF000000)
        // Un texto largo sigue por encima de las celdas vacías de la derecha, como en Excel
        var spill = 0.dp
        if (cell != null && merge == null && !cell.wrap && !cell.numeric && cell.align != "right" && cell.align != "center" && !isFilterHeader && cell.text.length * 7.5f * z > width.value) {
            var k = c + 1; val row = byIndex[rowIndex]?.cells
            while (k < colCount && spill < 600.dp && row?.get(k)?.text.isNullOrEmpty() && (k to rowIndex) !in sheet.sparks && (k to rowIndex) !in mergedInner && (k to rowIndex) !in mergeStart) {
                if (k !in sheet.hiddenCols) spill += widths.getOrNull(k) ?: 0.dp
                k++
            }
        }
        Box((if (spill > 0.dp) Modifier.zIndex(1f) else Modifier).width(width).height(rowH(rowIndex))
            .background(hex(cell?.fillHex)?.let { if (ac.isDark) it.copy(alpha = 0.5f).compositeOver(ac.docPaper) else it } ?: cellBg)
            .border(if (selected) 2.dp else 0.5.dp, if (selected) tone else line)
            .then(if (inRange && !selected) Modifier.background(tone.copy(alpha = 0.13f)) else Modifier)
            .then(cell?.borders?.takeIf { it != 0 }?.let { b -> Modifier.drawBehind {
                val w = 1.dp.toPx()
                if (b and 1 != 0) drawLine(ink, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), w)
                if (b and 2 != 0) drawLine(ink, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), w)
                if (b and 4 != 0) drawLine(ink, androidx.compose.ui.geometry.Offset(size.width, 0f), androidx.compose.ui.geometry.Offset(size.width, size.height), w)
                if (b and 8 != 0) drawLine(ink, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), w)
            } } ?: Modifier)
            .combinedClickable(
                onClick = { if (vm.rangeMode) vm.extendTo(c, rowIndex) else vm.tapCell(sheetIdx, c, rowIndex) },
                onLongClick = { vm.extendTo(c, rowIndex) },
            ),
            contentAlignment = androidx.compose.ui.BiasAlignment(when {
                cell?.align == "center" || (cell?.align == null && cell?.centered == true) || (merge != null && cell?.align == null) -> 0f
                cell?.align == "right" -> 1f
                cell?.align == "left" -> -1f
                cell?.numeric == true -> 1f
                else -> -1f
            }, when (cell?.vAlign) { "top" -> -1f; "center" -> 0f; else -> if ((sheet.rowHeights[rowIndex] ?: 15f) > 24f) 1f else 0f })) {
            sheet.sparks[c to rowIndex]?.let { SparkView(it, Modifier.fillMaxSize().padding(3.dp)) }
            if ((c to rowIndex) in sheet.notes) Box(Modifier.align(Alignment.TopEnd).size(9.dp * z).drawBehind {
                drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); close() }, Color(0xFFE53935)) })
            cell?.bar?.let { f ->
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(f).height(22.dp * z).padding(start = 2.dp)
                    .background(hex(cell.barHex)?.copy(alpha = 0.55f) ?: Color(0x88638EC6), RoundedCornerShape(2.dp)))
            }
            if (cell != null) Text(cell.text, (if (spill > 0.dp) Modifier.wrapContentWidth(Alignment.Start, unbounded = true).widthIn(max = width + spill) else Modifier).padding(horizontal = 4.dp).padding(start = (cell.indent * 9).dp * z, end = if (isFilterHeader) 18.dp else 0.dp),
                fontSize = (13 * z * ((cell.sizePt ?: 11f) / 11f).coerceIn(0.6f, 2.5f)).sp,
                maxLines = if (cell.wrap) 6 else 1, overflow = TextOverflow.Ellipsis,
                lineHeight = (15 * z * ((cell.sizePt ?: 11f) / 11f).coerceIn(0.6f, 2.5f)).sp,
                textAlign = when (cell.align) { "center" -> androidx.compose.ui.text.style.TextAlign.Center; "right" -> androidx.compose.ui.text.style.TextAlign.End; else -> null },
                fontStyle = if (cell.italic) FontStyle.Italic else FontStyle.Normal,
                textDecoration = when {
                    cell.underline && cell.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                    cell.underline -> TextDecoration.Underline; cell.strike -> TextDecoration.LineThrough; else -> null
                },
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
            Box(Modifier.width(44.dp).height(rowH(rowIndex)).background(if (rowIndex == vm.selRow) headerSel else header).border(0.5.dp, line)
                .clickable { vm.selectRows(rowIndex, rowIndex, colCount - 1) },
                contentAlignment = Alignment.Center) {
                Text("${rowIndex + 1}", fontSize = (12 * z).sp, color = if (rowIndex == vm.selRow) DocType.XLSX.tone() else ac.muted)
            }
            for (c in shownCols) if (c < frozenCols) CellBox(c, rowIndex, widths[c])
            Row(Modifier.horizontalScroll(hScroll)) { for (c in shownCols) if (c >= frozenCols) CellBox(c, rowIndex, widths[c]) }
        }
    }

    Column(Modifier.fillMaxSize().pinchZoom({ z }, 0.5f, 2.5f) { z = it }) {
        Row {
            Box(Modifier.width(44.dp).height(26.dp * z).background(header).border(0.5.dp, line))
            @Composable fun Head(c: Int) = Box(Modifier.width(widths[c]).height(26.dp * z).background(if (c == vm.selCol) headerSel else header)
                .border(if (c == frozenCols - 1) 1.5.dp else 0.5.dp, line)
                .clickable { vm.selectCols(c, c, maxOf(lastRow, 0)) }, contentAlignment = Alignment.Center) {
                Text(XlsxBook.columnName(c), fontSize = (12 * z).sp, color = if (c == vm.selCol) DocType.XLSX.tone() else ac.muted)
            }
            for (c in shownCols) if (c < frozenCols) Head(c)
            Row(Modifier.horizontalScroll(hScroll)) { for (c in shownCols) if (c >= frozenCols) Head(c) }
        }
        // Filas inmovilizadas: siempre visibles arriba
        for (r in 0 until frozenRows) if (r !in sheet.hiddenRows) GridRow(r)
        if (frozenRows > 0) HorizontalDivider(thickness = 1.5.dp, color = DocType.XLSX.tone().copy(alpha = 0.5f))
        val visible = remember(sheet, lastRow, frozenRows) { (frozenRows until lastRow + 21).filter { it !in sheet.hiddenRows } }
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        // La celda activa siempre a la vista (al bajar con Intro o al ir a un resultado)
        LaunchedEffect(vm.selRow) {
            val at = visible.indexOf(vm.selRow); val seen = list.layoutInfo.visibleItemsInfo
            if (at >= 0 && seen.isNotEmpty() && (at < seen.first().index || at >= seen.last().index)) list.animateScrollToItem((at - 3).coerceAtLeast(0))
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
            items(visible, key = { it }) { rowIndex -> GridRow(rowIndex) }
            if (sheet.truncated) item {
                Text("Se muestran las primeras ${sheet.rows.size} filas.", Modifier.padding(12.dp), color = AppTheme.colors.muted)
            }
        }
        val link = sheet.links[vm.selCol to vm.selRow]
        val clip = CalcClipboard.clip
        val note = sheet.notes[vm.selCol to vm.selRow]
        vm.selRange?.let { r -> SelectionStats(vm, sheetIdx, r) }
        if (note != null || sheet.hiddenRows.isNotEmpty() || sheet.charts.isNotEmpty() || link != null || vm.selRange != null || clip != null) {
            HorizontalDivider(color = line)
            Row(Modifier.fillMaxWidth().background(ac.card).horizontalScroll(rememberScrollState()).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Barra rápida de la selección: copiar, cortar, pegar y borrar
                AssistChip(onClick = { vm.copyCells(sheetIdx, cut = false) }, label = { Text("Copiar") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) })
                AssistChip(onClick = { vm.copyCells(sheetIdx, cut = true) }, label = { Text("Cortar") }, leadingIcon = { Icon(Icons.Filled.ContentCut, null) })
                if (clip != null) AssistChip(onClick = { vm.pasteCells(sheetIdx) }, label = { Text("Pegar") }, leadingIcon = { Icon(Icons.Filled.ContentPaste, null) })
                AssistChip(onClick = { vm.clear(sheetIdx, com.docufusion.core.office.ClearKind.CONTENTS) }, label = { Text("Borrar") }, leadingIcon = { Icon(Icons.Filled.Backspace, null) })
                if (note != null) AssistChip(onClick = { vm.proTool = ProTool.NOTE }, label = { Text("Nota: " + note.replace('\n', ' ').take(60)) }, leadingIcon = { Icon(Icons.Filled.StickyNote2, null) })
                if (link != null) {
                    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                    AssistChip(onClick = { runCatching { uriHandler.openUri(link) } }, label = { Text("Abrir vínculo: " + link.take(40)) },
                        leadingIcon = { Icon(Icons.Filled.Link, null) })
                }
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
private fun RibbonButton(icon: ImageVector, label: String, tone: Color, active: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(80.dp).clip(RoundedCornerShape(12.dp)).background(if (active) tone.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 6.dp),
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
            if (t.isEmpty()) return@forEachIndexed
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

/** Cinta de Excel: Inicio, Insertar, Fórmulas, Datos, Revisar y Vista (como en Excel). */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun XlsxRibbon(vm: ViewerViewModel) {
    val tone = DocType.XLSX.tone()
    val sheet = vm.sheetIndex
    val I = Icons.Filled
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var catalog by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    val data by produceState<SheetData?>(null, sheet, vm.version) { value = vm.sheet(sheet) }
    val look = vm.look
    val scope = rememberCoroutineScope()
    @Composable fun B(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) = RibbonButton(icon, label, tone, active, onClick)
    @Composable fun MenuB(icon: ImageVector, label: String, key: String, items: List<Pair<String, () -> Unit>>) = Box {
        RibbonButton(icon, label, tone) { menu = key }
        DropdownMenu(menu == key, { menu = null }) {
            for ((t, act) in items) DropdownMenuItem(text = { Text(t) }, onClick = { menu = null; act() })
        }
    }
    Surface(color = AppTheme.colors.card, shadowElevation = 8.dp, modifier = Modifier.imePadding()) {
        // Pestañas arriba y botones debajo, por encima de los botones del teléfono
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = AppTheme.colors.line)
            RibbonTabs(listOf("Inicio", "Insertar", "Fórmulas", "Datos", "Revisar", "Vista"), tab, tone, onTools = { tools = true }) { tab = it }
            // Con el teclado abierto se guardan los botones, para que se vea la hoja mientras se escribe
            if (!WindowInsets.isImeVisible) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                when (tab) {
                    0 -> {
                        B(I.FormatBold, "Negrita", look.bold) { vm.toggleBold(sheet) }
                        B(I.FormatItalic, "Cursiva", look.italic) { vm.toggleItalic(sheet) }
                        B(I.FormatUnderlined, "Subrayado", look.underline) { vm.toggleUnderline(sheet) }
                        B(I.StrikethroughS, "Tachado", look.strike) { vm.toggleStrike(sheet) }
                        MenuB(I.FormatSize, "Tamaño ${(look.sizePt ?: 11f).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}", "size",
                            FONT_SIZES.map { sz -> (if (sz % 1f == 0f) sz.toInt().toString() else sz.toString()) to { vm.format(sheet, CellFormat(fontSize = sz)) } })
                        B(I.FormatColorText, "Color de letra") { dialog = "fontColor" }
                        B(I.FormatColorFill, "Relleno") { dialog = "fill" }
                        B(I.FormatPaint, "Copiar formato", vm.brush != null) { vm.toggleBrush(sheet) }
                        MenuB(I.BorderAll, "Bordes", "borders", com.docufusion.core.office.BorderKind.entries.map { k -> k.label to { vm.format(sheet, CellFormat(borders = k)) } })
                        B(I.FormatAlignLeft, "Izquierda", look.align == "left") { vm.format(sheet, CellFormat(align = if (look.align == "left") "" else "left")) }
                        B(I.FormatAlignCenter, "Centrar", look.align == "center") { vm.format(sheet, CellFormat(align = if (look.align == "center") "" else "center")) }
                        B(I.FormatAlignRight, "Derecha", look.align == "right") { vm.format(sheet, CellFormat(align = if (look.align == "right") "" else "right")) }
                        B(I.WrapText, "Ajustar texto", look.wrap) { vm.toggleWrap(sheet) }
                        B(I.CallMerge, "Combinar y centrar") { scope.launch { val r = vm.region(sheet); vm.merge(sheet, CellRange(r.c1, vm.selRow, r.c2, vm.selRow)) } }
                        MenuB(I.Numbers, "Formato de número", "numfmt", NumberFormatKind.entries.map { k -> k.label to { vm.numberFormat(sheet, k) } })
                        B(I.Add, "Más decimales") { vm.format(sheet, CellFormat(decimals = 1)) }
                        B(I.Remove, "Menos decimales") { vm.format(sheet, CellFormat(decimals = -1)) }
                        MenuB(I.ClearAll, "Borrar", "clear", com.docufusion.core.office.ClearKind.entries.map { k -> k.label to { vm.clear(sheet, k) } })
                        B(I.TableView, "Dar formato como tabla") { vm.proTool = ProTool.TABLE }
                        MenuB(I.VerticalAlignCenter, "Alineación vertical", "valign", listOf("Arriba" to "top", "Centro" to "center", "Abajo" to "").map { (l, v) -> l to { vm.format(sheet, CellFormat(vAlign = v)) } })
                        B(I.FormatIndentIncrease, "Más sangría") { vm.format(sheet, CellFormat(indent = 1)) }
                        B(I.FormatIndentDecrease, "Menos sangría") { vm.format(sheet, CellFormat(indent = -1)) }
                        B(I.Pin, "Formato propio") { vm.proTool = ProTool.NUMBER_FORMAT }
                        B(I.ContentPaste, "Pegar") { vm.pasteCells(sheet) }
                        B(I.ContentPasteGo, "Pegado especial") { vm.proTool = ProTool.PASTE }
                        B(I.ContentCut, "Cortar") { vm.copyCells(sheet, cut = true) }
                        B(I.ContentCopy, "Copiar") { vm.copyCells(sheet, cut = false) }
                    }
                    1 -> {
                        B(I.PivotTableChart, "Tabla dinámica") { vm.proTool = ProTool.PIVOT }
                        B(I.BarChart, "Gráfico") { vm.pendingTool = ExcelTool.CHART }
                        B(I.ShowChart, "Minigráficos") { vm.proTool = ProTool.SPARK }
                        B(I.StickyNote2, "Nota") { vm.proTool = ProTool.NOTE }
                        MenuB(I.Today, "Fecha y hora", "now", listOf("Fecha de hoy" to "dd/MM/yyyy", "Hora actual" to "HH:mm", "Fecha y hora" to "dd/MM/yyyy HH:mm").map { (l, p) ->
                            l to { vm.setCell(sheet, vm.selCol, vm.selRow, java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern(p))) } })
                        B(I.Link, "Vínculo") { dialog = "link" }
                        B(I.PlaylistAdd, "Fila arriba") { vm.insertRow(sheet, below = false) }
                        B(I.PlaylistAdd, "Fila abajo") { vm.insertRow(sheet, below = true) }
                        B(I.ViewColumn, "Columna izquierda") { vm.insertColumn(sheet, right = false) }
                        B(I.ViewColumn, "Columna derecha") { vm.insertColumn(sheet, right = true) }
                        B(I.PlaylistRemove, "Eliminar fila") { vm.deleteRow(sheet) }
                        B(I.Delete, "Eliminar columna") { vm.deleteColumn(sheet) }
                        B(I.PostAdd, "Hoja nueva") { vm.addSheet() }
                    }
                    2 -> {
                        B(I.Functions, "Autosuma") { vm.quickFunction(sheet, "SUMA") }
                        B(I.Calculate, "Insertar función") { catalog = true }
                        B(I.Functions, "Promedio") { vm.quickFunction(sheet, "PROMEDIO") }
                        B(I.Functions, "Contar") { vm.quickFunction(sheet, "CONTAR") }
                        B(I.Functions, "Máximo") { vm.quickFunction(sheet, "MAX") }
                        B(I.Functions, "Mínimo") { vm.quickFunction(sheet, "MIN") }
                        B(I.Search, "BUSCARX") { vm.insertFunction("BUSCARX") }
                        B(I.Rule, "SI") { vm.insertFunction("SI") }
                        B(I.Label, "Nombres") { vm.proTool = ProTool.NAMES }
                        B(I.ErrorOutline, "Comprobar errores") { vm.proTool = ProTool.ERRORS }
                    }
                    3 -> {
                        B(I.ArrowUpward, "Ordenar A → Z") { vm.sort(sheet, true) }
                        B(I.ArrowDownward, "Ordenar Z → A") { vm.sort(sheet, false) }
                        B(I.Sort, "Ordenar por varias columnas") { vm.proTool = ProTool.SORT }
                        B(I.FilterAlt, "Filtro") { vm.pendingTool = ExcelTool.FILTER }
                        B(I.FilterAltOff, "Quitar filtro") { vm.clearFilter(sheet) }
                        B(I.DeleteSweep, "Quitar duplicados") { dialog = "dups" }
                        B(I.CallSplit, "Texto en columnas") { dialog = "split" }
                        B(I.SouthEast, "Rellenar abajo") { vm.fillCells(sheet, down = true, series = false) }
                        B(I.East, "Rellenar derecha") { vm.fillCells(sheet, down = false, series = false) }
                        MenuB(I.FormatListNumbered, "Serie", "series", listOf(
                            "Serie hacia abajo (1, 2, 3…, fechas, meses)" to { vm.fillCells(sheet, down = true, series = true) },
                            "Serie a la derecha" to { vm.fillCells(sheet, down = false, series = true) }))
                        B(I.ArrowDropDownCircle, "Lista desplegable") { vm.pendingTool = ExcelTool.LIST }
                        B(I.FormatPaint, "Formato condicional") { vm.pendingTool = ExcelTool.CONDITIONAL }
                        B(I.PivotTableChart, "Tabla dinámica") { vm.proTool = ProTool.PIVOT }
                        B(I.Summarize, "Subtotales") { vm.proTool = ProTool.SUBTOTAL }
                        B(I.Rule, "Validar datos") { vm.proTool = ProTool.VALIDATION }
                        B(I.TrackChanges, "Buscar objetivo") { vm.proTool = ProTool.GOAL }
                        B(I.QueryStats, "Estadística") { vm.proTool = ProTool.STATS }
                        B(I.TextFormat, "Limpiar texto") { vm.proTool = ProTool.TEXT }
                    }
                    4 -> {
                        val prot = data?.protected == true
                        B(if (prot) I.LockOpen else I.Lock, if (prot) "Desproteger hoja" else "Proteger hoja", prot) { vm.setProtected(sheet, !prot) }
                        B(I.FindReplace, "Buscar y reemplazar") { vm.pendingTool = ExcelTool.FIND }
                        B(I.StickyNote2, "Nota") { vm.proTool = ProTool.NOTE }
                        B(I.ErrorOutline, "Comprobar errores") { vm.proTool = ProTool.ERRORS }
                        B(I.Link, "Vínculo") { dialog = "link" }
                    }
                    else -> {
                        B(I.SelectAll, "Seleccionar rango", vm.rangeMode) { vm.rangeMode = !vm.rangeMode
                            vm.message = if (vm.rangeMode) "Toca otra celda para ampliar la selección (o mantén pulsada una celda)" else null }
                        B(I.ViewDay, "Inmovilizar fila superior") { vm.freeze(sheet, 1, 0) }
                        B(I.ViewWeek, "Inmovilizar primera columna") { vm.freeze(sheet, 0, 1) }
                        B(I.GridOn, "Inmovilizar paneles") { vm.freeze(sheet, vm.selRow, vm.selCol) }
                        B(I.GridOff, "Movilizar paneles") { vm.freeze(sheet, 0, 0) }
                        B(I.VisibilityOff, "Ocultar filas") { vm.hideRows(sheet, true) }
                        B(I.VisibilityOff, "Ocultar columnas") { vm.hideCols(sheet, true) }
                        B(I.Visibility, "Mostrar todo") { vm.showAll(sheet, (data?.rows?.lastOrNull()?.index ?: 0) + 50, (data?.columnCount ?: 1) + 30) }
                        B(I.Height, "Alto de fila") { dialog = "height" }
                        B(I.WidthNormal, "Ancho de columna") { vm.pendingTool = ExcelTool.WIDTH }
                        B(I.FitScreen, "Autoajustar columnas") { vm.autoFit(sheet) }
                    }
                }
            }
        }
    }
    when (dialog) {
        "fontColor" -> ColorPickerDialog("Color de letra", "Automático", onDismiss = { dialog = null }) { c -> dialog = null; vm.format(sheet, CellFormat(fontColor = c)) }
        "fill" -> ColorPickerDialog("Color de relleno", "Sin relleno", onDismiss = { dialog = null }) { c -> dialog = null; vm.fill(sheet, c) }
        "link" -> HyperlinkDialog(data?.links?.get(vm.selCol to vm.selRow), onDismiss = { dialog = null },
            onRemove = if (data?.links?.containsKey(vm.selCol to vm.selRow) == true) ({ dialog = null; vm.removeHyperlink(sheet) }) else null) { u, t ->
            dialog = null; vm.setHyperlink(sheet, u, t)
        }
        "split" -> TextToColumnsDialog(onDismiss = { dialog = null }) { d -> dialog = null; vm.textToColumns(sheet, d) }
        "dups" -> {
            val ref = vm.selRange?.ref ?: "la tabla de la celda activa"
            RemoveDuplicatesDialog(ref, onDismiss = { dialog = null }) { h -> dialog = null; vm.removeDuplicates(sheet, h) }
        }
        "height" -> ValueDialog("Alto de fila", "Alto en puntos (15 es el normal)", data?.rowHeights?.get(vm.selRow)?.toString() ?: "15", number = true,
            help = "Se aplica a las filas seleccionadas.", onDismiss = { dialog = null }) { v ->
            dialog = null; v.replace(',', '.').toFloatOrNull()?.let { vm.rowHeight(sheet, it) }
        }
    }
    if (catalog) FunctionCatalogDialog(onDismiss = { catalog = false }) { catalog = false; vm.insertFunction(it) }
    ExcelProHost(vm)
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
    // Herramientas pedidas desde la cinta de opciones
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(vm.pendingTool) { vm.pendingTool?.let { t -> focus.clearFocus(); vm.pendingTool = null; open(t) } }
    if (showTools) {
        val I = Icons.Filled
        fun pro(t: ProTool) = com.docufusion.app.ui.common.ToolItem(t.icon, t.label, t.hint) { vm.proTool = t }
        com.docufusion.app.ui.common.ToolsSheet("Herramientas de Docums Calcula", tone, listOf(
            com.docufusion.app.ui.common.ToolSection("Análisis", listOf(ProTool.PIVOT, ProTool.SUBTOTAL, ProTool.STATS, ProTool.GOAL, ProTool.SPARK, ProTool.TABLE).map { pro(it) }),
            com.docufusion.app.ui.common.ToolSection("Ordenar y limpiar", listOf(ProTool.SORT, ProTool.VALIDATION, ProTool.TEXT, ProTool.PASTE, ProTool.ERRORS, ProTool.NAMES, ProTool.NOTE, ProTool.NUMBER_FORMAT).map { pro(it) }),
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
                com.docufusion.app.ui.common.ToolItem(I.Calculate, "Insertar función", "Más de 140 funciones") { onCatalog() },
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
    var wordArt by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    var animPanel by remember { mutableStateOf<Boolean?>(null) }   // true = abrir añadiendo
    var artStyle by remember { mutableStateOf<Triple<Int, String, com.docufusion.core.office.WordArtInfo>?>(null) }
    val cur = vm.currentSlide.coerceIn(0, (deck.slideCount - 1).coerceAtLeast(0))
    val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.addPicture(cur, u) }
    val pickBackground = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.pictureBackground(cur, u) }
    val pickVideo = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u -> if (u != null) vm.addMedia(cur, u, video = true) }
    val pickAudio = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u -> if (u != null) vm.addMedia(cur, u, video = false) }
    val I = Icons.Filled
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val sel = vm.selShape
    // Al seleccionar una forma aparece su pestaña "Formato", como en PowerPoint
    // (la de "Texto" si se está escribiendo; la de "Formato", con lo de la forma, si solo está seleccionada)
    LaunchedEffect(sel, vm.inline != null) { if (sel != null) tab = if (vm.inline != null) 6 else 8 else if (tab == 6 || tab == 8) tab = 0 }
    val selSlide by produceState<Slide?>(null, sel?.first, vm.version) { value = sel?.let { vm.slide(it.first) } }
    val cell = vm.tableCell?.takeIf { vm.inline?.cell != null && vm.inline?.shapeId == it.second }
        ?: sel?.let { s -> (selSlide?.items?.firstOrNull { itemShapeId(it) == s.second } as? SlideItem.Table)?.let { t -> Triple(s.first, s.second, vm.tableCell?.takeIf { it.second == s.second }?.third ?: (t.rows.size - 1 to 0)) } }
    LaunchedEffect(cell != null) { if (cell != null) tab = 7 else if (tab == 7) tab = 0 }
    val selText = selSlide?.items?.filterIsInstance<SlideItem.Text>()?.firstOrNull { it.shapeId == sel?.second }
    // Formato que muestran Negrita, Cursiva, Tamaño…: el del texto seleccionado (o del cursor) si se está escribiendo
    val inl = vm.inline
    val firstRun = (if (selText != null && inl != null && inl.cell == null && inl.shapeId == selText.shapeId)
        runAt(selText, vm.inlineText.selection.min.let { if (vm.inlineText.selection.collapsed) it - 1 else it }) else null)
        ?: selText?.paragraphs?.flatMap { it.runs }?.firstOrNull()
    @Composable fun B(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) = RibbonButton(icon, label, tone, active, onClick)
    @Composable fun MenuB(icon: ImageVector, label: String, key: String, items: List<Pair<String, () -> Unit>>) = Box {
        RibbonButton(icon, label, tone) { menu = key }
        DropdownMenu(menu == key, { menu = null }) { for ((t, act) in items) DropdownMenuItem(text = { Text(t) }, onClick = { menu = null; act() }) }
    }
    // Encima del teclado mientras se escribe, para dar formato a lo seleccionado
    Surface(color = AppTheme.colors.card, shadowElevation = 8.dp, modifier = Modifier.imePadding()) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = AppTheme.colors.line)
            Text(if (sel != null) "Forma seleccionada en la diapositiva ${sel.first + 1}" else "Diapositiva ${cur + 1} seleccionada",
                Modifier.padding(start = 14.dp, top = 6.dp), style = MaterialTheme.typography.labelMedium, color = AppTheme.colors.muted)
            RibbonTabs(listOf("Inicio", "Insertar", "Diseño", "Transiciones", "Animaciones", "Presentación") + listOf(if (sel != null) "Texto" else "", if (cell != null) "Tabla" else "", if (sel != null) "Formato" else ""),
                tab, tone, onTools = { tools = true }) { tab = it }
            if (vm.multiMode) MultiSelectBar(vm, cur)
            else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                when (tab) {
                    7 -> cell?.let { TableRibbon(vm, it) }
                    0 -> {
                        Box {
                            RibbonButton(I.Add, "Nueva diapositiva", tone) { layoutMenu = true }
                            DropdownMenu(layoutMenu, { layoutMenu = false }) {
                                for (l in NewSlideLayout.entries) DropdownMenuItem(text = { Text(l.label) }, onClick = { layoutMenu = false; vm.addSlide(cur, l) })
                            }
                        }
                        B(I.ContentCopy, "Duplicar diapositiva") { vm.duplicateSlide(cur) }
                        B(I.TextFields, "Cuadro de texto") { vm.commitInline(); vm.addTextBox(cur) { } }
                        B(I.FormatBold, "Negrita", firstRun?.bold == true) { vm.textFormat(TextFormat(bold = firstRun?.bold != true)) }
                        B(I.FormatItalic, "Cursiva", firstRun?.italic == true) { vm.textFormat(TextFormat(italic = firstRun?.italic != true)) }
                        B(I.FormatUnderlined, "Subrayado", firstRun?.underline == true) { vm.textFormat(TextFormat(underline = firstRun?.underline != true)) }
                        B(I.TextIncrease, "Agrandar letra") { vm.textFormat(TextFormat(grow = 1)) }
                        B(I.TextDecrease, "Reducir letra") { vm.textFormat(TextFormat(grow = -1)) }
                        B(I.FormatColorText, "Color de letra") { dialog = "textColor" }
                        B(I.FormatAlignLeft, "Izquierda") { vm.textFormat(TextFormat(align = "l")) }
                        B(I.FormatAlignCenter, "Centrar") { vm.textFormat(TextFormat(align = "ctr")) }
                        B(I.FormatAlignRight, "Derecha") { vm.textFormat(TextFormat(align = "r")) }
                        B(I.FormatListBulleted, "Viñetas") { vm.textFormat(TextFormat(bullets = com.docufusion.core.office.BulletKind.BULLET)) }
                        B(I.FormatListNumbered, "Numeración") { vm.textFormat(TextFormat(bullets = com.docufusion.core.office.BulletKind.NUMBER)) }
                        B(I.Category, "Formas") { dialog = "shapes" }
                        B(I.ContentPaste, "Pegar objeto") { vm.pasteObject(cur) }
                        B(I.SelectAll, "Seleccionar varios") { vm.toggleMulti() }
                        B(I.FindReplace, "Buscar y reemplazar") { vm.pptTool = PptTool.FIND }
                        B(I.GridView, "Ordenar diapositivas") { vm.pptTool = PptTool.SORTER }
                    }
                    1 -> {
                        B(I.AccountTree, "Diagrama") { vm.pptTool = PptTool.DIAGRAM }
                        B(I.Draw, "Dibujar") { vm.pptTool = PptTool.DRAW }
                        B(I.PostAdd, "Diapositivas desde texto") { vm.pptTool = PptTool.FROM_TEXT }
                        B(I.Image, "Imagen") { pickImage.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        B(I.Category, "Formas") { dialog = "shapes" }
                        B(I.TableChart, "Tabla") { dialog = "table" }
                        B(I.BarChart, "Gráfico") { dialog = "chart" }
                        B(I.TextFields, "Cuadro de texto") { vm.commitInline(); vm.addTextBox(cur) { } }
                        B(I.FormatColorText, "ArteLetra") { wordArt = true }
                        B(I.Movie, "Vídeo") { pickVideo.launch("video/*") }
                        B(I.MusicNote, "Audio") { pickAudio.launch("audio/*") }
                        B(I.Numbers, "Número y pie") { dialog = "footer" }
                    }
                    2 -> {
                        B(I.Palette, "Temas") { dialog = "theme" }
                        Box {
                            RibbonButton(I.Wallpaper, "Fondo", tone) { bgMenu = true }
                            DropdownMenu(bgMenu, { bgMenu = false }) {
                                for ((hexColor, name) in SLIDE_BACKGROUNDS) DropdownMenuItem(
                                    text = { Text(name) },
                                    leadingIcon = { Box(Modifier.size(18.dp).background(hex(hexColor) ?: Color.Transparent, CircleShape).border(1.dp, AppTheme.colors.line, CircleShape)) },
                                    onClick = { bgMenu = false; vm.setBackground(cur, hexColor) })
                            }
                        }
                        B(I.Image, "Imagen de fondo") { pickBackground.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        MenuB(I.AspectRatio, "Tamaño de diapositiva", "size", listOf(
                            "Panorámica (16:9)" to { vm.resizeSlides(true) }, "Estándar (4:3)" to { vm.resizeSlides(false) }))
                    }
                    3 -> {
                        B(I.AutoAwesomeMotion, "Transiciones") { transitions = true }
                        B(I.Slideshow, "Vista previa") { onPresent() }
                    }
                    4 -> {
                        B(I.Animation, "Añadir animación") { animPanel = true }
                        B(I.FormatListNumbered, "Panel de animaciones") { animPanel = false }
                        B(I.Slideshow, "Vista previa") { onPresent() }
                    }
                    5 -> {
                        B(I.PlayArrow, "Desde el principio") { vm.currentSlide = 0; vm.presenterView = false; onPresent() }
                        B(I.Slideshow, "Desde la actual") { vm.presenterView = false; onPresent() }
                        B(I.CoPresent, "Vista del moderador") { vm.presenterView = true; onPresent() }
                        val hiddenNow = vm.cachedSlide(cur)?.hidden == true
                        B(if (hiddenNow) I.Visibility else I.VisibilityOff, if (hiddenNow) "Mostrar diapositiva" else "Ocultar diapositiva", hiddenNow) { vm.setHidden(cur, !hiddenNow) }
                        B(I.Notes, "Notas del orador") { vm.commitInline(); vm.notesOpen = cur }
                    }
                    6 -> {
                        B(I.Edit, "Escribir") { val sl = sel?.first; if (sl != null) selText?.let { t -> t.shapeId?.let { id -> vm.startInline(sl, id, t.editText) } } }
                        val artNow = selText?.wordArt; val artId = selText?.shapeId; val artSlide = sel?.first
                        if (artNow != null && artId != null && artSlide != null) B(I.FormatColorText, "Estilo de ArteLetra") { artStyle = Triple(artSlide, artId, artNow) }
                        B(I.FormatBold, "Negrita", firstRun?.bold == true) { vm.textFormat(TextFormat(bold = firstRun?.bold != true)) }
                        B(I.FormatItalic, "Cursiva", firstRun?.italic == true) { vm.textFormat(TextFormat(italic = firstRun?.italic != true)) }
                        B(I.FormatUnderlined, "Subrayado", firstRun?.underline == true) { vm.textFormat(TextFormat(underline = firstRun?.underline != true)) }
                        B(I.StrikethroughS, "Tachado", firstRun?.strike == true) { vm.textFormat(TextFormat(strike = firstRun?.strike != true)) }
                        MenuB(I.FormatSize, "Tamaño ${firstRun?.sizePt?.let { if (it % 1f == 0f) it.toInt() else it } ?: ""}", "fsize",
                            FONT_SIZES.map { sz -> (if (sz % 1f == 0f) sz.toInt().toString() else sz.toString()) to { vm.textFormat(TextFormat(sizePt = sz)) } })
                        MenuB(I.FontDownload, "Fuente", "font", listOf("Calibri", "Arial", "Times New Roman", "Georgia", "Verdana", "Courier New", "Segoe UI", "Century Gothic")
                            .map { f -> f to { vm.textFormat(TextFormat(font = f)) } })
                        B(I.FormatColorText, "Color de letra") { dialog = "textColor" }
                        B(I.FormatAlignLeft, "Izquierda") { vm.textFormat(TextFormat(align = "l")) }
                        B(I.FormatAlignCenter, "Centrar") { vm.textFormat(TextFormat(align = "ctr")) }
                        B(I.FormatAlignRight, "Derecha") { vm.textFormat(TextFormat(align = "r")) }
                        B(I.FormatAlignJustify, "Justificar") { vm.textFormat(TextFormat(align = "just")) }
                        MenuB(I.FormatListBulleted, "Viñetas", "bullets", com.docufusion.core.office.BulletKind.entries.map { k -> k.label to { vm.textFormat(TextFormat(bullets = k)) } })
                        B(I.FormatLineSpacing, "Interlineado y columnas") { vm.pptTool = PptTool.TEXT_LAYOUT }
                        B(I.Close, "Quitar selección") { vm.commitInline(); vm.selShape = null }
                    }
                    8 -> {
                        B(I.FormatColorFill, "Relleno de forma") { dialog = "shapeFill" }
                        B(I.BorderColor, "Contorno") { dialog = "shapeLine" }
                        val isPic = selSlide?.items?.any { it is SlideItem.Picture && it.shapeId == sel?.second } == true
                        if (isPic) B(I.Crop, "Recortar") { vm.pptTool = PptTool.CROP }
                        B(I.AutoFixHigh, "Efectos y línea") { vm.pptTool = PptTool.STYLE }
                        B(I.FormatPaint, "Copiar formato", vm.styleBrush != null) {
                            vm.styleBrush = if (vm.styleBrush != null) null else sel
                            vm.message = if (vm.styleBrush != null) "Toca el objeto donde quieras aplicar el formato" else "Copiar formato cancelado" }
                        MenuB(I.AlignHorizontalCenter, "Alinear", "alignShape", com.docufusion.core.office.AlignKind.entries.map { k ->
                            k.label to { sel?.let { (s, id) -> vm.deckEdit { it.align(s, listOf(id), k); null } }; Unit } })
                        B(I.SelectAll, "Seleccionar varios") { vm.toggleMulti() }
                        B(I.Interests, "Cambiar forma") { dialog = "changeShape" }
                        B(I.ContentCopy, "Copiar objeto") { sel?.let { vm.copyObject(it.first, it.second) } }
                        B(I.ScreenRotation, "Girar") { vm.pptTool = PptTool.ROTATE }
                        B(I.Flip, "Voltear") { sel?.let { (s, id) -> vm.deckEdit { it.flip(s, id, true); null } } }
                        B(I.RotateRight, "Girar 90°") { vm.rotateShape(90f) }
                        B(I.FlipToFront, "Traer al frente") { vm.arrange(true) }
                        B(I.FlipToBack, "Enviar al fondo") { vm.arrange(false) }
                        B(I.KeyboardArrowUp, "Adelantar un nivel") { sel?.let { (s, id) -> vm.deckEdit { it.step(s, id, true); null } } }
                        B(I.KeyboardArrowDown, "Atrasar un nivel") { sel?.let { (s, id) -> vm.deckEdit { it.step(s, id, false); null } } }
                        B(I.ContentCopy, "Duplicar") { vm.duplicateShape() }
                        B(I.OpenWith, "Posición y tamaño") { vm.frameRequest = true }
                        B(I.Delete, "Eliminar") { vm.deleteSelected() }
                        B(I.Close, "Quitar selección") { vm.selShape = null }
                    }
                }
            }
        }
    }
    when (dialog) {
        "textColor" -> ColorPickerDialog("Color de letra", null, onDismiss = { dialog = null }) { c -> dialog = null; vm.textFormat(TextFormat(colorHex = c)) }
        "shapeFill" -> ColorPickerDialog("Relleno de forma", "Sin relleno", onDismiss = { dialog = null }) { c -> dialog = null; vm.shapeFill(c) }
        "shapeLine" -> ColorPickerDialog("Contorno de forma", "Sin contorno", onDismiss = { dialog = null }) { c -> dialog = null; vm.shapeLine(c) }
        "shapes" -> ShapeGalleryDialog(onDismiss = { dialog = null }) { k -> dialog = null; vm.addShape(cur, k) }
        "changeShape" -> ShapeGalleryDialog(onDismiss = { dialog = null }) { k -> dialog = null; sel?.let { (s, id) -> vm.deckEdit { it.changeShape(s, id, k); null } } }
        "table" -> InsertTableDialog(onDismiss = { dialog = null }) { r, c -> dialog = null; vm.addTable(cur, r, c) }
        "chart" -> InsertSlideChartDialog(onDismiss = { dialog = null }) { k, t, cats, ser -> dialog = null; vm.addSlideChart(cur, k, t, cats, ser) }
        "footer" -> SlideFooterDialog(onDismiss = { dialog = null }) { f, n, d -> dialog = null; vm.setHeaderFooter(f, n, d) }
        "theme" -> ThemeDialog(onDismiss = { dialog = null }) { t -> dialog = null; vm.applyTheme(t) }
    }
    PptProHost(vm, deck, cur)
    if (transitions) TransitionDialog(onDismiss = { transitions = false }) { t, all -> transitions = false; vm.setTransition(cur, t, all) }
    if (wordArt) WordArtGalleryDialog(onDismiss = { wordArt = false }) { st -> wordArt = false; vm.commitInline(); vm.addWordArt(cur, "Tu texto aquí", st, 54f) }
    artStyle?.let { (s, id, art) ->
        WordArtGalleryDialog(art.style, onDismiss = { artStyle = null }) { st -> artStyle = null; vm.commitInline(); vm.setWordArt(s, id, art.text, st, art.sizePt) }
    }
    animPanel?.let { adding ->
        AnimationsDialog(vm, cur, startAdding = adding, onDismiss = { animPanel = null }, onPreview = { animPanel = null; onPresent() })
    }
    if (tools) {
        val I = Icons.Filled
        fun pro(t: PptTool) = com.docufusion.app.ui.common.ToolItem(t.icon, t.label, t.hint) { vm.pptTool = t }
        com.docufusion.app.ui.common.ToolsSheet("Herramientas de Docums Presenta", tone, listOf(
            com.docufusion.app.ui.common.ToolSection("Diseñar", listOf(pro(PptTool.DIAGRAM), pro(PptTool.DRAW),
                com.docufusion.app.ui.common.ToolItem(I.SelectAll, "Seleccionar varios", "Alinear, distribuir e igualar") { vm.toggleMulti() },
                com.docufusion.app.ui.common.ToolItem(I.Workspaces, "Desagrupar", "Mover sueltos los objetos de un grupo") {
                    vm.deckEdit { d -> val n = d.ungroupAll(cur); if (n == 0) "Esta diapositiva no tiene grupos" else "$n objetos sueltos" } })),
            com.docufusion.app.ui.common.ToolSection("Organizar", listOf(pro(PptTool.SORTER), pro(PptTool.FROM_TEXT), pro(PptTool.OUTLINE), pro(PptTool.FIND))),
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
                com.docufusion.app.ui.common.ToolItem(I.TextFields, "Cuadro de texto", "Texto libre") { vm.commitInline(); vm.addTextBox(cur) { } },
            )),
            com.docufusion.app.ui.common.ToolSection("Diapositiva", listOf(
                com.docufusion.app.ui.common.ToolItem(I.Add, "Nueva diapositiva", "Título y contenido") { vm.addSlide(cur, NewSlideLayout.TITLE_AND_CONTENT) },
                com.docufusion.app.ui.common.ToolItem(I.AutoAwesomeMotion, "Transiciones", "Al pasar de diapositiva") { transitions = true },
                com.docufusion.app.ui.common.ToolItem(I.Wallpaper, "Fondo", "Color de la diapositiva") { bgMenu = true },
                com.docufusion.app.ui.common.ToolItem(I.PlayArrow, "Presentar", "Con animaciones y vídeos") { onPresent() },
            )),
        ), onDismiss = { tools = false })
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

/** Fragmento de texto en la posición [offset] (un salto de línea entre párrafos, como al escribir). */
private fun runAt(t: SlideItem.Text, offset: Int): com.docufusion.core.office.PRun? {
    if (offset < 0) return t.paragraphs.firstOrNull()?.runs?.firstOrNull()
    var pos = 0
    for (p in t.paragraphs) {
        for (r in p.runs) {
            val len = if (r.text == "\n") 1 else r.text.length
            if (offset < pos + len) return r
            pos += len
        }
        if (offset == pos) return p.runs.lastOrNull()
        pos += 1
    }
    return t.paragraphs.lastOrNull()?.runs?.lastOrNull()
}
