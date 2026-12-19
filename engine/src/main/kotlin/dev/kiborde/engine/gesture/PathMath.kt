package dev.kiborde.engine.gesture

import kotlin.math.max
import kotlin.math.sqrt

/** Polyline helpers of the gesture decoder (allocation-free, on caller-provided arrays). */
internal object PathMath {

    /** Length of the polyline `(xs[i], ys[i])`, `i < n`. */
    fun length(xs: FloatArray, ys: FloatArray, n: Int): Float {
        var len = 0f
        for (i in 1 until n) {
            val dx = xs[i] - xs[i - 1]
            val dy = ys[i] - ys[i - 1]
            len += sqrt(dx * dx + dy * dy)
        }
        return len
    }

    /**
     * Resamples the polyline `(xs[i], ys[i])`, `i < n` (n >= 1) into [m] (>= 2) points equally
     * spaced along its length, written to [outX] / [outY]. The first and last points are kept.
     * A zero-length polyline yields [m] copies of its first point. Returns the polyline length.
     */
    fun resample(xs: FloatArray, ys: FloatArray, n: Int, m: Int, outX: FloatArray, outY: FloatArray): Float {
        val total = length(xs, ys, n)
        if (n < 2 || total <= 1e-6f) {
            for (k in 0 until m) { outX[k] = xs[0]; outY[k] = ys[0] }
            return total
        }
        val step = total / (m - 1)
        outX[0] = xs[0]; outY[0] = ys[0]
        var k = 1
        var seg = 1
        var segStart = 0f // distance along the polyline at point seg - 1
        var segLen = segLength(xs, ys, 1)
        while (k < m - 1) {
            val target = step * k
            while (seg < n - 1 && segStart + segLen < target) {
                segStart += segLen
                seg++
                segLen = segLength(xs, ys, seg)
            }
            val t = if (segLen > 0f) ((target - segStart) / segLen).coerceIn(0f, 1f) else 0f
            outX[k] = xs[seg - 1] + t * (xs[seg] - xs[seg - 1])
            outY[k] = ys[seg - 1] + t * (ys[seg] - ys[seg - 1])
            k++
        }
        outX[m - 1] = xs[n - 1]; outY[m - 1] = ys[n - 1]
        return total
    }

    private fun segLength(xs: FloatArray, ys: FloatArray, i: Int): Float {
        val dx = xs[i] - xs[i - 1]
        val dy = ys[i] - ys[i - 1]
        return sqrt(dx * dx + dy * dy)
    }

    /**
     * Shape normalisation (SHARK2): translates the [m] points so that their centroid is the origin
     * and scales them so that the larger side of their bounding box is 1 (a point-like path keeps
     * scale 1). Writes to [outX] / [outY] (may alias the inputs).
     */
    fun normaliseShape(xs: FloatArray, ys: FloatArray, m: Int, outX: FloatArray, outY: FloatArray) {
        var sx = 0f; var sy = 0f
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in 0 until m) {
            val x = xs[i]; val y = ys[i]
            sx += x; sy += y
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        val mx = sx / m
        val my = sy / m
        val size = max(maxX - minX, maxY - minY)
        val s = if (size > 1e-4f) 1f / size else 1f
        for (i in 0 until m) {
            outX[i] = (xs[i] - mx) * s
            outY[i] = (ys[i] - my) * s
        }
    }

    /** Mean squared distance between corresponding points of two [m]-point paths. */
    fun proportionalDistance(ax: FloatArray, ay: FloatArray, bx: FloatArray, by: FloatArray, m: Int): Float {
        var sum = 0f
        for (i in 0 until m) {
            val dx = ax[i] - bx[i]
            val dy = ay[i] - by[i]
            sum += dx * dx + dy * dy
        }
        return sum / m
    }

