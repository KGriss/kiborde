package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The last word is the one that follows the word corrected. */
class ImperativeRuleTest {

    private fun correct(text: String): String? {
        val tokens = Tokenizer.segments(text).last()
        return FrenchRules.onNextWord(tokens.dropLast(2), tokens[tokens.size - 2], tokens.last())
    }

    @Test
    fun ordersLoseTheirMistakes() {
        assertEquals("attends", correct("attend moi"))
        assertEquals("attends", correct("oui mais attend moi"))
        assertEquals("dis", correct("Dit moi"))
        assertEquals("envoie", correct("envoi moi"))
        assertEquals("appelle", correct("stp appel moi"))
        assertEquals("donne", correct("donnes moi"))
        assertEquals("mets", correct("met toi"))
    }

    @Test
    fun correctTextIsKept() {
        for (text in listOf("attends moi", "dis moi", "on dit moi", "comme dit moi", "un appel moi", "il attend toi", "on dit toi", "tu donnes moi")) {
            assertNull(text, correct(text))
        }
    }
}
