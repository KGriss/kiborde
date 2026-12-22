package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The last word is the one just typed. */
class SubjectVerbRuleTest {

    private fun correct(text: String): String? {
        val tokens = Tokenizer.segments(text).last()
        return FrenchRules.onWord(tokens.dropLast(1), tokens.last()) { true }
    }

    @Test
    fun mistakesAreCorrected() {
        assertEquals("as", correct("ce que tu a"))
        assertEquals("as", correct("tu m'a"))
        assertEquals("fais", correct("tu ne le fait"))
        assertEquals("veux", correct("quand tu veut"))
        assertEquals("viennes", correct("il faut que tu vienne"))
        assertEquals("peux", correct("je peut"))
        assertEquals("ai", correct("j'est"))
        assertEquals("fais", correct("je me fait"))
        assertEquals("fait", correct("il fais"))
        assertEquals("peut", correct("on peu"))
        assertEquals("faut", correct("il fo"))
        assertEquals("sont", correct("ils son"))
        assertEquals("veulent", correct("elles veule"))
        assertEquals("va", correct("ça vas"))
        assertEquals("sommes", correct("nous somme"))
    }

    @Test
    fun correctTextIsKept() {
        for (text in listOf(
            "il s'est tu a",
            "veux-tu a",
            "avec elle vas",
            "pour ça fais",
            "il a",
            "tu as",
            "je fais",
            "elle est",
            "fais ça viens",
        )) assertNull(text, correct(text))
    }
}
