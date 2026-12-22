package com.docufusion.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModelProvider
import com.docufusion.app.ui.pdf.FillSignScreen
import com.docufusion.app.ui.pdf.FillSignViewModel
import com.docufusion.app.ui.theme.DocumsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Editar en la pantalla un PDF de tres columnas: la letra y las negritas del folleto no deben perderse. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h823dp-420dpi")
class PdfUiTest {
    private val shots = File("build/ui-check").apply { mkdirs() }
    private fun pump(ms: Long = 1500) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(15) } }

    @Test fun editsWithItsOwnFont() {
        val c = Robolectric.buildActivity(ComponentActivity::class.java).setup(); val a = c.get()
        val f = File.createTempFile("uitest", ".pdf"); File(javaClass.classLoader!!.getResource("Triptico.pdf")!!.toURI()).copyTo(f, true)
        val app = ViewModelProvider(a)[AppViewModel::class.java]
        a.setContent { DocumsTheme { FillSignScreen(app, Screen.PdfSign(f, "Triptico.pdf", null)) } }
        pump(5000)
        val vm = ViewModelProvider(a)["sign:" + f.absolutePath, FillSignViewModel::class.java]
        fun shot(n: String) { val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File(shots, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        shot("d1")
        vm.tapToWrite(0, Offset(0.157f, 0.30f), 792f to 612f)
        var n = 0; while (vm.active == null && n++ < 40) pump(500)      // se toca antes de que termine de leer la página
        pump(4000); val act = vm.active; assertNotNull(act); shot("d2")
        println("activo ${vm.active != null} formatos ${act!!.para!!.styles.map { it.look.fontName }} letras ${vm.activeFonts.keys}")
        val t = act.value.text.replace("dietas", "dietas y mucho cariño")
        vm.updateActive(TextFieldValue(t, TextRange(20))); pump(1500); shot("d3")
        vm.commitActive(); pump(5000); shot("d4")
        assertEquals("letras del PDF para escribir", act.para!!.styles.size, vm.activeFonts.size)
        assertTrue("la negrita sigue", act.typed(TextFieldValue(t, TextRange(20))).styles.toSet().size == 2)
        c.pause().stop().destroy()
    }
}
