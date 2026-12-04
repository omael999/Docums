package com.docufusion.app.ui.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.docufusion.app.io.Preloader
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.docufusion.core.pdf.PdfTools
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * Miniaturas de páginas. Usa el renderizador nativo de Android (rápido); para PDF cifrados,
 * que el nativo no abre, recurre a PdfBox. Un único hilo a la vez y caché limitada en memoria.
 */
class PdfThumbnailer(
    private val file: File,
    private val password: String?,
    private val tools: PdfTools,
    private val preloader: Preloader? = null,
) : Closeable {
    private val mutex = Mutex()
    private var pfd: ParcelFileDescriptor? = null
    private var native: PdfRenderer? = null
    private var boxDoc: PDDocument? = null
    private var boxRenderer: PDFRenderer? = null
    private val cache = object : LruCache<Int, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    suspend fun render(index: Int, widthPx: Int = 280): Bitmap? {
        cache.get(index)?.let { return it }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                cache.get(index)?.let { return@withLock it }
                // Miniatura precargada en disco: no hace falta ni abrir el PDF.
                preloader?.cachedPdfPage(file, index)?.let { f ->
                    BitmapFactory.decodeFile(f.absolutePath)?.let { cache.put(index, it); return@withLock it }
                }
                try {
                    if (native == null && boxDoc == null) open()
                    val bmp = native?.let { r ->
                        r.openPage(index).use { page ->
                            val h = (widthPx * page.height / page.width.toFloat()).toInt().coerceIn(1, widthPx * 4)
                            val b = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        }
                    } ?: boxDoc?.let { d ->
                        val w = d.getPage(index).cropBox.width
                        boxRenderer!!.renderImage(index, widthPx / w)
                    }
                    bmp?.also { cache.put(index, it); if (widthPx == Preloader.THUMB_WIDTH) preloader?.storePdfPage(file, index, it) }
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    cache.evictAll(); null
                }
            }
        }
    }

    private fun open() {
        if (password.isNullOrEmpty()) {
            try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                native = PdfRenderer(pfd!!)
                return
            } catch (e: Exception) {
                runCatching { pfd?.close() }; pfd = null; native = null
            }
        }
        boxDoc = tools.load(file, password)
        boxRenderer = PDFRenderer(boxDoc)
    }

    override fun close() {
        runCatching { native?.close() }
        runCatching { pfd?.close() }
        runCatching { boxDoc?.close() }
        cache.evictAll()
    }
}
