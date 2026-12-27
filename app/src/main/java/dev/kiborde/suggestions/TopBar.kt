package dev.kiborde.suggestions

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TagFaces
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.R
import dev.kiborde.engine.Suggestion
import dev.kiborde.panel.PanelId

/** Height of the top bar (suggestion strip / toolbar). */
val TOP_BAR_HEIGHT = 46.dp

/**
 * The bar above the keys: suggestion strip, toolbar, panel header, voice and message states.
 */
@Composable
fun TopBar(state: ImeUiState, actions: TopBarActions) {
    val theme = state.theme
    val bg = Color(theme.stripBackground)
    val fg = Color(theme.stripText)
    Box(
        Modifier
            .fillMaxWidth()
            .height(TOP_BAR_HEIGHT)
            .background(bg),
    ) {
        val mode = when {
            state.message != null -> BarMode.MESSAGE
            state.voiceListening -> BarMode.VOICE
            state.panel != PanelId.KEYBOARD && !state.panelAboveKeys -> BarMode.PANEL
            state.pendingRemoval != null -> BarMode.REMOVAL
            state.autofill.isNotEmpty() -> BarMode.AUTOFILL
            state.showToolbar && state.suggestionsEnabled && !state.strip.isEmpty && state.toolbarRequested -> BarMode.TOOLBAR_CLOSABLE
            state.showToolbar -> BarMode.TOOLBAR
            else -> BarMode.SUGGESTIONS
        }
        AnimatedContent(
            targetState = mode,
            // Sequential fade (out, then in) so that icons and words never overlap mid-transition.
            transitionSpec = { fadeIn(tween(110, delayMillis = 70)) togetherWith fadeOut(tween(70)) },
            label = "topbar",
        ) { m ->
            when (m) {
                BarMode.MESSAGE -> MessageBar(state.message.orEmpty(), fg)
                BarMode.VOICE -> VoiceBar(state, actions, fg)
                BarMode.PANEL -> PanelHeader(state, actions, fg)
                BarMode.AUTOFILL -> AutofillRow(state, actions)
                BarMode.REMOVAL -> RemovalBar(state.pendingRemoval.orEmpty(), actions, fg, Color(theme.accent))
                // The close chevron is part of the mode: the outgoing row must not re-layout
                // (and jump) while it fades out.
                BarMode.TOOLBAR -> ToolbarRow(state, actions, closable = false)
                BarMode.TOOLBAR_CLOSABLE -> ToolbarRow(state, actions, closable = true)
                BarMode.SUGGESTIONS -> SuggestionRow(state, actions, fg)
            }
        }
    }
}

private enum class BarMode { MESSAGE, VOICE, PANEL, REMOVAL, AUTOFILL, TOOLBAR, TOOLBAR_CLOSABLE, SUGGESTIONS }

