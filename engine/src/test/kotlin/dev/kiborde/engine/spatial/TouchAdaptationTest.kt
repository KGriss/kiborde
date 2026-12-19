package dev.kiborde.engine.spatial

import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TouchAdaptationTest {
    private val out = FloatArray(2)

    private fun TouchAdaptation.off(key: Char, layout: String = "L"): Pair<Float, Float> {
        offset(layout, key, out); return out[0] to out[1]
    }

    @Test
    fun nothingLearnedMeansNoShift() {
        assertEquals(0f to 0f, TouchAdaptation().off('e'))
    }

    @Test
    fun globalBiasIsSharedAndShrunk() {
        val t = TouchAdaptation()
        repeat(15) { t.record("L", 'a', 0.2f, 0.1f) }
        // 15 taps against a prior of 15: half the observed bias, for every key of the layout.
        val (x, y) = t.off('z')
        assertTrue(abs(x - 0.1f) < 1e-4f && abs(y - 0.05f) < 1e-4f, "$x $y")
        assertEquals(0f to 0f, t.off('z', layout = "other"))
    }

    @Test
    fun keyOffsetConvergesAndIsCapped() {
        val t = TouchAdaptation()
        repeat(1000) { t.record("L", 'e', 0.3f, -0.2f) }
        val (x, y) = t.off('e')
        assertTrue(x > 0.28f && x <= TouchAdaptation.MAX_SHIFT && y < -0.18f, "$x $y")
        repeat(1000) { t.record("L", 'p', 0.8f, 0f) }
        assertEquals(TouchAdaptation.MAX_SHIFT, t.off('p').first)
    }

    @Test
    fun persists() {
        val t = TouchAdaptation()
        repeat(40) { t.record("L", 'e', 0.25f, 0.1f) }
        val f = Files.createTempFile("touch", ".tsv").toFile()
        t.save(f)
        val r = TouchAdaptation().also { it.load(f) }
        assertEquals(t.off('e'), r.off('e'))
        assertEquals(t.off('q'), r.off('q'))
    }
}
