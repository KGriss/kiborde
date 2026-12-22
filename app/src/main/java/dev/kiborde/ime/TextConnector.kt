package dev.kiborde.ime

import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/**
 * The subset of [InputConnection] used by [InputLogic]. Abstracted so that the logic runs in JVM
 * unit tests against a fake editor. Every method tolerates a missing connection (no-op / null).
 */
interface TextConnector {
    fun beginBatchEdit()
    fun endBatchEdit()
    fun getTextBeforeCursor(n: Int): CharSequence?
    fun getTextAfterCursor(n: Int): CharSequence?
    fun getSelectedText(): CharSequence?
    fun commitText(text: CharSequence)
    fun setComposingText(text: CharSequence)
    fun setComposingRegion(start: Int, end: Int)
    fun finishComposingText()
    fun deleteSurroundingText(before: Int, after: Int)
    fun setSelection(start: Int, end: Int)
    fun performEditorAction(action: Int)
    fun performContextMenuAction(id: Int)
    /** Sends a key down + up pair. */
    fun sendKey(keyCode: Int, metaState: Int = 0)
    /** Full text of the field when the editor supports it. */
    fun getExtractedText(): CharSequence?
}

/** [TextConnector] backed by the current [InputConnection] of the IME service. */
class AndroidTextConnector(private val provider: () -> InputConnection?) : TextConnector {
    private inline fun <T> ic(block: (InputConnection) -> T): T? = try {
        provider()?.let(block)
    } catch (e: RuntimeException) {
        // Some apps' connections throw (DeadObject wrapped, buggy custom editors): never crash the IME.
        null
    }

    override fun beginBatchEdit() { ic { it.beginBatchEdit() } }
    override fun endBatchEdit() { ic { it.endBatchEdit() } }
    override fun getTextBeforeCursor(n: Int): CharSequence? = ic { it.getTextBeforeCursor(n, 0) }
    override fun getTextAfterCursor(n: Int): CharSequence? = ic { it.getTextAfterCursor(n, 0) }
    override fun getSelectedText(): CharSequence? = ic { it.getSelectedText(0) }
    override fun commitText(text: CharSequence) { ic { it.commitText(text, 1) } }
    override fun setComposingText(text: CharSequence) { ic { it.setComposingText(text, 1) } }
    override fun setComposingRegion(start: Int, end: Int) { ic { it.setComposingRegion(start, end) } }
    override fun finishComposingText() { ic { it.finishComposingText() } }
    override fun deleteSurroundingText(before: Int, after: Int) { ic { it.deleteSurroundingText(before, after) } }
    override fun setSelection(start: Int, end: Int) { ic { it.setSelection(start, end) } }
    override fun performEditorAction(action: Int) { ic { it.performEditorAction(action) } }
    override fun performContextMenuAction(id: Int) { ic { it.performContextMenuAction(id) } }

    override fun sendKey(keyCode: Int, metaState: Int) {
        ic {
            val now = SystemClock.uptimeMillis()
            fun send(action: Int, code: Int) = it.sendKeyEvent(
                KeyEvent(
                    now, now, action, code, 0, metaState, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                ),
            )
            // Text views extend the selection while the Shift key itself is down: the meta state of
            // the arrow alone is not enough for them.
            val shift = metaState and KeyEvent.META_SHIFT_ON != 0
            if (shift) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT)
            send(KeyEvent.ACTION_DOWN, keyCode)
            send(KeyEvent.ACTION_UP, keyCode)
            if (shift) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT)
        }
    }

    override fun getExtractedText(): CharSequence? = ic {
        it.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 100_000 }, 0)?.text
    }
}
