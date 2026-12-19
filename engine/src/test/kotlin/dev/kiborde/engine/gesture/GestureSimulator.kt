package dev.kiborde.engine.gesture

import dev.kiborde.engine.KeyBox
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.text.CharFolding
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Synthesises human-like gesture traces, in keyboard-view pixels, as the IME's KeyboardView would
 * report them:
 *  - each key of the word is aimed at with a Gaussian offset (σ in key widths horizontally, 1.2σ
 *    vertically in pixels, like the tap simulator) plus a small per-gesture drift;
 *  - repeated letters are swiped once, accents fold to their base key, hyphens are skipped and
 *    apostrophes go through the apostrophe key with probability [apostropheViaKey];
 *  - the finger follows a smooth curve that cuts every corner (quadratic Bézier around each
 *    inner aim point, starting 0.25–0.95 key width before it) at a variable speed (slower near the keys, faster in between), sampled at
 *    [sampleHz] with a small jitter;
 *  - points closer than 2 dp (Manhattan) to the previous kept one are dropped, like
 *    `KeyboardView.addGesturePoint`.
 */
class GestureSimulator(
    private val geometry: KeyboardGeometry,
    private val random: Random,
    private val sigma: Float = 0.30f,
    private val apostropheViaKey: Double = 0.3,
    private val density: Float = 2.75f,
    private val sampleHz: Float = 120f,
    /** Mean distance (key widths) before an aim point where the finger starts turning. */
    private val cornerCut: Float = 0.6f,
) {
    private val keys: Map<Char, KeyBox> = geometry.keys.associateBy { it.char }
    private val kw = geometry.mostCommonKeyWidth

    class Trace(val points: List<TouchPoint>, val times: List<Long>, val keys: String)

    /** Keys the finger aims at for [word] (repeats collapsed), or null if a char has no key. */
    fun keyPath(word: String, viaApostrophe: Boolean): List<KeyBox>? {
        val out = ArrayList<KeyBox>()
        fun push(c: Char): Boolean {
            val k = keys[c] ?: return false
            if (out.lastOrNull() !== k) out += k
            return true
        }
        for (ch in CharFolding.lower(word)) {
            val ok = when (ch) {
                '\'', '’' -> if (viaApostrophe && keys.containsKey('\'')) push('\'') else true
                '-' -> true
                'œ' -> push('o') && push('e')
                'æ' -> push('a') && push('e')
                else -> push(keys[ch]?.char ?: CharFolding.fold(ch))
            }
            if (!ok) return null
        }
        return out
    }

    /** A trace for [word], or null if it cannot be swiped (single key, unknown char). */
    fun trace(word: String): Trace? {
        val path = keyPath(word, random.nextDouble() < apostropheViaKey) ?: return null
        if (path.size < 2) return null
        val driftX = gauss() * 0.08f * kw
        val driftY = gauss() * 0.08f * kw
        val aims = path.mapIndexed { i, k ->
            // The last point tends to be a bit sloppier (the finger lifts while moving).
            val s = if (i == path.size - 1) sigma * 1.1f else sigma
            floatArrayOf(k.centerX + driftX + gauss() * s * kw, k.centerY + driftY + gauss() * s * 1.2f * kw)
        }
        // Dense polyline of the corner-cutting curve.
        val cx = ArrayList<Float>()
        val cy = ArrayList<Float>()
        val corner = ArrayList<Float>() // 1 near an aim point, 0 far from it (for the speed profile)
        fun emit(x: Float, y: Float, c: Float) { cx += x; cy += y; corner += c }
        emit(aims[0][0], aims[0][1], 1f)
        for (i in 1 until aims.size) {
            val p = aims[i]
            if (i == aims.size - 1) {
                lineTo(cx, cy, corner, p[0], p[1])
                break
            }
            val a = aims[i - 1]
            val c = aims[i + 1]
            val lenIn = hypot(p[0] - a[0], p[1] - a[1])
            val lenOut = hypot(c[0] - p[0], c[1] - p[1])
            // Start turning [cut] before the aim point (same distance on both legs, at most 40 %
            // of either): the curve misses the aim point by up to cut / 2 on a full reversal.
            val cut = min((cornerCut * (0.4f + 1.2f * random.nextFloat())) * kw, 0.4f * min(lenIn, lenOut))
            val inX = p[0] + (a[0] - p[0]) * cut / max(lenIn, 1e-3f)
            val inY = p[1] + (a[1] - p[1]) * cut / max(lenIn, 1e-3f)
            val outX = p[0] + (c[0] - p[0]) * cut / max(lenOut, 1e-3f)
            val outY = p[1] + (c[1] - p[1]) * cut / max(lenOut, 1e-3f)
            lineTo(cx, cy, corner, inX, inY)
            for (s in 1..10) {
                val t = s / 10f
                val u = 1 - t
                emit(u * u * inX + 2 * u * t * p[0] + t * t * outX, u * u * inY + 2 * u * t * p[1] + t * t * outY, 1f)
            }
        }
        // Arc length, speed profile -> time of each dense point.
        val m = cx.size
        val time = FloatArray(m)
        val baseSpeed = kw * (6f + random.nextFloat() * 6f) / 1000f // px per ms (6-12 key widths / s)
        for (i in 1 until m) {
            val ds = hypot(cx[i] - cx[i - 1], cy[i] - cy[i - 1])
            val v = baseSpeed * (0.45f + 0.9f * (1f - corner[i]))
            time[i] = time[i - 1] + ds / v
        }
        val startTime = 1_000L + random.nextInt(1000)
        val pts = ArrayList<TouchPoint>()
        val ts = ArrayList<Long>()
        val minStep = 2f * density
        fun add(x: Float, y: Float, t: Float) {
            val last = pts.lastOrNull()
            if (last != null && abs(x - last.x) + abs(y - last.y) < minStep) return
            pts += TouchPoint(x, y); ts += startTime + t.toLong()
        }
        // Touch-down dwell.
        add(cx[0], cy[0], 0f)
        val dt = 1000f / sampleHz
        var t = dt
        var j = 1
        val total = time[m - 1]
        while (t < total) {
            while (j < m - 1 && time[j] < t) j++
            val t0 = time[j - 1]; val t1 = time[j]
            val r = if (t1 > t0) ((t - t0) / (t1 - t0)).coerceIn(0f, 1f) else 1f
            val jitter = 0.025f * kw
            add(cx[j - 1] + r * (cx[j] - cx[j - 1]) + gauss() * jitter, cy[j - 1] + r * (cy[j] - cy[j - 1]) + gauss() * jitter, t)
            t += dt
        }
        add(cx[m - 1], cy[m - 1], total)
        if (pts.size < 2) { pts += TouchPoint(cx[m - 1] + 0.5f, cy[m - 1]); ts += startTime + total.toLong() + 1 }
        return Trace(pts, ts, path.joinToString("") { it.char.toString() })
    }

    private fun lineTo(cx: ArrayList<Float>, cy: ArrayList<Float>, corner: ArrayList<Float>, x: Float, y: Float) {
        val x0 = cx.last(); val y0 = cy.last()
        val len = hypot(x - x0, y - y0)
        val steps = max(1, (len / (0.1f * kw)).toInt())
        for (s in 1..steps) {
            val r = s.toFloat() / steps
            // Near the ends of a straight stretch the finger is still slow.
            val c = max(0f, 1f - min(r, 1f - r) * len / (0.6f * kw))
            cx += x0 + r * (x - x0); cy += y0 + r * (y - y0); corner += c
        }
    }

    /**
     * True if the IME would treat this trace as a gesture (KeyboardView: at least two keys other
     * than the down key visited, or more than 1.5 key widths away from the down point).
     */
    fun triggersGesture(trace: Trace): Boolean {
        val first = trace.points.first()
        val down = keyAt(first.x, first.y)
        val visited = HashSet<KeyBox>()
        for (p in trace.points) {
            val k = keyAt(p.x, p.y)
            if (k != null && k !== down) {
                visited += k
                if (visited.size >= 2 || hypot(p.x - first.x, p.y - first.y) > 1.5f * kw) return true
            }
        }
        return false
    }

    private fun keyAt(x: Float, y: Float): KeyBox? = geometry.keys.minByOrNull {
        val dx = abs(x - it.centerX) / it.width
        val dy = abs(y - it.centerY) / it.height
        max(dx, dy)
    }

    private fun gauss(): Float {
        // Box-Muller.
        var u = random.nextDouble()
        if (u < 1e-12) u = 1e-12
        val v = random.nextDouble()
        return (sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)).toFloat()
    }
}
