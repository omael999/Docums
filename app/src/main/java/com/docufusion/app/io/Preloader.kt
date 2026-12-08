package com.docufusion.app.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.docufusion.core.docx.DocxDocument
import com.docufusion.core.office.PptxDeck
import com.docufusion.core.office.XlsxBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Lo "principal" de un documento, calculado de antemano. */
data class Preview(val snippet: String?, val pages: Int?, val thumb: File?, val words: Int? = null)

/**
 * Precarga en segundo plano:
 *  1. Vista previa ligera de cada documento de la lista (extracto, nº de páginas y miniatura),
 *     guardada en disco para que la lista aparezca al instante.
 *  2. Miniaturas de las primeras páginas de los PDF recientes (el organizador las usa directamente).
 *  3. Los Word más recientes quedan ya analizados en memoria: al tocarlos, el editor abre sin esperas.
 */
class Preloader(context: Context) {
    private val dir = File(context.cacheDir, "previews").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val memory = ConcurrentHashMap<String, Preview>()
    private val _previews = MutableStateFlow<Map<String, Preview>>(emptyMap())
    /** Ruta del archivo -> vista previa (la interfaz la observa). */
    val previews: StateFlow<Map<String, Preview>> = _previews

    private val docxLock = Any()
    private val warmDocx = LinkedHashMap<String, DocxDocument>()   // como máximo 2 documentos

    companion object {
        const val PDF_PAGES_TO_WARM = 9
        const val THUMB_WIDTH = 280
        private const val MAX_WARM_DOCX = 2
        private const val MAX_WARM_DOCX_BYTES = 15L * 1024 * 1024
    }

    /** Carpeta de caché propia de un archivo (cambia si el archivo cambia). */
    fun cacheDirFor(file: File): File {
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val hash = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        return File(dir, hash).apply { mkdirs() }
    }

    /** Lanza la precarga de los primeros documentos de la lista. */
    fun warm(docs: List<RecentDoc>, deep: Boolean = true) {
        scope.launch {
            mutex.withLock {
                for ((i, d) in docs.withIndex()) {
                    if (!d.file.exists()) continue
                    runCatching { preview(d.file, d.type) }
                    if (deep && i < 3) runCatching { deepWarm(d.file, d.type) }
                }
            }
        }
    }

    /** Vista previa desde memoria, disco o calculándola. */
    fun preview(file: File, type: DocType): Preview {
        memory[file.absolutePath]?.let { return it }
        val cdir = cacheDirFor(file)
        val meta = File(cdir, "preview.json")
        val p = if (meta.exists()) runCatching {
            val o = JSONObject(meta.readText())
            if (type == DocType.DOCX && !o.has("words")) null   // vista previa antigua: se recalcula
            else Preview(o.optString("snippet").ifEmpty { null }, o.optInt("pages", -1).takeIf { it >= 0 },
                File(cdir, "thumb.png").takeIf { it.exists() }, o.optInt("words", -1).takeIf { it >= 0 })
        }.getOrNull() else null
        val result = p ?: compute(file, type, cdir).also { r ->
            meta.writeText(JSONObject().apply { put("snippet", r.snippet ?: ""); put("pages", r.pages ?: -1); put("words", r.words ?: -1) }.toString())
        }
        memory[file.absolutePath] = result
        _previews.value = _previews.value + (file.absolutePath to result)
        return result
    }

