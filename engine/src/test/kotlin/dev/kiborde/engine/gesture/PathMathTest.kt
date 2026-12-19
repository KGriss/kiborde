package dev.kiborde.engine.gesture

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PathMathTest {

    private fun close(expected: Float, actual: Float, eps: Float = 1e-4f) =
        assertTrue(abs(expected - actual) <= eps, "expected $expected, got $actual")

    @Test
    fun resampleProducesEquidistantPointsAndKeepsEnds() {
        // An L-shaped polyline of length 3 + 4 = 7, with uneven input spacing.
        val xs = floatArrayOf(0f, 0.5f, 3f, 3f, 3f)
        val ys = floatArrayOf(0f, 0f, 0f, 1f, 4f)
        val m = 8
        val ox = FloatArray(m); val oy = FloatArray(m)
        val len = PathMath.resample(xs, ys, xs.size, m, ox, oy)
        close(7f, len)
        close(0f, ox[0]); close(0f, oy[0])
        close(3f, ox[m - 1]); close(4f, oy[m - 1])
        // Every point lies at arc length k * 7 / 7 = k: (k, 0) on the first leg, (3, k - 3) on the second.
        for (k in 0 until m) {
            if (k <= 3) { close(k.toFloat(), ox[k]); close(0f, oy[k]) } else { close(3f, ox[k]); close(k - 3f, oy[k]) }
        }
        for (k in 1 until m - 1) {
            // Consecutive chords are <= the arc step (1), equal on straight stretches.
            assertTrue(hypot(ox[k] - ox[k - 1], oy[k] - oy[k - 1]) <= 1f + 1e-4f)
        }
    }

    @Test
    fun resampleOfAPointOrDuplicatesIsConstant() {
        val ox = FloatArray(5); val oy = FloatArray(5)
        val len = PathMath.resample(floatArrayOf(2f, 2f, 2f), floatArrayOf(1f, 1f, 1f), 3, 5, ox, oy)
        close(0f, len)
        for (k in 0 until 5) { close(2f, ox[k]); close(1f, oy[k]) }
        PathMath.resample(floatArrayOf(7f), floatArrayOf(8f), 1, 5, ox, oy)
        for (k in 0 until 5) { close(7f, ox[k]); close(8f, oy[k]) }
    }

    @Test
    fun shapeNormalisationIsTranslationAndScaleInvariant() {
        val m = 4
        val ax = floatArrayOf(0f, 1f, 1f, 0f); val ay = floatArrayOf(0f, 0f, 2f, 2f)
        val bx = FloatArray(m) { ax[it] * 3f + 10f }; val by = FloatArray(m) { ay[it] * 3f - 5f }
        val nax = FloatArray(m); val nay = FloatArray(m); val nbx = FloatArray(m); val nby = FloatArray(m)
        PathMath.normaliseShape(ax, ay, m, nax, nay)
        PathMath.normaliseShape(bx, by, m, nbx, nby)
        close(0f, PathMath.proportionalDistance(nax, nay, nbx, nby, m))
        // Centroid at the origin, larger bounding-box side = 1.
        close(0f, nax.sum()); close(0f, nay.sum())
        close(1f, nay.max() - nay.min())
    }

    @Test
    fun dtwIsZeroForIdenticalPathsAndAbsorbsTimeShifts() {
        val m = 20
        val ax = FloatArray(m) { it.toFloat() }; val ay = FloatArray(m)
        val r0 = FloatArray(m); val r1 = FloatArray(m)
        close(0f, PathMath.dtw(ax, ay, ax, ay, m, 5, r0, r1, Float.MAX_VALUE))
        // Same line, but the second path dwells at its start: proportional matching is penalised, DTW much less.
        val bx = FloatArray(m) { maxOf(0f, (it - 3) * (m - 1f) / (m - 4f)) }; val by = FloatArray(m)
        val dtw = PathMath.dtw(ax, ay, bx, by, m, 5, r0, r1, Float.MAX_VALUE)
        val prop = PathMath.proportionalDistance(ax, ay, bx, by, m)
        assertTrue(dtw < prop * 0.5f, "dtw $dtw vs proportional $prop")
        // Early abandoning.
        val far = FloatArray(m) { 100f }
        assertEquals(Float.POSITIVE_INFINITY, PathMath.dtw(ax, ay, far, far, m, 5, r0, r1, 10f))
    }

    @Test
    fun letterAlignmentAndPassThrough() {
        // Keys 0..3 at (0,0) (2,0) (2,2) (5,5); a trace going (0,0) -> (2,0) -> (2,2).
        val kx = floatArrayOf(0f, 2f, 2f, 5f); val ky = floatArrayOf(0f, 0f, 2f, 5f)
        val m = 21
        val tx = FloatArray(m) { if (it <= 10) it / 5f else 2f }
        val ty = FloatArray(m) { if (it <= 10) 0f else (it - 10) / 5f }
        val r0 = FloatArray(m); val r1 = FloatArray(m)
        val seq = byteArrayOf(0, 1, 2)
        close(0f, PathMath.letterAlignment(seq, 0, 3, kx, ky, tx, ty, m, r0, r1, Float.MAX_VALUE))
        assertTrue(PathMath.passesThrough(seq, 0, 3, kx, ky, tx, ty, m, 0.01f))
        // Wrong order: key 2 before key 1 cannot be matched in order... but both are on the trace,
        // so only the order-sensitive alignment cost grows.
        val reversed = byteArrayOf(0, 2, 1, 2)
        assertTrue(PathMath.letterAlignment(reversed, 0, 4, kx, ky, tx, ty, m, r0, r1, Float.MAX_VALUE) > 1f)
        assertFalse(PathMath.passesThrough(reversed, 0, 4, kx, ky, tx, ty, m, 0.01f))
        // A key far from the trace.
        assertFalse(PathMath.passesThrough(byteArrayOf(0, 3, 2), 0, 3, kx, ky, tx, ty, m, 1f))
    }
}
