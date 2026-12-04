package com.docufusion.app.ui.home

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
import com.docufusion.app.ui.common.DocAvatar
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.common.chatTime
import com.docufusion.app.ui.merge.MergeContent
import com.docufusion.app.ui.theme.DocColors
import com.docufusion.app.ui.theme.color

val OPENABLE_MIMES = arrayOf(
    Mime.PDF, Mime.DOCX,
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/msword", "image/*",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(app: AppViewModel) {
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var fabMenu by remember { mutableStateOf(false) }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.openUri(uri)
    }

    Scaffold(
        topBar = {
            if (searching && app.tab == MainTab.DOCS) {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                    title = {
                        TextField(
                            query, { query = it }, placeholder = { Text("Buscar documentos…") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            ),
                            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Borrar") } },
                        )
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            when (app.tab) { MainTab.DOCS -> "DocuFusion"; MainTab.MERGE -> "Unir documentos"; MainTab.TOOLS -> "Herramientas" },
                            fontWeight = FontWeight.Bold,
                            color = if (app.tab == MainTab.DOCS) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    actions = {
                        if (app.tab == MainTab.DOCS) {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Buscar") }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más opciones") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text("Documento de Word nuevo") }, onClick = { menu = false; app.newDocument() })
                                    DropdownMenuItem(text = { Text("Vaciar la lista") }, onClick = { menu = false; app.clearRecents() })
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = app.tab == MainTab.DOCS, onClick = { app.tab = MainTab.DOCS },
                    icon = { Icon(Icons.Filled.Forum, null) }, label = { Text("Documentos") },
                )
                NavigationBarItem(
                    selected = app.tab == MainTab.MERGE, onClick = { app.tab = MainTab.MERGE },
                    icon = {
                        BadgedBox(badge = { if (app.pendingMerge.isNotEmpty()) Badge { Text("${app.pendingMerge.size}") } }) {
                            Icon(Icons.Filled.MergeType, null)
                        }
                    },
                    label = { Text("Unir") },
                )
                NavigationBarItem(
                    selected = app.tab == MainTab.TOOLS, onClick = { app.tab = MainTab.TOOLS },
                    icon = { Icon(Icons.Filled.Build, null) }, label = { Text("Herramientas") },
                )
            }
        },
        floatingActionButton = {
            if (app.tab == MainTab.DOCS) Box {
                FloatingActionButton(onClick = { fabMenu = true }, containerColor = MaterialTheme.colorScheme.secondary, contentColor = Color.White) {
                    Icon(Icons.Filled.Add, "Nuevo")
                }
                DropdownMenu(fabMenu, { fabMenu = false }) {
                    DropdownMenuItem(text = { Text("Abrir documento") }, leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                        onClick = { fabMenu = false; openDoc.launch(OPENABLE_MIMES) })
                    DropdownMenuItem(text = { Text("Nuevo documento de Word") }, leadingIcon = { Icon(Icons.Filled.NoteAdd, null, tint = DocColors.Word) },
                        onClick = { fabMenu = false; app.newDocument() })
                    DropdownMenuItem(text = { Text("Unir documentos") }, leadingIcon = { Icon(Icons.Filled.MergeType, null) },
                        onClick = { fabMenu = false; app.tab = MainTab.MERGE })
                    DropdownMenuItem(text = { Text("Imágenes a PDF") }, leadingIcon = { Icon(Icons.Filled.PhotoLibrary, null, tint = DocColors.Pdf) },
                        onClick = { fabMenu = false; app.push(Screen.Tool(PdfTool.IMAGES_TO_PDF)) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (app.tab) {
                MainTab.DOCS -> DocumentsTab(app, query, onOpenNew = { openDoc.launch(OPENABLE_MIMES) })
                MainTab.MERGE -> MergeContent(app)
                MainTab.TOOLS -> ToolsTab(app)
            }
        }
    }
}

private enum class Filter(val label: String) { ALL("Todos"), WORD("Word"), PDF("PDF"), OTHER("Otros") }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentsTab(app: AppViewModel, query: String, onOpenNew: () -> Unit) {
    val context = LocalContext.current
    val store = (context.applicationContext as Application).recentStore
    val items by store.items.collectAsState()
    val pre = (context.applicationContext as Application).preloader
    val previews by pre.previews.collectAsState()
    // Precarga en segundo plano lo principal de los documentos de la lista.
    LaunchedEffect(items) { pre.warm(items.take(15)) }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var menuFor by remember { mutableStateOf<RecentDoc?>(null) }

    val shown = items.filter { d ->
        (query.isBlank() || d.name.contains(query, ignoreCase = true)) && when (filter) {
            Filter.ALL -> true
            Filter.WORD -> d.type == DocType.DOCX
            Filter.PDF -> d.type == DocType.PDF
            Filter.OTHER -> d.type != DocType.DOCX && d.type != DocType.PDF
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (f in Filter.entries) {
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }, shape = CircleShape)
            }
        }
        if (shown.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text(if (items.isEmpty()) "Aún no hay documentos" else "No hay resultados",
                    style = MaterialTheme.typography.titleMedium)
                Text("Toca + para abrir un PDF o un Word, crear uno nuevo o unir varios.",
                    Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (items.isEmpty()) androidx.compose.material3.TextButton(onClick = onOpenNew) { Text("Abrir documento") }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
            items(shown, key = { it.id }) { d ->
                Box {
                    DocumentRow(d, previews[d.path], onClick = { app.openRecent(d) }, onLongClick = { menuFor = d })
                    DropdownMenu(menuFor?.id == d.id, { menuFor = null }) {
                        DropdownMenuItem(text = { Text("Abrir") }, onClick = { menuFor = null; app.openRecent(d) })
                        DropdownMenuItem(text = { Text("Quitar de la lista") }, onClick = { menuFor = null; app.removeRecent(d) })
                    }
                }
            }
        }
    }
}

/** Una fila tipo "conversación": avatar, nombre, última acción, hora e icono del tipo a la derecha. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRow(d: RecentDoc, preview: Preview?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = d.type.color()
    Column(Modifier.background(c.copy(alpha = 0.06f))) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val thumb by produceState<android.graphics.Bitmap?>(null, preview?.thumb) {
                value = preview?.thumb?.let { f -> withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } }
            }
            if (thumb != null) {
                Image(thumb!!.asImageBitmap(), null, Modifier.size(52.dp).clip(CircleShape).background(Color.White),
                    contentScale = ContentScale.Crop)
            } else DocAvatar(d.name, d.type)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                Text(d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DoneAll, null, Modifier.size(16.dp), tint = c)
                    val pages = d.pages ?: preview?.pages
                    Text(
                        listOfNotNull(d.note, pages?.let { "$it ${if (d.type == DocType.PPTX) "diap." else if (d.type == DocType.XLSX) "hojas" else "pág."}" },
                            preview?.snippet).joinToString(" · "),
                        Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(chatTime(d.lastUsed), style = MaterialTheme.typography.labelSmall, color = c)
                Spacer(Modifier.height(6.dp))
                TypeBadge(d.type, size = 26)
            }
        }
        HorizontalDivider(Modifier.padding(start = 82.dp), color = c.copy(alpha = 0.15f))
    }
}

@Composable
private fun ToolsTab(app: AppViewModel) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("PDF", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                color = DocColors.Pdf, fontWeight = FontWeight.Bold)
        }
        items(PdfTool.entries) { t ->
            Row(
                Modifier.fillMaxWidth().background(DocColors.Pdf.copy(alpha = 0.04f))
                    .combinedClickableCompat { app.push(Screen.Tool(t)) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TypeBadge(if (t == PdfTool.IMAGES_TO_PDF) DocType.IMAGE else DocType.PDF, size = 44)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium)
                    Text(t.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(start = 74.dp))
        }
        item {
            Text("Word", Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                color = DocColors.Word, fontWeight = FontWeight.Bold)
        }
        item {
            Row(
                Modifier.fillMaxWidth().background(DocColors.Word.copy(alpha = 0.04f))
                    .combinedClickableCompat { app.newDocument() }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TypeBadge(DocType.DOCX, size = 44)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("Documento nuevo", style = MaterialTheme.typography.titleMedium)
                    Text("Editor con estilos, listas, tablas e imágenes", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Filled.ChevronRight, null)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)
