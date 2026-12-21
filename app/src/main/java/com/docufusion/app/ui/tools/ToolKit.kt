package com.docufusion.app.ui.tools

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.TypeBadge
import com.docufusion.app.ui.common.WhiteStatusBarIcons
import com.docufusion.app.ui.common.formatSize
import com.docufusion.app.ui.common.readable
import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.lerpColor
import com.docufusion.core.pdf.OcrLine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot
import kotlin.math.max

/** Color de cada herramienta nueva (barra, portada e iconos). */
object ToolColors {
    val Scan = Color(0xFF0F6E5C)
    val Ocr = Color(0xFF3949AB)
    val Compress = Color(0xFFC25E00)
    val Convert = Color(0xFF7B4FB8)
    val Templates = Color(0xFFC2185B)
}

/**
 * Marco común de las herramientas: barra del color de la herramienta y una portada con su icono,
 * título y una frase de qué hace. El contenido va debajo, en una columna desplazable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolPage(
    title: String, color: Color, icon: ImageVector, headline: String, description: String,
    onBack: () -> Unit, busy: Boolean = false, busyText: String = "Procesando…", progress: Float? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    WhiteStatusBarIcons()
    val c = AppTheme.colors
    val bar = if (c.isDark) lerpColor(color, Color(0xFF0E151B), 0.45f) else color
    Scaffold(
        containerColor = c.paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = bar, titleContentColor = Color.White,
                    navigationIconContentColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                title = { Text(title) },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                // Portada: degradado del color de la herramienta hacia el fondo
                Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(bar, bar.copy(alpha = 0.55f), c.paper)))) {
                    Row(Modifier.readable().fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 26.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(58.dp).background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center) {
                            Icon(icon, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(headline, style = MaterialTheme.typography.titleLarge, color = Color.White)
                            Text(description, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
                        }
                    }
                }
                Column(Modifier.readable().fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            }
            BusyOverlay(busy, busyText, progress)
        }
    }
}

/** Tarjeta blanca con título de sección. */
@Composable
fun ToolCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = AppTheme.colors
    Surface(modifier.fillMaxWidth(), color = c.card, shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.line)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            content()
        }
    }
}

/** El archivo elegido, con un botón para cambiarlo. */
@Composable
fun ChosenFile(name: String?, type: DocType, detail: String?, emptyText: String, buttonText: String, onPick: () -> Unit) {
    val c = AppTheme.colors
    ToolCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TypeBadge(type, size = 40)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name ?: emptyText, style = MaterialTheme.typography.titleSmall, color = if (name == null) c.muted else c.ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted) }
            }
            OutlinedButton(onClick = onPick) { Text(if (name == null) buttonText else "Cambiar") }
        }
    }
}

/** Paso numerado de "cómo funciona". */
@Composable
fun HowStep(n: Int, text: String, color: Color) {
    val c = AppTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).background(color.copy(alpha = if (c.isDark) 0.3f else 0.12f), CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelLarge, color = color)
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.ink)
    }
}

fun fileDetail(f: File, pages: Int? = null, unit: String = "página"): String =
    listOfNotNull(pages?.let { "$it $unit${if (it == 1) "" else "s"}" }, formatSize(f.length())).joinToString(" · ")

/** La Activity que hospeda la pantalla (para lanzar el escáner). */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ---------------------------------------------------------------------- imágenes y páginas

/** Lee una foto girándola según su orientación EXIF y limitando su lado largo a [maxSide]. */
fun decodePhoto(f: File, maxSide: Int = 2400): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.absolutePath, o)
    if (o.outWidth <= 0) return null
    var sample = 1
    while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val rot = runCatching {
        when (ExifInterface(f.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0
        }
    }.getOrDefault(0)
    val k = minOf(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
    if (rot == 0 && k >= 1f) return bmp
    val m = Matrix().apply { postScale(k, k); postRotate(rot.toFloat()) }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
}

fun rotate(src: Bitmap, degrees: Int): Bitmap {
    if (degrees % 360 == 0) return src
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
}

/**
 * Endereza una hoja fotografiada: lleva el cuadrilátero [q] (esquinas en fracciones de la imagen:
 * arriba-izquierda, arriba-derecha, abajo-derecha, abajo-izquierda) a un rectángulo.
 */
fun warpQuad(src: Bitmap, q: List<PointF>): Bitmap {
    val p = q.map { PointF(it.x * src.width, it.y * src.height) }
    fun d(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)
    val w = max(d(p[0], p[1]), d(p[3], p[2])).toInt().coerceIn(16, 4000)
    val h = max(d(p[0], p[3]), d(p[1], p[2])).toInt().coerceIn(16, 4000)
    val m = Matrix()
    m.setPolyToPoly(floatArrayOf(p[0].x, p[0].y, p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y), 0,
        floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
    return out
}

/** Filtros del escáner. */
enum class ScanFilter(val label: String) { ORIGINAL("Original"), ENHANCED("Mejorada"), GRAY("Gris"), BW("Blanco y negro") }

fun ScanFilter.matrix(): ColorMatrix? {
    fun contrast(k: Float, bright: Float, sat: Float) = ColorMatrix().apply {
        setSaturation(sat)
        val t = (-0.5f * k + 0.5f) * 255f + bright
        postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, t, 0f, k, 0f, 0f, t, 0f, 0f, k, 0f, t, 0f, 0f, 0f, 1f, 0f)))
    }
    return when (this) {
        ScanFilter.ORIGINAL -> null
        ScanFilter.ENHANCED -> contrast(1.3f, 18f, 1.15f)
        ScanFilter.GRAY -> contrast(1.25f, 12f, 0f)
        ScanFilter.BW -> contrast(2.6f, 70f, 0f)
    }
}

