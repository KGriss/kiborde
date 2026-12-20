package dev.kiborde.engine.neural

import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Parity against PyTorch: `tools/lm/make_fixture.py` exports a tiny random model and the
 * log-softmax it produces (with the dequantised weights) along a fixed token sequence.
 */
class NeuralLmTest {

    private fun resource(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/nlm/$name")) { "missing fixture $name" }.use { it.readBytes() }

    private val bytes = resource("tiny.knlm")
    private val lm = NeuralLm.load(ByteBuffer.wrap(bytes))

    private fun expected(): Pair<List<Int>, List<DoubleArray>> {
        val lines = String(resource("tiny_expected.txt"), Charsets.UTF_8).lines().filter { it.isNotBlank() }
        val ids = lines[0].split(" ").drop(1).map { it.toInt() }
        val rows = lines.drop(1).map { l -> l.split(" ").drop(1).map { it.toDouble() }.toDoubleArray() }
        return ids to rows
    }

    @Test
    fun matchesPyTorchLogProbs() {
        val (ids, rows) = expected()
        assertEquals(ids.size, rows.size)
        val s = lm.newState()
        for ((t, id) in ids.withIndex()) {
            lm.step(s, id)
            val z = lm.features(s)
            val lse = lm.logSumExp(z)
            for (w in 0 until lm.vocabSize) {
                val lp = lm.logit(z, w) - lse
                assertTrue(abs(lp - rows[t][w]) < 1e-4, "step $t word $w: got $lp, expected ${rows[t][w]}")
            }
        }
    }

    @Test
    fun loadsFromFile() {
        val f = File.createTempFile("tiny", ".knlm").apply { deleteOnExit(); writeBytes(bytes) }
        assertEquals(lm.vocabSize, NeuralLm.load(f).vocabSize)
    }

    @Test
    fun vocabularyRoundTrips() {
        assertEquals(40, lm.vocabSize)
        assertEquals(8, lm.embDim)
        assertEquals("<s>", lm.word(1))
        for (w in listOf("été", "garçon", "qu'", "peut-être", "<unk>", "<c>")) {
            val id = lm.idOf(w)
            assertTrue(id >= 0, w)
            assertEquals(w, lm.word(id))
        }
        for (id in 0 until lm.vocabSize) assertEquals(id, lm.idOf(lm.word(id)))
        assertEquals(-1, lm.idOf("inexistant"))
    }

    @Test
    fun logSumExpMatchesAllLogits() {
        val s = lm.newState()
        lm.step(s, 1)
        lm.step(s, 5)
        val z = lm.features(s)
        val all = FloatArray(lm.vocabSize)
        lm.allLogits(z, all)
        for (w in all.indices) assertEquals(all[w], lm.logit(z, w), 1e-6f)
        val ref = all.maxOrNull()!! + ln(all.sumOf { exp((it - all.maxOrNull()!!).toDouble()) }).toFloat()
        assertEquals(ref, lm.logSumExp(z), 1e-4f)
        val total = (0 until lm.vocabSize).sumOf { exp((lm.logit(z, it) - lm.logSumExp(z)).toDouble()) }
        assertEquals(1.0, total, 1e-4)
    }

    @Test
    fun copyIsIndependent() {
        val a = lm.newState()
        lm.step(a, 1)
        lm.step(a, 7)
        val zA = lm.features(a).copyOf()
        val b = lm.newState()
        lm.copy(a, b)
        assertTrue(zA.contentEquals(lm.features(b)))
        lm.step(b, 9)
        assertTrue(zA.contentEquals(lm.features(a)), "advancing the copy must not change the source")
        assertTrue(!zA.contentEquals(lm.features(b)))
        // Replaying the same token from the source gives the same result as the copy.
        lm.step(a, 9)
        assertTrue(lm.features(a).contentEquals(lm.features(b)))
    }

    @Test
    fun corruptedFilesAreRejected() {
        fun load(b: ByteArray) = NeuralLm.load(ByteBuffer.wrap(b))
        fun mutated(f: (ByteArray) -> Unit) = bytes.copyOf().also(f)

        assertFailsWith<IllegalArgumentException> { load(mutated { it[0] = 'X'.code.toByte() }) }
        assertFailsWith<IllegalArgumentException> { load(mutated { it[4] = 2 }) }
        assertFailsWith<IllegalArgumentException> { load(mutated { it[8] = 0; it[9] = 0; it[10] = 0; it[11] = 0 }) }
        assertFailsWith<IllegalArgumentException> { load(mutated { it[15] = 0x7F }) }
        assertFailsWith<IllegalArgumentException> { load(bytes.copyOf(bytes.size - 5)) }
        assertFailsWith<IllegalArgumentException> { load(bytes.copyOf(bytes.size + 3)) }
        assertFailsWith<IllegalArgumentException> { load(ByteArray(3)) }
    }
}
