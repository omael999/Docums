package com.docufusion.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import com.docufusion.app.io.DocType
import com.docufusion.app.ui.theme.DocumsTheme
import com.docufusion.app.ui.viewer.*
import com.docufusion.core.office.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Abre las pantallas de Calcula y Presenta de verdad y usa cada herramienta; si algo se cierra, falla. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h823dp-420dpi")
class ViewerUiTest {
    private val shots = File("build/ui-check").apply { mkdirs() }
    private fun res(name: String): File { val f = File.createTempFile("uitest", "." + name.substringAfterLast('.')); File(javaClass.classLoader!!.getResource(name)!!.toURI()).copyTo(f, true); return f }
    private fun pump(ms: Long = 1500) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(15) }; crash?.let { throw AssertionError("La app se cerró", it) } }

    private fun screen(name: String, type: DocType, block: (ViewerViewModel, (String) -> Unit) -> Unit) {
        val c = Robolectric.buildActivity(ComponentActivity::class.java).setup(); val a = c.get()
        val f = res(name); val app = ViewModelProvider(a)[AppViewModel::class.java]
        a.setContent { DocumsTheme { OfficeViewerScreen(app, Screen.Viewer(f, name, type, null)) } }
        pump(3000)
        val vm = ViewModelProvider(a)["viewer:" + f.absolutePath, ViewerViewModel::class.java]
        block(vm) { n ->
            pump(); assertNull(n, vm.error)
            val v = a.window.decorView; if (v.width > 0) { val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File(shots, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        c.pause().stop().destroy()
    }

    // Una sola prueba: el hilo principal de las corrutinas no sobrevive de una prueba a otra
    @Test fun everyToolOnScreen() {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crash = crash ?: e }
        Thread.currentThread().uncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
        calcula(); presenta()
    }
    private var crash: Throwable? = null

    private fun calcula() = screen("Ventas.xlsx", DocType.XLSX) { vm, shot ->
        shot("x0")
        for (t in ProTool.entries) { vm.proTool = t; pump(700); assertEquals(t, vm.proTool); vm.proTool = null; pump(200) }
        val t = CellRange(0, 0, 5, 8)
        vm.proEdit(0, true) { it.pivot(0, t, 0, 1, 5, PivotFn.SUM, true); null }; shot("x1_dinamica"); assertEquals(2, vm.book!!.sheets.size)
        vm.sheetIndex = 0; vm.selectCell(0, 0, 0); pump()
        vm.proEdit(0) { it.addSparklines(0, CellRange(2, 1, 5, 8), 6, SparkKind.LINE); null }; shot("x2_mini")
        vm.proEdit(0) { it.formatAsTable(0, t, TableStyle.GREEN, true, true, true); null }; shot("x3_tabla")
        vm.selRange = CellRange(2, 1, 5, 8); shot("x4_barra")
        vm.proEdit(0) { it.setNote(0, 0, 0, "Revisar"); null }; vm.selectCell(0, 0, 0); shot("x5_nota")
        repeat(4) { vm.undo(); pump(500) }; shot("x6_deshecho"); assertEquals(1, vm.book!!.sheets.size)
        vm.proEdit(0) { it.subtotals(0, t, 0, listOf(2, 3, 4, 5), PivotFn.SUM); null }; shot("x7_subtotales")
        vm.typeInBar("1.5"); vm.tapCell(0, 7, 3); pump(); vm.typeInBar("=SUMA("); vm.tapCell(0, 2, 1); assertEquals("=SUMA(C2", vm.barText)
    }

    private fun presenta() = screen("P.pptx", DocType.PPTX) { vm, shot ->
        shot("p0")
        vm.addShape(0, ShapeKind.HEART); shot("p1_forma")
        for (t in PptTool.entries) { vm.pptTool = t; pump(700); vm.pptTool = null; pump(200) }
        vm.addTable(1, 3, 3); shot("p2_tabla"); vm.undo(); shot("p3_deshecho")
        vm.currentSlide = 1; vm.toggleMulti(); vm.deck!!.let { d -> vm.multi = d.frames(1).keys.toList() }; shot("p4_varios"); vm.toggleMulti(); shot("p5")
    }
}
