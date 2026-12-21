package com.docufusion.app.ui.home

import androidx.compose.material.icons.filled.PictureAsPdf

import androidx.compose.foundation.layout.fillMaxHeight
import com.docufusion.app.ui.common.readable
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.docufusion.app.AppViewModel
import com.docufusion.app.MainTab
import com.docufusion.app.PdfTool
import com.docufusion.app.Screen
import com.docufusion.app.io.DocType
import com.docufusion.app.io.Mime
import com.docufusion.app.io.RecentDoc
import com.docufusion.app.recentStore
import com.docufusion.app.preloader
import com.docufusion.app.io.Preview
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.docufusion.app.ui.common.DocSheet
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.common.chatTime
import com.docufusion.app.ui.merge.MergeContent
import com.docufusion.app.ui.theme.DocColors
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Approval
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.tone
import android.text.format.DateUtils
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import com.docufusion.app.ui.common.formatSize
import java.util.Locale
import com.docufusion.app.ui.theme.color
import com.docufusion.app.ui.theme.WordmarkStyle
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.foundation.clickable

val OPENABLE_MIMES = arrayOf(
    Mime.PDF, Mime.DOCX,
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "image/*", *com.docufusion.app.io.Converter.MIMES,
)

@Composable
fun MainScreen(app: AppViewModel) {
    val c = AppTheme.colors
    var query by remember { mutableStateOf("") }
    var phoneQuery by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var fabMenu by remember { mutableStateOf(false) }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.openUri(uri)
    }

    Scaffold(
        containerColor = c.paper,
        topBar = {
            Column(Modifier.background(c.paper).statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (app.tab == MainTab.DOCS) Column(Modifier.weight(1f)) {
                        Text("Docums", style = WordmarkStyle, color = c.brand)
                        Text(greeting(), style = MaterialTheme.typography.bodyMedium, color = c.muted)
                    }
                    else Text(
                        when (app.tab) {
                            MainTab.PHONE -> "En el teléfono"; MainTab.MERGE -> "Unir documentos"
                            else -> "Herramientas"
                        },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        color = c.ink,
                    )
                    if (app.tab == MainTab.DOCS) Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más opciones", tint = c.ink) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Nuevo documento de texto") }, onClick = { menu = false; app.newDocument() })
                            DropdownMenuItem(text = { Text("Vaciar la lista") }, onClick = { menu = false; app.clearRecents() })
                        }
                    }
                }
                when (app.tab) {
                    MainTab.DOCS -> SearchPill(query, { query = it }, Modifier.padding(end = 12.dp, top = 6.dp, bottom = 4.dp))
                    MainTab.PHONE -> SearchPill(phoneQuery, { phoneQuery = it }, Modifier.padding(end = 12.dp, top = 6.dp, bottom = 4.dp),
                        placeholder = "Buscar en el teléfono")
                    MainTab.MERGE -> Text("Junta PDF, documentos de Word e imágenes en uno, sin perder el formato.",
                        Modifier.padding(end = 12.dp, top = 2.dp, bottom = 8.dp), color = c.muted, style = MaterialTheme.typography.bodyMedium)
                    MainTab.TOOLS -> Text("Escanea, convierte, comprime y crea documentos.",
                        Modifier.padding(end = 12.dp, top = 2.dp, bottom = 8.dp), color = c.muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = c.card, tonalElevation = 0.dp) {
                val itemColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = c.brand, selectedTextColor = c.brand,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = c.muted, unselectedTextColor = c.muted,
                )
                NavigationBarItem(
                    selected = app.tab == MainTab.DOCS, onClick = { app.tab = MainTab.DOCS }, colors = itemColors,
                    icon = { Icon(Icons.Filled.Forum, null) }, label = { NavLabel("Recientes") },
                )
                NavigationBarItem(
                    selected = app.tab == MainTab.PHONE, onClick = { app.tab = MainTab.PHONE }, colors = itemColors,
                    icon = { Icon(Icons.Filled.PhoneAndroid, null) }, label = { NavLabel("Teléfono") },
                )
                NavigationBarItem(
                    selected = app.tab == MainTab.MERGE, onClick = { app.tab = MainTab.MERGE }, colors = itemColors,
                    icon = {
                        BadgedBox(badge = { if (app.pendingMerge.isNotEmpty()) Badge { Text("${app.pendingMerge.size}") } }) {
                            Icon(Icons.Filled.MergeType, null)
                        }
                    },
                    label = { NavLabel("Unir") },
                )
                NavigationBarItem(
                    selected = app.tab == MainTab.TOOLS, onClick = { app.tab = MainTab.TOOLS }, colors = itemColors,
                    icon = { Icon(Icons.Filled.Build, null) }, label = { NavLabel("Herramientas") },
                )
            }
        },
        floatingActionButton = {
            if (app.tab == MainTab.DOCS) Box {
                FloatingActionButton(onClick = { fabMenu = true }, containerColor = c.brand, contentColor = c.onBrand,
                    shape = RoundedCornerShape(18.dp)) {
                    Icon(Icons.Filled.Add, "Nuevo")
                }
                DropdownMenu(fabMenu, { fabMenu = false }) {
                    DropdownMenuItem(text = { Text("Escanear documento") }, leadingIcon = { Icon(Icons.Filled.DocumentScanner, null, tint = com.docufusion.app.ui.tools.ToolColors.Scan) },
                        onClick = { fabMenu = false; app.push(Screen.Scan) })
                    DropdownMenuItem(text = { Text("Abrir documento") }, leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                        onClick = { fabMenu = false; openDoc.launch(OPENABLE_MIMES) })
                    DropdownMenuItem(text = { Text("Desde una plantilla") }, leadingIcon = { Icon(Icons.Filled.AutoAwesome, null, tint = com.docufusion.app.ui.tools.ToolColors.Templates) },
                        onClick = { fabMenu = false; app.push(Screen.Templates) })
                    DropdownMenuItem(text = { Text("Nuevo documento de texto") }, leadingIcon = { Icon(Icons.Filled.NoteAdd, null, tint = DocType.DOCX.tone()) },
                        onClick = { fabMenu = false; app.newDocument() })
                    DropdownMenuItem(text = { Text("Unir documentos") }, leadingIcon = { Icon(Icons.Filled.MergeType, null) },
                        onClick = { fabMenu = false; app.tab = MainTab.MERGE })
                    DropdownMenuItem(text = { Text("Imágenes a PDF") }, leadingIcon = { Icon(Icons.Filled.PhotoLibrary, null, tint = DocType.PDF.tone()) },
                        onClick = { fabMenu = false; app.push(Screen.Tool(PdfTool.IMAGES_TO_PDF)) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (app.tab) {
                MainTab.DOCS -> DocumentsTab(app, query,
                    onOpenNew = { openDoc.launch(OPENABLE_MIMES) }, onCreate = { app.newDocument() })
                MainTab.PHONE -> PhoneTab(app, phoneQuery)
                MainTab.MERGE -> MergeContent(app)
                MainTab.TOOLS -> ToolsTab(app)
            }
        }
    }
}

@Composable
private fun NavLabel(text: String) = Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
    style = MaterialTheme.typography.labelMedium)

/** Buscador siempre visible, en forma de píldora. */
@Composable
private fun SearchPill(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
                       placeholder: String = "Buscar en tus documentos") {
    val c = AppTheme.colors
    Row(
        modifier.fillMaxWidth().height(46.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(23.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = c.muted, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (value.isEmpty()) Text(placeholder, color = c.muted, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(value, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), cursorBrush = SolidColor(c.brand))
        }
        if (value.isNotEmpty()) IconButton(onClick = { onChange("") }, Modifier.size(32.dp)) {
            Icon(Icons.Filled.Close, "Borrar búsqueda", tint = c.muted)
        }
    }
}

private enum class Filter(val label: String) { ALL("Todos"), WORD("Escribe"), PDF("PDF"), OTHER("Otros") }

private fun Filter.matches(d: RecentDoc) = when (this) {
    Filter.ALL -> true
    Filter.WORD -> d.type == DocType.DOCX
    Filter.PDF -> d.type == DocType.PDF
    Filter.OTHER -> d.type != DocType.DOCX && d.type != DocType.PDF
}

/** Agrupa por antigüedad, como los chats: Hoy, Ayer, Esta semana, Anteriores. */
internal fun dayGroup(millis: Long): String {
    val now = System.currentTimeMillis()
    return when {
        DateUtils.isToday(millis) -> "Hoy"
        DateUtils.isToday(millis + DateUtils.DAY_IN_MILLIS) -> "Ayer"
        now - millis < 7 * DateUtils.DAY_IN_MILLIS -> "Esta semana"
        else -> "Anteriores"
    }
}

/** Saludo según la hora, como el de una app de notas. */
private fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) { in 5..11 -> "Buenos días"; in 12..19 -> "Buenas tardes"; else -> "Buenas noches" } + ". ¿Qué hacemos hoy?"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentsTab(app: AppViewModel, query: String, onOpenNew: () -> Unit, onCreate: () -> Unit) {
    val c = AppTheme.colors
    val context = LocalContext.current
    val store = (context.applicationContext as Application).recentStore
    val items by store.items.collectAsState()
    val pre = (context.applicationContext as Application).preloader
    val previews by pre.previews.collectAsState()
    // Precarga en segundo plano lo principal de los documentos de la lista.
    LaunchedEffect(items) { pre.warm(items.take(15)) }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var menuFor by remember { mutableStateOf<RecentDoc?>(null) }

    val searched = items.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    val shown = searched.filter { filter.matches(it) }

    if (items.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            QuickActions(app, onOpenNew)
            Box(Modifier.weight(1f)) { EmptyState(hasAny = false, onOpen = onOpenNew, onCreate = onCreate) }
        }
        return
    }
    LazyColumn(Modifier.fillMaxHeight().readable(), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (query.isBlank()) {
            item(key = "acciones") { QuickActions(app, onOpenNew) }
            if (filter == Filter.ALL) items.firstOrNull()?.let { last ->
                item(key = "continuar") { ContinueCard(last, previews[last.path]) { app.openRecent(last) } }
            }
        }
        item(key = "filtros") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (f in Filter.entries) {
                    val n = searched.count { f.matches(it) }
                    FilterChip(
                        selected = filter == f, onClick = { filter = f }, shape = CircleShape,
                        label = { Text(if (n > 0 && f != Filter.ALL) "${f.label} $n" else f.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            labelColor = c.muted,
                        ),
                        border = if (filter == f) null else FilterChipDefaults.filterChipBorder(enabled = true, selected = false, borderColor = c.line),
                    )
                }
            }
        }
        if (shown.isEmpty()) item(key = "vacio") {
            Box(Modifier.fillMaxWidth().height(300.dp)) { EmptyState(hasAny = true, onOpen = onOpenNew, onCreate = onCreate) }
        }
        // Cada grupo (Hoy, Ayer…) es una tarjeta con sus documentos
        val groups = shown.groupBy { dayGroup(it.lastUsed) }
        for ((g, docs) in groups) {
            item(key = "g-$g") {
                Text(g, Modifier.padding(start = 22.dp, top = 14.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleSmall, color = c.muted)
            }
            for ((i, d) in docs.withIndex()) item(key = d.id) {
                val top = if (i == 0) 20.dp else 0.dp
                val bottom = if (i == docs.lastIndex) 20.dp else 0.dp
                Box(Modifier.padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
                    .background(c.card)) {
                    DocumentRow(d, previews[d.path], last = i == docs.lastIndex, onClick = { app.openRecent(d) }, onLongClick = { menuFor = d })
                    DropdownMenu(menuFor?.id == d.id, { menuFor = null }) {
                        DropdownMenuItem(text = { Text("Abrir") }, onClick = { menuFor = null; app.openRecent(d) })
                        if (d.type != DocType.PDF && d.type != DocType.IMAGE && d.file.exists())
                            DropdownMenuItem(text = { Text("Convertir a PDF") }, leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null, tint = DocType.PDF.tone()) },
                                onClick = { menuFor = null; app.convertToPdf(com.docufusion.app.io.LocalFile(d.file, d.name, d.type, d.sourceUri)) })
                        if (d.type == DocType.PDF && d.file.exists()) {
                            DropdownMenuItem(text = { Text("Comprimir") }, leadingIcon = { Icon(Icons.Filled.Compress, null, tint = com.docufusion.app.ui.tools.ToolColors.Compress) },
                                onClick = { menuFor = null; app.push(Screen.Compress(com.docufusion.app.io.LocalFile(d.file, d.name, d.type, d.sourceUri))) })
                            DropdownMenuItem(text = { Text("Leer el texto") }, leadingIcon = { Icon(Icons.Filled.TextSnippet, null, tint = com.docufusion.app.ui.tools.ToolColors.Ocr) },
                                onClick = { menuFor = null; app.push(Screen.Ocr(com.docufusion.app.io.LocalFile(d.file, d.name, d.type, d.sourceUri))) })
                        }
                        DropdownMenuItem(text = { Text("Quitar de la lista") }, onClick = { menuFor = null; app.removeRecent(d) })
                    }
                }
            }
        }
    }
}

