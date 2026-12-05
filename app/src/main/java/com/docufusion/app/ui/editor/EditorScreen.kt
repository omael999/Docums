@file:Suppress("DEPRECATION")
package com.docufusion.app.ui.editor

import androidx.compose.foundation.layout.fillMaxHeight
import com.docufusion.app.ui.common.readable
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.AppColors
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.app.ui.theme.forDocument
import com.docufusion.app.ui.theme.highlightFor
import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.FormatIndentDecrease
import androidx.compose.material.icons.filled.FormatIndentIncrease
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignJustify
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatClear
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Superscript
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.Mime
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.theme.DocColors
import com.docufusion.core.docx.Alignment as DocAlign
import com.docufusion.core.docx.Block
import com.docufusion.core.docx.RunFormat
import kotlinx.coroutines.launch
import org.w3c.dom.Element

private val TEXT_COLORS = listOf(null, "000000", "C00000", "FF0000", "FFC000", "00B050", "0070C0", "002060", "7030A0", "7F7F7F")
private val HIGHLIGHT_COLORS = listOf(null to "Ninguno", "yellow" to "Amarillo", "green" to "Verde", "cyan" to "Cian",
    "magenta" to "Magenta", "red" to "Rojo", "lightGray" to "Gris")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(app: AppViewModel, screen: Screen.Editor) {
    com.docufusion.app.ui.common.WhiteStatusBarIcons()
    val vm: EditorViewModel = viewModel(key = "editor:" + (screen.file?.absolutePath ?: "blank:${screen.hashCode()}"))
    LaunchedEffect(screen) { vm.load(screen.file, screen.name, screen.uri) }
    val context = LocalContext.current
    val store = (context.applicationContext as Application).fileStore
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var menu by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }

    fun recordSaved(f: java.io.File) = app.record(f, vm.title, DocType.DOCX, "Editado", vm.sourceUri)

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Mime.DOCX)) { uri ->
        if (uri != null) vm.saveAs(uri) { f ->
            vm.title = store.displayName(uri)
            recordSaved(f)
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.insertImage(uri)
    }

    LaunchedEffect(vm.message) { vm.message?.let { snackbar.showSnackbar(it); vm.message = null } }
    LaunchedEffect(vm.scrollToBlock) { vm.scrollToBlock?.let { listState.animateScrollToItem(it); vm.scrollToBlock = null } }

    BackHandler {
        if (vm.dirty) confirmExit = true else app.back()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DocType.DOCX.bar(), titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = { if (vm.dirty) confirmExit = true else app.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver")
                    }
                },
                title = {
                    com.docufusion.app.ui.common.RenamableTitle(vm.title, if (vm.dirty) "Cambios sin guardar" else "Guardado") { newBase ->
                        val base = if (vm.title.contains('.')) vm.title else vm.title + ".docx"
                        app.rename(screen.file, base, vm.sourceUri, newBase) { n, u -> vm.renamed(n, u) }
                    }
                },
                actions = {
                    val d = vm.doc
                    @Suppress("UNUSED_VARIABLE") val v = vm.version
                    IconButton(onClick = vm::undo, enabled = d?.canUndo == true) { Icon(Icons.Filled.Undo, "Deshacer") }
                    IconButton(onClick = vm::redo, enabled = d?.canRedo == true) { Icon(Icons.Filled.Redo, "Rehacer") }
                    IconButton(onClick = {
                        if (vm.sourceUri == null) saveAs.launch(vm.title.let { if (it.endsWith(".docx", true)) it else "$it.docx" })
                        else vm.save { recordSaved(it) }
                    }) { Icon(Icons.Filled.Save, "Guardar") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Guardar como…") }, onClick = {
                                menu = false; saveAs.launch(vm.title.let { if (it.endsWith(".docx", true)) it else "$it.docx" })
                            })
                            DropdownMenuItem(text = { Text("Compartir") }, onClick = {
                                menu = false
                                scope.launch { vm.saveToFile()?.let { context.startActivity(store.shareIntent(listOf(it), Mime.DOCX)) } }
                            })
                            DropdownMenuItem(text = { Text("Buscar y reemplazar") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                                onClick = { menu = false; showFind = true })
                            DropdownMenuItem(text = { Text("Acercar") }, onClick = { vm.zoom = (vm.zoom + 0.15f).coerceAtMost(2f) })
                            DropdownMenuItem(text = { Text("Alejar") }, onClick = { vm.zoom = (vm.zoom - 0.15f).coerceAtLeast(0.6f) })
                            DropdownMenuItem(text = { Text("Contar palabras") }, onClick = {
                                menu = false; vm.message = "${vm.wordCount()} palabras"
                            })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { FormatToolbar(vm, onPickImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, onFind = { showFind = true }) },
    ) { padding ->
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(padding).fillMaxSize().background(AppTheme.colors.workspace)) {
            // La "hoja" de papel: los márgenes laterales son proporcionales a los del documento
            val ps = vm.pageSetup
            // En tablets o en horizontal, la hoja no se estira más de lo cómodo
            val paperW = minOf(maxWidth, 820.dp) - 20.dp
            val padL = ps?.let { (paperW * (it.left.toFloat() / it.widthTwips)).coerceIn(10.dp, 64.dp) } ?: 18.dp
            val padR = ps?.let { (paperW * (it.right.toFloat() / it.widthTwips)).coerceIn(10.dp, 64.dp) } ?: 18.dp
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxHeight().readable(820.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            ) {
                items(vm.blocks, key = { it.key }) { b ->
                    Surface(color = AppTheme.colors.docPaper, shadowElevation = 0.dp, modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(start = padL, end = padR)) { BlockView(vm, b) }
                    }
                }
                item { Box(Modifier.fillMaxWidth().background(AppTheme.colors.docPaper).padding(40.dp).clickable { vm.insertParagraph() }) }
            }
        }
        BusyOverlay(vm.busy)
        ErrorDialog(vm.error) { vm.error = null; if (vm.doc == null) app.back() }
        // Imagen o WordArt tocado: tamaño, ajuste y posición
        vm.selectedDrawing?.let { (p, i) ->
            val dr = remember(vm.version, p, i) { vm.drawingsIn(p).getOrNull(i) }
            var editArt by remember(p, i) { mutableStateOf(false) }
            if (dr == null) LaunchedEffect(Unit) { vm.selectedDrawing = null }
            else if (editArt && dr.wordArt != null) {
                val art = dr.wordArt!!
                com.docufusion.app.ui.common.WordArtDialog(art.text, art.style ?: com.docufusion.core.office.WordArtStyle.AZUL, art.sizePt,
                    editing = true, onDismiss = { editArt = false }) { t, st, sz -> editArt = false; vm.setWordArt(p, i, t, st, sz) }
            } else DrawingLayoutDialog(
                dr.layout, dr.isWordArt, vm.textWidthEmu,
                onDismiss = { vm.selectedDrawing = null },
                onApply = { vm.setDrawingLayout(p, i, it); vm.selectedDrawing = null },
                onDelete = { vm.selectedDrawing = null; vm.deleteDrawing(p, i) },
                onEditWordArt = if (dr.isWordArt) ({ editArt = true }) else null,
            )
        }
    }

    if (showFind) FindReplaceDialog(vm) { showFind = false }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("¿Guardar los cambios?") },
        text = { Text("Has modificado \"${vm.title}\".") },
        confirmButton = {
            Button(onClick = {
                confirmExit = false
                if (vm.sourceUri == null) saveAs.launch(vm.title) else vm.save { recordSaved(it); app.back() }
            }) { Text("Guardar") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { confirmExit = false; app.back() }) { Text("Descartar") }
                TextButton(onClick = { confirmExit = false }) { Text("Cancelar") }
            }
        },
    )
}

