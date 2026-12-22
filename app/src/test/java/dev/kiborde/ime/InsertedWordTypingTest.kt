package dev.kiborde.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionResult
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Words added in the middle of a text, with the cursor right before the next word. */
class InsertedWordTypingTest {

    /** Types [keys] in [text], with the cursor at the `|`. */
    private fun RealTyping.insert(text: String, keys: String): String {
        newMessage()
        val cursor = text.indexOf('|')
        editor.setTextExternally(text.replace("|", ""), cursor)
        editor.flushUpdates()
        return type(keys)
    }

    @Test
    fun wordsTypedRightBeforeAnotherOneAreCorrected() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        assertEquals("Salut, c'était bien oui.", typing.insert("Salut, |oui.", "cetait bien "))
        assertEquals("Je suis très content", typing.insert("Je suis |content", "tres "))
    }

    @Test
    fun oneBackspaceGivesTheTypedWordBack() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        assertEquals("Je suis tres content", typing.insert("Je suis |content", "tres < "))
    }

    @Test
    fun lettersAddedToAWordAreNotAWord() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        assertEquals("C'est inutile", typing.insert("C'est |utile", "in"))
        assertEquals("Un l'homme", typing.insert("Un l'|omme", "h"))
        assertEquals("Un bonjour", typing.insert("Un bo|jour", "n"))
    }

    @Test
    fun sendingDoesNotCorrectTheStartOfALongerWord() {
        val editor = FakeEditor()
        val backend = FakeBackend()
        val logic = InputLogic(editor, backend) { 0L }
        editor.onUpdate = { s, e, cs, ce -> logic.onUpdateSelection(s, e, cs, ce) }
        val un = Suggestion("un", SuggestionKind.CORRECTION, 1f)
        backend.scripted["in"] = SuggestionResult(listOf(un), un, false)
        logic.setInitialSelection(0, 0)
        logic.startInput(FieldConfig.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND))
        editor.setTextExternally("utile", 0)
        editor.flushUpdates()
        for (c in "in") logic.onCharacter(c.toString())
        logic.onEnter()
        assertEquals("inutile", editor.toString())
    }
}
