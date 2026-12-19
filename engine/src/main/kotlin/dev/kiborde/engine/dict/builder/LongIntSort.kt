package dev.kiborde.engine.dict.builder

/** In-place sort of [keys] (ascending) carrying the parallel [values] along. */
internal object LongIntSort {

    fun sort(keys: LongArray, values: IntArray, n: Int) = quickSort(keys, values, 0, n - 1)

    private fun quickSort(k: LongArray, v: IntArray, loStart: Int, hiStart: Int) {
        var lo = loStart
        var hi = hiStart
        while (hi - lo > 16) {
            val mid = (lo + hi) ushr 1
            // Median of three as pivot.
            if (k[mid] < k[lo]) swap(k, v, mid, lo)
            if (k[hi] < k[lo]) swap(k, v, hi, lo)
            if (k[hi] < k[mid]) swap(k, v, hi, mid)
            val pivot = k[mid]
            var i = lo
            var j = hi
            while (i <= j) {
                while (k[i] < pivot) i++
                while (k[j] > pivot) j--
                if (i <= j) { swap(k, v, i, j); i++; j-- }
            }
            // Recurse into the smaller part, loop on the larger one (bounded stack depth).
            if (j - lo < hi - i) { quickSort(k, v, lo, j); lo = i } else { quickSort(k, v, i, hi); hi = j }
        }
        for (a in lo + 1..hi) {
            val key = k[a]
            val value = v[a]
            var b = a - 1
            while (b >= lo && k[b] > key) { k[b + 1] = k[b]; v[b + 1] = v[b]; b-- }
            k[b + 1] = key
            v[b + 1] = value
        }
    }

    private fun swap(k: LongArray, v: IntArray, a: Int, b: Int) {
        val tk = k[a]; k[a] = k[b]; k[b] = tk
        val tv = v[a]; v[a] = v[b]; v[b] = tv
    }
}

/** Growable (key, count) list with a primitive backing store. */
internal class LongIntList(initial: Int = 1 shl 16) {
    var keys = LongArray(initial)
        private set
    var values = IntArray(initial)
        private set
    var size = 0
        private set

    fun add(key: Long, value: Int) {
        if (size == keys.size) {
            val cap = keys.size * 2
            keys = keys.copyOf(cap)
            values = values.copyOf(cap)
        }
        keys[size] = key
        values[size] = value
        size++
    }

    /** Sorts by key and sums the values of duplicate keys. */
    fun sortAndMerge() {
        LongIntSort.sort(keys, values, size)
        var out = 0
        for (i in 0 until size) {
            if (out > 0 && keys[out - 1] == keys[i]) {
                values[out - 1] = (values[out - 1].toLong() + values[i]).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                keys[out] = keys[i]
                values[out] = values[i]
                out++
            }
        }
        size = out
    }

    /** Index of [key] (list must be sorted), or -1. */
    fun indexOf(key: Long): Int {
        var lo = 0
        var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val k = keys[mid]
            when {
                k < key -> lo = mid + 1
                k > key -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }
}
