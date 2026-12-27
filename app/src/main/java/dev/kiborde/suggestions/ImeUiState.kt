package dev.kiborde.suggestions

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.engine.Suggestion
import dev.kiborde.panel.InternalEditor
import dev.kiborde.panel.PanelId
import dev.kiborde.panel.PanelRegistry
import dev.kiborde.theme.KeyboardTheme

/** Entries of the toolbar (pref `toolbarItems`). */
enum class ToolbarAction { EMOJI, CLIPBOARD, TRANSLATE, MEMES, BROWSER, TEXT_EDIT, KAOMOJI, VOICE;

    /** The panel opened by this action, null for actions (VOICE). */
    val panel: PanelId? get() = when (this) {
        EMOJI -> PanelId.EMOJI
        CLIPBOARD -> PanelId.CLIPBOARD
        TRANSLATE -> PanelId.TRANSLATE
        MEMES -> PanelId.MEMES
        BROWSER -> PanelId.BROWSER
        TEXT_EDIT -> PanelId.TEXT_EDIT
        KAOMOJI -> PanelId.KAOMOJI
        VOICE -> null
    }

    companion object {
        fun parse(pref: String): List<ToolbarAction> =
            pref.split(',').mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }.distinct()
    }
}

/**
 * Provider of the most recent clipboard text, for the strip's "paste" chip.
 * Implemented in KibordeImeService on top of ClipboardRepository.
 */
fun interface RecentClipProvider {
    /** Text copied less than a minute ago, or null. */
    fun recentClip(): String?
}

/** Callbacks from the top bar to the IME service. */
interface TopBarActions {
    fun onSuggestionPicked(suggestion: Suggestion)
    fun onSuggestionLongPressed(suggestion: Suggestion)
    fun onRemovalConfirmed(word: String)
    fun onRemovalCancelled()
    fun onToolbarAction(action: ToolbarAction)
    fun onToggleToolbar()
    fun onDismissAutofill()
    fun onOpenSettings()
    fun onToggleOneHanded()
    fun onClosePanel()
    fun onPasteClip(text: String)
    fun onStopVoice()
    fun onFeedback()
}

/** Observable UI state shared by the Compose parts of the keyboard window. */
class ImeUiState {
    var theme by mutableStateOf(KeyboardTheme.LIGHT)
    var strip by mutableStateOf(StripArrangement.EMPTY)

    /** Suggestions are allowed in the current field. */
    var suggestionsEnabled by mutableStateOf(true)

    /** The user explicitly toggled the toolbar on (until the next word is typed). */
    var toolbarRequested by mutableStateOf(false)

    /** Nothing typed before the cursor: the toolbar is shown instead of an empty strip. */
    var contextEmpty by mutableStateOf(true)
    var toolbarItems by mutableStateOf(ToolbarAction.parse("EMOJI,CLIPBOARD,TRANSLATE,MEMES,BROWSER,TEXT_EDIT,VOICE"))
    var panel by mutableStateOf(PanelId.KEYBOARD)
    var internalEditor by mutableStateOf<InternalEditor?>(null)
    var voiceListening by mutableStateOf(false)
    var recentClip by mutableStateOf<String?>(null)
    /** Chips of the autofill service, shown instead of the toolbar or the strip. */
    var autofill by mutableStateOf(emptyList<View>())
    var message by mutableStateOf<String?>(null)
    var pendingRemoval by mutableStateOf<String?>(null)
    var oneHanded by mutableStateOf("off")

    /** The open panel sits above the keys (browser) and the strip keeps showing suggestions. */
    val panelAboveKeys: Boolean
        get() = panel != PanelId.KEYBOARD && internalEditor == null && PanelRegistry[panel]?.aboveKeys == true

    val showToolbar: Boolean
        get() = toolbarRequested || !suggestionsEnabled || (recentClip == null && (contextEmpty || strip.isEmpty))
}
