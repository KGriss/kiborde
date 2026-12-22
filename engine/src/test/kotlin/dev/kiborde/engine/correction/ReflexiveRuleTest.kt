package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReflexiveRuleTest {

    private fun applies(text: String): Boolean {
        val tokens = Tokenizer.segments(text).last()
        return ReflexiveRule.applies(tokens.dropLast(2), tokens[tokens.size - 2], tokens.last())
    }

    @Test
    fun heItIsBecomesHeHimself() {
        for (text in listOf("il c'est trompé", "elle c'est perdu", "on c'est vus")) assertTrue(text, applies(text))
        for (text in listOf("c'est trompé", "il c'est lui", "avec elle c'est passé", "il s'est trompé")) assertFalse(text, applies(text))
    }
}
