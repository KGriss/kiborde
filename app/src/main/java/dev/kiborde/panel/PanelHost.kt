package dev.kiborde.panel

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import dev.kiborde.prefs.Prefs
import dev.kiborde.theme.KeyboardTheme

/**
 * Identifies the panels that can replace (or sit above) the letter keys.
 */
enum class PanelId {
    /** The regular letter keyboard (no panel). */
    KEYBOARD,
    EMOJI,
    CLIPBOARD,
    TRANSLATE,
    IMAGES,
    BROWSER,
    /** Cursor arrows, selection, copy / cut / paste / select all, undo / redo. */
    TEXT_EDIT,
    /** ASCII emoticons / kaomoji ( ¯\_(ツ)_/¯ ). */
    KAOMOJI,
}

/**
 * A text field that lives INSIDE the keyboard (emoji search, translator input, image search,
 * browser address bar...). A keyboard cannot type into its own window through the system IME,
 * so while an [InternalEditor] is active the IME shows its letter keys below the panel and
 * routes every key press to the editor instead of the app's text field.
 */
interface InternalEditor {
    /** Current text of the internal field (observable). */
    val text: State<String>
    val hint: String
    /** Caret position in [text]. */
    val cursor: Int get() = text.value.length
    /** False when the panel keeps its size and layout while this field is typed into. */
    val compactPanel: Boolean get() = true
    /** Inserts [text] at the caret. */
    fun insert(text: String)
    /** Deletes the character before the caret. */
    fun deleteBackward()
    fun deleteWordBackward() = deleteBackward()
    fun moveCursorTo(position: Int) = Unit
    /** Moves the caret by [delta] characters (space bar swipe). */
    fun moveCursor(delta: Int)
    /** Enter / action key pressed. */
    fun onAction()
}

/**
 * Services offered by the IME to every panel. Implemented by the IME service.
 * All methods must be called on the main thread.
 */
interface PanelHost {
    val context: Context
    val prefs: Prefs
    val theme: State<KeyboardTheme>

    /** Inserts text at the cursor of the app's text field (finishes any composing word first). */
    fun commitText(text: String)

    /**
     * Changes each time the keyboard starts typing into another field. What a panel prepared for one
     * field (a download, a replacement) must not end up in the next one, maybe another conversation.
     */
    val inputSession: Int

    /** Deletes one character / the selection before the cursor in the app's text field. */
    fun deleteBackward()

    /**
     * Sends rich content (image, GIF, sticker) to the app via InputConnection#commitContent.
     * [uri] must be a content:// URI readable by the target app (use the app FileProvider,
     * authority "${applicationId}.fileprovider", folder cache/shared_media/).
     * @return false if the editor does not accept [mimeType]; the panel should then fall back
     * (copy to clipboard + toast, or commit a link).
     */
    fun commitImage(uri: Uri, mimeType: String, description: String): Boolean

    /** MIME types accepted by the current editor (EditorInfo.contentMimeTypes). */
    fun acceptedMimeTypes(): List<String>

    fun textBeforeCursor(maxChars: Int): String
    fun textAfterCursor(maxChars: Int): String
    fun selectedText(): String?

    /** Full text of the field when obtainable (ExtractedText), else null. */
    fun fullText(): String?

    /** The app's field holds a password: its text must not be sent anywhere. */
    val isPasswordField: Boolean

    /** Replaces the whole content of the app's text field (used by the translator). */
    fun replaceFullText(text: String)

    /** Sends a key event (e.g. KEYCODE_DPAD_LEFT) with optional meta state to the app. */
    fun sendKey(keyCode: Int, metaState: Int = 0)

    /** Performs a context menu action (android.R.id.copy, cut, paste, selectAll, undo, redo). */
    fun performContextMenuAction(id: Int)

    /** Shows [panel] (KEYBOARD returns to the letters). */
    fun openPanel(panel: PanelId)

    fun closePanel() = openPanel(PanelId.KEYBOARD)

    /**
     * Activates an internal editor: letter keys are shown below the panel and keystrokes go to
     * [editor]. Pass null to give the keys back to the app's text field.
     */
    fun setInternalEditor(editor: InternalEditor?)

    /** Short user message (Toast-like, shown inside the keyboard). */
    fun showMessage(message: String)

    /** Plays the configured key feedback (vibration/sound) – for panel buttons. */
    fun keyFeedback()
}

/**
 * A panel implementation. Panels are stateless singletons; state lives in their own
 * remember{} / repositories. [Content] fills the area given by the IME:
 *  - normally the whole keys area (same height as the letter keyboard);
 *  - when the panel activated an [InternalEditor], a compact area above the keys
 *    ([compact] = true, about 3 key rows high).
 */
interface KeyboardPanel {
    val id: PanelId

    /**
     * The panel sits above the keys instead of replacing them (mini browser): the keys keep typing
     * into the app's field and the suggestion strip stays between the panel and the keys.
     */
    val aboveKeys: Boolean get() = false

    /**
     * For a panel [aboveKeys]: it also takes the room of the keys while no [InternalEditor] is active.
     * The height of the whole does not change.
     */
    val hidesIdleKeys: Boolean get() = false

    @Composable
    fun Content(host: PanelHost, compact: Boolean)
}
