package dev.kiborde.engine.neural

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.abs

/** Model files written in the formats of `tools/lm`, for tests. */
internal object NeuralFixtures {
    /** A KNLM file (format of tools/lm/export.py) for [vocab] with the given float weights. */
    fun knlm(
        vocab: List<String>, e: Int, h: Int,
        emb: (Int, Int) -> Float, outBias: (Int) -> Float, w: (Int, Int, Int) -> Float,
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        fun i32(v: Int) = out.writeInt(Integer.reverseBytes(v))
        fun f32(v: Float) = i32(java.lang.Float.floatToIntBits(v))
        fun q8(rows: Int, cols: Int, value: (Int, Int) -> Float) {
            val scales = FloatArray(rows) { r -> ((0 until cols).maxOfOrNull { abs(value(r, it)) } ?: 0f).let { if (it == 0f) 1f else it / 127f } }
            scales.forEach(::f32)
            for (r in 0 until rows) for (c in 0 until cols) out.writeByte(Math.round(value(r, c) / scales[r]).coerceIn(-127, 127))
        }
        out.writeBytes("KNLM"); i32(1); i32(vocab.size); i32(e); i32(h); i32(1)
        for (word in vocab) {
            val b = word.toByteArray(Charsets.UTF_8)
            out.writeShort(java.lang.Short.reverseBytes(b.size.toShort()).toInt()); out.write(b)
        }
        q8(vocab.size, e, emb)
        for (i in vocab.indices) f32(outBias(i))
        q8(4 * h, e) { r, c -> w(0, r, c) }
        q8(4 * h, h) { r, c -> w(1, r, c) }
        repeat(4 * h) { f32(0f) }
        q8(e, h) { r, c -> w(2, r, c) }
        repeat(e) { f32(0f) }
        out.flush()
        return bytes.toByteArray()
    }

    /** A KGRC file (format of tools/lm/grammar.py); [crc] must be the network vocabulary's. */
    fun kgrc(
        vocabSize: Int, e: Int, hidden: Int, crc: Int,
        w1: (Int, Int) -> Float, b1: (Int) -> Float, w2: (Int, Int) -> Float, b2: (Int) -> Float, candBias: (Int) -> Float,
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        fun i32(v: Int) = out.writeInt(Integer.reverseBytes(v))
        fun f32(v: Float) = i32(java.lang.Float.floatToIntBits(v))
        fun q8(rows: Int, cols: Int, value: (Int, Int) -> Float) {
            val scales = FloatArray(rows) { r -> ((0 until cols).maxOfOrNull { abs(value(r, it)) } ?: 0f).let { if (it == 0f) 1f else it / 127f } }
            scales.forEach(::f32)
            for (r in 0 until rows) for (c in 0 until cols) out.writeByte(Math.round(value(r, c) / scales[r]).coerceIn(-127, 127))
        }
        out.writeBytes("KGRC"); i32(1); i32(vocabSize); i32(e); i32(hidden); i32(crc)
        q8(hidden, 3 * e + 1, w1)
        repeat(hidden) { f32(b1(it)) }
        q8(e, hidden, w2)
        repeat(e) { f32(b2(it)) }
        repeat(vocabSize) { f32(candBias(it)) }
        out.flush()
        return bytes.toByteArray()
    }
}