    /**
     * Dynamic time warping between two [m]-point paths (squared point distances, steps
     * (1,0) / (0,1) / (1,1), Sakoe-Chiba band of half-width [band]). Returns the cost of the best
     * warping path divided by [m] (the diagonal path gives [proportionalDistance]). [row0] /
     * [row1] are scratch arrays of size >= m. Returns +∞ as soon as the result is known to exceed
     * [abandon] (early abandoning: row minima only grow).
     */
    fun dtw(
        ax: FloatArray, ay: FloatArray, bx: FloatArray, by: FloatArray, m: Int, band: Int,
        row0: FloatArray, row1: FloatArray, abandon: Float,
    ): Float {
        val inf = Float.MAX_VALUE
        var prev = row0; var cur = row1
        val limit = if (abandon >= inf / m) inf else abandon * m
        for (i in 0 until m) {
            val lo = max(0, i - band)
            val hi = minOf(m - 1, i + band)
            var rowMin = inf
            val x = ax[i]; val y = ay[i]
            if (lo > 0) cur[lo - 1] = inf
            for (j in lo..hi) {
                val dx = x - bx[j]
                val dy = y - by[j]
                val d = dx * dx + dy * dy
                var best: Float
                if (i == 0) {
                    best = if (j == 0) 0f else cur[j - 1]
                } else {
                    best = prev[j] // (i-1, j): inside the previous band when j <= i - 1 + band
                    if (j > i - 1 + band) best = inf
                    if (j > lo && cur[j - 1] < best) best = cur[j - 1]
                    if (j > 0 && j - 1 >= i - 1 - band && prev[j - 1] < best) best = prev[j - 1]
                }
                val v = if (best == inf) inf else best + d
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return Float.POSITIVE_INFINITY
            val t = prev; prev = cur; cur = t
        }
        val total = prev[m - 1]
        return if (total == inf) Float.POSITIVE_INFINITY else total / m
    }

    /**
     * Letter alignment: aligns the [n] key centres `(kx[seq[off + i]], ky[...])` to the [m] trace
     * points monotonically (first key on the first point, last key on the last point, the others on
     * non-decreasing points) minimising the sum of squared distances. Returns that sum, or +∞ once
     * the running minimum exceeds [abandon]. [best] / [next] are scratch arrays of size >= m.
     */
    fun letterAlignment(
        seq: ByteArray, off: Int, n: Int, kx: FloatArray, ky: FloatArray,
        tx: FloatArray, ty: FloatArray, m: Int, best: FloatArray, next: FloatArray, abandon: Float,
    ): Float {
        val k0 = seq[off].toInt()
        val first = sq(kx[k0] - tx[0], ky[k0] - ty[0])
        if (n == 1) return first + sq(kx[k0] - tx[m - 1], ky[k0] - ty[m - 1])
        // best[j] = min cost of keys 0..i with key i on point j.
        var b = best; var c = next
        b[0] = first
        for (j in 1 until m) b[j] = Float.MAX_VALUE
        for (i in 1 until n - 1) {
            val k = seq[off + i].toInt()
            val x = kx[k]; val y = ky[k]
            var runMin = Float.MAX_VALUE
            var rowMin = Float.MAX_VALUE
            for (j in 0 until m) {
                if (b[j] < runMin) runMin = b[j]
                val v = if (runMin == Float.MAX_VALUE) Float.MAX_VALUE else runMin + sq(x - tx[j], y - ty[j])
                c[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > abandon) return Float.POSITIVE_INFINITY
            val t = b; b = c; c = t
        }
        var runMin = Float.MAX_VALUE
        for (j in 0 until m) if (b[j] < runMin) runMin = b[j]
        val kl = seq[off + n - 1].toInt()
        return runMin + sq(kx[kl] - tx[m - 1], ky[kl] - ty[m - 1])
    }

    /**
     * Cheap feasibility test: every key of the sequence (in order) is within √[radius2] of some
     * trace point, visited in non-decreasing order. Greedy earliest matching is exact for this
     * subsequence test.
     */
    fun passesThrough(
        seq: ByteArray, off: Int, n: Int, kx: FloatArray, ky: FloatArray,
        tx: FloatArray, ty: FloatArray, m: Int, radius2: Float,
    ): Boolean {
        var j = 0
        for (i in 1 until n - 1) {
            val k = seq[off + i].toInt()
            val x = kx[k]; val y = ky[k]
            while (j < m && sq(x - tx[j], y - ty[j]) > radius2) j++
            if (j == m) return false
        }
        return true
    }

    fun sq(dx: Float, dy: Float): Float = dx * dx + dy * dy
}
