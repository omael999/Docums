package com.docufusion.app

import android.app.Application
import com.docufusion.app.io.FileStore
import com.docufusion.app.io.Preloader
import com.docufusion.app.io.RecentStore
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DocuFusionApp : Application() {
    lateinit var files: FileStore
        private set
    lateinit var recents: RecentStore
        private set
    lateinit var preloader: Preloader
        private set

    override fun onCreate() {
        super.onCreate()
        // Obligatorio antes de usar PdfBox (carga fuentes y tablas internas).
        PDFBoxResourceLoader.init(applicationContext)
        files = FileStore(this)
        recents = RecentStore(this)
        preloader = Preloader(this)
        // Limpia la caché antigua, pero nunca los documentos de la lista (para abrirlos al instante).
        Thread { files.cleanup(recents.items.value.map { it.path }.toSet()) }.start()
    }
}

val Application.fileStore: FileStore get() = (this as DocuFusionApp).files
val Application.recentStore: RecentStore get() = (this as DocuFusionApp).recents
val Application.preloader: Preloader get() = (this as DocuFusionApp).preloader