@Composable
private fun BlockView(vm: EditorViewModel, b: Block) {
    when (b) {
        is Block.Para -> ParagraphEditor(vm, b.el)
        is Block.Table -> TableView(vm, b)
        is Block.Other -> Text(b.label, Modifier.padding(8.dp).background(AppTheme.colors.line, RoundedCornerShape(6.dp)).padding(8.dp),
            color = AppTheme.colors.muted)
    }
}

@Composable
private fun TableView(vm: EditorViewModel, t: Block.Table) {
    val line = AppTheme.colors.muted.copy(alpha = 0.55f)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.dp, line)) {
        for (row in t.rows) {
            Row(Modifier.fillMaxWidth()) {
                for (cell in row) {
                    val span = cell.firstOrNull()?.let { gridSpanOf(it) } ?: 1
                    Column(Modifier.weight(span.toFloat()).border(0.5.dp, line).padding(4.dp)) {
                        if (cell.isEmpty()) Text(" ")
                        for (p in cell) ParagraphEditor(vm, p, compact = true)
                    }
                }
            }
        }
        TextButton(onClick = { vm.addRow(t.el) }) { Icon(Icons.Filled.Add, null); Text(" Fila") }
    }
}

private fun gridSpanOf(p: Element): Int {
    val tc = p.parentNode as? Element ?: return 1
    val tcPr = tc.getElementsByTagNameNS(com.docufusion.core.docx.Ns.W, "gridSpan")
    if (tcPr.length == 0) return 1
    val e = tcPr.item(0) as Element
    return e.getAttributeNS(com.docufusion.core.docx.Ns.W, "val").toIntOrNull()?.coerceIn(1, 30) ?: 1
}