fun applyFilter(src: Bitmap, f: ScanFilter): Bitmap {
    val m = f.matrix() ?: return src
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
    return out
}

fun saveJpeg(b: Bitmap, f: File, quality: Int = 88): File {
    f.outputStream().buffered().use { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    return f
}

/** Dibuja las páginas de un PDF (sin contraseña) a [widthPx] de ancho. */
fun renderPdfPages(file: File, widthPx: Int, onPage: (index: Int, count: Int, Bitmap) -> Unit) {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        PdfRenderer(pfd).use { r ->
            for (i in 0 until r.pageCount) r.openPage(i).use { pg ->
                val h = (widthPx.toFloat() * pg.height / pg.width).toInt().coerceIn(1, widthPx * 4)
                val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                onPage(i, r.pageCount, bmp)
            }
        }
    }
}

/** Dibuja una sola página. */
fun renderPdfPage(file: File, index: Int, widthPx: Int): Bitmap =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        PdfRenderer(pfd).use { r ->
            r.openPage(index).use { pg ->
                val h = (widthPx.toFloat() * pg.height / pg.width).toInt().coerceIn(1, widthPx * 4)
                Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(android.graphics.Color.WHITE)
                    pg.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                }
            }
        }
    }

fun pdfPageCount(file: File): Int = runCatching {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd -> PdfRenderer(pfd).use { it.pageCount } }
}.getOrDefault(0)

/** Guarda una imagen en la Galería, en la carpeta Imágenes/Docums/[album]. Devuelve si se pudo. */
fun saveToGallery(context: Context, file: File, album: String): Boolean = runCatching {
    val name = file.name
    if (Build.VERSION.SDK_INT >= 29) {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Docums/" + album)
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o) } } ?: return false
    } else {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Docums/$album").apply { mkdirs() }
        val dst = File(dir, name)
        file.copyTo(dst, overwrite = true)
        android.media.MediaScannerConnection.scanFile(context, arrayOf(dst.absolutePath), arrayOf("image/jpeg"), null)
    }
    true
}.getOrDefault(false)

/**
 * Posición de una línea leída en una foto, pasada a la página del PDF: la foto va centrada en un A4
 * con 18 pt de margen, como la coloca "Imágenes a PDF".
 */
fun photoLineOnA4(l: OcrLine, size: Pair<Int, Int>): OcrLine {
    val (iw, ih) = size
    val landscape = iw > ih
    val bw = if (landscape) 841.89f else 595.28f; val bh = if (landscape) 595.28f else 841.89f
    val m = 18f
    val k = minOf((bw - 2 * m) / iw, (bh - 2 * m) / ih)
    val w = iw * k; val h = ih * k
    val ox = (bw - w) / 2; val oy = (bh - h) / 2
    return OcrLine(l.text, (ox + l.x * w) / bw, (oy + l.y * h) / bh, l.w * w / bw, l.h * h / bh)
}

// ---------------------------------------------------------------------- leer texto (OCR)

/** Texto reconocido en una imagen: el texto completo y cada línea con su posición. */
class ReadResult(val text: String, val lines: List<OcrLine>)

/** Lee el texto de fotos con el reconocimiento de Google (funciona sin internet, letras latinas). */
object TextReader {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun read(bmp: Bitmap): ReadResult = suspendCancellableCoroutine { cont ->
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
                val lines = t.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
                    val r = l.boundingBox ?: return@mapNotNull null
                    OcrLine(l.text, r.left / w, r.top / h, r.width() / w, r.height() / h)
                }
                // Párrafos separados por una línea en blanco, como los bloques que detecta
                val text = t.textBlocks.joinToString("\n\n") { b -> b.lines.joinToString("\n") { it.text } }
                cont.resume(ReadResult(text, lines))
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }
}
