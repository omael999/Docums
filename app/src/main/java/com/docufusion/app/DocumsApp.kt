package com.docufusion.app

import android.app.Application
import com.docufusion.app.io.FileStore
import com.docufusion.app.io.PhoneFiles
import com.docufusion.app.io.Preloader
import com.docufusion.app.io.RecentStore
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DocumsApp : Application() {
    lateinit var files: FileStore
        private set
    lateinit var recents: RecentStore
        private set
    lateinit var preloader: Preloader
        private set
    lateinit var phone: PhoneFiles
        private set

    override fun onCreate() {
        super.onCreate()
        com.docufusion.core.office.OfficeLocale.useSystem()
        // Obligatorio antes de usar PdfBox (carga fuentes y tablas internas).
        PDFBoxResourceLoader.init(applicationContext)
        files = FileStore(this)
        recents = RecentStore(this)
        preloader = Preloader(this)
        phone = PhoneFiles(this)
        // Limpia la caché antigua, pero nunca los documentos de la lista (para abrirlos al instante).
        Thread { files.cleanup(recents.items.value.map { it.path }.toSet()) }.start()
    }
}

val Application.fileStore: FileStore get() = (this as DocumsApp).files
val Application.recentStore: RecentStore get() = (this as DocumsApp).recents
val Application.preloader: Preloader get() = (this as DocumsApp).preloader
val Application.phoneFiles: PhoneFiles get() = (this as DocumsApp).phone