/** Fila de accesos directos con iconos de color: lo que más se hace en la app, a un toque. */
@Composable
private fun QuickActions(app: AppViewModel, onOpen: () -> Unit) {
    val T = com.docufusion.app.ui.tools.ToolColors
    val actions = listOf(
        Triple(Icons.Filled.DocumentScanner, "Escanear", T.Scan) to { app.push(Screen.Scan) },
        Triple(Icons.Filled.FolderOpen, "Abrir", Color(0xFF455A64)) to onOpen,
        Triple(Icons.Filled.NoteAdd, "Nuevo", DocColors.Word) to { app.newDocument() },
        Triple(Icons.Filled.AutoAwesome, "Plantillas", T.Templates) to { app.push(Screen.Templates) },
        Triple(Icons.Filled.TextSnippet, "Leer texto", T.Ocr) to { app.push(Screen.Ocr()) },
        Triple(Icons.Filled.Compress, "Comprimir", T.Compress) to { app.push(Screen.Compress()) },
    )
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((a, onClick) in actions) QuickAction(a.first, a.second, a.third, onClick)
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    val c = AppTheme.colors
    Column(Modifier.width(74.dp).clip(RoundedCornerShape(16.dp)).clickableNoRipple(onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp).background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(color, com.docufusion.app.ui.theme.lerpColor(color, Color.Black, 0.25f))),
            RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = c.ink, maxLines = 1)
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit) = this.then(Modifier.clickable(onClick = onClick))

