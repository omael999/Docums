package com.docufusion.app.ui.editor

import com.docufusion.app.ui.theme.AppTheme
import com.docufusion.app.ui.theme.AppColors
import com.docufusion.app.ui.theme.bar
import com.docufusion.app.ui.theme.tone
import com.docufusion.app.ui.theme.forDocument
import com.docufusion.app.ui.theme.highlightFor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import com.docufusion.core.docx.DocxDocument
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docufusion.core.docx.Alignment as DocAlign
import com.docufusion.core.docx.RunLook
import com.docufusion.core.docx.Span
import org.w3c.dom.Element

/**
 * Diseño de impresión: todo se dibuja a la escala de la hoja. [dpPerPt] = dp de pantalla por punto
 * de la página (la hoja ocupa el ancho de la pantalla con zoom 1), así cada página se ve como impresa.
 */
private fun twipsToDp(twips: Int, dpPerPt: Float) = (twips / 20f * dpPerPt).coerceIn(-400f, 2000f).dp

fun fontFamilyFor(name: String?): FontFamily {
    val n = name?.lowercase() ?: return FontFamily.Default
    return when {
        listOf("mono", "courier", "consolas", "menlo", "lucida console").any { it in n } -> FontFamily.Monospace
        listOf("times", "georgia", "cambria", "garamond", "book antiqua", "palatino", "serif", "caladea",
            "constantia", "baskerville", "century", "bookman").any { it in n } && "sans" !in n -> FontFamily.Serif
        listOf("comic", "script", "brush", "segoe print").any { it in n } -> FontFamily.Cursive
        else -> FontFamily.SansSerif
    }
}

private fun hexColor(hex: String?): Color? {
    if (hex == null || hex.length != 6) return null
    return hex.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}

fun spanStyle(look: RunLook, ptSp: (Float) -> androidx.compose.ui.unit.TextUnit, colors: AppColors): SpanStyle {
    val deco = listOfNotNull(
        if (look.underline) TextDecoration.Underline else null,
        if (look.strike) TextDecoration.LineThrough else null,
    )
    return SpanStyle(
        fontWeight = if (look.bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (look.italic) FontStyle.Italic else FontStyle.Normal,
        textDecoration = if (deco.isEmpty()) TextDecoration.None else TextDecoration.combine(deco),
        fontSize = ptSp(look.sizePt * (if (look.superscript || look.subscript) 0.7f else 1f)),
        color = hexColor(look.colorHex)?.forDocument(colors) ?: colors.docInk,
        background = hexColor(look.highlightHex)?.highlightFor(colors) ?: Color.Unspecified,
        fontFamily = fontFamilyFor(look.font),
        baselineShift = when {
            look.superscript -> BaselineShift.Superscript
            look.subscript -> BaselineShift.Subscript
            else -> null
        },
    )
}

/** Pinta el texto con el formato real de cada fragmento sin cambiar las posiciones del cursor. */
private class RichTextTransformation(private val spans: List<Span>, private val ptSp: (Float) -> androidx.compose.ui.unit.TextUnit, private val colors: AppColors) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val b = AnnotatedString.Builder(text.text)
        for (s in spans) {
            if (s.end > text.length || s.start >= s.end) continue
            // El carácter "objeto" (imagen, nota…) se muestra como una pequeña marca discreta; la imagen se ve debajo.
            val style = if (s.isObject) SpanStyle(background = Color(0x332B579A), color = Color.Transparent, fontSize = ptSp(4f))
            else spanStyle(s.look, ptSp, colors)
            b.addStyle(style, s.start, s.end)
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }
}

