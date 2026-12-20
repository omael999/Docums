package com.docufusion.app.ui.merge

import androidx.compose.foundation.layout.fillMaxHeight
import com.docufusion.app.ui.common.readable
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.AppColors
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.app.ui.theme.forDocument
import com.docufusion.app.ui.theme.highlightFor
import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.PasswordDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.common.formatSize
import com.docufusion.app.ui.home.OPENABLE_MIMES
import com.docufusion.app.ui.theme.color
import com.docufusion.core.docx.DocxMerger
import com.docufusion.core.docx.MergeOptions
import com.docufusion.core.docx.StyleMode
import com.docufusion.core.pdf.PdfInput
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MergeItem(val id: Long, val local: LocalFile, val pages: Int? = null, val locked: Boolean = false, val password: String? = null)

class MergeViewModel(app: Application) : AndroidViewModel(app) {
    private val files = app.fileStore
    private val pdf = PdfTools(files.tempDir)

    val items = mutableStateListOf<MergeItem>()
    var busy by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    var passwordFor by mutableStateOf<MergeItem?>(null)
    var result by mutableStateOf<File?>(null); private set
    /** Documento de Word que se está convirtiendo a PDF (para el aviso de progreso). */
    var converting by mutableStateOf<String?>(null); private set
    var resultType by mutableStateOf(DocType.PDF); private set

    // Opciones
    var pdfBookmarks by mutableStateOf(true)
    var keepSourceFormatting by mutableStateOf(true)
    var newPageEach by mutableStateOf(true)
    var restartNumbering by mutableStateOf(false)

    val kind: DocType? get() = when {
        items.isEmpty() -> null
        items.all { it.local.type == DocType.DOCX } -> DocType.DOCX
        // PDF, imágenes y Word mezclados: los Word se convierten a PDF y todo se une en un PDF
        items.all { it.local.type == DocType.PDF || it.local.type == DocType.IMAGE || it.local.type == DocType.DOCX } -> DocType.PDF
        else -> DocType.UNKNOWN
    }
    /** Hay documentos de Word que se convertirán a PDF para unirlos con los demás. */
    val mixed: Boolean get() = kind == DocType.PDF && items.any { it.local.type == DocType.DOCX }

    fun add(uris: List<Uri>) {
        viewModelScope.launch {
            busy = true
            try {
                for (u in uris) {
                    val lf = files.import(u)
                    when (lf.type) {
                        DocType.PDF -> {
                            val (pages, locked) = withContext(Dispatchers.IO) {
                                try { pdf.pageCount(lf.file) to false } catch (e: PdfPasswordRequiredException) { null to true }
                            }
                            items.add(MergeItem(System.nanoTime(), lf, pages, locked))
                        }
                        DocType.DOCX, DocType.IMAGE -> items.add(MergeItem(System.nanoTime(), lf))
                        DocType.LEGACY_OFFICE ->
                            if (com.docufusion.app.io.Converter.targetType(lf.name) == DocType.DOCX) {
                                val conv = withContext(Dispatchers.IO) { com.docufusion.app.io.Converter.convert(getApplication<android.app.Application>(), files, lf.copy(sourceUri = null)) }
                                items.add(MergeItem(System.nanoTime(), conv))
                            } else error = "\"${lf.name}\" no se puede unir (solo PDF, documentos de texto e imágenes)."
                        else -> error = "\"${lf.name}\" no se puede unir (solo PDF, documentos .docx e imágenes)."
                    }
                }
                result = null
            } catch (e: Exception) {
                error = e.message
            } finally { busy = false }
        }
    }

    fun move(i: Int, delta: Int) {
        val j = i + delta
        if (i in items.indices && j in items.indices) { val t = items[i]; items[i] = items[j]; items[j] = t; result = null }
    }

    fun remove(i: Int) { if (i in items.indices) items.removeAt(i); result = null }