/** "Continuar": el último documento, en grande, para volver a él de un toque. */
@Composable
private fun ContinueCard(d: RecentDoc, preview: Preview?, onOpen: () -> Unit) {
    val c = AppTheme.colors
    val tone = d.type.tone()
    val thumb by produceState<android.graphics.Bitmap?>(null, preview?.thumb) {
        value = preview?.thumb?.let { f -> withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } }
    }
    Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(22.dp), color = d.type.color().copy(alpha = if (c.isDark) 0.2f else 0.08f),
        border = androidx.compose.foundation.BorderStroke(1.dp, d.type.color().copy(alpha = 0.25f))) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            DocSheet(d.name, d.type, thumb, size = 72)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text("CONTINUAR", style = MaterialTheme.typography.labelSmall, color = tone)
                Text(d.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(docFacts(d, preview), style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1)
            }
            Box(Modifier.size(40.dp).background(d.type.color(), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ChevronRight, "Abrir", tint = Color.White)
            }
        }
    }
}

/** Pantalla vacía: tres hojas apiladas (Word, PDF, PowerPoint) y las dos acciones principales. */
@Composable
private fun EmptyState(hasAny: Boolean, onOpen: () -> Unit, onCreate: () -> Unit) {
    val c = AppTheme.colors
    // Desplazable: en pantallas bajas (o con letra grande) los botones nunca quedan aplastados.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (!hasAny) {
            Box(Modifier.size(150.dp, 120.dp)) {
                DocSheet("Informe", DocType.PPTX, null, Modifier.align(Alignment.CenterStart).rotate(-12f), size = 72)
                DocSheet("Contrato", DocType.PDF, null, Modifier.align(Alignment.CenterEnd).rotate(10f), size = 72)
                DocSheet("Carta", DocType.DOCX, null, Modifier.align(Alignment.Center), size = 84)
            }
            Spacer(Modifier.height(20.dp))
        }
        Text(if (hasAny) "Nada coincide con la búsqueda" else "Tus documentos aparecerán aquí",
            style = MaterialTheme.typography.titleLarge, color = c.ink)
        Text(
            if (hasAny) "Prueba con otro nombre o cambia el filtro."
            else "Abre un documento de texto, un PDF, una presentación o una hoja de cálculo para editarlo, o crea uno nuevo.",
            Modifier.padding(top = 8.dp), color = c.muted, style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (!hasAny) Column(Modifier.padding(top = 20.dp).fillMaxWidth(0.8f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = c.brand, contentColor = c.onBrand)) {
                Text("Abrir documento")
            }
            OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("Crear un documento", color = c.ink) }
            Spacer(Modifier.height(72.dp))   // que el botón + no tape "Crear un documento"
        }
    }
    }
}