@Composable
fun ParagraphEditor(vm: EditorViewModel, p: Element, modifier: Modifier = Modifier, compact: Boolean = false,
                    /** Parte visible (px desde el principio del bloque) cuando el párrafo sigue en la hoja siguiente. */
                    sliceTop: Int = 0, sliceBottom: Int = Int.MAX_VALUE) {
    val d = vm.doc ?: return
    val version = vm.version
    // Escala de la hoja: puntos de la página a dp de pantalla (incluye el zoom)
    val zoom = vm.dpPerPt
    val density = androidx.compose.ui.platform.LocalDensity.current
    val ptSp: (Float) -> androidx.compose.ui.unit.TextUnit = { pt -> with(density) { (pt * zoom).dp.toSp() } }
    val colors = AppTheme.colors
    val key = d.keyOf(p)
    val modelText = remember(version, p) { d.text(p) }
    val spans = remember(version, p) { d.spans(p) }
    val look = remember(version, p) { d.paragraphLook(p) }
    val label = vm.listLabels[p]

    var fieldValue by remember(p) { mutableStateOf(TextFieldValue(modelText)) }
    val shown = if (fieldValue.text == modelText) fieldValue else fieldValue.copy(
        text = modelText,
        selection = TextRange(fieldValue.selection.start.coerceIn(0, modelText.length), fieldValue.selection.end.coerceIn(0, modelText.length)),
    )
    val focus = remember { FocusRequester() }

    LaunchedEffect(vm.focusRequest) {
        val r = vm.focusRequest
        // Si el párrafo está partido entre hojas, el cursor va a la parte donde cae
        val mine = r != null && r.key == key && (if (r.y == null) sliceTop == 0 else r.y in sliceTop until sliceBottom)
        if (r != null && mine) {
            val t = d.text(p)
            fieldValue = TextFieldValue(t, TextRange(r.start.coerceIn(0, t.length), r.end.coerceIn(0, t.length)))
            runCatching { focus.requestFocus() }
            vm.focusRequest = null
        }
    }

    val base = TextStyle(
        fontSize = ptSp(look.markLook.sizePt),
        fontFamily = fontFamilyFor(look.markLook.font),
        color = hexColor(look.markLook.colorHex)?.forDocument(colors) ?: colors.docInk,
        textAlign = when (look.alignment) {
            DocAlign.CENTER -> TextAlign.Center
            DocAlign.RIGHT -> TextAlign.End
            DocAlign.JUSTIFY -> TextAlign.Justify
            DocAlign.LEFT -> TextAlign.Start
        },
        textIndent = if (look.firstLineTwips > 0 && label == null) TextIndent(firstLine = ptSp(look.firstLineTwips / 20f)) else null,
    )
    val isActive = vm.active === p
    var layoutRes by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    var focused by remember { mutableStateOf(false) }
    val topPad = if (compact) 0.dp else (look.spaceBeforeTwips / 20f * zoom).coerceIn(0f, 200f).dp
    val bottomPad = if (compact) (1f * zoom).dp else (look.spaceAfterTwips / 20f * zoom).coerceIn(0f, 200f).dp
    val indent = if (compact) 0.dp else twipsToDp(look.indentLeftTwips - (if (label != null) 360 else 0), zoom).coerceAtLeast(0.dp)

    if (focused && (sliceTop > 0 || sliceBottom != Int.MAX_VALUE)) {
        val r = layoutRes
        val sel = shown.selection
        LaunchedEffect(sel, r) {
            if (r == null) return@LaunchedEffect
            val tp = with(density) { topPad.toPx() }
            val y = (r.getCursorRect(sel.end.coerceIn(0, r.layoutInput.text.length)).center.y + tp).toInt()
            if (y < sliceTop || y >= sliceBottom) vm.focusRequest = FocusRequest(key, sel.start, sel.end, y)
        }
    }
    Column(modifier.fillMaxWidth().padding(top = topPad, bottom = bottomPad)) {
        Row(
            Modifier.fillMaxWidth().padding(start = indent)
                .background(if (isActive) com.docufusion.app.io.DocType.DOCX.tone().copy(alpha = 0.08f) else Color.Transparent),
            verticalAlignment = Alignment.Top,
        ) {
            if (label != null) {
                Text(label, style = base.copy(textAlign = TextAlign.Start), modifier = Modifier.padding(end = (look.markLook.sizePt * 0.5f * zoom).dp))
            }
            BasicTextField(
                value = shown,
                onValueChange = { nv -> fieldValue = vm.onValueChange(p, shown, nv) },
                textStyle = base,
                onTextLayout = { r ->
                    layoutRes = r
                    if (!compact) {
                        val tp = with(density) { topPad.toPx() }
                        val lb = List(r.lineCount) { (r.getLineBottom(it) + tp).toInt() }
                        if (vm.lineBottoms[key] != lb) vm.lineBottoms[key] = lb
                    }
                },
                cursorBrush = SolidColor(com.docufusion.app.io.DocType.DOCX.tone()),
                visualTransformation = RichTextTransformation(spans, ptSp, colors),
                modifier = Modifier.weight(1f).heightIn(min = (look.markLook.sizePt * 1.1f * zoom).dp)
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused; vm.onFocus(p, it.isFocused) }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.Backspace &&
                            shown.selection.collapsed && shown.selection.start == 0
                        ) vm.backspaceAtStart(p) else false
                    },
            )
        }
        // Imágenes y WordArt del párrafo, a escala del ancho útil de la página. Al tocarlos: tamaño y posición.
        val drawings = remember(version, p) { vm.drawingsIn(p) }
        if (drawings.isNotEmpty()) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val full = maxWidth
            val emuToDp = full.value / vm.textWidthEmu.toFloat()
            Column(Modifier.fillMaxWidth()) {
                for (dr in drawings) {
                    val l = dr.layout
                    val w = (l.widthEmu * emuToDp).coerceIn(24f, full.value)
                    val h = if (l.widthEmu > 0) w * l.heightEmu / l.widthEmu else w * 0.6f
                    val x = when (l.hAlign) {
                        DocxDocument.HAlign.LEFT -> 0f
                        DocxDocument.HAlign.CENTER -> (full.value - w) / 2f
                        DocxDocument.HAlign.RIGHT -> full.value - w
                        DocxDocument.HAlign.CUSTOM -> (l.xEmu * emuToDp).coerceIn(0f, (full.value - w).coerceAtLeast(0f))
                    }
                    val y = if (l.wrap == DocxDocument.WrapMode.INLINE) 0f else (l.yEmu * emuToDp).coerceIn(0f, 400f)
                    val selected = vm.selectedDrawing?.let { it.first === p && it.second == dr.index } == true
                    Box(Modifier.padding(start = x.dp, top = (4f + y).dp).size(w.dp, h.dp)
                        .then(if (selected) Modifier.border(2.dp, com.docufusion.app.io.DocType.DOCX.tone()) else Modifier)
                        .clickable { vm.selectedDrawing = p to dr.index }) {
                        val art = dr.wordArt
                        if (art != null) {
                            com.docufusion.app.ui.common.WordArtText(art.text, ptSp(art.sizePt), art.fillHex, art.fill2Hex,
                                art.outlineHex, art.style?.outlineWidthPt ?: 0.75f, art.shadow, Modifier.fillMaxSize())
                        } else if (dr.imagePart != null) {
                            val bmp by produceState<android.graphics.Bitmap?>(null, dr.imagePart) { value = vm.bitmap(dr.imagePart) }
                            bmp?.let { Image(it.asImageBitmap(), "Imagen", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                                ?: Box(Modifier.fillMaxSize().border(1.dp, colors.line))
                        } else Box(Modifier.fillMaxSize().border(1.dp, colors.line))
                    }
                }
            }
        }
    }
}

@Composable
fun SpacerW(w: Int) = Spacer(Modifier.width(w.dp))

@Composable
fun hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
