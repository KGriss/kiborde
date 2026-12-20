package dev.kiborde.engine.neural

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln

/**
 * Word-level LSTM language model (`tools/lm/model.py`), read from a "KNLM" file written by
 * `tools/lm/export.py`:
 *
 *     h_t = LSTM(emb[w_t], h_{t-1}) ;  z = proj(h_top) ;  logit(w) = z · emb[w] + bias[w]
 *
 * (output embedding tied to the input one). The model is immutable after [load] and can be shared
 * between threads; all mutable data lives in [State], which belongs to a single caller.
 *
 * Memory/speed trade-off: the big V×E embedding stays int8 with one float scale per row (it is
 * both the input table and the output layer, and is scanned in full by [logSumExp]); the small
 * LSTM and projection matrices are dequantised to floats at load, which makes the per-step
 * matrix-vector products plain float loops. Hot paths do not allocate.
 *
 * Conventions: LSTM gate order is i, f, g, o; `c' = f·c + i·g`, `h' = o·tanh(c')`.
 * log P(id | state) = `logit(z, id) - logSumExp(z)`.
 */
internal class NeuralLm private constructor(
    val vocabSize: Int,
    val embDim: Int,
    /** LSTM hidden size. */
    val hiddenDim: Int,
    val layerCount: Int,
    private val words: Array<String>,
    private val ids: HashMap<String, Int>,
    private val embQ: ByteArray,
    private val embScale: FloatArray,
    private val outBias: FloatArray,
    /** Per layer: (4H × in) input weights, row-major, dequantised. */
    private val wIh: Array<FloatArray>,
    /** Per layer: (4H × H) recurrent weights, dequantised. */
    private val wHh: Array<FloatArray>,
    /** Per layer: b_ih + b_hh, length 4H. */
    private val bias: Array<FloatArray>,
    /** (E × H) projection, dequantised. */
    private val projW: FloatArray,
    private val projB: FloatArray,
) {
    /**
     * Recurrent state of one decoding thread: h and c of every layer, scratch buffers, and the
     * output feature vector z (lazily computed by [features], invalidated by [step]).
     * Create with [newState]; never share between threads.
     */
    class State internal constructor(layers: Int, hidden: Int, emb: Int) {
        internal val h = Array(layers) { FloatArray(hidden) }
        internal val c = Array(layers) { FloatArray(hidden) }
        internal val z = FloatArray(emb)
        internal var zValid = false
        internal val gates = FloatArray(4 * hidden)
        internal val x = FloatArray(emb)
    }

    /** Id of [token] (exact match), or -1 if it is not in the vocabulary. */
    fun idOf(token: String): Int = ids[token] ?: -1

    /** Token for [id]. */
    fun word(id: Int): String = words[id]

    /** A fresh all-zero state (before any token, not even `<s>`). */
    fun newState(): State = State(layerCount, hiddenDim, embDim)

    /** Copies [from] into [to] (both obtained from this model). */
    fun copy(from: State, to: State) {
        for (l in 0 until layerCount) {
            System.arraycopy(from.h[l], 0, to.h[l], 0, hiddenDim)
            System.arraycopy(from.c[l], 0, to.c[l], 0, hiddenDim)
        }
        System.arraycopy(from.z, 0, to.z, 0, embDim)
        to.zValid = from.zValid
    }

    /** Advances [state] in place by consuming input token [tokenId]. */
    fun step(state: State, tokenId: Int) {
        require(tokenId in 0 until vocabSize) { "token id $tokenId out of range" }
        val e = embDim
        val hd = hiddenDim
        val x = state.x
        val rowScale = embScale[tokenId]
        val base = tokenId * e
        for (j in 0 until e) x[j] = embQ[base + j] * rowScale

        val gates = state.gates
        for (l in 0 until layerCount) {
            val h = state.h[l]
            val c = state.c[l]
            val input = if (l == 0) x else state.h[l - 1]
            val inLen = if (l == 0) e else hd
            val wi = wIh[l]
            val wh = wHh[l]
            val b = bias[l]
            // All four gates are computed from the old h before h is overwritten.
            for (r in 0 until 4 * hd) {
                gates[r] = b[r] + dot(wi, r * inLen, input, inLen) + dot(wh, r * hd, h, hd)
            }
            for (k in 0 until hd) {
                val i = sigmoid(gates[k])
                val f = sigmoid(gates[hd + k])
                val g = tanh(gates[2 * hd + k])
                val o = sigmoid(gates[3 * hd + k])
                val cNew = f * c[k] + i * g
                c[k] = cNew
                h[k] = o * tanh(cNew)
            }
        }
        state.zValid = false
    }

    /**
     * Output features z = proj(h_top) for the current [state]. The returned array is owned by the
     * state (cached until the next [step]); do not modify it.
     */
    fun features(state: State): FloatArray {
        if (!state.zValid) {
            val h = state.h[layerCount - 1]
            val z = state.z
            for (j in 0 until embDim) z[j] = projB[j] + dot(projW, j * hiddenDim, h, hiddenDim)
            state.zValid = true
        }
        return state.z
    }

    /** Unnormalised score of [id] given features [z]. */
    fun logit(z: FloatArray, id: Int): Float = rowDot(z, id) + outBias[id]

    /** ln Σ_w exp(logit(w)) over the whole vocabulary (single pass, running maximum). */
    fun logSumExp(z: FloatArray): Float {
        var m = Float.NEGATIVE_INFINITY
        var s = 0f
        for (id in 0 until vocabSize) {
            val l = rowDot(z, id) + outBias[id]
            if (l > m) {
                // Rescale the accumulated sum to the new maximum (rare once m is near the top).
                s = if (s == 0f) 1f else s * exp(m - l) + 1f
                m = l
            } else {
                s += exp(l - m)
            }
        }
        return m + ln(s)
    }

    /** Writes all [vocabSize] logits into [out]. */
    fun allLogits(z: FloatArray, out: FloatArray) {
        require(out.size >= vocabSize) { "out too small: ${out.size} < $vocabSize" }
        for (id in 0 until vocabSize) out[id] = rowDot(z, id) + outBias[id]
    }

    /** Writes the (dequantised) embedding row of [id] into [out] at [offset]. */
    fun embedding(id: Int, out: FloatArray, offset: Int = 0) {
        val base = id * embDim
        val s = embScale[id]
        for (j in 0 until embDim) out[offset + j] = embQ[base + j] * s
    }

    /** CRC32 of the vocabulary joined by '\n' (as `tools/lm/grammar.py` writes it). */
    val vocabCrc: Int by lazy {
        val crc = java.util.zip.CRC32()
        for (i in words.indices) {
            if (i > 0) crc.update('\n'.code)
            crc.update(words[i].toByteArray(Charsets.UTF_8))
        }
        crc.value.toInt()
    }

    /** z · emb[id], with the int8 row scaled on the fly (scale applied once per row). */
    fun rowDot(z: FloatArray, id: Int): Float {
        val q = embQ
        val e = embDim
        val base = id * e
        var a0 = 0f
        var a1 = 0f
        var a2 = 0f
        var a3 = 0f
        var a4 = 0f
        var a5 = 0f
        var a6 = 0f
        var a7 = 0f
        var j = 0
        while (j + 8 <= e) {
            val k = base + j
            a0 += z[j] * q[k]
            a1 += z[j + 1] * q[k + 1]
            a2 += z[j + 2] * q[k + 2]
            a3 += z[j + 3] * q[k + 3]
            a4 += z[j + 4] * q[k + 4]
            a5 += z[j + 5] * q[k + 5]
            a6 += z[j + 6] * q[k + 6]
            a7 += z[j + 7] * q[k + 7]
            j += 8
        }
        while (j < e) {
            a0 += z[j] * q[base + j]
            j++
        }
        return ((a0 + a1) + (a2 + a3) + ((a4 + a5) + (a6 + a7))) * embScale[id]
    }

    companion object {
        private const val MAGIC = 0x4D4C4E4B // "KNLM" read as little-endian int32
        private const val VERSION = 1
        private const val MAX_VOCAB = 1 shl 22
        private const val MAX_DIM = 1 shl 14
        private const val MAX_LAYERS = 16

        /** Loads a model from [buffer] (from its current position; position is left untouched). */
        fun load(buffer: ByteBuffer): NeuralLm {
            val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            fun need(n: Long, what: String) =
                require(n >= 0 && b.remaining() >= n) { "Corrupt KNLM file: truncated while reading $what" }

            need(20, "header")
            require(b.getInt() == MAGIC) { "Not a KNLM file (bad magic)" }
            val version = b.getInt()
            require(version == VERSION) { "Unsupported KNLM version $version (expected $VERSION)" }
            val v = b.getInt()
            val e = b.getInt()
            val h = b.getInt()
            val layers = b.getInt()
            require(v in 3..MAX_VOCAB) { "Corrupt KNLM header: vocabulary size $v" }
            require(e in 1..MAX_DIM && h in 1..MAX_DIM) { "Corrupt KNLM header: E=$e H=$h" }
            require(layers in 1..MAX_LAYERS) { "Corrupt KNLM header: layers=$layers" }

            val words = Array(v) { "" }
            val ids = HashMap<String, Int>(v * 2)
            for (i in 0 until v) {
                need(2, "vocabulary")
                val len = b.getShort().toInt() and 0xFFFF
                need(len.toLong(), "vocabulary")
                val bytes = ByteArray(len)
                b.get(bytes)
                val w = String(bytes, Charsets.UTF_8)
                words[i] = w
                ids.putIfAbsent(w, i)
            }

            fun scales(rows: Int, what: String): FloatArray {
                need(rows * 4L, what)
                return FloatArray(rows).also { b.asFloatBuffer().get(it); b.position(b.position() + rows * 4) }
            }

            fun floats(n: Int, what: String): FloatArray = scales(n, what)

            /** Q8 matrix → dequantised floats. */
            fun q8Float(rows: Int, cols: Int, what: String): FloatArray {
                val s = scales(rows, what)
                need(rows.toLong() * cols, what)
                val out = FloatArray(rows * cols)
                for (r in 0 until rows) {
                    val sc = s[r]
                    val o = r * cols
                    for (j in 0 until cols) out[o + j] = b.get() * sc
                }
                return out
            }

            val embScale = scales(v, "embedding scales")
            need(v.toLong() * e, "embedding")
            val embQ = ByteArray(v * e)
            b.get(embQ)
            val outBias = floats(v, "output bias")

            val wIh = ArrayList<FloatArray>()
            val wHh = ArrayList<FloatArray>()
            val bias = ArrayList<FloatArray>()
            for (l in 0 until layers) {
                wIh += q8Float(4 * h, if (l == 0) e else h, "layer $l W_ih")
                wHh += q8Float(4 * h, h, "layer $l W_hh")
                bias += floats(4 * h, "layer $l bias")
            }
            val projW = q8Float(e, h, "projection")
            val projB = floats(e, "projection bias")
            require(!b.hasRemaining()) { "Corrupt KNLM file: ${b.remaining()} trailing bytes" }

            return NeuralLm(
                v, e, h, layers, words, ids, embQ, embScale, outBias,
                wIh.toTypedArray(), wHh.toTypedArray(), bias.toTypedArray(), projW, projB,
            )
        }

        /** Loads a model from [file]. */
        fun load(file: File): NeuralLm = load(ByteBuffer.wrap(file.readBytes()))

        /** Dot product of `w[off until off+n]` and `x[0 until n]` with four independent accumulators. */
        private fun dot(w: FloatArray, off: Int, x: FloatArray, n: Int): Float {
            var a0 = 0f
            var a1 = 0f
            var a2 = 0f
            var a3 = 0f
            var j = 0
            while (j + 4 <= n) {
                a0 += w[off + j] * x[j]
                a1 += w[off + j + 1] * x[j + 1]
                a2 += w[off + j + 2] * x[j + 2]
                a3 += w[off + j + 3] * x[j + 3]
                j += 4
            }
            while (j < n) {
                a0 += w[off + j] * x[j]
                j++
            }
            return (a0 + a1) + (a2 + a3)
        }

        private fun sigmoid(x: Float): Float = 1f / (1f + exp(-x))

        /** tanh via the logistic function: 2σ(2x) − 1 (one exp, accurate to float rounding). */
        private fun tanh(x: Float): Float = 2f / (1f + exp(-2f * x)) - 1f
    }
}
