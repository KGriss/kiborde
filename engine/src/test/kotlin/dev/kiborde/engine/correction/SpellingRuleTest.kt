package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The last word is the one just typed. */
class SpellingRuleTest {

    private fun correct(text: String): String? {
        val tokens = Tokenizer.segments(text).last()
        return FrenchRules.onWord(tokens.dropLast(1), tokens.last()) { true }
    }

    @Test
    fun mistakesAreCorrected() {
        assertEquals("travail", correct("au travaille"))
        assertEquals("travail", correct("mon travaille"))
        assertEquals("langage", correct("le language"))
        assertEquals("connexion", correct("une connection"))
    }

    @Test
    fun correctTextIsKept() {
        for (text in listOf(
            "il travaille",
            "je le travaille",
            "the language",
            "body language",
        )) assertNull(text, correct(text))
    }
}
