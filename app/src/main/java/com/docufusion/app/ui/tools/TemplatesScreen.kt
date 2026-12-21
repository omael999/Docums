package com.docufusion.app.ui.tools

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.docufusion.app.AppViewModel
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.LocalFile
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.core.convert.TemplateInfo
import com.docufusion.core.convert.TemplateKind
import com.docufusion.core.convert.Templates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun TemplateKind.docType() = when (this) { TemplateKind.DOC -> DocType.DOCX; TemplateKind.SHEET -> DocType.XLSX; TemplateKind.DECK -> DocType.PPTX }

class TemplatesViewModel(app: Application) : AndroidViewModel(app) {
    val files = app.fileStore
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)

    /** Plantilla vacía de presentación (de los recursos de la app). */
    private fun deckTemplate(): File {
        val ctx = getApplication<Application>()
        val f = File(ctx.cacheDir, "plantilla.pptx")
        if (!f.exists() || f.length() == 0L) ctx.assets.open("plantilla.pptx").use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }

    fun create(t: TemplateInfo, onDone: (LocalFile) -> Unit) = viewModelScope.launch {
        busy = true
        try {
            val out = files.newExportFile(t.fileName)
            withContext(Dispatchers.IO) { Templates.build(t.id, out, deckTemplate()) }
            onDone(LocalFile(out, t.fileName, t.kind.docType()))
        } catch (e: Exception) { error = "No se pudo crear la plantilla: ${e.message}" } finally { busy = false }
    }
}

@Composable
fun TemplatesScreen(app: AppViewModel) {
    val vm: TemplatesViewModel = viewModel()
    val c = AppTheme.colors
    val color = ToolColors.Templates
    var category by remember { mutableStateOf("Todas") }
    var chosen by remember { mutableStateOf<TemplateInfo?>(null) }
    val categories = listOf("Todas") + Templates.all.map { it.category }.distinct()
    ToolPage("Plantillas", color, Icons.Filled.AutoAwesome, "Empieza con una plantilla",
        "Documentos con buen diseño, listos para rellenar con tus datos.", onBack = { app.back() },
        busy = vm.busy, busyText = "Creando el documento…") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (cat in categories) FilterChip(category == cat, { category = cat }, label = { Text(cat) }, shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color, selectedLabelColor = Color.White))
        }
        val shown = Templates.all.filter { category == "Todas" || it.category == category }
        for (row in shown.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (t in row) TemplateCard(t, Modifier.weight(1f)) { chosen = t }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        Text("Los textos entre [corchetes] son ejemplos: tócalos y escribe los tuyos.",
            style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
    chosen?.let { t ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(t.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TemplatePreview(t, Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TypeBadge(t.kind.docType(), size = 24)
                        Text("  ${t.subtitle}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    chosen = null
                    vm.create(t) { f -> app.openLocal(f, "De plantilla") }
                }, colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) { Text("Usar plantilla") }
            },
            dismissButton = { TextButton(onClick = { chosen = null }) { Text("Cancelar") } },
        )
    }
    ErrorDialog(vm.error) { vm.error = null }
}

@Composable
private fun TemplateCard(t: TemplateInfo, modifier: Modifier, onClick: () -> Unit) {
    val c = AppTheme.colors
    Surface(onClick = onClick, color = c.card, shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line), modifier = modifier.semantics { contentDescription = "Plantilla ${t.title}" }) {
        Column {
            Box(Modifier.fillMaxWidth().background(c.workspace).padding(12.dp), contentAlignment = Alignment.Center) {
                TemplatePreview(t, Modifier.fillMaxWidth())
            }
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(t.kind.docType(), size = 18)
                    Text(t.title, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1)
                }
                Text(t.subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 2)
            }
        }
    }
}

/** Miniatura dibujada de la plantilla (página A4 o diapositiva 16:9) con sus colores y su estructura. */
@Composable
fun TemplatePreview(t: TemplateInfo, modifier: Modifier = Modifier) {
    val accent = Color(android.graphics.Color.parseColor("#" + t.accent))
    val ratio = if (t.kind == TemplateKind.DECK) 16f / 9f else 0.72f
    val shape = RoundedCornerShape(if (t.kind == TemplateKind.DECK) 6.dp else 4.dp)
    Box(modifier.aspectRatio(ratio).clip(shape).background(Color.White).border(1.dp, Color(0x22000000), shape)) {
        Canvas(Modifier.fillMaxSize()) {
            when (t.id) {
                "cv" -> drawCv(accent)
                "carta" -> drawLetter(accent)
                "acta" -> drawMinutes(accent)
                "informe" -> drawReport(accent)
                "factura" -> drawSheet(accent, invoice = true)
                "presupuesto" -> drawSheet(accent, invoice = false)
                "proyecto" -> drawDeck(accent, Color(0xFF2A1F3D), school = true)
                else -> drawDeck(accent, Color(0xFF1E2A38), school = false)
            }
        }
    }
}

private val Gray = Color(0xFFCBD3DB)
private val Dark = Color(0xFF6B7682)

private fun DrawScope.bar(x: Float, y: Float, w: Float, h: Float, color: Color) =
    drawRoundRect(color, Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), CornerRadius(h * size.height / 2))

private fun DrawScope.lines(x: Float, y: Float, w: Float, n: Int, step: Float = 0.032f, color: Color = Gray) {
    for (i in 0 until n) bar(x, y + i * step, if (i == n - 1) w * 0.6f else w, 0.011f, color)
}

