package dev.kiborde.feature.net

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.panel.InternalEditor
import dev.kiborde.panel.PanelHost
import dev.kiborde.theme.KeyboardTheme

/*
 * Small UI atoms shared by the online panels (translator, images, browser).
 * They are deliberately compact (no 48 dp minimum touch target padding) because panels live in
 * a ~260 dp tall keyboard area, and they play the keyboard's key feedback on every tap.
 */

fun KeyboardTheme.keyColor() = Color(keyBackground)
fun KeyboardTheme.specialColor() = Color(specialKeyBackground)
fun KeyboardTheme.textColor() = Color(keyText)
fun KeyboardTheme.hintColor() = Color(keyHintText)
fun KeyboardTheme.accentColor() = Color(accent)
fun KeyboardTheme.onAccentColor() = Color(onAccent)

/** Rounded text/icon button. [primary] uses the accent color. */
@Composable
fun PanelButton(
    host: PanelHost,
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector? = null,
    contentDescription: String? = label,
    primary: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val theme = host.theme.value
    val bg = when {
        primary -> theme.accentColor()
        selected -> Color(theme.keyBackgroundPressed)
        else -> theme.keyColor()
    }
    val fg = when {
        primary -> theme.onAccentColor()
        selected -> theme.accentColor()
        else -> theme.textColor()
    }
    // Material 3 Expressive: fully rounded buttons.
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .combinedClickable(
                enabled = enabled,
                onLongClick = onLongClick?.let { lc -> { host.keyFeedback(); lc() } },
                onClick = { host.keyFeedback(); onClick() },
            )
            .defaultMinSize(minWidth = 38.dp, minHeight = 38.dp)
            .padding(horizontal = if (label != null) 14.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription, tint = fg, modifier = Modifier.size(18.dp))
        if (label != null) {
            Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Pill used for tabs and language selectors. */
@Composable
fun PanelChip(
    host: PanelHost,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val theme = host.theme.value
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) theme.accentColor() else theme.keyColor())
            .clickable { host.keyFeedback(); onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (selected) theme.onAccentColor() else theme.accentColor(), modifier = Modifier.size(16.dp))
        }
        Text(
            label,
            color = if (selected) theme.onAccentColor() else theme.textColor(),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/**
 * Read-only box that looks like a text field and mirrors an [dev.kiborde.panel.InternalEditor]:
 * tapping it activates the editor (the IME then shows the letter keys below the panel) and puts
 * the caret under the finger.
 */
@Composable
fun FakeTextField(
    host: PanelHost,
    text: String,
    hint: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    maxLines: Int = 4,
    /** The field's editor: gives the caret, and moves it where the text is tapped. */
    editor: InternalEditor? = null,
    leading: @Composable (RowScope.() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val theme = host.theme.value
    // Single line: a pill (search bars); multi-line: large rounded corners.
    val shape = if (maxLines == 1) RoundedCornerShape(50) else RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(theme.keyColor())
            .border(
                BorderStroke(if (active) 2.dp else 1.dp, if (active) theme.accentColor() else Color.Transparent),
                shape,
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading?.invoke(this)
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) {
                Text(hint, color = theme.hintColor(), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (active || text.isNotEmpty()) {
                CaretText(
                    text,
                    cursor = if (active) editor?.cursor ?: text.length else null,
                    color = theme.textColor(),
                    caretColor = theme.accentColor(),
                    fontSize = 15.sp,
                    singleLine = maxLines == 1,
                    modifier = Modifier.fillMaxWidth().heightIn(max = with(LocalDensity.current) { (15.sp * 1.4f * maxLines).toDp() }),
                ) { offset ->
                    if (!active) onClick()
                    // An empty field, or one that shows something else until it is opened, has no offset.
                    if (editor != null && editor.text.value == text) editor.moveCursorTo(offset)
                }
            }
        }
        trailing?.invoke(this)
    }
}
