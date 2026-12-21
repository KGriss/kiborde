package dev.kiborde.feature.net

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * Text of a panel's internal field: scrolls so that the caret stays visible, and reports the
 * character offset of each tap. [cursor] is null when the field is not being edited.
 */
@Composable
fun CaretText(
    text: String,
    cursor: Int?,
    color: Color,
    caretColor: Color,
    fontSize: TextUnit,
    singleLine: Boolean,
    modifier: Modifier = Modifier,
    onTap: (offset: Int) -> Unit,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var viewport by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    val currentOnTap by rememberUpdatedState(onTap)

    // maxValue: a longer text can only be scrolled to its end once the container was re-measured.
    LaunchedEffect(text, cursor, layout, viewport, scroll.maxValue) {
        val l = layout?.takeIf { it.layoutInput.text.text == text } ?: return@LaunchedEffect
        val caret = l.getCursorRect((cursor ?: 0).coerceIn(0, text.length))
        val start = if (singleLine) caret.left else caret.top
        val end = if (singleLine) caret.left + scrollMargin(l) else caret.bottom
        when {
            start < scroll.value -> scroll.scrollTo(start.toInt())
            end > scroll.value + viewport -> scroll.scrollTo(ceil(end - viewport).toInt())
        }
    }

    Text(
        text,
        color = color,
        fontSize = fontSize,
        softWrap = !singleLine,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        onTextLayout = { layout = it },
        modifier = modifier
            .onSizeChanged { viewport = if (singleLine) it.width else it.height }
            .then(if (singleLine) Modifier.horizontalScroll(scroll) else Modifier.verticalScroll(scroll))
            .pointerInput(Unit) {
                detectTapGestures { p -> currentOnTap(layout?.getOffsetForPosition(p) ?: 0) }
            }
            .drawWithContent {
                drawContent()
                val l = layout
                if (cursor != null && l != null && cursor <= l.layoutInput.text.length) {
                    val r = l.getCursorRect(cursor)
                    drawRect(caretColor, Offset(r.left, r.top), Size(2.dp.toPx(), r.height))
                }
            }
            .padding(end = 3.dp),
    )
}

/** Room for the caret after the last character. */
private fun scrollMargin(l: TextLayoutResult): Float = 3f * l.layoutInput.density.density
