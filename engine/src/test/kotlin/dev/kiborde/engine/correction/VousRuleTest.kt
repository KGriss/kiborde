package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VousRuleTest {

    private fun correct(text: String): String? =
        FrenchRules.onWord(Tokenizer.previousTokens(text.substringBeforeLast(' ') + " "), text.substringAfterLast(' ')) { it in setOf("passez", "fatiguez") }

    @Test
    fun verbAfterVous() {
        assertEquals("passez", correct("j'espère que vous passé"))
        assertNull(correct("avez vous passé"))
        assertNull(correct("je vous passé"))
        assertNull(correct("vous fatigué"))
    }
}