/** Una fila tipo "conversación": hoja cuadrada, nombre, última acción, extracto, hora e insignia del tipo a la derecha. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRow(d: RecentDoc, preview: Preview?, last: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = AppTheme.colors
    val tone = d.type.tone()
    Column {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val thumb by produceState<android.graphics.Bitmap?>(null, preview?.thumb) {
                value = preview?.thumb?.let { f -> withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } }
            }
            DocSheet(d.name, d.type, thumb)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
                Text(d.name, style = MaterialTheme.typography.titleMedium, color = c.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    // Etiqueta sólo cuando la app creó o transformó el documento (unido, firmado…)
                    val label = d.note.takeIf { it.isNotBlank() && it != "Abierto" && it != "Editado" }
                    if (label != null) {
                        Text(label, Modifier.background(d.type.color().copy(alpha = if (c.isDark) 0.25f else 0.12f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = tone, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(docFacts(d, preview), style = MaterialTheme.typography.bodyMedium,
                        color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                preview?.snippet?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted.copy(alpha = 0.85f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(chatTime(d.lastUsed), style = MaterialTheme.typography.labelSmall, color = tone)
                Spacer(Modifier.height(8.dp))
                TypeBadge(d.type, size = 26)
            }
        }
        if (!last) HorizontalDivider(Modifier.padding(start = 84.dp), color = c.line)
    }
}

/** Lo útil de un documento en una línea: extensión del contenido y tamaño del archivo. */
private fun docFacts(d: RecentDoc, p: Preview?): String {
    val n = d.pages ?: p?.pages
    fun plural(v: Int, one: String, many: String) = "%,d".format(Locale("es", "ES"), v) + " " + if (v == 1) one else many
    val content = when (d.type) {
        DocType.DOCX -> p?.words?.let { plural(it, "palabra", "palabras") }
        DocType.PDF -> n?.let { plural(it, "página", "páginas") }
        DocType.PPTX -> n?.let { plural(it, "diapositiva", "diapositivas") }
        DocType.XLSX -> n?.let { plural(it, "hoja", "hojas") }
        else -> null
    }
    val size = d.file.takeIf { it.exists() }?.length()?.let { formatSize(it) }
    return listOfNotNull(content, size).joinToString(", ").ifEmpty { "Preparando vista previa…" }
}