    fun setPassword(item: MergeItem, pw: String) {
        val idx = items.indexOfFirst { it.id == item.id }
        if (idx < 0) return
        viewModelScope.launch {
            val pages = withContext(Dispatchers.IO) { runCatching { pdf.pageCount(item.local.file, pw) }.getOrNull() }
            if (pages == null) error = "Contraseña incorrecta para \"${item.local.name}\""
            else items[idx] = item.copy(pages = pages, locked = false, password = pw)
        }
    }

    fun merge(onDone: (File, DocType, Int) -> Unit) {
        val k = kind
        when {
            items.size < 2 -> { error = "Añade al menos dos documentos."; return }
            k == DocType.UNKNOWN -> { error = "Solo se pueden unir PDF, documentos de Word e imágenes."; return }
            items.any { it.locked } -> { passwordFor = items.first { it.locked }; return }
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        viewModelScope.launch {
            busy = true; progress = 0f
            try {
                val out = withContext(Dispatchers.IO) {
                    if (k == DocType.DOCX) {
                        val f = files.newExportFile("Unido_$stamp.docx")
                        val options = MergeOptions(
                            styleMode = if (keepSourceFormatting) StyleMode.KEEP_SOURCE else StyleMode.USE_DESTINATION,
                            startEachOnNewPage = newPageEach,
                            restartPageNumbering = restartNumbering,
                        )
                        f.outputStream().buffered().use { os ->
                            DocxMerger(options).merge(items.map { it.local.file }, os) { d, t -> progress = d.toFloat() / t }
                        }
                        f
                    } else {
                        // Las imágenes y los documentos de Word se convierten primero en páginas PDF.
                        val toConvert = items.count { it.local.type == DocType.DOCX }
                        var converted = 0
                        val inputs = items.map { item ->
                            val name = item.local.name.substringBeforeLast('.')
                            when (item.local.type) {
                                DocType.IMAGE -> {
                                    val tmp = files.newTempFile(".pdf")
                                    pdf.imagesToPdf(listOf(item.local.file), tmp)
                                    PdfInput(tmp, name)
                                }
                                DocType.DOCX -> {
                                    converting = item.local.name
                                    val tmp = files.newTempFile(".pdf")
                                    try {
                                        tmp.outputStream().buffered().use { o -> com.docufusion.app.io.OfficePdf.docx(item.local.file, o) }
                                    } catch (e: OutOfMemoryError) {
                                        throw e
                                    } catch (e: Exception) {
                                        throw java.io.IOException("No se pudo convertir \"${item.local.name}\" a PDF: ${e.message ?: e}")
                                    }
                                    converted++
                                    progress = 0.5f * converted / toConvert
                                    PdfInput(tmp, name)
                                }
                                else -> PdfInput(item.local.file, name, item.password)
                            }
                        }
                        converting = null
                        val base = if (toConvert > 0) 0.5f else 0f
                        val f = files.newExportFile("Unido_$stamp.pdf")
                        pdf.merge(inputs, f, pdfBookmarks) { d, t -> progress = base + (1f - base) * d.toFloat() / t }
                        f
                    }
                }
                result = out; resultType = k!!
                onDone(out, k, items.size)
            } catch (e: PdfPasswordRequiredException) {
                passwordFor = items.firstOrNull { it.local.file == e.file }
            } catch (e: OutOfMemoryError) {
                error = "El teléfono se quedó sin memoria. Prueba uniendo menos documentos a la vez."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally { busy = false; converting = null }
        }
    }
}

@Composable
fun MergeContent(app: AppViewModel) {
    val vm: MergeViewModel = viewModel()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.add(uris)
    }
    // Archivos compartidos desde otras apps
    LaunchedEffect(app.pendingMerge.size) {
        if (app.pendingMerge.isNotEmpty()) {
            val list = app.pendingMerge.toList(); app.pendingMerge.clear(); vm.add(list)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxHeight().readable()) {
            item {
                Text(
                    "Elige varios PDF, documentos de Word (.docx) o imágenes. Se unirán en este orden conservando la tipografía y el formato originales. Si mezclas Word con PDF, el resultado será un PDF.",
                    Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(vm.items, key = { _, it -> it.id }) { i, it ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", Modifier.padding(end = 8.dp), color = it.local.type.color())
                    TypeBadge(it.local.type, size = 36)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(it.local.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (it.locked) Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.error)
                            Text(
                                listOfNotNull(it.pages?.let { p -> "$p pág." }, if (it.locked) "Protegido: toca para desbloquear" else null,
                                    formatSize(it.local.file.length())).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (it.locked) IconButton(onClick = { vm.passwordFor = it }) { Icon(Icons.Filled.Lock, "Desbloquear") }
                    IconButton(onClick = { vm.move(i, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Subir") }
                    IconButton(onClick = { vm.move(i, 1) }, enabled = i < vm.items.size - 1) { Icon(Icons.Filled.KeyboardArrowDown, "Bajar") }
                    IconButton(onClick = { vm.remove(i) }) { Icon(Icons.Filled.Close, "Quitar") }
                }
                HorizontalDivider(Modifier.padding(start = 64.dp))
            }
            item {
                OutlinedButton(onClick = { picker.launch(OPENABLE_MIMES) }, modifier = Modifier.padding(16.dp)) {
                    Icon(Icons.Filled.Add, null); Text(" Añadir archivos")
                }
            }
            if (vm.kind == DocType.PDF || vm.kind == DocType.DOCX) item { OptionsCard(vm) }
            vm.result?.let { f ->
                item {
                    ResultCard(
                        f, vm.resultType, "Documentos unidos",
                        onOpenHere = { app.openLocal(LocalFile(f, f.name, vm.resultType), "Unido de ${vm.items.size}") },
                        openHereLabel = if (vm.resultType == DocType.DOCX) "Editar" else "Organizar páginas",
                    )
                }
            }
            item { Box(Modifier.padding(48.dp)) }
        }
        if (vm.items.size >= 2) {
            ExtendedFloatingActionButton(
                onClick = { vm.merge { f, t, n -> app.record(f, f.name, t, "Unido de $n") } },
                icon = { Icon(Icons.Filled.MergeType, null) }, text = { Text("Unir ${vm.items.size}") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = AppTheme.colors.brand, contentColor = AppTheme.colors.onBrand,
            )
        }
        BusyOverlay(vm.busy, vm.converting?.let { "Convirtiendo \"$it\" a PDF…" } ?: if (vm.progress > 0f) "Uniendo documentos…" else "Preparando…",
            vm.progress.takeIf { it > 0f })
        ErrorDialog(vm.error) { vm.error = null }
        vm.passwordFor?.let { item ->
            PasswordDialog(item.local.name, onConfirm = { vm.setPassword(item, it); vm.passwordFor = null }, onDismiss = { vm.passwordFor = null })
        }
    }
}

@Composable
private fun OptionsCard(vm: MergeViewModel) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = AppTheme.colors.card),
        border = androidx.compose.foundation.BorderStroke(1.dp, AppTheme.colors.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Opciones", style = MaterialTheme.typography.titleSmall)
            if (vm.kind == DocType.PDF) {
                if (vm.mixed) Text("Los documentos de Word se convertirán a PDF y el resultado será un solo PDF.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SwitchRow("Marcador (índice) por cada documento", vm.pdfBookmarks) { vm.pdfBookmarks = it }
            } else {
                SwitchRow("Conservar el formato de cada documento", vm.keepSourceFormatting) { vm.keepSourceFormatting = it }
                if (!vm.keepSourceFormatting) Text("Los estilos con el mismo nombre (p. ej. \"Título 1\") tomarán el aspecto del primer documento.",
                    style = MaterialTheme.typography.bodySmall)
                SwitchRow("Cada documento empieza en página nueva", vm.newPageEach) { vm.newPageEach = it }
                SwitchRow("Reiniciar numeración de páginas", vm.restartNumbering) { vm.restartNumbering = it }
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
