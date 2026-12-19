package dev.kiborde.feature.memes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemeTextLayoutTest {
    /** Monospace-ish font: each char is 0.5 * size wide. */
    private val measure = { s: String, size: Float -> s.length * size * 0.5f }

    @Test
    fun shortText_usesMaxSize_oneLine() {
        val fit = MemeTextLayout.fit("SALUT", maxWidth = 400f, maxHeight = 120f, maxSize = 60f, minSize = 12f, measure = measure)
        assertEquals(listOf("SALUT"), fit.lines)
        assertEquals(60f, fit.textSize, 0.001f)
    }

    @Test
    fun longText_wrapsAndShrinksToFit() {
        val text = "QUAND TU REALISES QUE C'EST DEJA LUNDI MATIN ET QUE LE CAFE EST FINI"
        val fit = MemeTextLayout.fit(text, maxWidth = 400f, maxHeight = 120f, maxSize = 60f, minSize = 12f, measure = measure)
        assertTrue(fit.lines.size in 2..4)
        assertTrue(fit.textSize < 60f)
        assertTrue(fit.lines.all { measure(it, fit.textSize) <= 400f })
        assertTrue(fit.lines.size * fit.textSize * 1.05f <= 120f + 0.01f)
        assertEquals(text, fit.lines.joinToString(" "))
    }

    @Test
    fun veryLongWord_isBroken() {
        val lines = MemeTextLayout.wrap("ANTICONSTITUTIONNELLEMENT", 100f) { it.length * 10f }
        assertTrue(lines.size >= 3)
        assertTrue(lines.all { it.length * 10f <= 100f })
        assertEquals("ANTICONSTITUTIONNELLEMENT", lines.joinToString(""))
    }

    @Test
    fun emptyText() {
        assertTrue(MemeTextLayout.fit("   ", 100f, 50f, 40f, 10f, measure = measure).lines.isEmpty())
    }

    @Test
    fun neverLoopsForever_whenNothingFits() {
        val text = "A ".repeat(200)
        val fit = MemeTextLayout.fit(text, 50f, 20f, 40f, 10f, measure = measure)
        assertEquals(10f, fit.textSize, 0.001f)
    }

    @Test
    fun explicitNewlinesAreKept() {
        val lines = MemeTextLayout.wrap("HAUT\nBAS", 1000f) { it.length * 10f }
        assertEquals(listOf("HAUT", "BAS"), lines)
    }
}
