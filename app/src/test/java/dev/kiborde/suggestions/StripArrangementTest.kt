package dev.kiborde.suggestions

import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionResult
import dev.kiborde.ime.SuggestionsUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StripArrangementTest {
    private fun s(t: String, k: SuggestionKind = SuggestionKind.COMPLETION) = Suggestion(t, k, 1f)

    @Test
    fun autocorrectionInCenterAndTypedWordQuotedOnLeft() {
        val result = SuggestionResult(listOf(s("bonjour", SuggestionKind.CORRECTION), s("bonjours"), s("🙂", SuggestionKind.EMOJI)), s("bonjour", SuggestionKind.CORRECTION), false)
        val a = StripArrangement.from(SuggestionsUpdate("bonjoru", result, autocorrectActive = true, enabled = true))
        assertEquals("bonjour", a.center!!.display)
        assertTrue(a.center!!.isAutoCorrection)
        assertEquals("« bonjoru »", a.left!!.display)
        assertTrue(a.left!!.isVerbatim)
        assertEquals("bonjours", a.right!!.display)
        assertEquals("🙂", a.emojis.single().text)
    }

    @Test
    fun validTypedWordInCenter() {
        val result = SuggestionResult(listOf(s("merci", SuggestionKind.TYPED), s("mercis"), s("mercredi")), null, true)
        val a = StripArrangement.from(SuggestionsUpdate("merci", result, autocorrectActive = false, enabled = true))
        assertEquals("merci", a.center!!.display)
        assertEquals("mercis", a.left!!.display)
        assertEquals("mercredi", a.right!!.display)
    }

    @Test
    fun predictions() {
        val result = SuggestionResult(listOf(s("je", SuggestionKind.PREDICTION), s("le", SuggestionKind.PREDICTION), s("la", SuggestionKind.PREDICTION)), null, false)
        val a = StripArrangement.from(SuggestionsUpdate("", result, autocorrectActive = false, enabled = true))
        assertEquals(listOf("le", "je", "la"), listOf(a.left!!.display, a.center!!.display, a.right!!.display))
    }

    @Test
    fun disabledGivesEmpty() {
        val a = StripArrangement.from(SuggestionsUpdate.NONE)
        assertTrue(a.isEmpty)
        assertNull(a.center)
    }
}
