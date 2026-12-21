package dev.kiborde.panel

import org.junit.Assert.assertEquals
import org.junit.Test

class TextFieldEditorTest {
    private class Field : TextFieldEditor() {
        public override var value = ""
        override val hint = ""
        override fun onAction() = Unit
    }

    private val field = Field()
    private fun state() = field.value.replaceRange(field.cursor, field.cursor, "|")

    @Test fun editsAtTheCaret() {
        field.insert("bonjour monde")
        field.moveCursor(-6)
        assertEquals("bonjour| monde", state())
        field.insert(" le")
        assertEquals("bonjour le| monde", state())
        field.deleteBackward()
        assertEquals("bonjour l| monde", state())
        field.moveCursorTo(0)
        field.deleteBackward()
        assertEquals("|bonjour l monde", state())
        field.moveCursor(100)
        field.deleteWordBackward()
        assertEquals("bonjour l |", state())
    }

    @Test fun caretGoesToTheEndWhenThePanelReplacesTheText() {
        field.insert("abc")
        field.moveCursorTo(1)
        field.value = "traduction"
        assertEquals("traduction|", state())
        field.value = ""
        field.insert("x")
        assertEquals("x|", state())
    }

    @Test fun caretNeverSplitsAnEmoji() {
        field.insert("a😀b")
        field.moveCursor(-2)
        assertEquals("a|😀b", state())
        field.moveCursor(1)
        assertEquals("a😀|b", state())
        field.deleteBackward()
        assertEquals("a|b", state())
    }
}
