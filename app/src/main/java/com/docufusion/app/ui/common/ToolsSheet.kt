package com.docufusion.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.docufusion.app.ui.theme.AppTheme
import kotlinx.coroutines.launch

/** Una herramienta de la lista: icono, nombre, explicación corta y qué hace. */
class ToolItem(val icon: ImageVector, val label: String, val hint: String, val onClick: () -> Unit)

class ToolSection(val title: String, val items: List<ToolItem>)

/** Botón "Herramientas" de la barra de abajo: abre la lista completa. */
@Composable
fun ToolsButton(tone: Color, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(tone.copy(alpha = 0.14f)).clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Apps, null, tint = tone, modifier = Modifier.size(18.dp))
        Text("Herramientas", Modifier.padding(start = 6.dp), color = tone, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Lista de herramientas por apartados, en una hoja que sube desde abajo.
 * Al tocar una herramienta la hoja se cierra y se ejecuta la acción.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ToolsSheet(title: String, tone: Color, sections: List<ToolSection>, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val c = AppTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.padding(bottom = 4.dp))
            for (sec in sections) {
                Text(sec.title, Modifier.padding(top = 14.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = tone)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in sec.items) {
                        Column(
                            Modifier.width(104.dp).clip(RoundedCornerShape(14.dp)).background(c.paper)
                                .clickable { scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); t.onClick() } }
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(40.dp).background(tone.copy(alpha = 0.14f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                Icon(t.icon, null, tint = tone)
                            }
                            Text(t.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = c.ink,
                                textAlign = TextAlign.Center, maxLines = 2)
                            Text(t.hint, style = MaterialTheme.typography.labelSmall, color = c.muted, textAlign = TextAlign.Center, maxLines = 3)
                        }
                    }
                }
            }
            Box(Modifier.padding(bottom = 20.dp))
        }
    }
}
