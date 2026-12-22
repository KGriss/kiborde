package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The last word is the one that follows the word corrected. */
class ContractionRuleTest {

    private fun correct(text: String): String? {
        val tokens = Tokenizer.segments(text).last()
        return FrenchRules.onNextWord(tokens.dropLast(2), tokens[tokens.size - 2], tokens.last())
    }

    @Test
    fun mistakesAreCorrected() {
        assertEquals("c'est", correct("ces pas"))
        assertEquals("c'est", correct("mais ces quoi"))
        assertEquals("c'est", correct("ses toi"))
        assertEquals("t'es", correct("tes où"))
        assertEquals("t'as", correct("tas mangé"))
        assertEquals("l'a", correct("il la mangé"))
        assertEquals("l'ai", correct("je les vu"))
        assertEquals("m'a", correct("il ma dit"))
        assertEquals("m'as", correct("tu ma dit"))
        assertEquals("t'a", correct("on ta vu"))
    }

    @Test
    fun correctTextIsKept() {
        for (text in listOf(
            "ces photos",
            "tous ces bons",
            "ses pas",
            "tes parents",
            "un tas pas",
            "il la regarde",
            "je les vois",
            "avec elle ma vie",
            "dans tes pas",
            "ces trop longues",
        )) assertNull(text, correct(text))
    }
}