// ---------------------------------------------------------------------- barra de formato

private enum class RibbonTab(val label: String) { HOME("Inicio"), INSERT("Insertar"), LAYOUT("Diseño"), REVIEW("Revisar") }

/** Cinta de opciones de Word, con pestañas como en Office. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatToolbar(vm: EditorViewModel, onPickImage: () -> Unit, onFind: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    @Suppress("UNUSED_VARIABLE") val s = vm.selection
    val ac = AppTheme.colors
    var tab by remember { mutableStateOf(RibbonTab.HOME) }
    var tableDialog by remember { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    var marginsDialog by remember { mutableStateOf(false) }
    var wordArtDialog by remember { mutableStateOf(false) }
    if (wordArtDialog) com.docufusion.app.ui.common.WordArtDialog(onDismiss = { wordArtDialog = false }) { t, st, sz ->
        wordArtDialog = false; vm.insertWordArt(t, st, sz)
    }

    Surface(shadowElevation = 8.dp, color = ac.card, modifier = Modifier.imePadding()) {
        Column {
            HorizontalDivider(color = ac.line)
            when (tab) {
                RibbonTab.HOME -> HomeRibbon(vm)
                RibbonTab.INSERT -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                    RibbonAction(Icons.Filled.Notes, "Párrafo") { vm.insertParagraph() }
                    RibbonAction(Icons.Filled.TableChart, "Tabla") { tableDialog = true }
                    RibbonAction(Icons.Filled.Image, "Imagen") { onPickImage() }
                    RibbonAction(Icons.Filled.TextFields, "ArteLetra") { wordArtDialog = true }
                    RibbonAction(Icons.Filled.Link, "Enlace") { linkDialog = true }
                    RibbonAction(Icons.Filled.Today, "Fecha") { vm.insertDate() }
                    RibbonAction(Icons.Filled.LastPage, "Salto de página") { vm.insertPageBreak() }
                }
                RibbonTab.LAYOUT -> LayoutRibbon(vm) { marginsDialog = true }
                RibbonTab.REVIEW -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                    RibbonAction(Icons.Filled.Search, "Buscar y reemplazar") { onFind() }
                    RibbonAction(Icons.Filled.Spellcheck, "Contar palabras") { vm.message = "${vm.wordCount()} palabras" }
                    RibbonAction(Icons.Filled.Undo, "Deshacer") { vm.undo() }
                    RibbonAction(Icons.Filled.Redo, "Rehacer") { vm.redo() }
                }
            }
            // Pestañas de la cinta
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (t in RibbonTab.entries) {
                    val sel = tab == t
                    Text(t.label,
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable { tab = t }
                            .background(if (sel) DocType.DOCX.tone().copy(alpha = 0.14f) else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        color = if (sel) DocType.DOCX.tone() else ac.muted,
                        style = MaterialTheme.typography.labelLarge, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
    if (tableDialog) TableDialog(onDismiss = { tableDialog = false }) { r, c -> tableDialog = false; vm.insertTable(r, c) }
    if (linkDialog) LinkDialog(onDismiss = { linkDialog = false }) { url -> linkDialog = false; vm.insertLink(url) }
    if (marginsDialog) vm.pageSetup?.let { ps -> MarginsDialog(ps, onDismiss = { marginsDialog = false },
        onPreset = { marginsDialog = false; vm.setMargins(it) },
        onCustom = { t, b, l, r -> marginsDialog = false; vm.setMarginsCm(t, b, l, r) }) }
}

@Composable
private fun RibbonAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val ac = AppTheme.colors
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = DocType.DOCX.tone())
        Text(label, style = MaterialTheme.typography.labelSmall, color = ac.ink, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Botón que muestra un dato de la hoja (valor actual) y abre sus opciones. */
