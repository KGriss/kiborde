package dev.kiborde.engine.spatial

import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.user.AtomicFiles
import java.io.File
import kotlin.math.max

/**
 * Where this user actually taps each key, learned from words committed as typed.
 *
 * Offsets are kept in key units (fraction of the key width / height) relative to the key centre,
 * per layout (the same letter sits elsewhere on AZERTY and QWERTY). The estimate is hierarchical:
 * a global offset shared by all keys (the thumb's habitual bias, learned in a few words) and a
 * per-key offset shrunk towards it until the key has enough taps. Old taps fade out
 * ([MAX_WEIGHT]), so the model follows a new phone or a new grip.
 */
internal class TouchAdaptation {

    private class Acc(var sx: Float = 0f, var sy: Float = 0f, var n: Float = 0f) {
        fun add(dx: Float, dy: Float, cap: Float) {
            if (n >= cap) {
                val f = (cap - 1f) / n
                sx *= f; sy *= f; n *= f
            }
            sx += dx; sy += dy; n += 1f
        }
    }

    private class Layout {
        val global = Acc()
        val keys = HashMap<Char, Acc>()
    }

    private val layouts = HashMap<String, Layout>()

    /** Taps recorded since creation / load (to decide when to rebuild the spatial model). */
    var samples = 0
        private set

    var dirty = false
        private set

    /** Records a tap at ([dx], [dy]) key units from the centre of the intended key [key]. */
    fun record(layout: String, key: Char, dx: Float, dy: Float) {
        if (dx.isNaN() || dy.isNaN()) return
        val x = dx.coerceIn(-MAX_SAMPLE, MAX_SAMPLE)
        val y = dy.coerceIn(-MAX_SAMPLE, MAX_SAMPLE)
        val l = layouts.getOrPut(layout) { Layout() }
        l.global.add(x, y, MAX_WEIGHT * GLOBAL_WEIGHT_FACTOR)
        l.keys.getOrPut(key) { Acc() }.add(x, y, MAX_WEIGHT)
        samples++
        dirty = true
    }

    /**
     * Estimated offset of [key] in key units, written to `out[0]` (x) and `out[1]` (y); zero
     * when nothing was learned.
     */
    fun offset(layout: String, key: Char, out: FloatArray) {
        val l = layouts[layout]
        if (l == null) { out[0] = 0f; out[1] = 0f; return }
        val g = l.global
        val gx = g.sx / (g.n + GLOBAL_PRIOR)
        val gy = g.sy / (g.n + GLOBAL_PRIOR)
        val k = l.keys[key]
        val x = if (k == null) gx else (k.sx + KEY_PRIOR * gx) / (k.n + KEY_PRIOR)
        val y = if (k == null) gy else (k.sy + KEY_PRIOR * gy) / (k.n + KEY_PRIOR)
        out[0] = x.coerceIn(-MAX_SHIFT, MAX_SHIFT)
        out[1] = y.coerceIn(-MAX_SHIFT, MAX_SHIFT)
    }

    /** Forgets everything; the caller deletes the file (nothing left to save). */
    fun clear() {
        layouts.clear()
        dirty = false
    }

    fun save(file: File) {
        AtomicFiles.write(file) { w ->
            w.write("$HEADER\n")
            for ((name, l) in layouts) {
                w.write("g\t$name\t${l.global.sx}\t${l.global.sy}\t${l.global.n}\n")
                for ((c, a) in l.keys) w.write("k\t$name\t${c.code}\t${a.sx}\t${a.sy}\t${a.n}\n")
            }
        }
        dirty = false
    }

    fun load(file: File) {
        layouts.clear()
        for (line in AtomicFiles.readLines(file)) {
            val f = line.split('\t')
            when {
                f[0] == "g" && f.size == 5 -> {
                    val a = layouts.getOrPut(f[1]) { Layout() }.global
                    a.sx = f[2].toFloatOrNull() ?: continue
                    a.sy = f[3].toFloatOrNull() ?: continue
                    a.n = f[4].toFloatOrNull() ?: continue
                }
                f[0] == "k" && f.size == 6 -> {
                    val c = f[2].toIntOrNull()?.toChar() ?: continue
                    val sx = f[3].toFloatOrNull() ?: continue
                    val sy = f[4].toFloatOrNull() ?: continue
                    val n = f[5].toFloatOrNull() ?: continue
                    layouts.getOrPut(f[1]) { Layout() }.keys[c] = Acc(sx, sy, max(0f, n))
                }
            }
        }
        dirty = false
    }

    companion object {
        private const val HEADER = "#kiborde-touch\t1"
        /** Pseudo-taps at the key centre: the global offset needs about this many real taps. */
        const val GLOBAL_PRIOR = 15f
        /** Pseudo-taps at the global offset: a key's own offset needs about this many taps. */
        const val KEY_PRIOR = 25f
        /** Memory of one key, in taps (older taps fade). */
        const val MAX_WEIGHT = 400f
        private const val GLOBAL_WEIGHT_FACTOR = 4f
        /** Largest learned shift of a key centre, in key units. */
        const val MAX_SHIFT = 0.35f
        /** A tap is at most this far from its key centre when the word was typed right. */
        private const val MAX_SAMPLE = 0.8f

        /** Identifies a layout by its letter keys in order (AZERTY and QWERTY differ). */
        fun layoutId(geometry: KeyboardGeometry): String =
            geometry.keys.joinToString("") { it.char.toString() }.hashCode().toUInt().toString(16)
    }
}
