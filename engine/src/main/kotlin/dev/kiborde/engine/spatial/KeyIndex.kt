package dev.kiborde.engine.spatial

import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.text.CharFolding

/** Finds the key of a letter. BÉPO and QWERTZ have keys of their own for some accented letters. */
internal class KeyIndex(geometry: KeyboardGeometry) {

    private val exact = IntArray(TABLE) { -1 }
    private val base = IntArray(TABLE) { -1 }

    init {
        geometry.keys.forEachIndexed { i, k ->
            val c = CharFolding.lower(k.char)
            if (c.code < TABLE && exact[c.code] < 0) exact[c.code] = i
            val f = CharFolding.fold(c)
            if (f.code < TABLE && (base[f.code] < 0 || c == f && exact[f.code] == i)) base[f.code] = i
        }
        // Ligatures share the key of their first letter.
        base['œ'.code] = base['o'.code]
        base['æ'.code] = base['a'.code]
    }

    /** The key that shows [c] itself (any case), or -1: "é" has one on BÉPO, not on AZERTY. */
    fun own(c: Char): Int = CharFolding.lower(c).let { if (it.code < TABLE) exact[it.code] else -1 }

    /** The key of [c], or of its letter without accent; -1 when the layout has neither. */
    fun of(c: Char): Int {
        val own = own(c)
        if (own >= 0) return own
        val f = CharFolding.fold(c)
        return if (f.code < TABLE) base[f.code] else -1
    }

    private companion object {
        const val TABLE = 0x250
    }
}
