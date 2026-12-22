package dev.kiborde.engine.spatial

import dev.kiborde.engine.KeyBox
import dev.kiborde.engine.KeyboardGeometry

/**
 * Geometries of standard phone layouts (letter keys only), in pixels. Used as a fallback
 * before the IME reports the real geometry, and by tests / the benchmark to simulate touches.
 */
object StandardLayouts {

    /** French AZERTY phone layout: `azertyuiop` / `qsdfghjklm` / ⇧ `wxcvbn'` ⌫. */
    fun azertyPhone(width: Float = 1080f, rowHeight: Float = 160f): KeyboardGeometry =
        layout(width, rowHeight, listOf("azertyuiop" to 0f, "qsdfghjklm" to 0f, "wxcvbn'" to 1.5f))

    /** English QWERTY phone layout: `qwertyuiop` / `asdfghjkl` / ⇧ `zxcvbnm` ⌫. */
    fun qwertyPhone(width: Float = 1080f, rowHeight: Float = 160f): KeyboardGeometry =
        layout(width, rowHeight, listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f))

    /** French BÉPO phone layout: some accented letters have a key of their own. */
    fun bepoPhone(width: Float = 1080f, rowHeight: Float = 160f): KeyboardGeometry =
        layout(width, rowHeight, listOf("bépoèvdljz" to 0f, "auiectsrnm" to 0f, "àyxkqghf'" to 1f))

    /** Rows of chars with their left offset in key widths; 10 keys span the full width. */
    private fun layout(width: Float, rowHeight: Float, rows: List<Pair<String, Float>>): KeyboardGeometry {
        val keyWidth = width / 10f
        val keys = ArrayList<KeyBox>()
        rows.forEachIndexed { r, (chars, offset) ->
            chars.forEachIndexed { i, c ->
                keys += KeyBox(c, (offset + i + 0.5f) * keyWidth, (r + 0.5f) * rowHeight, keyWidth, rowHeight)
            }
        }
        return KeyboardGeometry(keys, keyWidth, rowHeight)
    }
}
