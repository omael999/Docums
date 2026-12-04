package com.docufusion.app.ui.pdf

import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.color
import com.docufusion.app.ui.theme.AppColors
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.app.ui.theme.forDocument
import com.docufusion.app.ui.theme.highlightFor
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.PdfTool
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.preloader
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.PasswordDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.theme.DocColors
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PageItem(val id: Long, val src: Int, val rotation: Int = 0)

class OrganizerViewModel(app: Application) : AndroidViewModel(app) {
    private val files = app.fileStore
    val tools = PdfTools(files.tempDir)

    var file: File? = null; private set
    var name by mutableStateOf(""); private set
    var uri: Uri? = null; private set
    var password: String? = null; private set
    var needsPassword by mutableStateOf(false)
    var thumbs by mutableStateOf<PdfThumbnailer?>(null); private set

    val pages = mutableStateListOf<PageItem>()
    val selected = mutableStateListOf<Long>()
    var changed by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<File?>(null)
    private var nextId = 0L
    private var loaded: String? = null

    fun load(f: File, n: String, u: Uri?) {
        if (loaded == f.absolutePath) return
        loaded = f.absolutePath
        file = f; name = n; uri = u
        open(null)
    }

    fun open(pw: String?) {
        val f = file ?: return
        viewModelScope.launch {
            busy = true
            try {
                val pre = getApplication<Application>().preloader
                val n = withContext(Dispatchers.IO) {
                    // Si ya se precargó (PDF sin contraseña), el número de páginas está listo.
                    (if (pw == null) runCatching { pre.preview(f, DocType.PDF).pages }.getOrNull() else null)
                        ?: tools.pageCount(f, pw)
                }
                password = pw
                needsPassword = false
                pages.clear(); selected.clear()
                repeat(n) { pages.add(PageItem(nextId++, it)) }
                thumbs?.close()
                thumbs = PdfThumbnailer(f, pw, tools, pre)
            } catch (e: PdfPasswordRequiredException) {
                if (pw != null) error = "Contraseña incorrecta"
                needsPassword = true
            } catch (e: Exception) {
                error = "No se pudo abrir el PDF: ${e.message}"
            } finally { busy = false }
        }
    }

    fun toggle(id: Long) { if (id in selected) selected.remove(id) else selected.add(id) }
    fun selectAll() { if (selected.size == pages.size) selected.clear() else { selected.clear(); selected.addAll(pages.map { it.id }) } }

    fun rotate(deg: Int) {
        for (i in pages.indices) if (pages[i].id in selected) pages[i] = pages[i].copy(rotation = ((pages[i].rotation + deg) % 360 + 360) % 360)
        changed = true
    }

    fun delete() {
        if (selected.size >= pages.size) { error = "El PDF debe conservar al menos una página."; return }
        pages.removeAll { it.id in selected }; selected.clear(); changed = true
    }

    fun duplicate() {
        val out = ArrayList<PageItem>()
        for (p in pages) { out.add(p); if (p.id in selected) out.add(p.copy(id = nextId++)) }
        pages.clear(); pages.addAll(out); changed = true
    }

    fun move(delta: Int) {
        val idx = pages.indices.filter { pages[it].id in selected }
        val order = if (delta < 0) idx else idx.reversed()
        for (i in order) {
            val j = i + delta
            if (j !in pages.indices || pages[j].id in selected) continue
            val t = pages[i]; pages[i] = pages[j]; pages[j] = t
        }
        changed = true
    }

    fun save(onDone: (File) -> Unit) = run(name.substringBeforeLast('.') + " (organizado).pdf", onDone) { f, out ->
        tools.organize(f, password, pages.map { it.src }, pages.mapIndexed { i, p -> i to p.rotation }.toMap(), out)
    }

    fun extractSelected(onDone: (File) -> Unit) {
        if (selected.isEmpty()) return
        val chosen = pages.filter { it.id in selected }
        run(name.substringBeforeLast('.') + " (extracto).pdf", onDone) { f, out ->
            tools.organize(f, password, chosen.map { it.src }, chosen.mapIndexed { i, p -> i to p.rotation }.toMap(), out)
        }
    }

