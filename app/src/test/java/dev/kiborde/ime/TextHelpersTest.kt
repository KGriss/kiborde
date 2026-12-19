package dev.kiborde.ime

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextHelpersTest {
    private val sentences = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

    @Test
    fun capitalisation() {
        assertTrue(TextHelpers.shouldCapitalize("", sentences, true))
        assertTrue(TextHelpers.shouldCapitalize("Fin. ", sentences, true))
        assertTrue(TextHelpers.shouldCapitalize("Quoi ? ", sentences, true))
        assertTrue(TextHelpers.shouldCapitalize("Fin.\n", sentences, true))
        assertTrue(TextHelpers.shouldCapitalize("Il a dit : « Fin. » ", sentences, true))
        assertTrue(TextHelpers.shouldCapitalize("Fin. «", sentences, true))
        assertFalse(TextHelpers.shouldCapitalize("Bonjour ", sentences, true))
        assertFalse(TextHelpers.shouldCapitalize("Bonjour, ", sentences, true))
        assertFalse(TextHelpers.shouldCapitalize("Fin.", sentences, true))
        assertFalse(TextHelpers.shouldCapitalize("", 0, true))
        assertTrue(TextHelpers.shouldCapitalize("jean ", InputType.TYPE_TEXT_FLAG_CAP_WORDS, true))
    }

    @Test
    fun graphemes() {
        assertEquals(4, TextHelpers.lastGraphemeLength("a👍🏽"))
        assertEquals(4, TextHelpers.lastGraphemeLength("🇫🇷"))
        assertEquals(1, TextHelpers.lastGraphemeLength("ab"))
        assertEquals(0, TextHelpers.lastGraphemeLength(""))
    }

    @Test
    fun previousWordDeletion() {
        assertEquals(6, TextHelpers.previousWordDeleteLength("salut monde "))
        assertEquals(1, TextHelpers.previousWordDeleteLength("salut."))
        assertEquals(11, TextHelpers.previousWordDeleteLength("aujourd'hui"))
        assertEquals(10, TextHelpers.wordsBackLength("un deux trois", 2))
    }

    @Test
    fun wordAroundCursor() {
        assertEquals(7 to 0, TextHelpers.wordAroundCursor("salut bonjour", ""))
        assertEquals(3 to 4, TextHelpers.wordAroundCursor("bon", "jour monde"))
        assertEquals(2 to 0, TextHelpers.wordAroundCursor("j'aime j'ai", ""))
        assertEquals(2 to 0, TextHelpers.wordAroundCursor("qu'il", ""))
        assertEquals(11 to 0, TextHelpers.wordAroundCursor("aujourd'hui", ""))
        assertNull(TextHelpers.wordAroundCursor("salut ", ""))
        assertNull(TextHelpers.wordAroundCursor("mp3", ""))
    }
}