@Composable
private fun BarIconButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    width: Dp = 42.dp,
    background: Color = Color.Transparent,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(TOP_BAR_HEIGHT)
            .width(width)
            .padding(vertical = if (background == Color.Transparent) 0.dp else 3.dp)
            .clip(CircleShape)
            .background(background)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(bounded = false, radius = 20.dp),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SuggestionRow(state: ImeUiState, actions: TopBarActions, fg: Color) {
    val strip = state.strip
    val accent = Color(state.theme.accent)
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        BarIconButton(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.kb_toolbar), Color(state.theme.keyHintText), width = 40.dp) {
            actions.onFeedback(); actions.onToggleToolbar()
        }
        val clip = state.recentClip
        if (clip != null) {
            ClipChip(clip, fg, Color(state.theme.keyBackground)) { actions.onPasteClip(clip) }
        }
        SlotCell(strip.left, fg, accent, actions)
        SlotCell(strip.center, fg, accent, actions)
        SlotCell(strip.right, fg, accent, actions)
        for (emoji in strip.emojis) {
            EmojiChip(emoji, actions)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.SlotCell(slot: StripSlot?, fg: Color, accent: Color, actions: TopBarActions) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (slot == null) Modifier else Modifier.combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    onClick = { actions.onFeedback(); actions.onSuggestionPicked(slot.suggestion) },
                    onLongClick = if (slot.isVerbatim) null else ({ actions.onSuggestionLongPressed(slot.suggestion) }),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (slot != null) {
            val color = if (slot.isAutoCorrection) accent else fg
            Text(
                text = slot.display,
                color = if (slot.isVerbatim) fg.copy(alpha = 0.8f) else color,
                fontSize = 18.sp,
                fontWeight = if (slot.isAutoCorrection || slot.isPrimary) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun EmojiChip(emoji: Suggestion, actions: TopBarActions) {
    Box(
        Modifier
            .fillMaxHeight()
            .widthIn(min = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = { actions.onFeedback(); actions.onSuggestionPicked(emoji) }),
        contentAlignment = Alignment.Center,
    ) {
        Text(emoji.text, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
private fun ClipChip(text: String, fg: Color, chipBg: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(vertical = 7.dp, horizontal = 2.dp)
            .widthIn(max = 150.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(chipBg)
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text.replace('\n', ' '), color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToolbarRow(state: ImeUiState, actions: TopBarActions, closable: Boolean) {
    // Material 3 Expressive: the shortcuts use the accent color, like the keyboard's function keys.
    val accent = Color(state.theme.accent)
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (closable) {
            BarIconButton(
                Icons.Outlined.KeyboardArrowDown,
                stringResource(R.string.kb_suggestions),
                accent,
                width = 40.dp,
                background = Color(state.theme.keyBackgroundPressed),
            ) {
                actions.onFeedback(); actions.onToggleToolbar()
            }
        }
        val items = state.toolbarItems
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // Every shortcut fits on the row when possible (narrower buttons), instead of the
            // last one being cut off at the edge; the row only scrolls on very narrow screens.
            val count = items.size + 2
            val itemWidth = (maxWidth / count).coerceIn(36.dp, 48.dp)
            Row(
                Modifier
                    .fillMaxSize()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = if (itemWidth * count <= maxWidth) Arrangement.SpaceEvenly else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (item in items) {
                    BarIconButton(iconFor(item), labelFor(item), accent, width = itemWidth) { actions.onFeedback(); actions.onToolbarAction(item) }
                }
                BarIconButton(Icons.Outlined.SwapHoriz, stringResource(R.string.kb_one_handed), accent, width = itemWidth) {
                    actions.onFeedback(); actions.onToggleOneHanded()
                }
                BarIconButton(Icons.Outlined.Settings, stringResource(R.string.kb_settings), accent, width = itemWidth) {
                    actions.onFeedback(); actions.onOpenSettings()
                }
            }
        }
    }
}

@Composable
private fun AutofillRow(state: ImeUiState, actions: TopBarActions) {
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        BarIconButton(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.kb_back), Color(state.theme.accent), width = 40.dp) {
            actions.onFeedback(); actions.onDismissAutofill()
        }
        // The chips are surfaces of another process: plain Android views, not Compose.
        AndroidView(
            factory = { context ->
                ChipScroller(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
                }
            },
            update = { scroll ->
                val row = scroll.getChildAt(0) as LinearLayout
                row.removeAllViews()
                for (chip in state.autofill) {
                    (chip.parent as? ViewGroup)?.removeView(chip)
                    row.addView(chip)
                }
            },
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

/**
 * The chips are surfaces drawn over the keyboard window, which scrolling does not clip:
 * without this they would cover the back chevron (see AOSP's InlineContentClipView).
 */
private class ChipScroller(context: Context) : HorizontalScrollView(context) {
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        clipChips()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        clipChips()
    }

    private fun clipChips() {
        val row = getChildAt(0) as ViewGroup
        for (i in 0 until row.childCount) {
            val chip = row.getChildAt(i)
            val left = scrollX - chip.left
            chip.clipBounds = Rect(left, 0, left + width, chip.height)
        }
    }
}

@Composable
private fun PanelHeader(state: ImeUiState, actions: TopBarActions, fg: Color) {
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(onClick = { actions.onFeedback(); actions.onClosePanel() })
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.kb_back), tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("ABC", color = fg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Text(
            panelTitle(state.panel),
            color = fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Spacer(Modifier.width(72.dp))
    }
}

@Composable
private fun RemovalBar(word: String, actions: TopBarActions, fg: Color, accent: Color) {
    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.kb_remove_word, word),
            color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextAction(stringResource(R.string.kb_cancel), fg) { actions.onRemovalCancelled() }
        TextAction(stringResource(R.string.kb_remove), accent) { actions.onRemovalConfirmed(word) }
    }
}

@Composable
private fun TextAction(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun VoiceBar(state: ImeUiState, actions: TopBarActions, fg: Color) {
    val transition = rememberInfiniteTransition(label = "mic")
    val pulse = transition.animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "pulse")
    Row(
        Modifier
            .fillMaxSize()
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Mic, contentDescription = null, tint = Color(state.theme.accent),
            modifier = Modifier.size(22.dp).alpha(pulse.value))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.kb_voice_listening), color = fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
        BarIconButton(Icons.Outlined.Stop, stringResource(R.string.kb_voice_stop), fg) { actions.onStopVoice() }
    }
}

@Composable
private fun MessageBar(message: String, fg: Color) {
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(message, color = fg, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

private fun iconFor(item: ToolbarAction): ImageVector = when (item) {
    ToolbarAction.EMOJI -> Icons.Outlined.EmojiEmotions
    ToolbarAction.CLIPBOARD -> Icons.Outlined.ContentPaste
    ToolbarAction.TRANSLATE -> Icons.Outlined.Translate
    ToolbarAction.MEMES -> Icons.Outlined.Image
    ToolbarAction.BROWSER -> Icons.Outlined.Public
    ToolbarAction.TEXT_EDIT -> Icons.Outlined.OpenWith
    ToolbarAction.KAOMOJI -> Icons.Outlined.TagFaces
    ToolbarAction.VOICE -> Icons.Outlined.Mic
}

@Composable
private fun labelFor(item: ToolbarAction): String = stringResource(
    when (item) {
        ToolbarAction.EMOJI -> R.string.panel_emoji
        ToolbarAction.CLIPBOARD -> R.string.panel_clipboard
        ToolbarAction.TRANSLATE -> R.string.panel_translate
        ToolbarAction.MEMES -> R.string.panel_memes
        ToolbarAction.BROWSER -> R.string.panel_browser
        ToolbarAction.TEXT_EDIT -> R.string.panel_text_edit
        ToolbarAction.KAOMOJI -> R.string.panel_kaomoji
        ToolbarAction.VOICE -> R.string.kb_voice
    },
)

@Composable
private fun panelTitle(panel: PanelId): String = when (panel) {
    PanelId.KEYBOARD -> ""
    PanelId.EMOJI -> stringResource(R.string.panel_emoji)
    PanelId.CLIPBOARD -> stringResource(R.string.panel_clipboard)
    PanelId.TRANSLATE -> stringResource(R.string.panel_translate)
    PanelId.MEMES -> stringResource(R.string.panel_memes)
    PanelId.BROWSER -> stringResource(R.string.panel_browser)
    PanelId.TEXT_EDIT -> stringResource(R.string.panel_text_edit)
    PanelId.KAOMOJI -> stringResource(R.string.panel_kaomoji)
}
