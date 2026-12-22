package dev.kiborde.engine.correction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WishRuleTest {

    private fun correct(word: String, next: String): String? = FrenchRules.onNextWord(emptyList(), word, next)

    @Test
    fun wishesAgree() {
        assertEquals("bon", correct("Bonne", "anniversaire"))
        assertEquals("bonnes", correct("bonne", "vacances"))
        assertEquals("bonne", correct("bon", "année"))
        assertNull(correct("bon", "anniversaire"))
        assertNull(correct("bonnes", "vacances"))
        assertNull(correct("bonne", "idée"))
    }
}
