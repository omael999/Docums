@file:Suppress("DEPRECATION")
package com.docufusion.app.ui.editor

import androidx.compose.ui.draw.drawBehind

import androidx.compose.material.icons.filled.SelectAll

import androidx.compose.material.icons.filled.Delete

import androidx.compose.material.icons.filled.ContentPaste

import androidx.compose.material.icons.filled.ContentCut

import androidx.compose.material.icons.filled.ContentCopy

import androidx.compose.material.icons.filled.Close

import androidx.compose.ui.layout.layout

import androidx.compose.ui.draw.clipToBounds

import androidx.compose.ui.unit.sp

import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.layout.height

import androidx.compose.material.icons.filled.Tag

import androidx.compose.material.icons.filled.VerticalAlignBottom

import androidx.compose.material.icons.filled.VerticalAlignTop

import com.docufusion.app.ui.common.pinchZoom

import androidx.compose.ui.layout.onSizeChanged

import androidx.compose.foundation.layout.navigationBarsPadding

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
    LaunchedEffect(screen) {
        vm.fromPdf = screen.fromPdf
        if (screen.fromPdf && vm.pdfTarget == null) vm.pdfTarget = screen.pdfTarget
        vm.load(screen.file, screen.name, screen.uri)
    }
    val context = LocalContext.current
    val store = (context.applicationContext as Application).fileStore
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var menu by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    var hfDialog by remember { mutableStateOf(false) }

    fun recordSaved(f: java.io.File) = app.record(f, vm.title, DocType.DOCX, "Editado", vm.sourceUri)

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Mime.DOCX)) { uri ->
        if (uri != null) vm.saveAs(uri) { f ->
            vm.title = store.displayName(uri)
            recordSaved(f)
        }
    }
    val baseName = vm.title.substringBeforeLast('.').ifBlank { vm.title }
    fun recordPdf(f: java.io.File, uri: android.net.Uri) = app.record(f, "$baseName.pdf", DocType.PDF, if (vm.fromPdf) "Editado como Escribe" else "Guardado como PDF", uri)
    val savePdfAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Mime.PDF)) { uri ->
        if (uri != null) vm.savePdf(uri) { recordPdf(it, uri) }
    }
    /** Guardar: en un PDF si el documento viene de uno; si no, en el .docx de siempre. */
    fun saveNow() {
        if (vm.fromPdf) { val t = vm.pdfTarget; if (t != null) vm.savePdf(t) { recordPdf(it, t) } else savePdfAs.launch("$baseName (editado).pdf") }
        else if (vm.sourceUri == null) saveAs.launch(vm.title.let { if (it.endsWith(".docx", true)) it else "$it.docx" })
        else vm.save { recordSaved(it) }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.insertImage(uri)
    }

    LaunchedEffect(vm.message) { vm.message?.let { snackbar.showSnackbar(it); vm.message = null } }

    BackHandler {
        if (vm.selecting) vm.endSelection() else if (vm.dirty) confirmExit = true else app.back()
    }
    // Al seleccionar varios párrafos se cierra el teclado
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(vm.selecting) { if (vm.selecting) focusManager.clearFocus() }

    Scaffold(
        topBar = {
            if (vm.selecting) {
                val n = vm.blockSel?.let { it.last - it.first + 1 } ?: 0
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DocType.DOCX.tone(), titleContentColor = Color.White,
                        navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                    ),
                    navigationIcon = { IconButton(onClick = { vm.endSelection() }) { Icon(Icons.Filled.Close, "Terminar de seleccionar") } },
                    title = { Text(if (n == 1) "1 párrafo" else "$n párrafos", maxLines = 1) },
                    actions = {
                        IconButton(onClick = { vm.copySelection(context); vm.endSelection() }) { Icon(Icons.Filled.ContentCopy, "Copiar") }
                        IconButton(onClick = { vm.cutSelection(context) }) { Icon(Icons.Filled.ContentCut, "Cortar") }
                        IconButton(onClick = { vm.pasteBlocks() }, enabled = vm.canPaste) { Icon(Icons.Filled.ContentPaste, "Pegar") }
                        IconButton(onClick = { vm.deleteSelection() }) { Icon(Icons.Filled.Delete, "Eliminar") }
                        IconButton(onClick = { vm.startSelection(all = true) }) { Icon(Icons.Filled.SelectAll, "Seleccionar todo") }
                    },
                )
            } else TopAppBar(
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
                    com.docufusion.app.ui.common.RenamableTitle(vm.title,
                        (if (vm.fromPdf) "PDF · " else "") + (if (vm.dirty) "Cambios sin guardar" else "Guardado") + " · ${vm.pageCount} pág.") { newBase ->
                        val base = if (vm.title.contains('.')) vm.title else vm.title + ".docx"
                        app.rename(screen.file, base, vm.sourceUri, newBase) { n, u -> vm.renamed(n, u) }
                    }
                },
                actions = {
                    val d = vm.doc
                    @Suppress("UNUSED_VARIABLE") val v = vm.version
                    IconButton(onClick = vm::undo, enabled = d?.canUndo == true) { Icon(Icons.Filled.Undo, "Deshacer") }
                    IconButton(onClick = vm::redo, enabled = d?.canRedo == true) { Icon(Icons.Filled.Redo, "Rehacer") }
                    IconButton(onClick = { saveNow() }) { Icon(Icons.Filled.Save, "Guardar") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(if (vm.fromPdf) "Guardar como Escribe (.docx)…" else "Guardar como…") }, onClick = {
                                menu = false; saveAs.launch("$baseName.docx")
                            })
                            DropdownMenuItem(text = { Text("Guardar como PDF…") }, onClick = {
                                menu = false; savePdfAs.launch("$baseName.pdf")
                            })
                            DropdownMenuItem(text = { Text("Imprimir") }, onClick = {
                                menu = false
                                scope.launch { vm.renderPdf()?.let { com.docufusion.app.io.Printing.printPdf(context, it, baseName) } }
                            })
                            DropdownMenuItem(text = { Text("Compartir como PDF") }, onClick = {
                                menu = false
                                scope.launch { vm.renderPdf()?.let { context.startActivity(store.shareIntent(listOf(it), Mime.PDF)) } }
                            })
                            DropdownMenuItem(text = { Text("Seleccionar varios párrafos") }, leadingIcon = { Icon(Icons.Filled.SelectAll, null) },
                                onClick = { menu = false; vm.startSelection() })
                            DropdownMenuItem(text = { Text("Encabezado y pie de página") }, onClick = { menu = false; hfDialog = true })
                            DropdownMenuItem(text = { Text("Compartir") }, onClick = {
                                menu = false
                                scope.launch { vm.saveToFile()?.let { context.startActivity(store.shareIntent(listOf(it), Mime.DOCX)) } }
                            })
                            DropdownMenuItem(text = { Text("Buscar y reemplazar") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                                onClick = { menu = false; showFind = true })
                            DropdownMenuItem(text = { Text("Acercar (o pellizca con dos dedos)") }, onClick = { vm.zoom = (vm.zoom + 0.25f).coerceAtMost(4f) })
                            DropdownMenuItem(text = { Text("Alejar") }, onClick = { vm.zoom = (vm.zoom - 0.25f).coerceAtLeast(0.5f) })
                            DropdownMenuItem(text = { Text("Página completa") }, onClick = { menu = false; vm.zoom = 1f })
                            DropdownMenuItem(text = { Text("Contar palabras") }, onClick = {
                                menu = false; vm.message = "${vm.wordCount()} palabras"
                            })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { FormatToolbar(vm, onPickImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onFind = { showFind = true }, onHeaderFooter = { hfDialog = true }) },
    ) { padding ->
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(padding).fillMaxSize().background(AppTheme.colors.workspace)
            .pinchZoom({ vm.zoom }, 0.5f, 4f) { vm.zoom = it }) {
            // Diseño de impresión: cada hoja con la forma y la escala del papel (Carta, Oficio, A4…; vertical u horizontal)
            val ps = vm.pageSetup
            val viewW = maxWidth
            val fitW = minOf(maxWidth, 820.dp) - 24.dp
            val paperW = fitW * vm.zoom
            val pageWPt = (ps?.widthTwips ?: 11906) / 20f
            val dpPerPt = paperW.value / pageWPt
            androidx.compose.runtime.SideEffect { if (vm.dpPerPt != dpPerPt) vm.dpPerPt = dpPerPt }
            fun tw(t: Int) = (t / 20f * dpPerPt).dp
            val padL = tw(ps?.left ?: 1440)
            val padR = tw(ps?.right ?: 1440)
            val topM = tw(ps?.top ?: 1440)
            val botM = tw(ps?.bottom ?: 1440)
            val minBody = ps?.let { tw(it.heightTwips - it.top - it.bottom) } ?: (paperW * 1.18f)
            val heights = remember { androidx.compose.runtime.mutableStateMapOf<Long, Int>() }
            val blockIndex = remember(vm.blocks) { vm.blocks.withIndex().associate { (i, b) -> b.key to i } }
            val density = androidx.compose.ui.platform.LocalDensity.current
            val bodyPx = with(density) { minBody.roundToPx() }.coerceAtLeast(100)
            val pxPerPt = with(density) { dpPerPt.dp.toPx() }
            val est = vm.estHeightsPt
            val entries = pageEntries(vm.blocks, bodyPx, heights, vm.lineBottoms,
                { i -> ((est.getOrNull(i) ?: 14f) * pxPerPt).toInt().coerceAtLeast(1) }, vm.breakBefore, vm.breakAfter)
            val pages = (entries.lastOrNull()?.page ?: 0) + 1
            androidx.compose.runtime.SideEffect { if (vm.pageCount != pages) vm.pageCount = pages }
            // Ir a un bloque (buscar): su posición en la lista, contando principios y finales de hoja
            LaunchedEffect(vm.scrollToBlock) {
                vm.scrollToBlock?.let { bi ->
                    val target = vm.blocks.getOrNull(bi)?.key
                    val idx = entries.indexOfFirst { it is PageEntry.Blk && it.block.key == target }
                    if (idx >= 0) listState.animateScrollToItem(idx)
                    vm.scrollToBlock = null
                }
            }
            // Con zoom, la hoja es más ancha que la pantalla y se recorre también de lado
            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                Box(Modifier.width(maxOf(viewW, paperW + 24.dp)).fillMaxHeight()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.align(Alignment.TopCenter).width(paperW + 24.dp).fillMaxHeight(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        items(entries, key = { it.key }, contentType = { it.javaClass.simpleName }) { e ->
                            when (e) {
                                is PageEntry.Top -> PageTop(vm, e.page, topM, tw(vm.headerFooter?.headerDistTwips ?: 708), padL, padR) { hfDialog = true }
                                is PageEntry.Blk -> Surface(color = AppTheme.colors.docPaper, shadowElevation = 0.dp, modifier = Modifier.fillMaxWidth()) {
                                  Box {
                                    if (e.bottom < 0) Box(Modifier.padding(start = padL, end = padR)
                                        .onSizeChanged { heights[e.block.key] = it.height }) { BlockView(vm, e.block) }
                                    else {
                                        // Parte de un párrafo que sigue en otra hoja: se ve solo su trozo
                                        val partH = e.bottom - e.top
                                        Box(Modifier.padding(start = padL, end = padR).fillMaxWidth().clipToBounds()
                                            .layout { m, c ->
                                                val pl = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                                                layout(pl.width, partH) { pl.place(0, -e.top) }
                                            }) {
                                            Box(Modifier.onSizeChanged { heights[e.block.key] = it.height }) {
                                                BlockView(vm, e.block, e.top, e.bottom)
                                            }
                                        }
                                    }
                                    // Seleccionando: tocar el bloque lo elige (o amplía la selección hasta él)
                                    val sel = vm.blockSel
                                    if (sel != null) {
                                        val bi = blockIndex[e.block.key] ?: -1
                                        val on = bi in sel
                                        Box(Modifier.matchParentSize()
                                            .background(if (on) DocType.DOCX.tone().copy(alpha = 0.22f) else Color.Transparent)
                                            .clickable { if (bi >= 0) vm.tapInSelection(bi) })
                                    }
                                  }
                                }
                                is PageEntry.End -> {
                                    val used = with(density) { e.usedPx.toDp() }
                                    PageEnd(vm, e.page, (minBody - used).coerceAtLeast(if (e.last) tw(240) else 0.dp), botM,
                                        tw(vm.headerFooter?.footerDistTwips ?: 708), padL, padR, e.last,
                                        onFooter = { hfDialog = true })
                                }
                            }
                        }
                    }
                }
            }
            // Página que se está viendo
            val visiblePage by androidx.compose.runtime.remember(entries) {
                androidx.compose.runtime.derivedStateOf { entries.getOrNull(listState.firstVisibleItemIndex)?.page ?: 0 }
            }
            Text("Página ${visiblePage + 1} de ${vm.pageCount}",
                Modifier.align(Alignment.TopEnd).padding(10.dp).background(Color(0xCC1F2937), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = Color.White, style = MaterialTheme.typography.labelMedium)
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
    if (hfDialog) vm.headerFooter?.let { HeaderFooterDialog(it, onDismiss = { hfDialog = false }) { ht, ha, ft, fa, ns, na, first, hd, fd ->
        hfDialog = false; vm.setHeaderFooter(ht, ha, ft, fa, ns, na, first, hd, fd)
    } } ?: run { if (hfDialog) LaunchedEffect(Unit) { vm.message = "Espera a que se carguen las páginas"; hfDialog = false } }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("¿Guardar los cambios?") },
        text = { Text("Has modificado \"${vm.title}\".") },
        confirmButton = {
            Button(onClick = {
                confirmExit = false
                when {
                    vm.fromPdf -> { val t = vm.pdfTarget; if (t != null) vm.savePdf(t) { recordPdf(it, t); app.back() } else savePdfAs.launch("$baseName (editado).pdf") }
                    vm.sourceUri == null -> saveAs.launch(vm.title)
                    else -> vm.save { recordSaved(it); app.back() }
                }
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
private fun BlockView(vm: EditorViewModel, b: Block, sliceTop: Int = 0, sliceBottom: Int = Int.MAX_VALUE) {
    when (b) {
        is Block.Para -> ParagraphEditor(vm, b.el, sliceTop = sliceTop, sliceBottom = sliceBottom)
        is Block.Table -> TableView(vm, b)
        is Block.Other -> Text(b.label, Modifier.padding(8.dp).background(AppTheme.colors.line, RoundedCornerShape(6.dp)).padding(8.dp),
            color = AppTheme.colors.muted)
    }
}

/** Celda de una tabla tal como se imprime: columnas que ocupa, si continúa la de arriba, relleno y párrafos. */
private class TCell(val col: Int, val span: Int, val continued: Boolean, val fill: Color?, val paras: List<Element>)

private fun tableModel(tbl: Element): Pair<List<Float>, List<List<TCell>>> {
    val W = com.docufusion.core.docx.Ns.W
    fun Element.kids(name: String) = (0 until childNodes.length).map { childNodes.item(it) }
        .filterIsInstance<Element>().filter { it.namespaceURI == W && it.localName == name }
    fun Element.kid(name: String) = kids(name).firstOrNull()
    fun Element.v() = getAttributeNS(W, "val").ifEmpty { null }
    var grid = tbl.kid("tblGrid")?.kids("gridCol")?.map { (it.getAttributeNS(W, "w").toFloatOrNull() ?: 1440f) / 20f }.orEmpty()
    val rows = tbl.kids("tr").map { tr ->
        var col = tr.kid("trPr")?.kid("gridBefore")?.v()?.toIntOrNull() ?: 0
        tr.kids("tc").map { tc ->
            val pr = tc.kid("tcPr")
            val span = pr?.kid("gridSpan")?.v()?.toIntOrNull()?.coerceIn(1, 63) ?: 1
            val vm = pr?.kid("vMerge")
            val continued = vm != null && (vm.v() == null || vm.v() == "continue")
            val fill = pr?.kid("shd")?.getAttributeNS(W, "fill")?.takeIf { it.length == 6 && !it.equals("auto", true) }
                ?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
            // Párrafos de la celda (los de tablas anidadas también, uno tras otro)
            val paras = (0 until tc.childNodes.length).map { tc.childNodes.item(it) }.filterIsInstance<Element>().flatMap { c ->
                when {
                    c.namespaceURI == W && c.localName == "p" -> listOf(c)
                    c.namespaceURI == W && c.localName == "tbl" -> c.getElementsByTagNameNS(W, "p").let { nl -> (0 until nl.length).map { nl.item(it) as Element } }
                    else -> emptyList()
                }
            }
            TCell(col, span, continued, fill, paras).also { col += span }
        }
    }
    val cols = rows.maxOfOrNull { r -> r.lastOrNull()?.let { it.col + it.span } ?: 0 } ?: 0
    if (grid.size < cols) grid = grid + List(cols - grid.size) { grid.lastOrNull() ?: 72f }
    return grid to rows
}

/** Tabla como en la hoja impresa: anchos de columna del documento, filas del mismo alto, celdas combinadas y rellenos. */
@Composable
private fun TableView(vm: EditorViewModel, t: Block.Table) {
    val (grid, rows) = remember(vm.version, t.el) { tableModel(t.el) }
    val s = vm.dpPerPt
    val density = androidx.compose.ui.platform.LocalDensity.current
    val ac = AppTheme.colors
    val line = if (ac.isDark) ac.muted.copy(alpha = 0.7f) else Color(0xFF7F7F7F)
    val inTable = vm.active?.let { a -> generateSequence(a.parentNode) { it.parentNode }.any { it === t.el } } == true
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = (2f * s).dp)) {
        // Si la tabla es más ancha que el texto, se encoge para caber (como al imprimir)
        val totalDp = grid.sum() * s
        val k = if (totalDp > maxWidth.value) maxWidth.value / totalDp else 1f
        val colPx = grid.map { with(density) { (it * s * k).dp.toPx() } }
        val xs = colPx.runningFold(0f) { a, b -> a + b }
        val stroke = with(density) { 0.6.dp.toPx() }
        val padX = (5.4f * s * k).dp
        Column {
            rows.forEachIndexed { ri, row ->
                val next = rows.getOrNull(ri + 1)
                androidx.compose.ui.layout.Layout(
                    content = {
                        for (cell in row) Column(Modifier.padding(horizontal = padX, vertical = (1f * s).dp)) {
                            if (!cell.continued) {
                                if (cell.paras.isEmpty()) Text(" ")
                                for (p in cell.paras) ParagraphEditor(vm, p, compact = true)
                            }
                        }
                    },
                    modifier = Modifier.drawBehind {
                        for (cell in row) {
                            val x0 = xs.getOrElse(cell.col) { 0f }; val x1 = xs.getOrElse(cell.col + cell.span) { xs.last() }
                            cell.fill?.let { drawRect(it.copy(alpha = if (ac.isDark) 0.45f else 1f), androidx.compose.ui.geometry.Offset(x0, 0f),
                                androidx.compose.ui.geometry.Size(x1 - x0, size.height)) }
                            // Bordes: arriba solo si no continúa la celda de encima; abajo solo si la de debajo no la continúa
                            val mergedBelow = next?.any { it.col == cell.col && it.continued } == true
                            if (!cell.continued) drawLine(line, androidx.compose.ui.geometry.Offset(x0, 0f), androidx.compose.ui.geometry.Offset(x1, 0f), stroke)
                            if (!mergedBelow) drawLine(line, androidx.compose.ui.geometry.Offset(x0, size.height), androidx.compose.ui.geometry.Offset(x1, size.height), stroke)
                            drawLine(line, androidx.compose.ui.geometry.Offset(x0, 0f), androidx.compose.ui.geometry.Offset(x0, size.height), stroke)
                            drawLine(line, androidx.compose.ui.geometry.Offset(x1, 0f), androidx.compose.ui.geometry.Offset(x1, size.height), stroke)
                        }
                    },
                ) { measurables, _ ->
                    // Cada celda con el ancho de sus columnas; la fila, tan alta como su celda más alta
                    val placeables = measurables.mapIndexed { i, m ->
                        val c = row[i]
                        val w = ((xs.getOrElse(c.col + c.span) { xs.last() }) - xs.getOrElse(c.col) { 0f }).toInt().coerceAtLeast(1)
                        m.measure(androidx.compose.ui.unit.Constraints.fixedWidth(w))
                    }
                    val h = (placeables.maxOfOrNull { it.height } ?: 0).coerceAtLeast(with(density) { (12f * s).dp.roundToPx() })
                    layout(xs.last().toInt(), h) {
                        placeables.forEachIndexed { i, pl -> pl.place(xs.getOrElse(row[i].col) { 0f }.toInt(), 0) }
                    }
                }
            }
            // "Añadir fila" solo mientras se escribe dentro de la tabla
            if (inTable) TextButton(onClick = { vm.addRow(t.el) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(16.dp)); Text(" Fila", style = MaterialTheme.typography.labelMedium)
            }
        }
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
private fun FormatToolbar(vm: EditorViewModel, onPickImage: () -> Unit, onFind: () -> Unit, onHeaderFooter: () -> Unit) {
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
        // Pestañas arriba, botones debajo; y por encima de los botones del teléfono
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = ac.line)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (t in RibbonTab.entries) {
                    val sel = tab == t
                    Text(t.label,
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable { tab = t }
                            .background(if (sel) DocType.DOCX.tone().copy(alpha = 0.14f) else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        color = if (sel) DocType.DOCX.tone() else ac.muted,
                        style = MaterialTheme.typography.labelLarge, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            HorizontalDivider(color = ac.line.copy(alpha = 0.6f))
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
                    RibbonAction(Icons.Filled.VerticalAlignTop, "Encabezado") { onHeaderFooter() }
                    RibbonAction(Icons.Filled.VerticalAlignBottom, "Pie de página") { onHeaderFooter() }
                    RibbonAction(Icons.Filled.Tag, "Número de página") { onHeaderFooter() }
                }
                RibbonTab.LAYOUT -> LayoutRibbon(vm, onHeaderFooter) { marginsDialog = true }
                RibbonTab.REVIEW -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
                    RibbonAction(Icons.Filled.Search, "Buscar y reemplazar") { onFind() }
                    RibbonAction(Icons.Filled.SelectAll, "Seleccionar todo") { vm.startSelection(all = true) }
                    RibbonAction(Icons.Filled.Spellcheck, "Contar palabras") { vm.message = "${vm.wordCount()} palabras" }
                    RibbonAction(Icons.Filled.Undo, "Deshacer") { vm.undo() }
                    RibbonAction(Icons.Filled.Redo, "Rehacer") { vm.redo() }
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
private fun LayoutRibbon(vm: EditorViewModel, onHeaderFooter: () -> Unit, onMargins: () -> Unit) {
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
        val hf = vm.headerFooter
        ValueChip("Encabezado y pie", when {
            hf == null -> "–"
            hf.headerText.isBlank() && hf.footerText.isBlank() && hf.pageNumbers == com.docufusion.core.docx.DocxDocument.PageNumberStyle.NONE -> "Ninguno"
            else -> listOfNotNull("Encabezado".takeIf { hf.headerText.isNotBlank() }, "pie".takeIf { hf.footerText.isNotBlank() },
                "nº de página".takeIf { hf.pageNumbers != com.docufusion.core.docx.DocxDocument.PageNumberStyle.NONE }).joinToString(", ")
                .replaceFirstChar { it.uppercase() }
        }) { onHeaderFooter() }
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
                // Seleccionar varios párrafos (con imágenes y tablas) y pegar lo copiado
                Tool(Icons.Filled.SelectAll, "Seleccionar varios párrafos (con imágenes)") { vm.startSelection() }
                if (vm.canPaste) Tool(Icons.Filled.ContentPaste, "Pegar con imágenes y formato") { vm.pasteBlocks() }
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

// ---------------------------------------------------------------------- páginas

/** Elementos de la lista del editor: principio de página, (parte de un) bloque y final de página. */
private sealed class PageEntry(val key: Any, val page: Int) {
    class Top(page: Int) : PageEntry("top-$page", page)
    /** [top]..[bottom]: parte visible del bloque en px (bottom = -1: entero). */
    class Blk(val block: Block, page: Int, val part: Int, val top: Int, val bottom: Int) :
        PageEntry(if (part == 0) block.key else "${block.key}:$part", page)
    class End(page: Int, val usedPx: Int, val last: Boolean) : PageEntry("end-$page", page)
}

/**
 * Reparte los bloques en hojas según su alto en pantalla (o el calculado, si aún no se ha visto).
 * Un párrafo que no cabe sigue en la hoja siguiente, cortado al final de una línea.
 */
private fun pageEntries(
    blocks: List<Block>, bodyPx: Int, heights: Map<Long, Int>, lines: Map<Long, List<Int>>,
    estPx: (Int) -> Int, breakBefore: BooleanArray, breakAfter: BooleanArray,
): List<PageEntry> {
    val out = ArrayList<PageEntry>()
    var page = 0
    var used = 0
    out += PageEntry.Top(0)
    fun newPage() { out += PageEntry.End(page, used, last = false); page++; used = 0; out += PageEntry.Top(page) }
    var pending = false
    for ((i, b) in blocks.withIndex()) {
        val h = heights[b.key] ?: estPx(i)
        if ((pending || breakBefore.getOrElse(i) { false }) && used > 0) newPage()
        pending = false
        val avail = bodyPx - used
        when {
            h <= avail -> { out += PageEntry.Blk(b, page, 0, 0, -1); used += h }
            b is Block.Para && lines[b.key] != null -> {
                val lb = lines[b.key]!!
                var start = 0; var part = 0
                while (start < h) {
                    val room = bodyPx - used
                    val rest = lb.filter { it > start }
                    var cut = if (rest.isEmpty() || h - start <= room) h else rest.lastOrNull { it - start <= room } ?: -1
                    if (cut < 0) {
                        if (used > 0) { newPage(); continue }
                        cut = rest.first()   // una línea más alta que la hoja
                    }
                    // Lo que queda tras la última línea (espacio después) va con ella
                    if (lb.none { it > cut }) cut = h
                    out += PageEntry.Blk(b, page, part, start, if (start == 0 && cut == h) -1 else cut)
                    used += cut - start
                    start = cut; part++
                    if (start < h) newPage()
                }
            }
            else -> { if (used > 0) newPage(); out += PageEntry.Blk(b, page, 0, 0, -1); used += h }
        }
        if (breakAfter.getOrElse(i) { false }) pending = true
    }
    out += PageEntry.End(page, used, last = true)
    return out
}

private fun hfAlign(a: DocAlign) = when (a) {
    DocAlign.CENTER -> androidx.compose.ui.text.style.TextAlign.Center
    DocAlign.RIGHT -> androidx.compose.ui.text.style.TextAlign.End
    else -> androidx.compose.ui.text.style.TextAlign.Start
}

@Composable
private fun HfText(lines: List<com.docufusion.core.docx.DocxDocument.HfLine>, page: Int, total: Int, zoom: Float) {
    for (l in lines) Text(
        l.text.replace(com.docufusion.core.docx.DocxDocument.PAGE, (page + 1).toString())
            .replace(com.docufusion.core.docx.DocxDocument.PAGES, total.toString()),
        Modifier.fillMaxWidth(), textAlign = hfAlign(l.align), color = AppTheme.colors.muted,
        fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (l.sizePt.coerceIn(5f, 40f) * zoom).dp.toSp() },
        fontWeight = if (l.bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

/** Separación entre páginas y margen superior de la nueva, con su encabezado. */
@Composable
private fun PageTop(vm: EditorViewModel, page: Int, topMargin: androidx.compose.ui.unit.Dp, headerDist: androidx.compose.ui.unit.Dp,
                    padL: androidx.compose.ui.unit.Dp, padR: androidx.compose.ui.unit.Dp, onHeader: () -> Unit) {
    val hf = vm.headerFooter
    Column(Modifier.fillMaxWidth()) {
        // Espacio entre hojas: deja claro dónde termina una página y empieza la siguiente
        if (page > 0) Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
            Text("Página ${page + 1}", style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.muted)
        }
        Surface(color = AppTheme.colors.docPaper, shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp), modifier = Modifier.fillMaxWidth()
            .border(androidx.compose.foundation.BorderStroke(0.5.dp, AppTheme.colors.line), RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))) {
            Column(Modifier.fillMaxWidth().height(topMargin).clickable(onClick = onHeader).padding(start = padL, end = padR, top = headerDist)) {
                val lines = if (hf != null && hf.differentFirst && page == 0) hf.firstHeader else hf?.header.orEmpty()
                if (lines.isNotEmpty()) HfText(lines, page, vm.pageCount, vm.dpPerPt)
                else if (page == 0) Text("Encabezado", color = AppTheme.colors.muted.copy(alpha = 0.35f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Final de una página: relleno hasta el tamaño de la hoja y el pie de página. */
@Composable
private fun PageEnd(vm: EditorViewModel, page: Int, filler: androidx.compose.ui.unit.Dp, bottomMargin: androidx.compose.ui.unit.Dp,
                    footerDist: androidx.compose.ui.unit.Dp, padL: androidx.compose.ui.unit.Dp, padR: androidx.compose.ui.unit.Dp,
                    last: Boolean, onFooter: () -> Unit) {
    val hf = vm.headerFooter
    Column(Modifier.fillMaxWidth().padding(bottom = if (last) 24.dp else 0.dp)) {
        Surface(color = AppTheme.colors.docPaper, shape = RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                // Tocar el espacio libre del final añade un párrafo
                Box(Modifier.fillMaxWidth().height(filler).then(if (last) Modifier.clickable { vm.insertParagraph() } else Modifier))
                Column(Modifier.fillMaxWidth().height(bottomMargin).clickable(onClick = onFooter).padding(start = padL, end = padR, bottom = footerDist),
                    verticalArrangement = Arrangement.Bottom) {
                    val lines = if (hf != null && hf.differentFirst && page == 0) hf.firstFooter else hf?.footer.orEmpty()
                    if (lines.isNotEmpty()) HfText(lines, page, vm.pageCount, vm.dpPerPt)
                    else if (page == 0) Text("Pie de página", color = AppTheme.colors.muted.copy(alpha = 0.35f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** Encabezado, pie de página, número de página y portada. */
@Composable
private fun HeaderFooterDialog(
    hf: com.docufusion.core.docx.DocxDocument.HeaderFooterInfo,
    onDismiss: () -> Unit,
    onApply: (String, DocAlign, String, DocAlign, com.docufusion.core.docx.DocxDocument.PageNumberStyle, DocAlign, Boolean, Float, Float) -> Unit,
) {
    var header by remember { mutableStateOf(hf.headerText) }
    var headerAlign by remember { mutableStateOf(hf.headerAlign) }
    var footer by remember { mutableStateOf(hf.footerText) }
    var footerAlign by remember { mutableStateOf(hf.footerAlign) }
    var numbers by remember { mutableStateOf(hf.pageNumbers) }
    var numberAlign by remember { mutableStateOf(hf.pageNumberAlign) }
    var first by remember { mutableStateOf(hf.differentFirst) }
    fun f(t: Int) = String.format(java.util.Locale("es", "ES"), "%.2f", t / 566.93f).trimEnd('0').trimEnd(',')
    var hd by remember { mutableStateOf(f(hf.headerDistTwips)) }
    var fd by remember { mutableStateOf(f(hf.footerDistTwips)) }
    fun parse(v: String) = v.replace(',', '.').toFloatOrNull()?.takeIf { it in 0f..10f }

    @Composable
    fun AlignRow(value: DocAlign, onChange: (DocAlign) -> Unit) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((a, icon, label) in listOf(Triple(DocAlign.LEFT, Icons.Filled.FormatAlignLeft, "Izquierda"),
                Triple(DocAlign.CENTER, Icons.Filled.FormatAlignCenter, "Centro"), Triple(DocAlign.RIGHT, Icons.Filled.FormatAlignRight, "Derecha"))) {
                // Solo el icono: cabe en cualquier pantalla
                androidx.compose.material3.FilterChip(value == a, { onChange(a) }, label = { Icon(icon, label, Modifier.size(20.dp)) })
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Encabezado y pie de página") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hf.headerHasObjects || hf.footerHasObjects) Text("Si cambias el texto, se quitarán los logotipos o imágenes del encabezado o pie.",
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
                OutlinedTextField(header, { header = it }, label = { Text("Encabezado (arriba de cada página)") }, modifier = Modifier.fillMaxWidth())
                AlignRow(headerAlign) { headerAlign = it }
                OutlinedTextField(footer, { footer = it }, label = { Text("Pie de página (abajo)") }, modifier = Modifier.fillMaxWidth())
                AlignRow(footerAlign) { footerAlign = it }
                HorizontalDivider()
                Text("Número de página (en el pie)", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (n in com.docufusion.core.docx.DocxDocument.PageNumberStyle.entries)
                        androidx.compose.material3.FilterChip(numbers == n, { numbers = n }, label = { Text(n.label) })
                }
                if (numbers != com.docufusion.core.docx.DocxDocument.PageNumberStyle.NONE) AlignRow(numberAlign) { numberAlign = it }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { first = !first }) {
                    Checkbox(first, { first = it })
                    Text("Primera página sin encabezado ni pie (portada)", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
                Text("Distancia al borde de la hoja (cm)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(hd, { hd = it }, label = { Text("Encabezado") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(fd, { fd = it }, label = { Text("Pie") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(header, headerAlign, footer, footerAlign, numbers, numberAlign, first, parse(hd) ?: 1.25f, parse(fd) ?: 1.25f) },
                enabled = parse(hd) != null && parse(fd) != null) { Text("Aplicar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
