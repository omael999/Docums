package com.docufusion.app.ui.home

import androidx.compose.foundation.layout.fillMaxHeight
import com.docufusion.app.ui.common.readable
import android.Manifest
import android.app.Application
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.docufusion.app.AppViewModel
import com.docufusion.app.io.DocType
import com.docufusion.app.io.PhoneDoc
import com.docufusion.app.io.Preview
import com.docufusion.app.io.RecentDoc
import com.docufusion.app.phoneFiles
import com.docufusion.app.preloader
import com.docufusion.app.ui.common.DocSheet
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.common.chatTime
import com.docufusion.app.ui.common.formatSize
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.color
import com.docufusion.app.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class PhoneFilter(val label: String, val type: DocType?) {
    ALL("Todos", null), WORD("Escribe", DocType.DOCX), PDF("PDF", DocType.PDF),
    PPT("Presenta", DocType.PPTX), XLS("Calcula", DocType.XLSX),
}

/** Los Word, PDF, PowerPoint y Excel que ya están en el teléfono, listos para editar. */
@Composable
fun PhoneTab(app: AppViewModel, query: String) {
    val c = AppTheme.colors
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val phone = application.phoneFiles
    val pre = application.preloader
    val items by phone.items.collectAsState()
    val scanning by phone.scanning.collectAsState()
    val previews by pre.previews.collectAsState()
    var access by remember { mutableStateOf(phone.hasAccess()) }
    var resumes by remember { mutableIntStateOf(0) }

    // Al volver de Ajustes (o de editar un documento) se comprueba el permiso y se actualiza la lista.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { access = phone.hasAccess(); resumes++ }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(access, resumes) { if (access) phone.refresh(force = true) }

    val askLegacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = phone.hasAccess()
    }
    if (!access) {
        AccessRequest {
            if (Build.VERSION.SDK_INT >= 30) runCatching { context.startActivity(phone.accessSettingsIntent()) }
            else askLegacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
        return
    }

    var filter by remember { mutableStateOf(PhoneFilter.ALL) }
    val searched = items.filter { query.isBlank() || it.name.contains(query, true) || it.folder.contains(query, true) }
    val shown = searched.filter { filter.type == null || it.type == filter.type }

    // Precarga las vistas previas (extracto y miniatura) de los primeros documentos visibles.
    LaunchedEffect(shown.take(20).map { it.path }) {
        pre.warm(shown.take(20).map { RecentDoc(it.path, it.name, it.type, it.path, null, it.modified, "") }, deep = false)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (f in PhoneFilter.entries) {
                val n = searched.count { f.type == null || it.type == f.type }
                FilterChip(
                    selected = filter == f, onClick = { filter = f }, shape = CircleShape,
                    label = { Text(if (n > 0 && f != PhoneFilter.ALL) "${f.label} $n" else f.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        labelColor = c.muted,
                    ),
                    border = if (filter == f) null else FilterChipDefaults.filterChipBorder(enabled = true, selected = false, borderColor = c.line),
                )
            }
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.brand, trackColor = c.line)
        else Spacer(Modifier.height(2.dp))

        if (shown.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text(
                    when {
                        scanning -> "Buscando documentos…"
                        items.isEmpty() -> "No hay documentos en el teléfono"
                        else -> "Nada coincide con la búsqueda"
                    },
                    style = MaterialTheme.typography.titleLarge, color = c.ink, textAlign = TextAlign.Center,
                )
                if (!scanning) Text(
                    if (items.isEmpty()) "Cuando descargues o recibas un documento, PDF, presentación u hoja de cálculo aparecerá aquí."
                    else "Prueba con otro nombre o cambia el filtro.",
                    Modifier.padding(top = 8.dp), color = c.muted, style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        } else LazyColumn(Modifier.fillMaxHeight().readable(), contentPadding = PaddingValues(bottom = 24.dp)) {
            var lastGroup: String? = null
            for (d in shown) {
                val g = dayGroup(d.modified)
                if (g != lastGroup) {
                    lastGroup = g
                    item(key = "g-$g") {
                        Text(g, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.titleSmall, color = c.muted)
                    }
                }
                item(key = d.path) { PhoneRow(d, previews[d.path]) { app.openPhone(d) } }
            }
        }
    }
}

@Composable
private fun PhoneRow(d: PhoneDoc, preview: Preview?, onClick: () -> Unit) {
    val c = AppTheme.colors
    Column(Modifier.background(d.type.color().copy(alpha = c.rowTint))) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val thumb by produceState<android.graphics.Bitmap?>(null, preview?.thumb) {
                value = preview?.thumb?.let { f -> withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } }
            }
            DocSheet(d.name, d.type, thumb)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
                Text(d.name, style = MaterialTheme.typography.titleMedium, color = c.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${d.folder}, ${formatSize(d.size)}", Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodyMedium, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                preview?.snippet?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted.copy(alpha = 0.85f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(chatTime(d.modified), style = MaterialTheme.typography.labelSmall, color = d.type.tone())
                Spacer(Modifier.height(8.dp))
                TypeBadge(d.type, size = 26)
            }
        }
        HorizontalDivider(Modifier.padding(start = 90.dp), color = c.line)
    }
}

/** Explica para qué se necesita el acceso y lleva a Ajustes con un toque. */
@Composable
private fun AccessRequest(onAllow: () -> Unit) {
    val c = AppTheme.colors
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(170.dp, 120.dp)) {
            DocSheet("Hoja", DocType.XLSX, null, Modifier.align(Alignment.CenterStart).rotate(-14f), size = 66)
            DocSheet("Informe", DocType.PDF, null, Modifier.align(Alignment.CenterEnd).rotate(12f), size = 66)
            DocSheet("Carta", DocType.DOCX, null, Modifier.align(Alignment.Center), size = 82)
        }
        Spacer(Modifier.height(20.dp))
        Text("Edita los documentos de tu teléfono", style = MaterialTheme.typography.titleLarge, color = c.ink,
            textAlign = TextAlign.Center)
        Text(
            "Permite el acceso a los archivos para ver aquí tus documentos, PDF, presentaciones y hojas de cálculo de Descargas, WhatsApp y otras carpetas, y guardar los cambios en el mismo archivo.",
            Modifier.padding(top = 8.dp), color = c.muted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        )
        Button(onClick = onAllow, modifier = Modifier.padding(top = 20.dp).fillMaxWidth(0.8f),
            colors = ButtonDefaults.buttonColors(containerColor = c.brand, contentColor = c.onBrand)) {
            Text("Permitir acceso a los archivos")
        }
        if (Build.VERSION.SDK_INT >= 30) Text(
            "En Ajustes, activa \"Permitir acceso para administrar todos los archivos\" y vuelve.",
            Modifier.padding(top = 10.dp).clickable(onClick = onAllow), color = c.muted,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
    }
    }
}
