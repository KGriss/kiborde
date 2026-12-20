package dev.kiborde.engine.neural

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The retroactive grammar classifier of a language (`<lang>.kgrc`, written by
 * `tools/lm/grammar.py`): a small head on top of the neural language model that re-scores the
 * look-alikes of a committed word ("et" / "est", "a" / "à", "mangé" / "manger") with the words on
 * BOTH sides of it. Attach it with `Dictionary.attachGrammarModel`, after the neural model it was
 * trained on.
 *
 * score(c) = z · E[c] + b[c]  (the language model's logit of c after the words on the left)
 *          + q · E[c] + cb[c] (what the next word(s) add: q = W2 relu(W1 [z, E[n1], E[n2], has_n2] + b1) + b2)
 *
 * Cost per second look: one hidden layer (~0.3 M multiply-adds) plus one dot product per
 * candidate; the left features come from LSTM states the keyboard mostly has already.
 */
class GrammarModel internal constructor(
    internal val vocabSize: Int,
    internal val embDim: Int,
    internal val hidden: Int,
    internal val vocabCrc: Int,
    private val w1: FloatArray,
    private val b1: FloatArray,
    private val w2: FloatArray,
    private val b2: FloatArray,
    private val candBias: FloatArray,
) {
    private val inDim = 3 * embDim + 1

    /** Scratch buffers: the engine calls the model from one thread at a time. */
    private val x = FloatArray(inDim)
    private val h = FloatArray(hidden)
    private val q = FloatArray(embDim)

    /**
     * Scores [candidates] (network ids) given the left features [z] and the next word(s) [n1]
     * and [n2] (network ids, [n2] < 0 if unknown) into [out].
     */
    internal fun score(lm: NeuralLm, z: FloatArray, n1: Int, n2: Int, candidates: IntArray, count: Int, out: FloatArray) {
        val e = embDim
        System.arraycopy(z, 0, x, 0, e)
        lm.embedding(n1, x, e)
        if (n2 >= 0) {
            lm.embedding(n2, x, 2 * e)
            x[3 * e] = 1f
        } else {
            x.fill(0f, 2 * e, 3 * e + 1)
        }
        for (i in 0 until hidden) {
            val v = b1[i] + dot(w1, i * inDim, x, inDim)
            h[i] = if (v > 0f) v else 0f
        }
        for (j in 0 until e) q[j] = b2[j] + dot(w2, j * hidden, h, hidden)
        for (k in 0 until count) {
            val c = candidates[k]
            out[k] = lm.logit(z, c) + lm.rowDot(q, c) + candBias[c]
        }
    }

    private fun dot(w: FloatArray, off: Int, v: FloatArray, n: Int): Float {
        var a0 = 0f
        var a1 = 0f
        var a2 = 0f
        var a3 = 0f
        var j = 0
        while (j + 4 <= n) {
            a0 += w[off + j] * v[j]
            a1 += w[off + j + 1] * v[j + 1]
            a2 += w[off + j + 2] * v[j + 2]
            a3 += w[off + j + 3] * v[j + 3]
            j += 4
        }
        while (j < n) { a0 += w[off + j] * v[j]; j++ }
        return (a0 + a1) + (a2 + a3)
    }

    companion object {
        private const val MAGIC = 0x4352474B // "KGRC" read as little-endian int32
        private const val VERSION = 1
        private const val MAX_DIM = 1 shl 14

        fun load(file: File): GrammarModel = load(ByteBuffer.wrap(file.readBytes()))

        /** Loads from [input] (not closed). */
        fun load(input: InputStream): GrammarModel = load(ByteBuffer.wrap(input.readBytes()))

        internal fun load(buffer: ByteBuffer): GrammarModel {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            fun need(n: Long, what: String) =
                require(n >= 0 && b.remaining() >= n) { "Corrupt KGRC file: truncated while reading $what" }
            need(24, "header")
            require(b.int == MAGIC) { "Not a KGRC file" }
            val version = b.int
            require(version == VERSION) { "Unsupported KGRC version $version" }
            val vocab = b.int
            val emb = b.int
            val hidden = b.int
            val crc = b.int
            require(vocab in 1..(1 shl 22) && emb in 1..MAX_DIM && hidden in 1..MAX_DIM) { "Corrupt KGRC header" }

            fun floats(n: Int, what: String): FloatArray {
                need(4L * n, what)
                return FloatArray(n).also { b.asFloatBuffer().get(it); b.position(b.position() + 4 * n) }
            }

            fun q8(rows: Int, cols: Int, what: String): FloatArray {
                val scale = floats(rows, "$what scales")
                need(rows.toLong() * cols, what)
                val out = FloatArray(rows * cols)
                for (r in 0 until rows) {
                    val s = scale[r]
                    for (c in 0 until cols) out[r * cols + c] = b.get() * s
                }
                return out
            }
            val inDim = 3 * emb + 1
            val w1 = q8(hidden, inDim, "W1")
            val b1 = floats(hidden, "b1")
            val w2 = q8(emb, hidden, "W2")
            val b2 = floats(emb, "b2")
            val cb = floats(vocab, "candidate bias")
            require(!b.hasRemaining()) { "Corrupt KGRC file: ${b.remaining()} trailing bytes" }
            return GrammarModel(vocab, emb, hidden, crc, w1, b1, w2, b2, cb)
        }
    }
}
