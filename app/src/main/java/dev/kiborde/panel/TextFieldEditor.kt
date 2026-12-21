package dev.kiborde.panel

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.ime.TextHelpers
import java.text.BreakIterator

/**
 * An [InternalEditor] over a plain string held by the panel ([value]), with a movable caret.
 * When the panel replaces the string itself (cleared, swapped, suggestion chip...), the caret
 * goes to its end.
 */
abstract class TextFieldEditor : InternalEditor {
    protected abstract var value: String

    /** Caret position, valid for [caretText] only. */
    private var caret by mutableIntStateOf(0)
    private var caretText by mutableStateOf("")

    final override val text: State<String> = object : State<String> {
        override val value: String get() = this@TextFieldEditor.value
    }

    override val cursor: Int get() = value.let { if (it == caretText) caret else it.length }

    private fun update(newText: String, position: Int) {
        value = newText
        caretText = newText
        caret = position.coerceIn(0, newText.length)
    }

    override fun insert(text: String) {
        val at = cursor
        update(value.replaceRange(at, at, text), at + text.length)
    }

    override fun deleteBackward() = deleteBefore(TextHelpers.lastGraphemeLength(value.substring(0, cursor)))

    override fun deleteWordBackward() = deleteBefore(TextHelpers.previousWordDeleteLength(value.substring(0, cursor)))

    private fun deleteBefore(length: Int) {
        val at = cursor
        if (at > 0 && length > 0) update(value.removeRange((at - length).coerceAtLeast(0), at), at - length)
    }

    override fun moveCursorTo(position: Int) = update(value, position)

    override fun moveCursor(delta: Int) {
        val s = value
        var at = cursor
        if (delta < 0) {
            repeat(-delta) { if (at > 0) at -= TextHelpers.lastGraphemeLength(s.substring(0, at)).coerceAtLeast(1) }
        } else {
            val graphemes = BreakIterator.getCharacterInstance().apply { setText(s) }
            repeat(delta) { if (at < s.length) at = graphemes.following(at) }
        }
        update(s, at)
    }
}