private fun PdfTool.icon(): ImageVector = when (this) {
    PdfTool.ORGANIZE -> Icons.Filled.GridView
    PdfTool.FILL_SIGN -> Icons.Filled.Draw
    PdfTool.PAGE_NUMBERS -> Icons.Filled.FormatListNumbered
    PdfTool.WATERMARK -> Icons.Filled.WaterDrop
    PdfTool.SIGNATURE -> Icons.Filled.Approval
    PdfTool.EXTRACT -> Icons.Filled.ContentCut
    PdfTool.SPLIT -> Icons.Filled.CallSplit
    PdfTool.PROTECT -> Icons.Filled.Lock
    PdfTool.UNLOCK -> Icons.Filled.LockOpen
    PdfTool.IMAGES_TO_PDF -> Icons.Filled.PhotoLibrary
    PdfTool.TO_PDF -> Icons.Filled.PictureAsPdf
}

@Composable
private fun ToolsTab(app: AppViewModel) {
    val c = AppTheme.colors
    val T = com.docufusion.app.ui.tools.ToolColors
    val pdf = DocType.PDF.color()
    LazyVerticalGrid(
        GridCells.Adaptive(158.dp), Modifier.fillMaxHeight().readable(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { ScanHero { app.push(Screen.Scan) } }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Leer y convertir") }
        item { ToolTile(Icons.Filled.TextSnippet, T.Ocr, "Leer texto", "Saca el texto de fotos y PDF escaneados") { app.push(Screen.Ocr()) } }
        item { ToolTile(Icons.Filled.SwapHoriz, T.Convert, "Convertir", "PDF a Word, a imágenes, Office a PDF…") { app.push(Screen.Convert) } }
        item { ToolTile(Icons.Filled.Compress, T.Compress, "Comprimir PDF", "Menos peso para enviarlo") { app.push(Screen.Compress()) } }
        item { ToolTile(Icons.Filled.MergeType, DocColors.Word, "Unir documentos", "PDF, Word e imágenes en uno") { app.tab = MainTab.MERGE } }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Crear") }
        item(span = { GridItemSpan(maxLineSpan) }) { TemplatesStrip { app.push(Screen.Templates) } }
        item { ToolTile(Icons.Filled.NoteAdd, DocColors.Word, "Documento en blanco", "Escribe con estilos, listas y tablas") { app.newDocument() } }
        item { ToolTile(PdfTool.IMAGES_TO_PDF.icon(), DocColors.Image, PdfTool.IMAGES_TO_PDF.title, PdfTool.IMAGES_TO_PDF.subtitle) { app.push(Screen.Tool(PdfTool.IMAGES_TO_PDF)) } }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Editar PDF") }
        val edit = PdfTool.entries.filter { it != PdfTool.IMAGES_TO_PDF && it != PdfTool.TO_PDF }
        items(edit.size) { i -> val t = edit[i]; ToolTile(t.icon(), pdf, t.title, t.subtitle) { app.push(Screen.Tool(t)) } }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Todo se hace en tu teléfono: tus documentos no se suben a internet.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge, color = AppTheme.colors.ink)
}

/** Portada de la pestaña: escanear, en grande y con degradado. */
@Composable
private fun ScanHero(onClick: () -> Unit) {
    val base = com.docufusion.app.ui.tools.ToolColors.Scan
    val deep = com.docufusion.app.ui.theme.lerpColor(base, Color(0xFF02221C), 0.45f)
    Surface(onClick = onClick, shape = RoundedCornerShape(24.dp), color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(base, deep))).padding(20.dp)) {
            // Hojas decorativas
            Box(Modifier.align(Alignment.CenterEnd).size(96.dp, 110.dp)) {
                Box(Modifier.size(64.dp, 86.dp).align(Alignment.CenterEnd).rotate(12f).background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp)))
                Box(Modifier.size(64.dp, 86.dp).align(Alignment.CenterStart).rotate(-6f).background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.DocumentScanner, null, tint = base, modifier = Modifier.size(34.dp))
                }
            }
            Column(Modifier.fillMaxWidth(0.62f)) {
                Text("Escanear documento", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("Fotografía hojas y crea un PDF nítido, enderezado y con texto que se puede buscar.",
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.9f))
                Row(Modifier.padding(top = 14.dp).background(Color.White, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CameraAlt, null, tint = base, modifier = Modifier.size(18.dp))
                    Text("  Empezar", style = MaterialTheme.typography.labelLarge, color = base)
                }
            }
        }
    }
}

/** Tira con tres plantillas en miniatura que lleva a la galería completa. */
@Composable
private fun TemplatesStrip(onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, color = c.card, shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (id in listOf("cv", "factura", "informe")) com.docufusion.app.ui.tools.TemplatePreview(
                    com.docufusion.core.convert.Templates.byId(id), Modifier.width(38.dp))
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("Plantillas", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text("Currículum, factura, informe, presentación…", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = c.muted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolTile(icon: ImageVector, color: Color, title: String, subtitle: String, onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, color = c.card, shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp).height(118.dp)) {
            Box(Modifier.size(44.dp).background(color.copy(alpha = if (c.isDark) 0.28f else 0.12f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (c.isDark) com.docufusion.app.ui.theme.lerpColor(color, Color.White, 0.35f) else color)
            }
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 2)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
