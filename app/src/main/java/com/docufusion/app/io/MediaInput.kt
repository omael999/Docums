package com.docufusion.app.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream

/** Vídeo o audio listo para meter en una presentación, con su imagen de portada. */
class MediaData(val bytes: ByteArray, val ext: String, val name: String, val poster: ByteArray, val posterW: Int, val posterH: Int)

object MediaInput {
    /** Tamaño máximo que se incrusta (la presentación entera se guarda en memoria al editarla). */
    private const val MAX_BYTES = 150L * 1024 * 1024

    fun read(context: Context, uri: Uri, video: Boolean): MediaData {
        val cr = context.contentResolver
        var name = ""; var size = -1L
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0) ?: ""; size = if (c.isNull(1)) -1 else c.getLong(1) }
            }
        }
        if (size > MAX_BYTES) throw IllegalStateException("El archivo pesa ${size / (1024 * 1024)} MB; el máximo es 150 MB")
        val mime = cr.getType(uri) ?: ""
        val ext = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 } ?: when (mime) {
            "video/mp4" -> "mp4"; "video/quicktime" -> "mov"; "video/3gpp" -> "3gp"; "video/webm" -> "webm"
            "audio/mpeg" -> "mp3"; "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"; "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg" -> "ogg"; else -> if (video) "mp4" else "mp3"
        }
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("No se pudo leer el archivo")
        if (bytes.size > MAX_BYTES) throw IllegalStateException("El archivo es demasiado grande (máximo 150 MB)")
        val poster = if (video) videoFrame(context, uri) else null
        val bmp = poster ?: speakerIcon(if (video) 1280 else 256, if (video) 720 else 256)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        val r = MediaData(bytes, ext, name.ifBlank { if (video) "Vídeo.$ext" else "Audio.$ext" }, out.toByteArray(), bmp.width, bmp.height)
        bmp.recycle()
        return r
    }

    /** Primer fotograma (a 1 s) del vídeo, reducido. */
    private fun videoFrame(context: Context, uri: Uri): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val f = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.frameAtTime ?: return null
            val k = minOf(1.0, 1280.0 / maxOf(f.width, f.height))
            if (k < 1.0) Bitmap.createScaledBitmap(f, (f.width * k).toInt(), (f.height * k).toInt(), true).also { f.recycle() } else f
        } finally { r.release() }
    }.getOrNull()

    /** Icono de altavoz (como el de PowerPoint para los audios). */
    private fun speakerIcon(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val s = minOf(w, h).toFloat()
        val ox = (w - s) / 2f; val oy = (h - s) / 2f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD24726.toInt() }
        c.drawRoundRect(RectF(ox, oy, ox + s, oy + s), s * 0.18f, s * 0.18f, bg)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val path = Path().apply {
            moveTo(ox + s * 0.22f, oy + s * 0.40f); lineTo(ox + s * 0.36f, oy + s * 0.40f); lineTo(ox + s * 0.54f, oy + s * 0.24f)
            lineTo(ox + s * 0.54f, oy + s * 0.76f); lineTo(ox + s * 0.36f, oy + s * 0.60f); lineTo(ox + s * 0.22f, oy + s * 0.60f); close()
        }
        c.drawPath(path, p)
        val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = s * 0.05f; strokeCap = Paint.Cap.ROUND }
        c.drawArc(RectF(ox + s * 0.46f, oy + s * 0.34f, ox + s * 0.70f, oy + s * 0.66f), -50f, 100f, false, wave)
        c.drawArc(RectF(ox + s * 0.44f, oy + s * 0.22f, ox + s * 0.82f, oy + s * 0.78f), -50f, 100f, false, wave)
        return b
    }
}
