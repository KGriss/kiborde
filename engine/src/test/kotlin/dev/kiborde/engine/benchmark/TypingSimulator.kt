package dev.kiborde.engine.benchmark

import dev.kiborde.engine.KeyBox
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.text.CharFolding
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Simulates a person typing on a phone: Gaussian touch noise around the key centres, dropped
 * accents, omitted apostrophes / hyphens, and occasional insertions, deletions and
 * transpositions. Accented letters that are typed with their accent come from a long-press
 * (no touch point), like on a real keyboard.
 */
class TypingSimulator(
    private val geometry: KeyboardGeometry,
    private val random: Random,
    /** Touch standard deviation in key widths (horizontal; vertical is 1.2x in pixels). */
    private val sigma: Float = 0.35f,
    private val dropAccent: Double = 0.40,
    private val dropApostrophe: Double = 0.50,
    private val dropHyphen: Double = 0.30,
    /** Ligature typed as two letters ("oe" for "œ"). */
    private val ligatureAsDigraph: Double = 0.80,
    private val insertion: Double = 0.015,
    private val deletion: Double = 0.015,
    private val transposition: Double = 0.015,
    /** Systematic aim offset of this typist, in key widths / heights (a thumb's habit). */
    private val biasX: Float = 0f,
    private val biasY: Float = 0f,
) {
    private val keys = geometry.keys.associateBy { it.char }
    private val kw = geometry.mostCommonKeyWidth

    private class Tap(val c: Char, val touch: TouchPoint)

    /**
     * Types [target]. [capitalise]: the first letter is typed upper-case (shift / auto-caps).
     * [elisionLength]: length of a leading elision ("j'") whose apostrophe is omitted.
     */
    fun type(target: String, capitalise: Boolean, elisionLength: Int = 0): TypedWord {
        val taps = ArrayList<Tap>(target.length + 2)
        for ((index, ch) in target.withIndex()) {
            val c = CharFolding.lower(ch)
            when {
                // The apostrophe of a leading elision is never typed here: the IME would have
                // committed the elision on its own.
                c == '\'' && index == elisionLength - 1 -> Unit
                c == '\'' -> if (random.nextDouble() >= dropApostrophe) taps += tapKey('\'')
                c == '-' -> if (random.nextDouble() >= dropHyphen) taps += Tap('-', TouchPoint.NONE)
                c == 'œ' || c == 'æ' -> if (random.nextDouble() < ligatureAsDigraph) {
                    taps += tapKey(if (c == 'œ') 'o' else 'a'); taps += tapKey('e')
                } else taps += Tap(c, TouchPoint.NONE)
                CharFolding.isAccented(c) -> if (random.nextDouble() < dropAccent) taps += tapKey(CharFolding.fold(c)) else taps += Tap(c, TouchPoint.NONE)
                keys.containsKey(c) -> taps += tapKey(c)
                else -> taps += Tap(c, TouchPoint.NONE)
            }
        }
        if (taps.size >= 2) {
            if (random.nextDouble() < insertion) {
                // Extra tap next to a neighbouring letter (or a doubled letter).
                val i = random.nextInt(taps.size)
                val base = keys[CharFolding.fold(taps[i].c)]
                val extra = if (base == null || random.nextDouble() < 0.3) Tap(taps[i].c, taps[i].touch) else tapKey(neighbour(base).char)
                taps.add(i + 1, extra)
            }
            if (random.nextDouble() < deletion) taps.removeAt(random.nextInt(taps.size))
            if (taps.size >= 2 && random.nextDouble() < transposition) {
                val i = random.nextInt(taps.size - 1)
                val t = taps[i]; taps[i] = taps[i + 1]; taps[i + 1] = t
            }
        }
        if (taps.isEmpty()) taps += tapKey(CharFolding.fold(target[0]))
        val text = buildString { taps.forEach { append(it.c) } }
        val typed = if (capitalise) CharFolding.capitalizeFirst(text) else text
        return TypedWord(typed, taps.map { it.touch })
    }

    /** [target] tapped perfectly at the key centres (keystroke-savings simulation). */
    fun perfect(target: String): TypedWord {
        val touches = target.map { c -> keys[CharFolding.lower(c)]?.let { TouchPoint(it.centerX, it.centerY) } ?: TouchPoint.NONE }
        return TypedWord(target, touches)
    }

    private fun tapKey(c: Char): Tap {
        val key = keys[c] ?: return Tap(c, TouchPoint.NONE)
        val x = key.centerX + biasX * kw + gaussian() * sigma * kw
        val y = key.centerY + biasY * geometry.mostCommonKeyHeight + gaussian() * sigma * kw * 1.2f
        return Tap(nearest(x, y).char, TouchPoint(x, y))
    }

    private fun nearest(x: Float, y: Float): KeyBox {
        // Hit test on the key boxes first (realistic), else the nearest centre.
        geometry.keys.firstOrNull { x >= it.centerX - it.width / 2 && x < it.centerX + it.width / 2 && y >= it.centerY - it.height / 2 && y < it.centerY + it.height / 2 }
            ?.let { return it }
        return geometry.keys.minBy { (it.centerX - x) * (it.centerX - x) + (it.centerY - y) * (it.centerY - y) }
    }

    private fun neighbour(key: KeyBox): KeyBox {
        val near = geometry.keys.filter { it !== key && dist(it, key) < 1.6f * kw }
        return if (near.isEmpty()) key else near[random.nextInt(near.size)]
    }

    private fun dist(a: KeyBox, b: KeyBox): Float {
        val dx = a.centerX - b.centerX
        val dy = a.centerY - b.centerY
        return sqrt(dx * dx + dy * dy)
    }

    private fun gaussian(): Float {
        // Box-Muller.
        var u = random.nextDouble()
        while (u <= 1e-12) u = random.nextDouble()
        val v = random.nextDouble()
        return (sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)).toFloat()
    }
}
