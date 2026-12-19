package dev.kiborde.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kiborde.panel.PanelHost
import dev.kiborde.theme.KeyboardTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Colors of the current keyboard theme as Compose [Color]s. */
val KeyboardTheme.backgroundColor get() = Color(background)
val KeyboardTheme.keyColor get() = Color(keyBackground)
val KeyboardTheme.keyPressedColor get() = Color(keyBackgroundPressed)
val KeyboardTheme.specialKeyColor get() = Color(specialKeyBackground)
val KeyboardTheme.textColor get() = Color(keyText)
val KeyboardTheme.hintColor get() = Color(keyHintText)
val KeyboardTheme.accentColor get() = Color(accent)
val KeyboardTheme.onAccentColor get() = Color(onAccent)
val KeyboardTheme.dividerColor get() = Color(stripDivider)

/**
 * Pointer modifier: [onPress] runs on touch down; if [repeat] is true, [onRepeat] then runs
 * every [intervalMs] after [initialDelayMs] while the finger stays down. [onLongPress] (no repeat)
 * runs when the press lasts longer than the system long-press timeout.
 */
fun Modifier.pressAndRepeat(
    repeat: Boolean,
    initialDelayMs: Long = 350,
    intervalMs: Long = 45,
    onPressedChange: (Boolean) -> Unit = {},
    onLongPress: (() -> Unit)? = null,
    onPress: () -> Unit,
    onRepeat: () -> Unit = onPress,
): Modifier = pointerInput(repeat, onLongPress != null) {
    val longPress = onLongPress
    detectTapGestures(
        onLongPress = longPress?.let { lp -> { _: Offset -> lp() } },
        onPress = {
            onPressedChange(true)
            onPress()
            try {
                coroutineScope {
                    val job = if (repeat) launch {
                        delay(initialDelayMs)
                        while (true) {
                            onRepeat()
                            delay(intervalMs)
                        }
                    } else null
                    tryAwaitRelease()
                    job?.cancel()
                }
            } finally {
                onPressedChange(false)
            }
        },
    )
}

/**
 * Key-like button used across panels. Fires on touch down (like real keys) with key feedback,
 * optionally auto-repeating while held.
 */
@Composable
fun PanelKeyButton(
    host: PanelHost,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    repeat: Boolean = false,
    accent: Boolean = false,
    special: Boolean = true,
    active: Boolean = false,
    cornerDp: Int = 10,
    content: @Composable BoxScope.(contentColor: Color) -> Unit,
) {
    val theme = host.theme.value
    var pressed by remember { mutableStateOf(false) }
    val currentClick by rememberUpdatedState(onClick)
    val base = when {
        accent || active -> theme.accentColor
        special -> theme.specialKeyColor
        else -> theme.keyColor
    }
    val bg = if (pressed) theme.keyPressedColor else base
    val fg = if ((accent || active) && !pressed) theme.onAccentColor else theme.textColor
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerDp.dp))
            .background(bg)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .pressAndRepeat(
                repeat = repeat,
                onPressedChange = { pressed = it },
                onPress = {
                    host.keyFeedback()
                    currentClick()
                },
                onRepeat = { currentClick() },
            ),
        contentAlignment = Alignment.Center,
    ) { content(fg) }
}
