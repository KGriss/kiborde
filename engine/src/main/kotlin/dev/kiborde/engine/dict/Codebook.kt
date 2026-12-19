package dev.kiborde.engine.dict

/**
 * 8-bit non-uniform quantiser for log-probabilities: a value is stored as the index (0..255) of
 * the nearest entry of a 256-entry codebook. Half of the entries are spread uniformly over the
 * value range (bounded error everywhere, including the sparse high-probability end), the other
 * half follow the value distribution (small error where values are dense).
 */
internal class Codebook(val values: FloatArray) {

    init {
        require(values.size == SIZE) { "codebook must have $SIZE entries" }
    }

    fun decode(q: Byte): Float = values[q.toInt() and 0xFF]

    /** Index of the codebook entry closest to [v] (values are sorted ascending). */
    fun encode(v: Float): Byte {
        var lo = 0
        var hi = SIZE - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (values[mid] < v) lo = mid + 1 else hi = mid
        }
        // lo = first entry >= v: pick between lo-1 and lo.
        if (lo > 0 && v - values[lo - 1] <= values[lo] - v) lo--
        return lo.toByte()
    }

    companion object {
        const val SIZE = 256

        /**
         * Builds a codebook from the first [count] [samples] (unsorted). Always includes the
         * exact min and max.
         */
        fun build(samples: FloatArray, count: Int = samples.size): Codebook {
            if (count == 0) return Codebook(FloatArray(SIZE))
            val sorted = samples.copyOf(count).also { it.sort() }
            val min = sorted[0]
            val max = sorted[count - 1]
            val half = SIZE / 2
            val out = FloatArray(SIZE)
            for (b in 0 until half) {
                out[b] = min + (max - min) * b / (half - 1)
                val from = (b.toLong() * count / half).toInt()
                val to = maxOf(from + 1, ((b + 1).toLong() * count / half).toInt()).coerceAtMost(count)
                var sum = 0.0
                for (i in from until to) sum += sorted[i]
                out[half + b] = (sum / (to - from)).toFloat()
            }
            out.sort()
            out[0] = min
            out[SIZE - 1] = max
            return Codebook(out)
        }
    }
}
