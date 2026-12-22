package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The last word is the one just typed. */
class ParticipleRuleTest {

    private fun correct(text: String): String? {
        val tokens = Tokenizer.segments(text).last()
        return FrenchRules.onWord(tokens.dropLast(1), tokens.last()) { true }
    }

    @Test
    fun mistakesAreCorrected() {
        assertEquals("fini", correct("vous avez finit"))
        assertEquals("parti", correct("il est partit"))
        assertEquals("compris", correct("j'ai pas compri"))
        assertEquals("fait", correct("j'ai fais"))
        assertEquals("choisi", correct("on a déjà choisit"))
        assertEquals("mangé", correct("j'ai manger"))
        assertEquals("aller", correct("je vais allé"))
        assertEquals("manger", correct("il faut mangez"))
        assertEquals("commencer", correct("on peut commencé"))
    }

    @Test
    fun correctTextIsKept() {
        for (text in listOf(
            "il partit",
            "elle finit",
            "je vais chez",
            "rien a manger",
            "les avions décoller",
            "il va assez",
            "tu fais",
            "vous allez",
        )) assertNull(text, correct(text))
    }
}
