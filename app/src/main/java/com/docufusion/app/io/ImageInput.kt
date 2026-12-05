package com.docufusion.app.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Imagen lista para insertar en un documento. */
data class ImageData(val bytes: ByteArray, val ext: String, val w: Int, val h: Int)

object ImageInput {
    /** PNG/JPEG se insertan tal cual; otros formatos (WEBP, HEIC…) o fotos enormes se convierten a JPEG. */
    fun read(context: Context, uri: Uri): ImageData {
        val cr = context.contentResolver
        val mime = cr.getType(uri) ?: ""
        val raw = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("sin datos")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0) throw IllegalStateException("formato de imagen no reconocido")
        val tooBig = raw.size > 6 * 1024 * 1024 || maxOf(bounds.outWidth, bounds.outHeight) > 4000
        if ((mime == "image/png" || mime == "image/jpeg") && !tooBig) {
            return ImageData(raw, if (mime == "image/png") "png" else "jpg", bounds.outWidth, bounds.outHeight)
        }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, bos)
        val r = ImageData(bos.toByteArray(), "jpg", bmp.width, bmp.height)
        bmp.recycle()
        return r
    }
}
