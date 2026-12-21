package com.docufusion.app.ui.tools

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.Screen
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.io.Mime
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.PasswordDialog
import com.docufusion.app.ui.common.ResultCard
import com.docufusion.app.ui.common.formatSize
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.pdf.CompressLevel
import com.docufusion.core.pdf.CompressResult
import com.docufusion.core.pdf.PdfPasswordRequiredException
import com.docufusion.core.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    val files = app.fileStore
    private val tools = PdfTools(files.tempDir)
    var input by mutableStateOf<LocalFile?>(null); private set
    var pages by mutableStateOf(0); private set
    private var password: String? = null
    var needsPassword by mutableStateOf(false)
    var level by mutableStateOf(CompressLevel.RECOMMENDED)
    var grayscale by mutableStateOf(false)
    var busy by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<Pair<File, CompressResult>?>(null); private set

    fun set(f: LocalFile, pw: String? = null) = viewModelScope.launch {
        input = f; result = null
        try {
            pages = withContext(Dispatchers.IO) { tools.pageCount(f.file, pw) }
            password = pw; needsPassword = false
        } catch (e: PdfPasswordRequiredException) {
            if (pw != null) error = "Contraseña incorrecta"
            needsPassword = true
        } catch (e: Exception) { error = e.message }
    }

    fun pick(uri: Uri) = viewModelScope.launch {
        try {
            val f = files.import(uri)
            if (f.type != DocType.PDF) error = "Elige un archivo PDF" else set(f)
        } catch (e: Exception) { error = e.message }
    }

    fun compress(onDone: (File) -> Unit) = viewModelScope.launch {
        val f = input ?: return@launch
        busy = true; progress = 0f; result = null
        try {
            val out = files.newExportFile(f.name.substringBeforeLast('.') + " (comprimido).pdf")
            val r = withContext(Dispatchers.IO) {
                tools.compress(f.file, password, out, level, grayscale) { d, t -> progress = d.toFloat() / t }
            }
            result = out to r
            onDone(out)
        } catch (e: OutOfMemoryError) {
            error = "Memoria insuficiente para este PDF."
        } catch (e: Exception) { error = e.message ?: "No se pudo comprimir" } finally { busy = false }
    }
}

@Composable
fun CompressScreen(app: AppViewModel, screen: Screen.Compress) {
    val vm: CompressViewModel = viewModel()
    val c = AppTheme.colors
    val color = ToolColors.Compress
    LaunchedEffect(screen.input) { screen.input?.let { if (vm.input == null) vm.set(it) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.pick(u) }

    ToolPage("Comprimir PDF", color, Icons.Filled.Compress, "Comprimir PDF",
        "Reduce el peso para enviarlo por WhatsApp o correo sin perder el texto.", onBack = { app.back() },
        busy = vm.busy, busyText = "Comprimiendo…", progress = vm.progress.takeIf { it > 0f }) {
        val f = vm.input
        ChosenFile(f?.name, DocType.PDF, f?.let { fileDetail(it.file, vm.pages) }, "Ningún PDF elegido", "Elegir PDF") {
            pick.launch(arrayOf(Mime.PDF))
        }
        if (f != null && !vm.needsPassword) {
            ToolCard("Nivel de compresión") {
                for (l in CompressLevel.entries) LevelOption(l, vm.level == l, color) { vm.level = l }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Fotos en blanco y negro", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        Text("Pesa aún menos; ideal para documentos escaneados.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                    Switch(vm.grayscale, { vm.grayscale = it })
                }
            }
            Button(onClick = { vm.compress { app.record(it, it.name, DocType.PDF, "Comprimido") } }, Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
                Text("Comprimir", style = MaterialTheme.typography.titleMedium)
            }
            vm.result?.let { (out, r) ->
                SavingsCard(r, color)
                ResultCard(out, DocType.PDF, title = if (r.saved > 0.01f) "PDF comprimido" else "Este PDF ya estaba optimizado",
                    onOpenHere = { app.openLocal(LocalFile(out, out.name, DocType.PDF), "Comprimido") }, openHereLabel = "Abrir")
            }
        }
        Text("El texto, los enlaces y los dibujos no cambian: solo se reducen las fotos que lleva el PDF.",
            style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
    ErrorDialog(vm.error) { vm.error = null }
    if (vm.needsPassword && vm.input != null)
        PasswordDialog(vm.input!!.name, onConfirm = { vm.set(vm.input!!, it) }, onDismiss = { vm.needsPassword = false })
}

@Composable
private fun LevelOption(l: CompressLevel, selected: Boolean, color: Color, onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp),
        color = if (selected) color.copy(alpha = if (c.isDark) 0.22f else 0.08f) else c.card,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) color else c.line)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = color))
            Column(Modifier.weight(1f)) {
                Text(l.label, style = MaterialTheme.typography.titleSmall, color = c.ink)
                Text(l.detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            // Barras: cuánto se reduce
            val bars = CompressLevel.entries.indexOf(l) + 1
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (i in 1..3) Box(Modifier.width(6.dp).height((8 + i * 5).dp)
                    .background(if (i <= bars) color else c.line, RoundedCornerShape(2.dp)))
            }
        }
    }
}

/** Antes y después, con el porcentaje ahorrado bien grande. */
@Composable
private fun SavingsCard(r: CompressResult, color: Color) {
    val c = AppTheme.colors
    ToolCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("−${(r.saved * 100).toInt()} %", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = color)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("${formatSize(r.before)} → ${formatSize(r.after)}", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(if (r.images > 0) "${r.images} foto${if (r.images == 1) "" else "s"} reducida${if (r.images == 1) "" else "s"}"
                    else "No había fotos que reducir", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
        for ((label, size) in listOf("Antes" to r.before, "Después" to r.after)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium, color = c.muted)
                Box(Modifier.weight(1f).height(12.dp).background(c.line, RoundedCornerShape(6.dp))) {
                    val frac = if (r.before > 0) (size.toFloat() / r.before).coerceIn(0.02f, 1f) else 1f
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight()
                        .background(if (label == "Antes") c.muted.copy(alpha = 0.5f) else color, RoundedCornerShape(6.dp)))
                }
            }
        }
    }
}