private fun DrawScope.drawCv(a: Color) {
    bar(0.1f, 0.07f, 0.55f, 0.04f, a)
    bar(0.1f, 0.135f, 0.35f, 0.018f, Dark)
    bar(0.1f, 0.17f, 0.8f, 0.012f, Gray)
    drawRect(a, Offset(0.1f * size.width, 0.2f * size.height), Size(0.8f * size.width, 1.5f))
    var y = 0.24f
    for (s in 0 until 4) {
        bar(0.1f, y, 0.22f, 0.016f, a)
        drawRect(Gray, Offset(0.1f * size.width, (y + 0.025f) * size.height), Size(0.8f * size.width, 1f))
        lines(0.1f, y + 0.045f, 0.8f, if (s == 1) 5 else 3)
        y += if (s == 1) 0.24f else 0.15f
    }
}

private fun DrawScope.drawLetter(a: Color) {
    bar(0.55f, 0.07f, 0.35f, 0.022f, a); bar(0.6f, 0.105f, 0.3f, 0.012f, Gray)
    bar(0.6f, 0.17f, 0.3f, 0.012f, Dark)
    lines(0.1f, 0.24f, 0.3f, 3)
    bar(0.1f, 0.36f, 0.45f, 0.014f, Dark)
    lines(0.1f, 0.42f, 0.8f, 4); lines(0.1f, 0.57f, 0.8f, 4); lines(0.1f, 0.72f, 0.8f, 2)
    drawRect(Dark, Offset(0.1f * size.width, 0.86f * size.height), Size(0.3f * size.width, 1f))
    bar(0.1f, 0.88f, 0.22f, 0.014f, a)
}

private fun DrawScope.drawMinutes(a: Color) {
    bar(0.1f, 0.07f, 0.5f, 0.035f, a); bar(0.1f, 0.12f, 0.35f, 0.014f, Gray)
    drawRect(a, Offset(0.1f * size.width, 0.15f * size.height), Size(0.8f * size.width, 1.5f))
    table(0.1f, 0.18f, 0.8f, 2, 4, a, header = false)
    bar(0.1f, 0.3f, 0.2f, 0.014f, a); lines(0.14f, 0.335f, 0.5f, 3)
    bar(0.1f, 0.45f, 0.24f, 0.014f, a); lines(0.14f, 0.485f, 0.5f, 3)
    bar(0.1f, 0.6f, 0.18f, 0.014f, a); table(0.1f, 0.635f, 0.8f, 4, 3, a, header = true)
}

private fun DrawScope.drawReport(a: Color) {
    bar(0.1f, 0.38f, 0.72f, 0.05f, a); bar(0.1f, 0.45f, 0.45f, 0.022f, Dark)
    drawRect(a, Offset(0.1f * size.width, 0.5f * size.height), Size(0.8f * size.width, 1.5f))
    for (i in 0 until 4) { bar(0.1f, 0.58f + i * 0.035f, 0.14f, 0.012f, Dark); bar(0.26f, 0.58f + i * 0.035f, 0.3f, 0.012f, Gray) }
    drawRect(a, Offset(0f, 0f), Size(0.04f * size.width, size.height))
}

private fun DrawScope.table(x: Float, y: Float, w: Float, rows: Int, cols: Int, a: Color, header: Boolean, rh: Float = 0.04f) {
    for (r in 0 until rows) {
        val top = y + r * rh
        if (header && r == 0) drawRect(a, Offset(x * size.width, top * size.height), Size(w * size.width, rh * size.height))
        else if (r % 2 == 0) drawRect(a.copy(alpha = 0.08f), Offset(x * size.width, top * size.height), Size(w * size.width, rh * size.height))
        drawRect(Gray, Offset(x * size.width, (top + rh) * size.height), Size(w * size.width, 1f))
    }
    for (cI in 1 until cols) drawRect(Gray, Offset((x + w * cI / cols) * size.width, y * size.height), Size(1f, rows * rh * size.height))
}

private fun DrawScope.drawSheet(a: Color, invoice: Boolean) {
    drawRect(a, Offset(0.08f * size.width, 0.06f * size.height), Size(0.84f * size.width, 0.06f * size.height))
    bar(0.12f, 0.08f, 0.3f, 0.02f, Color.White)
    if (invoice) {
        lines(0.08f, 0.16f, 0.35f, 3); lines(0.6f, 0.16f, 0.32f, 3)
        table(0.08f, 0.32f, 0.84f, 9, 4, a, header = true)
        bar(0.56f, 0.72f, 0.18f, 0.012f, Dark); bar(0.56f, 0.75f, 0.18f, 0.012f, Dark)
        drawRect(a, Offset(0.52f * size.width, 0.78f * size.height), Size(0.4f * size.width, 0.04f * size.height))
    } else {
        table(0.08f, 0.17f, 0.84f, 4, 2, a, header = true)
        table(0.08f, 0.37f, 0.84f, 9, 4, Color(0xFFC62828), header = true)
        drawRect(a, Offset(0.08f * size.width, 0.77f * size.height), Size(0.84f * size.width, 0.045f * size.height))
    }
}

private fun DrawScope.drawDeck(a: Color, bg: Color, school: Boolean) {
    drawRect(bg)
    if (school) bar(0.07f, 0.24f, 0.3f, 0.05f, Color.White.copy(alpha = 0.5f))
    bar(0.07f, 0.36f, 0.7f, 0.11f, Color.White)
    bar(0.07f, 0.52f, 0.5f, 0.06f, Color.White.copy(alpha = 0.55f))
    bar(0.07f, 0.66f, 0.12f, 0.025f, a)
    bar(0.07f, 0.74f, 0.4f, 0.04f, Color.White.copy(alpha = 0.35f))
    drawCircle(a.copy(alpha = 0.5f), radius = size.height * 0.45f, center = Offset(size.width * 1.02f, size.height * 0.95f))
    drawCircle(a, radius = size.height * 0.22f, center = Offset(size.width * 0.9f, size.height * 0.18f))
}