@Composable
private fun ValueChip(label: String, value: String, onClick: () -> Unit) {
    val ac = AppTheme.colors
    Column(
        Modifier.padding(horizontal = 3.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .border(1.dp, ac.line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = ac.muted)
        Text(value, style = MaterialTheme.typography.labelLarge, color = ac.ink, fontWeight = FontWeight.SemiBold)
    }
}

private fun cmText(twips: Int): String = String.format(java.util.Locale("es", "ES"), "%.1f cm", twips / 566.93f).replace(",0 cm", " cm")

@Composable
private fun LayoutRibbon(vm: EditorViewModel, onMargins: () -> Unit) {
    val ps = vm.pageSetup ?: return
    val p = vm.active?.takeIf { it.parentNode != null }
    val look = remember(vm.version, p) { p?.let { vm.doc?.paragraphLook(it) } }
    var sizeMenu by remember { mutableStateOf(false) }
    var orientMenu by remember { mutableStateOf(false) }
    var lineMenu by remember { mutableStateOf(false) }
    var spaceMenu by remember { mutableStateOf(false) }
    val nf = { f: Float -> String.format(java.util.Locale("es", "ES"), "%.2f", f).trimEnd('0').trimEnd(',') }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            ValueChip("Tamaño", ps.sizeName.substringBefore(" (")) { sizeMenu = true }
            DropdownMenu(sizeMenu, { sizeMenu = false }) {
                for (sz in com.docufusion.core.docx.DocxDocument.PageSize.entries) DropdownMenuItem(text = { Text(sz.label) }, onClick = { sizeMenu = false; vm.setPageSize(sz) })
            }
        }
        Box {
            ValueChip("Orientación", if (ps.landscape) "Horizontal" else "Vertical") { orientMenu = true }
            DropdownMenu(orientMenu, { orientMenu = false }) {
                DropdownMenuItem(text = { Text("Vertical") }, onClick = { orientMenu = false; vm.setOrientation(false) })
                DropdownMenuItem(text = { Text("Horizontal") }, onClick = { orientMenu = false; vm.setOrientation(true) })
            }
        }
        ValueChip("Márgenes", if (setOf(ps.top, ps.bottom, ps.left, ps.right).size == 1) cmText(ps.top)
            else "${cmText(ps.top)} / ${cmText(ps.left)}") { onMargins() }
        Box {
            ValueChip("Interlineado", look?.lineSpacing?.let { nf(it) } ?: look?.lineExactPt?.let { "${it.toInt()} pt exacto" } ?: "–") {
                if (p == null) vm.message = "Toca un párrafo primero" else lineMenu = true
            }
            DropdownMenu(lineMenu, { lineMenu = false }) {
                for (m in listOf(1f, 1.15f, 1.5f, 2f, 2.5f, 3f)) DropdownMenuItem(text = { Text(nf(m)) }, onClick = { lineMenu = false; vm.lineSpacing(m) })
            }
        }
        Box {
            ValueChip("Espaciado", look?.let { "${it.spaceBeforeTwips / 20} / ${it.spaceAfterTwips / 20} pt" } ?: "–") {
                if (p == null) vm.message = "Toca un párrafo primero" else spaceMenu = true
            }
            DropdownMenu(spaceMenu, { spaceMenu = false }) {
                Text("Antes del párrafo", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                for (pt in listOf(0, 6, 12, 18, 24)) DropdownMenuItem(text = { Text("$pt pt") }, onClick = { spaceMenu = false; vm.spaceBefore(pt) })
                HorizontalDivider()
                Text("Después del párrafo", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                for (pt in listOf(0, 6, 8, 12, 18, 24)) DropdownMenuItem(text = { Text("$pt pt") }, onClick = { spaceMenu = false; vm.spaceAfter(pt) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeRibbon(vm: EditorViewModel) {
    var styleMenu by remember { mutableStateOf(false) }
    var colorMenu by remember { mutableStateOf(false) }
    var highlightMenu by remember { mutableStateOf(false) }
    var blockMenu by remember { mutableStateOf(false) }
    val p = vm.active
    val d = vm.doc
    val look = remember(vm.version, p) { p?.takeIf { it.parentNode != null }?.let { d?.paragraphLook(it) } }
    val runLook = vm.currentLook()
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Estilo de párrafo
                Box {
                    TextButton(onClick = { styleMenu = true }) {
                        Text(look?.styleName ?: "Estilo", maxLines = 1, fontWeight = FontWeight.SemiBold, color = DocType.DOCX.tone())
                    }
                    DropdownMenu(styleMenu, { styleMenu = false }) {
                        DropdownMenuItem(text = { Text("Normal") }, onClick = { styleMenu = false; vm.heading(0) })
                        for (lvl in 1..3) DropdownMenuItem(
                            text = { Text("Título $lvl", fontWeight = FontWeight.Bold) },
                            onClick = { styleMenu = false; vm.heading(lvl) },
                        )
                        HorizontalDivider()
                        d?.styles?.paragraphStyles()?.take(40)?.forEach { st ->
                            DropdownMenuItem(text = { Text(st.name) }, onClick = { styleMenu = false; vm.style(st.id) })
                        }
                    }
                }
                Tool(Icons.Filled.FormatBold, "Negrita", runLook?.bold == true) { vm.toggleBold() }
                Tool(Icons.Filled.FormatItalic, "Cursiva", runLook?.italic == true) { vm.toggleItalic() }
                Tool(Icons.Filled.FormatUnderlined, "Subrayado", runLook?.underline == true) { vm.toggleUnderline() }
                Tool(Icons.Filled.FormatStrikethrough, "Tachado", runLook?.strike == true) { vm.toggleStrike() }
                TextButton(onClick = { vm.changeSize(-1f) }) { Text("A−") }
                Text(runLook?.sizePt?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() } ?: "–",
                    Modifier.padding(horizontal = 2.dp), style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { vm.changeSize(1f) }) { Text("A+", fontWeight = FontWeight.Bold) }
                Box {
                    Tool(Icons.Filled.FormatColorText, "Color de texto") { colorMenu = true }
                    DropdownMenu(colorMenu, { colorMenu = false }) {
                        FlowRow(Modifier.padding(8.dp).size(width = 220.dp, height = 96.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (c in TEXT_COLORS) {
                                Box(
                                    Modifier.size(36.dp).background(c?.let { Color(0xFF000000 or it.toLong(16)) } ?: Color.White, CircleShape)
                                        .border(1.dp, Color.Gray, CircleShape)
                                        .clickable { colorMenu = false; vm.format(RunFormat.Color(c)) },
                                    contentAlignment = Alignment.Center,
                                ) { if (c == null) Text("A", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
                Box {
                    Tool(Icons.Filled.FormatColorFill, "Resaltado") { highlightMenu = true }
                    DropdownMenu(highlightMenu, { highlightMenu = false }) {
                        for ((k, name) in HIGHLIGHT_COLORS) DropdownMenuItem(text = { Text(name) }, onClick = {
                            highlightMenu = false; vm.format(RunFormat.Highlight(k))
                        })
                    }
                }
                Tool(Icons.Filled.Superscript, "Superíndice", runLook?.superscript == true) {
                    vm.format(RunFormat.VerticalAlign(if (runLook?.superscript == true) null else "superscript"))
                }
                Tool(Icons.Filled.FormatClear, "Quitar formato") { vm.format(RunFormat.Clear) }
                Tool(Icons.Filled.FormatAlignLeft, "Izquierda", look?.alignment == DocAlign.LEFT) { vm.align(DocAlign.LEFT) }
                Tool(Icons.Filled.FormatAlignCenter, "Centrar", look?.alignment == DocAlign.CENTER) { vm.align(DocAlign.CENTER) }
                Tool(Icons.Filled.FormatAlignRight, "Derecha", look?.alignment == DocAlign.RIGHT) { vm.align(DocAlign.RIGHT) }
                Tool(Icons.Filled.FormatAlignJustify, "Justificar", look?.alignment == DocAlign.JUSTIFY) { vm.align(DocAlign.JUSTIFY) }
                Tool(Icons.Filled.FormatListBulleted, "Viñetas") { vm.bullets() }
                Tool(Icons.Filled.FormatListNumbered, "Numeración") { vm.numbering() }
                Tool(Icons.Filled.FormatIndentDecrease, "Reducir sangría") { vm.indent(false) }
                Tool(Icons.Filled.FormatIndentIncrease, "Aumentar sangría") { vm.indent(true) }
                Box {
                    Tool(Icons.Filled.ViewAgenda, "Bloque") { blockMenu = true }
                    DropdownMenu(blockMenu, { blockMenu = false }) {
                        val block = p?.let { d?.topLevelBlockOf(it) }
                        DropdownMenuItem(text = { Text("Subir") }, enabled = block != null, onClick = { blockMenu = false; block?.let { vm.moveBlock(it, true) } })
                        DropdownMenuItem(text = { Text("Bajar") }, enabled = block != null, onClick = { blockMenu = false; block?.let { vm.moveBlock(it, false) } })
                        DropdownMenuItem(text = { Text("Duplicar") }, enabled = block != null, onClick = { blockMenu = false; block?.let { vm.duplicateBlock(it) } })
                        DropdownMenuItem(text = { Text("Unir con el anterior") }, enabled = p != null, onClick = { blockMenu = false; p?.let { vm.mergeWithPrevious(it) } })
                        DropdownMenuItem(text = { Text("Eliminar") }, enabled = block != null, onClick = { blockMenu = false; block?.let { vm.deleteBlock(it) } })
                    }
                }
            }
}

@Composable
private fun LinkDialog(onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Insertar enlace") },
        text = {
            Column {
                Text("Selecciona antes el texto que quieres convertir en enlace.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(url, { url = it }, label = { Text("Dirección web") }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { Button(onClick = { onOk(url.trim()) }, enabled = url.isNotBlank()) { Text("Insertar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun MarginsDialog(
    ps: com.docufusion.core.docx.DocxDocument.PageSetup,
    onDismiss: () -> Unit,
    onPreset: (com.docufusion.core.docx.DocxDocument.MarginPreset) -> Unit,
    onCustom: (Float, Float, Float, Float) -> Unit,
) {
    fun f(t: Int) = String.format(java.util.Locale("es", "ES"), "%.2f", t / 566.93f).trimEnd('0').trimEnd(',')
    var top by remember { mutableStateOf(f(ps.top)) }
    var bottom by remember { mutableStateOf(f(ps.bottom)) }
    var left by remember { mutableStateOf(f(ps.left)) }
    var right by remember { mutableStateOf(f(ps.right)) }
    fun parse(v: String) = v.replace(',', '.').toFloatOrNull()?.takeIf { it in 0f..20f }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Márgenes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (preset in com.docufusion.core.docx.DocxDocument.MarginPreset.entries) {
                    Text(preset.label, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPreset(preset) }.padding(8.dp))
                }
                HorizontalDivider()
                Text("Personalizados (cm)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(top, { top = it }, label = { Text("Superior") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(bottom, { bottom = it }, label = { Text("Inferior") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(left, { left = it }, label = { Text("Izquierdo") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(right, { right = it }, label = { Text("Derecho") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            val ok = listOf(top, bottom, left, right).all { parse(it) != null }
            Button(onClick = { onCustom(parse(top)!!, parse(bottom)!!, parse(left)!!, parse(right)!!) }, enabled = ok) { Text("Aplicar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun Tool(icon: ImageVector, desc: String, checked: Boolean = false, onClick: () -> Unit) {
    IconToggleButton(checked = checked, onCheckedChange = { onClick() }) {
        Icon(icon, desc, tint = if (checked) DocType.DOCX.tone() else MaterialTheme.colorScheme.onSurface,
            modifier = if (checked) Modifier.background(DocType.DOCX.tone().copy(alpha = 0.16f), RoundedCornerShape(6.dp)).padding(2.dp) else Modifier)
    }
}

@Composable
private fun TableDialog(onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    var rows by remember { mutableStateOf("3") }
    var cols by remember { mutableStateOf("3") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Insertar tabla") },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(rows, { rows = it.filter(Char::isDigit).take(3) }, label = { Text("Filas") }, modifier = Modifier.weight(1f))
                OutlinedTextField(cols, { cols = it.filter(Char::isDigit).take(2) }, label = { Text("Columnas") }, modifier = Modifier.weight(1f))
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(rows.toIntOrNull() ?: 3, cols.toIntOrNull() ?: 3) }) { Text("Insertar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun FindReplaceDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var r by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar y reemplazar") },
        text = {
            Column {
                OutlinedTextField(q, { q = it; count = null }, label = { Text("Buscar") }, singleLine = true)
                OutlinedTextField(r, { r = it }, label = { Text("Reemplazar por") }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(matchCase, { matchCase = it }); Text("Distinguir mayúsculas")
                }
                count?.let { Text("$it coincidencias") }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { count = vm.findNext(q, matchCase, fromStart = count == null) }, enabled = q.isNotEmpty()) { Text("Siguiente") }
                Button(onClick = { vm.replaceAll(q, r, matchCase); onDismiss() }, enabled = q.isNotEmpty()) { Text("Reemplazar todo") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
