package dev.kiborde.engine.util

/**
 * Open-addressing hash map from non-negative `Long` keys to `Float` values (no boxing, for
 * lookups on the suggestion hot path). Keys must be >= 0.
 */
class LongFloatMap(expected: Int = 16) {
    private var keys = LongArray(capacityFor(expected)).also { it.fill(EMPTY) }
    private var values = FloatArray(keys.size)
    var size = 0
        private set

    operator fun get(key: Long): Float = getOrDefault(key, 0f)

    fun getOrDefault(key: Long, default: Float): Float {
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (true) {
            val k = keys[i]
            if (k == key) return values[i]
            if (k == EMPTY) return default
            i = (i + 1) and mask
        }
    }

    operator fun set(key: Long, value: Float) {
        require(key >= 0)
        if ((size + 1) * 2 > keys.size) rehash(keys.size * 2)
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (true) {
            val k = keys[i]
            if (k == key) { values[i] = value; return }
            if (k == EMPTY) { keys[i] = key; values[i] = value; size++; return }
            i = (i + 1) and mask
        }
    }

    fun add(key: Long, delta: Float) = set(key, getOrDefault(key, 0f) + delta)

    fun clear() {
        keys.fill(EMPTY)
        size = 0
    }

    private fun rehash(cap: Int) {
        val oldK = keys
        val oldV = values
        keys = LongArray(cap).also { it.fill(EMPTY) }
        values = FloatArray(cap)
        size = 0
        for (i in oldK.indices) if (oldK[i] != EMPTY) set(oldK[i], oldV[i])
    }

    private companion object {
        const val EMPTY = -1L
        fun capacityFor(n: Int): Int = Integer.highestOneBit(maxOf(4, n * 2 - 1)) shl 1
        fun mix(key: Long): Int {
            var h = key * -0x61c8864680b583ebL
            h = h xor (h ushr 32)
            return h.toInt()
        }
    }
}
