package dev.kiborde.engine.correction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaRuleTest {

    @Test
    fun taForTAs() {
        assertEquals("t'as", FrenchRules.onNextWord(listOf("<s>"), "Ta", "vu"))
        assertEquals("t'as", FrenchRules.onNextWord(listOf("<s>", "mais"), "ta", "pas"))
        assertNull(FrenchRules.onNextWord(listOf("<s>"), "ta", "vue"))
        assertNull(FrenchRules.onNextWord(listOf("<s>", "à"), "ta", "santé"))
        assertNull(FrenchRules.onNextWord(listOf("<s>", "avec"), "ta", "déjà"))
    }
}