    private fun run(outName: String, onDone: (File) -> Unit, op: (File, File) -> Unit) {
        val f = file ?: return
        viewModelScope.launch {
            busy = true
            try {
                val out = files.newExportFile(outName)
                withContext(Dispatchers.IO) { op(f, out) }
                result = out
                onDone(out)
            } catch (e: OutOfMemoryError) {
                error = "Memoria insuficiente para este PDF."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally { busy = false }
        }
    }

    override fun onCleared() { thumbs?.close() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OrganizerScreen(app: AppViewModel, screen: Screen.Organizer) {
    com.docufusion.app.ui.common.WhiteStatusBarIcons()
    val vm: OrganizerViewModel = viewModel(key = "org:" + screen.file.absolutePath)
    LaunchedEffect(screen) { vm.load(screen.file, screen.name, screen.uri) }
    var menu by remember { mutableStateOf(false) }
    BackHandler { if (vm.selected.isNotEmpty()) vm.selected.clear() else app.back() }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DocType.PDF.bar(), titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                navigationIcon = { IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                title = {
                    Column {
                        Text(vm.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(if (vm.selected.isEmpty()) "${vm.pages.size} ${if (vm.pages.size == 1) "página" else "páginas"}" else "${vm.selected.size} seleccionadas",
                            style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
                    }
                },
                actions = {
                    IconButton(onClick = vm::selectAll) { Icon(Icons.Filled.SelectAll, "Seleccionar todo") }
                    IconButton(onClick = { vm.save { app.record(it, it.name, DocType.PDF, "Organizado", pages = vm.pages.size) } },
                        enabled = vm.changed) { Icon(Icons.Filled.Save, "Guardar") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                        DropdownMenu(menu, { menu = false }) {
                            for (t in PdfTool.entries.filter { it != PdfTool.ORGANIZE && it != PdfTool.IMAGES_TO_PDF }) {
                                DropdownMenuItem(text = { Text(t.title) }, onClick = {
                                    menu = false
                                    if (t == PdfTool.FILL_SIGN) app.push(Screen.PdfSign(screen.file, screen.name, screen.uri))
                                    else app.push(Screen.Tool(t, LocalFile(screen.file, screen.name, DocType.PDF, screen.uri)))
                                })
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (vm.selected.isNotEmpty()) BottomAppBar {
                IconButton(onClick = { vm.rotate(-90) }) { Icon(Icons.Filled.RotateLeft, "Girar a la izquierda") }
                IconButton(onClick = { vm.rotate(90) }) { Icon(Icons.Filled.RotateRight, "Girar a la derecha") }
                IconButton(onClick = { vm.move(-1) }) { Icon(Icons.Filled.KeyboardArrowLeft, "Mover antes") }
                IconButton(onClick = { vm.move(1) }) { Icon(Icons.Filled.KeyboardArrowRight, "Mover después") }
                IconButton(onClick = vm::duplicate) { Icon(Icons.Filled.ContentCopy, "Duplicar") }
                IconButton(onClick = vm::delete) { Icon(Icons.Filled.Delete, "Eliminar") }
                IconButton(onClick = { vm.extractSelected { app.record(it, it.name, DocType.PDF, "Extracto", pages = vm.selected.size) } }) {
                    Icon(Icons.Filled.FileUpload, "Extraer")
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(AppTheme.colors.workspace)) {
            val thumbs = vm.thumbs
            LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(vm.pages, key = { _, p -> p.id }) { i, p ->
                    val sel = p.id in vm.selected
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.combinedClickable(onClick = { vm.toggle(p.id) }, onLongClick = { vm.toggle(p.id) })) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(0.72f).background(Color.White, RoundedCornerShape(4.dp))
                                .border(if (sel) 3.dp else 1.dp, if (sel) DocType.PDF.tone() else AppTheme.colors.line, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp by produceState<Bitmap?>(null, thumbs, p.src) { value = thumbs?.render(p.src) }
                            if (bmp == null) CircularProgressIndicator(Modifier.padding(24.dp))
                            else Image(bmp!!.asImageBitmap(), "Página ${i + 1}", Modifier.padding(4.dp).rotate(p.rotation.toFloat()))
                            if (sel) Icon(Icons.Filled.CheckCircle, null, tint = DocType.PDF.color(), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
                        }
                        Text("${i + 1}" + if (p.src != i) "  (orig. ${p.src + 1})" else "", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (vm.pages.isNotEmpty() && vm.selected.isEmpty() && !vm.changed) {
                Text("Toca páginas para seleccionarlas y girarlas, moverlas, duplicarlas o eliminarlas.",
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(AppTheme.colors.card.copy(alpha = 0.95f)).padding(12.dp),
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted)
            }
        }
        BusyOverlay(vm.busy)
    }
    ErrorDialog(vm.error) { vm.error = null }
    if (vm.needsPassword) PasswordDialog(vm.name, onConfirm = { vm.open(it) }, onDismiss = { vm.needsPassword = false; app.back() })
    vm.result?.let { f ->
        Dialog(onDismissRequest = { vm.result = null }) {
            androidx.compose.material3.Surface(shape = RoundedCornerShape(16.dp)) {
                ResultCard(f, DocType.PDF, "PDF guardado")
            }
        }
    }
}
