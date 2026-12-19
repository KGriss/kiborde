package dev.kiborde.engine.multilang

import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LanguageMixerTest {
    @Test
    fun adaptsToTheRecentLanguageAndBack() {
        val m = LanguageMixer()
        m.configure(floatArrayOf(1f, 0.5f))
        assertTrue(m.logPrior(0) > m.logPrior(1))
        repeat(3) { m.observe(floatArrayOf(-17f, -4f)) } // English words
        assertTrue(m.logPrior(1) > m.logPrior(0))
        repeat(4) { m.observe(floatArrayOf(-4f, -17f)) } // back to French
        assertTrue(m.logPrior(0) > m.logPrior(1))
        assertEquals(1.0, exp(m.logPrior(0).toDouble()) + exp(m.logPrior(1).toDouble()), 1e-4)
    }

    @Test
    fun singleLanguageHasNoPrior() {
        val m = LanguageMixer()
        m.configure(floatArrayOf(1f))
        m.observe(floatArrayOf(-3f))
        assertEquals(0f, m.logPrior(0))
    }
}
