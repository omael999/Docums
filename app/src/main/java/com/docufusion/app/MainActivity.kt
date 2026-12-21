package com.docufusion.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.docufusion.app.ui.common.BusyOverlay
import com.docufusion.app.ui.common.ErrorDialog
import com.docufusion.app.ui.editor.EditorScreen
import com.docufusion.app.ui.home.MainScreen
import com.docufusion.app.ui.pdf.OrganizerScreen
import com.docufusion.app.ui.pdf.ToolScreen
import com.docufusion.app.ui.theme.DocumsTheme
import com.docufusion.app.ui.viewer.OfficeViewerScreen

class MainActivity : ComponentActivity() {
    private val app: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) app.handleIntent(intent)
        setContent {
            DocumsTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        // El editor y el organizador gestionan su propio "atrás" (avisos de cambios sin guardar).
                        BackHandler(enabled = app.current is Screen.Main && app.tab != MainTab.DOCS || app.current is Screen.Tool ||
                            app.current is Screen.Ocr || app.current is Screen.Compress || app.current is Screen.Convert ||
                            app.current is Screen.Templates) { app.back() }
                        when (val s = app.current) {
                            Screen.Main -> MainScreen(app)
                            is Screen.Editor -> EditorScreen(app, s)
                            is Screen.Organizer -> OrganizerScreen(app, s)
                            is Screen.Tool -> ToolScreen(app, s)
                            is Screen.Viewer -> OfficeViewerScreen(app, s)
                            is Screen.PdfSign -> com.docufusion.app.ui.pdf.FillSignScreen(app, s)
                            Screen.Scan -> com.docufusion.app.ui.tools.ScanScreen(app)
                            is Screen.Ocr -> com.docufusion.app.ui.tools.OcrScreen(app, s)
                            is Screen.Compress -> com.docufusion.app.ui.tools.CompressScreen(app, s)
                            Screen.Convert -> com.docufusion.app.ui.tools.ConvertScreen(app)
                            Screen.Templates -> com.docufusion.app.ui.tools.TemplatesScreen(app)
                        }
                        BusyOverlay(app.busy, "Abriendo…")
                        ErrorDialog(app.error) { app.error = null }
                        ErrorDialog(app.info, title = "Aviso") { app.info = null }
                    }
                }
                LaunchedEffect(app.externalIntent) {
                    app.externalIntent?.let { runCatching { startActivity(it) }; app.externalIntent = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        app.handleIntent(intent)
    }
}
