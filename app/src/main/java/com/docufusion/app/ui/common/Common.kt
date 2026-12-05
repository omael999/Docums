package com.docufusion.app.ui.common

import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import android.app.Application
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docufusion.app.fileStore
import com.docufusion.app.io.DocType
import com.docufusion.app.io.Mime
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.Fira
import com.docufusion.app.ui.theme.badge
import com.docufusion.app.ui.theme.color
import com.docufusion.app.ui.theme.foldShape
import com.docufusion.app.ui.theme.sheetShape
import com.docufusion.app.ui.theme.tone
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Insignia del tipo de documento (W azul, PDF rojo, P naranja…), como el logotipo de Office. */
@Composable
fun TypeBadge(type: DocType, modifier: Modifier = Modifier, size: Int = 28) {
    Box(
        modifier.size(size.dp).background(type.color(), RoundedCornerShape((size * 0.24f).dp)),
        contentAlignment = Alignment.Center,
    ) {
        val label = type.badge()
        Text(label, color = Color.White, fontFamily = Fira, fontWeight = FontWeight.Bold,
            fontSize = (if (label.length > 1) size * 0.32f else size * 0.52f).sp, maxLines = 1)
    }
}

/**
 * Vista previa cuadrada de un documento: una "hoja" con la esquina doblada.
 * Muestra la miniatura real si existe; si no, la inicial sobre el color del tipo.
 */
@Composable
fun DocSheet(name: String, type: DocType, thumb: Bitmap?, modifier: Modifier = Modifier, size: Int = 56) {
    val c = AppTheme.colors
    val shape = remember { sheetShape() }
    Box(modifier.size(size.dp)) {
        if (thumb != null) {
            Image(
                thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape).background(Color.White)
                    .border(1.dp, c.line, shape),
            )
        } else {
            Box(
                Modifier.fillMaxSize().clip(shape)
                    .background(type.color().copy(alpha = if (c.isDark) 0.26f else 0.14f))
                    .border(1.dp, type.color().copy(alpha = 0.35f), shape),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.trim().firstOrNull()?.uppercase() ?: "?", color = type.tone(),
                    style = MaterialTheme.typography.headlineSmall)
            }
        }
        // Esquina doblada con el color del tipo
        Box(Modifier.fillMaxSize().clip(remember { foldShape() }).background(type.color()))
    }
}

/** Hora al estilo WhatsApp: "14:32", "Ayer", "lunes" o "03/12/26". */
fun chatTime(millis: Long): String {
    val now = System.currentTimeMillis()
    return when {
        DateUtils.isToday(millis) -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
        DateUtils.isToday(millis + DateUtils.DAY_IN_MILLIS) -> "Ayer"
        now - millis < 6 * DateUtils.DAY_IN_MILLIS -> SimpleDateFormat("EEEE", Locale("es")).format(Date(millis))
        else -> SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(millis))
    }
}

@Composable
fun ErrorDialog(message: String?, title: String = "Algo salió mal", onDismiss: () -> Unit) {
    if (message == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Aceptar") } },
        title = { Text(title) },
        text = { Text(message) },
    )
}

@Composable
fun BusyOverlay(visible: Boolean, text: String = "Procesando…", progress: Float? = null) {
    if (!visible) return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        Card(Modifier.padding(32.dp)) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (progress == null) CircularProgressIndicator()
                else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text(text, Modifier.padding(top = 16.dp), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
fun PasswordDialog(title: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Contraseña necesaria") },
        text = {
            Column {
                Text("\"$title\" está protegido. Escribe su contraseña:")
                OutlinedTextField(
                    pw, { pw = it }, singleLine = true, modifier = Modifier.padding(top = 12.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(pw) }, enabled = pw.isNotEmpty()) { Text("Abrir") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/**
 * Tarjeta de resultado: guardar donde el usuario quiera, compartir o abrir.
 */
@Composable
fun ResultCard(
    file: File,
    type: DocType,
    title: String = "¡Listo!",
    onOpenHere: (() -> Unit)? = null,
    openHereLabel: String = "Abrir aquí",
) {
    val context = LocalContext.current
    val store = (context.applicationContext as Application).fileStore
    val scope = rememberCoroutineScope()
    var savedMsg by remember { mutableStateOf<String?>(null) }
    val mime = Mime.of(type)
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        if (uri != null) scope.launch {
            savedMsg = runCatching { store.exportTo(file, uri); "Guardado correctamente" }
                .getOrElse { "No se pudo guardar: ${it.message}" }
        }
    }
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = type.color().copy(alpha = if (AppTheme.colors.isDark) 0.14f else 0.07f)),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary)
                Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TypeBadge(type)
                Text("${file.name}  ·  ${formatSize(file.length())}", Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { saver.launch(file.name) }) {
                    Icon(Icons.Filled.Save, null); Text(" Guardar")
                }
                FilledTonalButton(onClick = { context.startActivity(store.shareIntent(listOf(file), mime)) }) {
                    Icon(Icons.Filled.Share, null); Text(" Compartir")
                }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onOpenHere != null) OutlinedButton(onClick = onOpenHere) { Text(openHereLabel) }
                TextButton(onClick = { runCatching { context.startActivity(store.viewIntent(file, mime)) } }) {
                    Icon(Icons.Filled.OpenInNew, null); Text(" Otra app")
                }
            }
            savedMsg?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.secondary) }
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1048576.0)
}

/** Convierte "1-3, 5, 8-9" en índices de página (desde 0). */
fun parsePageRanges(text: String, pageCount: Int): List<Int>? {
    val out = ArrayList<Int>()
    for (part in text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
        val r = part.split('-').map { it.trim() }
        val a = r[0].toIntOrNull() ?: return null
        val b = if (r.size > 1) r[1].toIntOrNull() ?: return null else a
        if (a < 1 || b > pageCount || a > b) return null
        for (i in a..b) out.add(i - 1)
    }
    return out.takeIf { it.isNotEmpty() }
}

/** En pantallas con barra superior de color, los iconos de la barra de estado (hora, batería) van en blanco. */
@Composable
fun WhiteStatusBarIcons() {
    val view = androidx.compose.ui.platform.LocalView.current
    if (view.isInEditMode) return
    androidx.compose.runtime.DisposableEffect(Unit) {
        var ctx = view.context
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
        val window = (ctx as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose { if (previous != null) controller.isAppearanceLightStatusBars = previous }
    }
}

/**
 * En tablets y con el teléfono en horizontal, el contenido no pasa de un ancho cómodo
 * y queda centrado (en un teléfono en vertical ocupa todo el ancho, como siempre).
 */
fun Modifier.readable(max: androidx.compose.ui.unit.Dp = 840.dp): Modifier =
    this.fillMaxWidth().wrapContentWidth(androidx.compose.ui.Alignment.CenterHorizontally)
        .widthIn(max = max).fillMaxWidth()

/**
 * Zoom con dos dedos. Solo actúa cuando hay dos o más dedos en la pantalla: con uno se sigue
 * desplazando, tocando y escribiendo como siempre.
 */
fun Modifier.pinchZoom(zoom: () -> Float, min: Float = 0.5f, max: Float = 3f, onZoom: (Float) -> Unit): Modifier =
    this.pointerInput(min, max) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    val z = event.calculateZoom()
                    if (z != 1f && !z.isNaN()) onZoom((zoom() * z).coerceIn(min, max))
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
