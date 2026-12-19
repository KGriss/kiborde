package dev.kiborde.engine.spatial

import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.correction.ErrorModelParams
import dev.kiborde.engine.text.CharFolding

/**
 * 2-D Gaussian touch model over the letter keys of a [KeyboardGeometry].
 *
 * For a touch `p` that produced char `t`, the cost of hypothesising that key `k` was intended
 * is the log-likelihood ratio `(|p - c_k|² - |p - c_t|²) / 2σ²` (anisotropic σ), clamped to
 * `[0, maxSubstitution]`: 0 for the typed key, small for a touch near the border with `k`.
 *
 * With an [adaptation], each key's Gaussian is centred where this user habitually taps it
 * rather than on the drawn key; neighbourhoods and no-touch costs keep the drawn geometry.
 */
internal class SpatialModel(
    geometry: KeyboardGeometry,
    private val params: ErrorModelParams,
    adaptation: TouchAdaptation? = null,
) {

    private val keyCount = geometry.keys.size
    private val cx = FloatArray(keyCount) { geometry.keys[it].centerX }
    private val cy = FloatArray(keyCount) { geometry.keys[it].centerY }
    private val invTwoSx2: Float
    private val invTwoSy2: Float

    /** Key index of each folded char below [TABLE], -1 if absent. */
    private val keyOf = IntArray(TABLE) { -1 }

    /** Substitution cost between key centres (used when no touch point is known). */
    private val centreCost: FloatArray

    /** Key pairs whose centres are at most [ADJACENT] key sizes apart. */
    private val adjacent: BooleanArray

    init {
        val sx = params.sigmaX * geometry.mostCommonKeyWidth
        val sy = params.sigmaY * geometry.mostCommonKeyHeight
        invTwoSx2 = 1f / (2f * sx * sx)
        invTwoSy2 = 1f / (2f * sy * sy)
        geometry.keys.forEachIndexed { i, k ->
            val c = CharFolding.fold(k.char)
            if (c.code < TABLE && keyOf[c.code] < 0) keyOf[c.code] = i
        }
        // Ligatures share the key of their first letter.
        keyOf['œ'.code] = keyOf['o'.code]
        keyOf['æ'.code] = keyOf['a'.code]
        val kw = geometry.mostCommonKeyWidth
        val kh = geometry.mostCommonKeyHeight
        centreCost = FloatArray(keyCount * keyCount) { idx ->
            val a = idx / keyCount
            val b = idx % keyCount
            if (a == b) 0f else {
                val dx = (cx[a] - cx[b]) / kw
                val dy = (cy[a] - cy[b]) / kh
                val d = kotlin.math.sqrt(dx * dx + dy * dy)
                // Adjacent keys (distance ~1) cost the neighbour substitution, farther keys more.
                (params.noTouchNeighbourSubstitution * d).coerceAtMost(params.maxSubstitution)
            }
        }
        adjacent = BooleanArray(keyCount * keyCount) { idx ->
            val dx = (cx[idx / keyCount] - cx[idx % keyCount]) / kw
            val dy = (cy[idx / keyCount] - cy[idx % keyCount]) / kh
            dx * dx + dy * dy <= ADJACENT * ADJACENT
        }
        if (adaptation != null) {
            val layout = TouchAdaptation.layoutId(geometry)
            val o = FloatArray(2)
            geometry.keys.forEachIndexed { i, k ->
                adaptation.offset(layout, k.char, o)
                cx[i] += o[0] * kw
                cy[i] += o[1] * kh
            }
        }
    }

    /** True if the keys of [a] and [b] touch (or are the same key); false when either is missing. */
    fun areAdjacent(a: Char, b: Char): Boolean {
        val ka = keyIndex(a)
        val kb = keyIndex(b)
        return ka >= 0 && kb >= 0 && adjacent[ka * keyCount + kb]
    }

    val keys: Int get() = keyCount

    /** Key index of [c] (any case / accent), or -1 when the layout has no such key. */
    fun keyIndex(c: Char): Int {
        val f = CharFolding.fold(c)
        return if (f.code < TABLE) keyOf[f.code] else -1
    }

    /**
     * Fills `out[offset until offset + keys]` with the substitution cost of every key for one
     * typed char [typed] with touch [touch].
     */
    fun fillCosts(typed: Char, touch: TouchPoint, out: FloatArray, offset: Int) {
        val tk = keyIndex(typed)
        if (touch.isValid) {
            val px = touch.x
            val py = touch.y
            val base = if (tk >= 0) dist(tk, px, py) else minDist(px, py)
            for (k in 0 until keyCount) {
                out[offset + k] = (dist(k, px, py) - base).coerceIn(0f, params.maxSubstitution)
            }
        } else if (tk >= 0) {
            System.arraycopy(centreCost, tk * keyCount, out, offset, keyCount)
        } else {
            out.fill(params.genericSubstitution, offset, offset + keyCount)
        }
    }

    private fun dist(k: Int, px: Float, py: Float): Float {
        val dx = px - cx[k]
        val dy = py - cy[k]
        return dx * dx * invTwoSx2 + dy * dy * invTwoSy2
    }

    private fun minDist(px: Float, py: Float): Float {
        var m = Float.MAX_VALUE
        for (k in 0 until keyCount) m = minOf(m, dist(k, px, py))
        return m
    }

    private companion object {
        const val TABLE = 0x250
        const val ADJACENT = 1.5f
    }
}
