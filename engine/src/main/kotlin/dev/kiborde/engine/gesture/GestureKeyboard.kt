package dev.kiborde.engine.gesture

import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.text.CharFolding

/**
 * A [KeyboardGeometry] seen by the gesture decoder: key centres in normalised units (one unit =
 * the most common key width; y is additionally scaled by [yScale]) and the char → key mapping
 * used to turn a word into the sequence of keys its ideal path goes through.
 */
internal class GestureKeyboard(val geometry: KeyboardGeometry, val yScale: Float) {
    /** Pixel → normalised unit factor. */
    val unit: Float = geometry.mostCommonKeyWidth.takeIf { it > 0f }
        ?: geometry.keys.map { it.width }.sorted().getOrNull(geometry.keys.size / 2) ?: 1f

    val keyCount: Int = geometry.keys.size
    val cx = FloatArray(keyCount) { geometry.keys[it].centerX / unit }
    val cy = FloatArray(keyCount) { geometry.keys[it].centerY / unit * yScale }
    private val chars = CharArray(keyCount) { CharFolding.lower(geometry.keys[it].char) }

    /** The layout's chars in key order: geometries with the same signature share their indices. */
    val signature: String = String(chars)

    /** Index of the apostrophe key, or -1 if the layout has none. */
    val apostropheKey: Int = chars.indexOf('\'')

    /** Key producing [c] exactly (é on BÉPO), else the key of its base letter (é → e), else -1. */
    fun keyOf(c: Char): Int {
        val lower = CharFolding.lower(c)
        for (k in 0 until keyCount) if (chars[k] == lower) return k
        val folded = CharFolding.fold(lower)
        if (folded != lower) for (k in 0 until keyCount) if (chars[k] == folded) return k
        return -1
    }

    // Cached char → key table for the chars of the Latin-1 / Latin Extended-A blocks.
    private val table = IntArray(TABLE_SIZE) { keyOf(it.toChar()) }

    private fun key(c: Char): Int = if (c.code < TABLE_SIZE) table[c.code] else keyOf(c)

    /**
     * Writes into [out] (from [offset]) the keys of the ideal path of [form] (lower case), with
     * repeated keys collapsed ("elle" → e l e). Apostrophes go through the apostrophe key when
     * [viaApostrophe] is true and the layout has one, otherwise they are skipped; hyphens are
     * skipped; œ / æ go through o-e / a-e. Returns the number of keys written, or -1 if a char has
     * no key or the path exceeds [max] keys.
     */
    fun keySequence(form: CharSequence, viaApostrophe: Boolean, out: ByteArray, offset: Int, max: Int): Int {
        var n = 0
        var last = -1
        fun push(k: Int): Boolean {
            if (k == last) return true
            if (n >= max) return false
            out[offset + n++] = k.toByte()
            last = k
            return true
        }
        for (i in 0 until form.length) {
            val c = form[i]
            val ok = when (c) {
                '\'', '’' -> if (viaApostrophe && apostropheKey >= 0) push(apostropheKey) else true
                '-' -> true
                'œ' -> key('o').let { o -> o >= 0 && push(o) } && key('e').let { e -> e >= 0 && push(e) }
                'æ' -> key('a').let { a -> a >= 0 && push(a) } && key('e').let { e -> e >= 0 && push(e) }
                else -> { val k = key(c); k >= 0 && push(k) }
            }
            if (!ok) return -1
        }
        return n
    }

    /** Length (normalised units) of the polyline through the key centres `seq[offset, offset + n)`. */
    fun pathLength(seq: ByteArray, offset: Int, n: Int): Float {
        var len = 0f
        for (i in 1 until n) {
            val a = seq[offset + i - 1].toInt()
            val b = seq[offset + i].toInt()
            val dx = cx[b] - cx[a]
            val dy = cy[b] - cy[a]
            len += kotlin.math.sqrt(dx * dx + dy * dy)
        }
        return len
    }

    /** Index of the key nearest to (x, y) (normalised units). */
    fun nearestKey(x: Float, y: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (k in 0 until keyCount) {
            val dx = cx[k] - x
            val dy = cy[k] - y
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = k }
        }
        return best
    }

    /** True if the apostrophe of [form] gives two different paths (via the key / skipped). */
    fun hasApostropheVariant(form: CharSequence): Boolean =
        apostropheKey >= 0 && form.any { it == '\'' || it == '’' }

    companion object {
        private const val TABLE_SIZE = 0x250

        /** Longest key sequence of a candidate (longer words are not swipeable). */
        const val MAX_KEYS = 32
    }
}
