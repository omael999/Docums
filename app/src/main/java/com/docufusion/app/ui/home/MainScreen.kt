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
                    if (app.tab == MainTab.DOCS) Text("Docums", Modifier.weight(1f), style = WordmarkStyle, color = c.brand)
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
                    MainTab.MERGE -> Text("Junta varios PDF o varios documentos de texto en uno, sin perder el formato.",
                        Modifier.padding(end = 12.dp, top = 2.dp, bottom = 8.dp), color = c.muted, style = MaterialTheme.typography.bodyMedium)
                    MainTab.TOOLS -> Text("Modifica PDF y crea documentos nuevos.",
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
                    icon = { Icon(Icons.Filled.Build, null) }, label = { NavLabel("Funciones") },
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
                    DropdownMenuItem(text = { Text("Abrir documento") }, leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                        onClick = { fabMenu = false; openDoc.launch(OPENABLE_MIMES) })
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

    Column(Modifier.fillMaxSize()) {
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
        if (shown.isEmpty()) {
            EmptyState(hasAny = items.isNotEmpty(), onOpen = onOpenNew, onCreate = onCreate)
        } else LazyColumn(Modifier.fillMaxHeight().readable(), contentPadding = PaddingValues(bottom = 96.dp)) {
            var lastGroup: String? = null
            for (d in shown) {
                val g = dayGroup(d.lastUsed)
                if (g != lastGroup) {
                    lastGroup = g
                    item(key = "g-$g") {
                        Text(g, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.titleSmall, color = c.muted)
                    }
                }
                item(key = d.id) {
                    Box {
                        DocumentRow(d, previews[d.path], onClick = { app.openRecent(d) }, onLongClick = { menuFor = d })
                        DropdownMenu(menuFor?.id == d.id, { menuFor = null }) {
                            DropdownMenuItem(text = { Text("Abrir") }, onClick = { menuFor = null; app.openRecent(d) })
                            if (d.type != DocType.PDF && d.type != DocType.IMAGE && d.file.exists())
                                DropdownMenuItem(text = { Text("Convertir a PDF") }, leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null, tint = DocType.PDF.tone()) },
                                    onClick = { menuFor = null; app.convertToPdf(com.docufusion.app.io.LocalFile(d.file, d.name, d.type, d.sourceUri)) })
                            DropdownMenuItem(text = { Text("Quitar de la lista") }, onClick = { menuFor = null; app.removeRecent(d) })
                        }
                    }
                }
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
private fun DocumentRow(d: RecentDoc, preview: Preview?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = AppTheme.colors
    val tone = d.type.tone()
    Column(Modifier.background(d.type.color().copy(alpha = c.rowTint))) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 20.dp, vertical = 12.dp),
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
        HorizontalDivider(Modifier.padding(start = 90.dp), color = c.line)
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
    LazyVerticalGrid(
        GridCells.Adaptive(170.dp), Modifier.fillMaxHeight().readable(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            ToolTile(Icons.Filled.NoteAdd, DocType.DOCX, "Nuevo documento de texto",
                "Escribe con estilos, listas, tablas e imágenes", wide = true) { app.newDocument() }
        }
        item(span = { GridItemSpan(2) }) {
            Text("PDF", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge, color = c.ink)
        }
        gridItems(PdfTool.entries) { t ->
            ToolTile(t.icon(), if (t == PdfTool.IMAGES_TO_PDF) DocType.IMAGE else DocType.PDF, t.title, t.subtitle) {
                app.push(Screen.Tool(t))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolTile(icon: ImageVector, type: DocType, title: String, subtitle: String, wide: Boolean = false, onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, color = c.card, shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line), modifier = Modifier.fillMaxWidth()) {
        val content: @Composable () -> Unit = {
            Box(Modifier.size(44.dp).background(type.color().copy(alpha = if (c.isDark) 0.28f else 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = type.tone())
            }
        }
        if (wide) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            content()
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = c.muted)
        } else Column(Modifier.padding(14.dp).height(118.dp)) {
            content()
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 2)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
