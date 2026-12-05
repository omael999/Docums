package com.docufusion.app.ui.viewer

import android.media.MediaPlayer
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.tone
import com.docufusion.core.office.AnimEffect
import com.docufusion.core.office.AnimTrigger
import com.docufusion.core.office.Animation
import com.docufusion.core.office.Slide
import com.docufusion.core.office.SlideItem
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ reproducción de animaciones en la presentación

/**
 * Qué se ve de cada objeto tras [revealed] clics, como en la presentación de PowerPoint.
 * Cada "Al hacer clic" empieza un paso; "Con la anterior" y "Después de la anterior" van en el mismo paso.
 */
class SlidePlayback(private val anims: List<Animation>, val revealed: Int) {
    class Control(val visible: Boolean, val enter: EnterTransition, val exit: ExitTransition, val emphasis: Animation?, val emphasisKey: Int)

    private val group = IntArray(anims.size)
    private val start = IntArray(anims.size)
    val steps: Int

    init {
        var g = -1; var stepStart = 0; var stepEnd = 0
        anims.forEachIndexed { i, a ->
            when {
                g < 0 || a.trigger == AnimTrigger.ON_CLICK -> { g++; stepStart = 0; stepEnd = 0 }
                a.trigger == AnimTrigger.AFTER_PREVIOUS -> stepStart = stepEnd
            }
            group[i] = g; start[i] = stepStart + a.delayMs
            stepEnd = maxOf(stepEnd, start[i] + a.durationMs)
        }
        steps = g + 1
    }

    companion object {
        /** Pasos que se muestran al llegar a la diapositiva (si la primera animación no espera un clic, arranca sola). */
        fun initial(anims: List<Animation>): Int = if (anims.isNotEmpty() && anims.first().trigger != AnimTrigger.ON_CLICK) 1 else 0
    }

    fun control(shapeId: String?): Control? {
        if (shapeId == null) return null
        val mine = anims.indices.filter { anims[it].shapeId == shapeId && anims[it].effect != null }
        if (mine.isEmpty()) return null
        var visible = anims[mine.first()].effect!!.cls != "entr"
        var enter: EnterTransition = EnterTransition.None
        var exit: ExitTransition = ExitTransition.None
        var emphasis: Animation? = null
        for (i in mine) {
            if (group[i] >= revealed) break
            val a = anims[i]; val e = a.effect!!
            val spec = tween<Float>(a.durationMs, delayMillis = start[i])
            when (e.cls) {
                "entr" -> {
                    visible = true
                    enter = when (e) {
                        AnimEffect.FADE -> fadeIn(spec)
                        AnimEffect.FLY_IN -> slideInVertically(tween(a.durationMs, start[i])) { it * 3 }
                        AnimEffect.ZOOM -> scaleIn(spec) + fadeIn(spec)
                        AnimEffect.WIPE -> expandVertically(tween(a.durationMs, start[i]), expandFrom = Alignment.Bottom)
                        AnimEffect.SPLIT -> expandHorizontally(tween(a.durationMs, start[i]), expandFrom = Alignment.CenterHorizontally)
                        else -> fadeIn(tween(1, start[i]))
                    }
                }
                "exit" -> {
                    visible = false
                    exit = when (e) {
                        AnimEffect.FADE_OUT -> fadeOut(spec)
                        AnimEffect.FLY_OUT -> slideOutVertically(tween(a.durationMs, start[i])) { it * 3 }
                        else -> fadeOut(tween(1, start[i]))
                    }
                }
                else -> if (group[i] == revealed - 1) emphasis = a
            }
        }
        return Control(visible, enter, exit, emphasis, if (emphasis != null) revealed else 0)
    }
}

// ------------------------------------------------------------------ panel de animaciones

private fun itemLabel(item: SlideItem): String = when (item) {
    is SlideItem.Text -> item.wordArt?.let { "WordArt: ${it.text}" } ?: item.plainText.ifBlank { item.hint ?: "Cuadro de texto" }
    is SlideItem.Picture -> "Imagen"
    is SlideItem.Media -> if (item.video) "Vídeo" else "Audio"
    else -> "Objeto"
}

private fun itemId(item: SlideItem): String? = when (item) {
    is SlideItem.Text -> item.shapeId; is SlideItem.Picture -> item.shapeId; is SlideItem.Media -> item.shapeId; else -> null
}

