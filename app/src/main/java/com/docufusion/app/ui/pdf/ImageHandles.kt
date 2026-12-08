package com.docufusion.app.ui.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.docufusion.core.pdf.ImgGeom
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val HANDLE = Color(0xFF1A73E8)

/** Escala desde una esquina ([sx], [sy] = ±1) o un lado (uno de los dos en 0); la esquina o el lado opuesto no se mueve. */
internal fun resize(g: ImgGeom, sx: Int, sy: Int, dx: Float, dy: Float, keepAspect: Boolean): ImgGeom {
    val a = Math.toRadians(g.rot.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
    val lx = dx * c + dy * s; val ly = -dx * s + dy * c
    var nw = g.w + sx * lx; var nh = g.h + sy * ly
    if (keepAspect && sx != 0 && sy != 0) {
        val k = 1f + (sx * lx * g.w + sy * ly * g.h) / (g.w * g.w + g.h * g.h)
        nw = g.w * k; nh = g.h * k
    }
    val min = 8f
    if (nw < min) { if (keepAspect && sy != 0) nh *= min / nw; nw = min }
    if (nh < min) { if (keepAspect && sx != 0) nw *= min / nh; nh = min }
    if (sx == 0) nw = g.w
    if (sy == 0) nh = g.h
    val mx = sx * (nw - g.w) / 2; val my = sy * (nh - g.h) / 2
    return g.copy(cx = g.cx + mx * c - my * s, cy = g.cy + mx * s + my * c, w = nw, h = nh)
}

/** Giro con imán en 0°, 90°, 180° y 270°. */
internal fun snapAngle(deg: Float): Float {
    var d = ((deg % 360f) + 360f) % 360f
    for (t in listOf(0f, 90f, 180f, 270f, 360f)) if (abs(d - t) < 5f) d = t % 360f
    return d
}

/**
 * Controladores de una imagen seleccionada, como en Word: arrastrarla para moverla, las esquinas para
 * cambiar el tamaño (sin deformarla), los lados para estirarla y el círculo de arriba para girarla.
 * [geom] en puntos de la página; [ptToPx] convierte a píxeles de la vista.
 */
@Composable
fun ImageHandles(
    geom: ImgGeom, ptToPx: Float, pageWPx: Float,
    onLive: (ImgGeom) -> Unit, onCommit: (ImgGeom) -> Unit,
    onDelete: () -> Unit, onDone: () -> Unit, onMore: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    // Estado durante el gesto (los eventos llegan más rápido que la recomposición)
    val st = remember { object { var g = geom; var p = Offset.Zero; var dragging = false } }
    if (!st.dragging) st.g = geom
    val live by rememberUpdatedState(onLive)
    val commit by rememberUpdatedState(onCommit)
    fun px(v: Float) = v * ptToPx
    val g = geom
    val handlePx = with(density) { 30.dp.toPx() }
    val rotGapPt = with(density) { 30.dp.toPx() } / ptToPx

    // Marco girado
    Canvas(Modifier.size(with(density) { 1.dp })) {
        val cs = g.corners()
        val path = Path().apply {
            moveTo(px(cs[0].first), px(cs[0].second)); for (i in 1..3) lineTo(px(cs[i].first), px(cs[i].second)); close()
        }
        drawPath(path, HANDLE, style = Stroke(width = 1.5.dp.toPx()))
        // Línea hacia el controlador de giro
        val a = Math.toRadians(g.rot.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val topX = g.cx + (g.h / 2) * s; val topY = g.cy - (g.h / 2) * c
        val rx = g.cx + (g.h / 2 + rotGapPt) * s; val ry = g.cy - (g.h / 2 + rotGapPt) * c
        drawLine(HANDLE, Offset(px(topX), px(topY)), Offset(px(rx), px(ry)), strokeWidth = 1.5.dp.toPx())
    }

    // Cuerpo: arrastrar para mover
    Box(Modifier
        .offset { IntOffset(px(g.cx - g.w / 2).roundToInt(), px(g.cy - g.h / 2).roundToInt()) }
        .size(with(density) { px(g.w).toDp() }, with(density) { px(g.h).toDp() })
        .semantics { contentDescription = "Imagen seleccionada" }
        .pointerInput(Unit) { detectTapGestures { } }   // tocarla no la deselecciona
        .pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { st.dragging = true },
                onDragEnd = { st.dragging = false; commit(st.g) },
                onDragCancel = { st.dragging = false; commit(st.g) },
            ) { ch, d -> ch.consume(); st.g = st.g.copy(cx = st.g.cx + d.x / ptToPx, cy = st.g.cy + d.y / ptToPx); live(st.g) }
        }
        .graphicsLayer { rotationZ = g.rot })

    @Composable
    fun Handle(xPt: Float, yPt: Float, label: String, round: Boolean, onDrag: (Offset) -> Unit, onStart: () -> Unit = {}) {
        val drag by rememberUpdatedState(onDrag)
        val start by rememberUpdatedState(onStart)
        Box(Modifier
            .offset { IntOffset((px(xPt) - handlePx / 2).roundToInt(), (px(yPt) - handlePx / 2).roundToInt()) }
            .size(30.dp)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { } }
            .pointerInput(label) {
                detectDragGestures(
                    onDragStart = { st.dragging = true; start() },
                    onDragEnd = { st.dragging = false; commit(st.g) },
                    onDragCancel = { st.dragging = false; commit(st.g) },
                ) { ch, d -> ch.consume(); drag(d) }
            },
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(if (round) 14.dp else 11.dp).background(Color.White, if (round) CircleShape else RoundedCornerShape(2.dp))
                .border(2.dp, HANDLE, if (round) CircleShape else RoundedCornerShape(2.dp)))
        }
    }

    // Esquinas (mantienen la proporción) y lados (estiran)
    val cs = g.corners()
    val cornerSigns = listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)
    cs.forEachIndexed { i, (x, y) ->
        val (sx, sy) = cornerSigns[i]
        Handle(x, y, "Cambiar tamaño", round = true, onDrag = { d ->
            st.g = resize(st.g, sx, sy, d.x / ptToPx, d.y / ptToPx, keepAspect = true); live(st.g)
        })
    }
    val sides = listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)
    for ((sx, sy) in sides) {
        val a = Math.toRadians(g.rot.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val lx = sx * g.w / 2; val ly = sy * g.h / 2
        Handle(g.cx + lx * c - ly * s, g.cy + lx * s + ly * c, "Estirar", round = false, onDrag = { d ->
            st.g = resize(st.g, sx, sy, d.x / ptToPx, d.y / ptToPx, keepAspect = false); live(st.g)
        })
    }
    // Giro
    run {
        val a = Math.toRadians(g.rot.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val rx = g.cx + (g.h / 2 + rotGapPt) * s; val ry = g.cy - (g.h / 2 + rotGapPt) * c
        Handle(rx, ry, "Girar", round = true, onStart = { st.p = Offset(px(rx), px(ry)) }, onDrag = { d ->
            st.p += d
            val ang = Math.toDegrees(atan2((st.p.y - px(st.g.cy)).toDouble(), (st.p.x - px(st.g.cx)).toDouble())).toFloat() + 90f
            st.g = st.g.copy(rot = snapAngle(ang)); live(st.g)
        })
    }

    // Barra de acciones encima de la imagen
    val topPx = cs.minOf { it.second } * ptToPx - with(density) { 96.dp.toPx() }
    val barY = if (topPx < 0f) cs.maxOf { it.second } * ptToPx + with(density) { 40.dp.toPx() } else topPx
    val barW = with(density) { (if (onMore != null) 196 else 148).dp.toPx() }
    val barX = (px(g.cx) - barW / 2).coerceIn(0f, max(0f, pageWPx - barW))
    Surface(Modifier.offset { IntOffset(barX.roundToInt(), barY.roundToInt()) }.pointerInput(Unit) { detectTapGestures { } },
        shape = RoundedCornerShape(14.dp), shadowElevation = 6.dp, color = Color.White) {
        Row(Modifier.padding(horizontal = 2.dp)) {
            IconButton(onClick = { commit(st.g.copy(rot = snapAngle(st.g.rot + 90f))) }) { Icon(Icons.Filled.RotateRight, "Girar 90°", tint = HANDLE) }
            if (onMore != null) IconButton(onClick = onMore) { Icon(Icons.Filled.Tune, "Ajustar medidas", tint = HANDLE) }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Eliminar imagen", tint = Color(0xFFC62828)) }
            IconButton(onClick = onDone) { Icon(Icons.Filled.Check, "Listo", tint = HANDLE) }
        }
    }
}
