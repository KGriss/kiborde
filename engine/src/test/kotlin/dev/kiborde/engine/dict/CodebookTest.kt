package dev.kiborde.engine.dict

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class CodebookTest {

    @Test
    fun quantisationErrorIsBounded() {
        val rnd = Random(1)
        val values = FloatArray(100_000) { -20f * rnd.nextFloat() * rnd.nextFloat() }
        val book = Codebook.build(values)
        val maxErr = values.maxOf { abs(book.decode(book.encode(it)) - it) }
        // Uniform half of the codebook guarantees range / (2 * 127).
        assertTrue(maxErr <= 20f / 254 + 1e-4f, "max error $maxErr")
        for (i in 1 until Codebook.SIZE) assertTrue(book.values[i] >= book.values[i - 1])
    }

    @Test
    fun extremesAreExact() {
        val values = floatArrayOf(-3f, -1f, -2f, -1f)
        val book = Codebook.build(values)
        assertTrue(book.decode(book.encode(-3f)) == -3f)
        assertTrue(book.decode(book.encode(-1f)) == -1f)
    }
}