/** Panel de animaciones de una diapositiva, como el de PowerPoint: lista ordenada, añadir, cambiar y quitar. */
@Composable
fun AnimationsDialog(vm: ViewerViewModel, slideIndex: Int, startAdding: Boolean, onDismiss: () -> Unit, onPreview: () -> Unit) {
    val slide by produceState<Slide?>(null, slideIndex, vm.version) { value = vm.slide(slideIndex) }
    var editing by remember { mutableStateOf<Int?>(if (startAdding) -1 else null) }   // -1 = nueva
    val s = slide
    val objects = s?.items?.mapNotNull { i -> itemId(i)?.let { it to itemLabel(i) } }.orEmpty()
    val names = objects.toMap()
    val anims = s?.animations.orEmpty()
    val tone = DocType.PPTX.tone()
    val e = editing
    if (e != null && s != null) {
        AnimationEditor(objects, anims.getOrNull(e), onDismiss = { editing = null }) { a ->
            val list = anims.toMutableList()
            if (e in list.indices) list[e] = a else list += a
            vm.setAnimations(slideIndex, list); editing = null
        }
        return
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Animaciones · diapositiva ${slideIndex + 1}") }, text = {
        Column {
            if (s == null) Text("Cargando…")
            else if (anims.isEmpty()) Text("Esta diapositiva no tiene animaciones. Añade una para que un texto, una imagen o un vídeo entre, destaque o salga al hacer clic.",
                style = MaterialTheme.typography.bodyMedium, color = AppTheme.colors.muted)
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(anims) { i, a ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).background(tone.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = tone, style = MaterialTheme.typography.labelMedium)
                        }
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(a.effect?.label ?: "Efecto de PowerPoint", style = MaterialTheme.typography.titleSmall)
                            Text("${names[a.shapeId] ?: "Objeto"}, ${a.trigger.label.lowercase()}, ${"%.1f".format(a.durationMs / 1000f)} s",
                                style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { if (i > 0) vm.setAnimations(slideIndex, anims.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0,
                            modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.KeyboardArrowUp, "Antes") }
                        IconButton(onClick = { if (i < anims.size - 1) vm.setAnimations(slideIndex, anims.toMutableList().apply { add(i + 1, removeAt(i)) }) },
                            enabled = i < anims.size - 1, modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.KeyboardArrowDown, "Después") }
                        IconButton(onClick = { editing = i }, enabled = a.effect != null, modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.Edit, "Cambiar") }
                        IconButton(onClick = { vm.setAnimations(slideIndex, anims.filterIndexed { k, _ -> k != i }) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Filled.Delete, "Quitar", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { editing = -1 }, enabled = objects.isNotEmpty()) { Icon(Icons.Filled.Add, null); Text("Añadir", Modifier.padding(start = 4.dp)) }
                OutlinedButton(onClick = onPreview, enabled = anims.isNotEmpty()) { Icon(Icons.Filled.PlayArrow, null); Text("Ver", Modifier.padding(start = 4.dp)) }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimationEditor(objects: List<Pair<String, String>>, current: Animation?, onDismiss: () -> Unit, onOk: (Animation) -> Unit) {
    var target by remember { mutableStateOf(current?.shapeId ?: objects.firstOrNull()?.first) }
    var effect by remember { mutableStateOf(current?.effect ?: AnimEffect.FADE) }
    var trigger by remember { mutableStateOf(current?.trigger ?: AnimTrigger.ON_CLICK) }
    var duration by remember { mutableStateOf(current?.durationMs ?: 500) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (current == null) "Añadir animación" else "Cambiar animación") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Objeto", style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)
            for ((id, label) in objects) Row(Modifier.fillMaxWidth().clickable { target = id }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.RadioButton(target == id, { target = id })
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            for (group in listOf("Entrada", "Énfasis", "Salida")) {
                Text(group, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (ef in AnimEffect.entries.filter { it.group == group }) FilterChip(effect == ef, { effect = ef }, label = { Text(ef.label) })
                }
            }
            Text("Inicio", Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in AnimTrigger.entries) FilterChip(trigger == t, { trigger = t }, label = { Text(t.label) })
            }
            Text("Duración", Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = AppTheme.colors.muted)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((ms, label) in listOf(250 to "Muy rápida", 500 to "Rápida", 1000 to "Media", 2000 to "Lenta", 3000 to "Muy lenta"))
                    FilterChip(duration == ms, { duration = ms }, label = { Text(label) })
            }
        }
    }, confirmButton = {
        Button(onClick = { target?.let { onOk(Animation(it, effect, trigger, duration)) } }, enabled = target != null) { Text("Aceptar") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

// ------------------------------------------------------------------ reproductor de vídeo y audio

/** Reproduce el vídeo o audio incrustado en la presentación. */
@Composable
fun MediaPlayerDialog(vm: ViewerViewModel, media: SlideItem.Media, onDismiss: () -> Unit) {
    val file by produceState<java.io.File?>(null, media.media) { value = vm.mediaFile(media.media) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (media.video) "Vídeo" else "Audio") }, text = {
        val f = file
        if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (media.video) {
            AndroidView(factory = { ctx ->
                VideoView(ctx).apply {
                    setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                    setVideoPath(f.absolutePath)
                    setOnPreparedListener { start() }
                }
            }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), onRelease = { it.stopPlayback() })
        } else AudioPlayer(f)
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
}

@Composable
private fun AudioPlayer(f: java.io.File) {
    val player = remember(f) { MediaPlayer().apply { runCatching { setDataSource(f.absolutePath); prepare() } } }
    var playing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    DisposableEffect(player) { player.setOnCompletionListener { playing = false; progress = 1f }; onDispose { runCatching { player.release() } } }
    LaunchedEffect(playing) {
        while (playing) {
            progress = runCatching { player.currentPosition.toFloat() / player.duration.coerceAtLeast(1) }.getOrDefault(0f)
            delay(200)
        }
    }
    LaunchedEffect(player) { runCatching { player.start() }; playing = true }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (playing) { player.pause(); playing = false } else { player.start(); playing = true } }) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pausa" else "Reproducir", tint = DocType.PPTX.tone())
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.weight(1f).padding(start = 8.dp), color = DocType.PPTX.tone())
    }
}

@Suppress("unused") private val keep = listOf(Modifier.width(1.dp))
