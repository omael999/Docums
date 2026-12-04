package com.docufusion.app.ui.viewer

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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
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
    private var loaded: String? = null
    private val lock = Mutex()   // los lectores no son seguros entre hilos
    private val slides = LruCache<Int, Slide>(40)
    private val sheets = LruCache<Int, SheetData>(4)
    private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(file: File, type: DocType) {
        if (loaded == file.absolutePath) return
        loaded = file.absolutePath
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

    override fun onCleared() { deck?.close(); book?.close(); bitmaps.evictAll() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeViewerScreen(app: AppViewModel, screen: Screen.Viewer) {
    val vm: ViewerViewModel = viewModel(key = "viewer:" + screen.file.absolutePath)
    LaunchedEffect(screen) { vm.load(screen.file, screen.type) }
    val context = LocalContext.current
    val store = (context.applicationContext as Application).fileStore
    var presenting by remember { mutableStateOf<Int?>(null) }
    BackHandler { if (presenting != null) presenting = null else app.back() }

    val deck = vm.deck
    if (presenting != null && deck != null) {
        PresentMode(vm, deck, presenting!!) { presenting = null }
        return
    }
    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = screen.type.color(), titleContentColor = Color.White,
                navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
            navigationIcon = { IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            title = {
                Column {
                    Text(screen.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(deck?.let { "${it.slideCount} diapositivas" } ?: vm.book?.let { "${it.sheets.size} hojas" } ?: "Cargando…",
                        style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
                }
            },
            actions = {
                if (deck != null) IconButton(onClick = { presenting = 0 }) { Icon(Icons.Filled.PlayArrow, "Presentar") }
                IconButton(onClick = {
                    val f = store.newExportFile(screen.name); screen.file.copyTo(f, overwrite = true)
                    context.startActivity(store.shareIntent(listOf(f), Mime.of(screen.type)))
                }) { Icon(Icons.Filled.Share, "Compartir") }
            },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                deck != null -> SlideList(vm, deck) { presenting = it }
                vm.book != null -> SheetView(vm, vm.book!!)
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
    }
    ErrorDialog(vm.error) { vm.error = null; app.back() }
}

// ---------------------------------------------------------------------- PowerPoint

@Composable
private fun SlideList(vm: ViewerViewModel, deck: PptxDeck, onPresent: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().background(Color(0xFFECECEC)), contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items((0 until deck.slideCount).toList()) { i ->
            val slide by produceState<Slide?>(null, i) { value = vm.slide(i) }
            Column {
                Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = Color.DarkGray)
                Box(Modifier.fillMaxWidth().aspectRatio(deck.aspect).border(1.dp, Color(0x33000000)).clickable { onPresent(i) }) {
                    slide?.let { SlideCanvas(vm, deck, it) } ?: Box(Modifier.fillMaxSize().background(Color.White))
                }
                slide?.notes?.takeIf { it.isNotBlank() }?.let {
                    Text("Notas: $it", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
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
private fun SlideCanvas(vm: ViewerViewModel, deck: PptxDeck, slide: Slide) {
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
        val data by produceState<SheetData?>(null, idx) { value = vm.sheet(idx) }
        val sheet = data
        if (sheet == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else SheetGrid(sheet)
    }
}

@Composable
private fun SheetGrid(sheet: SheetData) {
    Column(Modifier.fillMaxSize()) {
        val hScroll = rememberScrollState()
        val widths = (0 until sheet.columnCount).map { c -> ((sheet.columnWidths[c] ?: 11f) * 7.5f).coerceIn(48f, 320f).dp }
        val header = Color(0xFFF1F3F4)
        val line = Color(0xFFD0D4D9)
        // Encabezado con letras de columna
        Row(Modifier.horizontalScroll(hScroll)) {
            Box(Modifier.width(44.dp).height(26.dp).background(header).border(0.5.dp, line))
            widths.forEachIndexed { c, w ->
                Box(Modifier.width(w).height(26.dp).background(header).border(0.5.dp, line), contentAlignment = Alignment.Center) {
                    Text(XlsxBook.columnName(c), fontSize = 12.sp, color = Color.DarkGray)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(sheet.rows, key = { it.index }) { row ->
                Row(Modifier.horizontalScroll(hScroll)) {
                    Box(Modifier.width(44.dp).height(30.dp).background(header).border(0.5.dp, line), contentAlignment = Alignment.Center) {
                        Text("${row.index + 1}", fontSize = 12.sp, color = Color.DarkGray)
                    }
                    widths.forEachIndexed { c, w ->
                        val cell = row.cells[c]
                        Box(Modifier.width(w).height(30.dp).background(hex(cell?.fillHex) ?: Color.White).border(0.5.dp, line).padding(horizontal = 4.dp),
                            contentAlignment = if (cell?.numeric == true) Alignment.CenterEnd else Alignment.CenterStart) {
                            if (cell != null) Text(cell.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (cell.bold) FontWeight.Bold else FontWeight.Normal, color = Color(0xFF202124))
                        }
                    }
                }
            }
            if (sheet.truncated) item {
                Text("Se muestran las primeras ${sheet.rows.size} filas.", Modifier.padding(12.dp), color = Color.Gray)
            }
        }
    }
}
