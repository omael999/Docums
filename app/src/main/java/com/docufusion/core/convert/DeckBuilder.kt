package com.docufusion.core.convert

import com.docufusion.core.office.NewSlideLayout
import com.docufusion.core.office.PptxDeck
import java.io.File

/** Monta un .pptx con las diapositivas leídas de otro formato, sobre una plantilla en blanco. */
object DeckBuilder {
    fun build(src: ImportedDeck, template: File, out: File) {
        PptxDeck.open(template).use { d ->
            d.setSlideSize(src.widthEmu, src.heightEmu)
            for (s in src.slides) {
                val idx = d.addSlide(d.slideCount - 1, NewSlideLayout.BLANK)
                s.background?.let { d.setBackground(idx, it) }
                for (sh in s.shapes) when (sh) {
                    is ImportedShape.Text -> d.addRichText(idx, sh.frame, sh.paras, sh.fill)
                    is ImportedShape.Picture -> runCatching {
                        val id = d.addPicture(idx, sh.bytes, sh.ext, sh.wPx, sh.hPx)
                        d.setFrame(idx, id, sh.frame)
                    }
                }
            }
            if (d.slideCount > 1) d.deleteSlide(0)
            out.outputStream().use { d.save(it) }
        }
    }
}