    private fun compute(file: File, type: DocType, cdir: File): Preview = when (type) {
        DocType.PDF -> {
            var pages: Int? = null
            val thumb = File(cdir, "thumb.png")
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        pages = r.pageCount
                        renderPdfPage(r, 0, File(cdir, "page_0.png"))?.copyTo(thumb, overwrite = true)
                    }
                }
            }
            Preview(null, pages, thumb.takeIf { it.exists() })
        }
        DocType.DOCX -> {
            val d = takeOrOpenForPreview(file)
            val snippet = d.allParagraphs().asSequence().map { d.text(it).replace('￼', ' ').trim() }
                .filter { it.isNotEmpty() }.take(3).joinToString(" · ").take(140)
            // Primera imagen del documento como "foto" del chat
            val thumb = d.allParagraphs().asSequence().flatMap { d.imagePartsIn(it).asSequence() }.firstOrNull()?.let { part ->
                runCatching { saveThumb(d.readPart(part), File(cdir, "thumb.png")) }.getOrNull()
            }
            val words = d.wordCount()
            keepOrClose(file, d)
            Preview(snippet.ifEmpty { null }, null, thumb, words)
        }
        DocType.PPTX -> PptxDeck.open(file).use { deck ->
            val first = runCatching { deck.readSlide(0) }.getOrNull()
            // Miniatura: la primera diapositiva dibujada como en PowerPoint
            val thumb = first?.let { sl ->
                runCatching {
                    val imgs = HashMap<String, Bitmap?>()
                    val bmp = com.docufusion.app.io.SlideRenderer.bitmap(sl, deck.widthEmu / 12700f, deck.heightEmu / 12700f, 320) { part ->
                        imgs.getOrPut(part) {
                            runCatching {
                                val bytes = deck.readPart(part)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 4 })
                            }.getOrNull()
                        }
                    }
                    imgs.values.forEach { it?.recycle() }
                    val out = File(cdir, "thumb.png")
                    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                    bmp.recycle(); out
                }.getOrNull()
            }
            Preview(deck.firstTitle(), deck.slideCount, thumb)
        }
        DocType.XLSX -> XlsxBook.open(file).use { b ->
            val first = runCatching { b.readSheet(0, maxRows = 2) }.getOrNull()
            val cells = first?.rows?.firstOrNull()?.cells?.toSortedMap()?.values?.joinToString(" · ") { it.text }?.take(120)
            Preview(listOfNotNull(b.sheets.joinToString(", ") { it.first }.take(60), cells).joinToString(" — "), b.sheets.size, null)
        }
        else -> Preview(null, null, null)
    }

    /** Prepara lo necesario para abrir al instante. */
    private fun deepWarm(file: File, type: DocType) {
        when (type) {
            DocType.PDF -> {
                val cdir = cacheDirFor(file)
                runCatching {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { r ->
                            for (i in 0 until minOf(PDF_PAGES_TO_WARM, r.pageCount)) {
                                val f = File(cdir, "page_$i.png")
                                if (!f.exists()) renderPdfPage(r, i, f)
                            }
                        }
                    }
                }
            }
            DocType.DOCX -> {
                if (file.length() > MAX_WARM_DOCX_BYTES) return
                synchronized(docxLock) { if (warmDocx.containsKey(file.absolutePath)) return }
                val d = DocxDocument.open(file)
                d.blocks(); d.listLabels()   // fuerza el análisis de estilos y listas
                keepOrClose(file, d)
            }
            else -> {}
        }
    }

    private fun takeOrOpenForPreview(file: File): DocxDocument =
        synchronized(docxLock) { warmDocx.remove(file.absolutePath) } ?: DocxDocument.open(file)

    private fun keepOrClose(file: File, d: DocxDocument) {
        if (file.length() > MAX_WARM_DOCX_BYTES) { d.close(); return }
        synchronized(docxLock) {
            warmDocx.remove(file.absolutePath)?.takeIf { it !== d }?.close()
            warmDocx[file.absolutePath] = d
            while (warmDocx.size > MAX_WARM_DOCX) {
                val oldest = warmDocx.keys.first()
                warmDocx.remove(oldest)?.close()
            }
        }
    }

    /** El editor recoge aquí el Word ya analizado (si está). Deja de estar en la caché. */
    fun takeDocx(file: File): DocxDocument? = synchronized(docxLock) { warmDocx.remove(file.absolutePath) }

    /** Miniatura en disco de la página [index] de un PDF, si se precargó. */
    fun cachedPdfPage(file: File, index: Int): File? = File(cacheDirFor(file), "page_$index.png").takeIf { it.exists() }

    fun storePdfPage(file: File, index: Int, bmp: Bitmap) {
        runCatching { File(cacheDirFor(file), "page_$index.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    }

    private fun renderPdfPage(r: PdfRenderer, index: Int, out: File): File? {
        r.openPage(index).use { page ->
            val w = THUMB_WIDTH
            val h = (w * page.height / page.width.toFloat()).toInt().coerceIn(1, w * 4)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            out.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            b.recycle()
        }
        return out
    }

    private fun saveThumb(bytes: ByteArray, out: File): File? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > 256) s *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        bmp.recycle()
        return out
    }
}
