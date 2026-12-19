package dev.kiborde.engine.gesture

/**
 * The entries of a [GestureVocabulary] laid out for one keyboard: each entry is the key sequence
 * of a word's ideal path (with its length), and entries are bucketed by (first key, last key) so
 * that a trace only looks at the words that start and end near its own end points.
 *
 * A form containing an apostrophe yields two entries when the layout has an apostrophe key: the
 * path through that key and the path that skips it ("j'ai": j ' a i, or j a i).
 */
internal class GestureIndex private constructor(
    val keyboard: GestureKeyboard,
    val vocabulary: GestureVocabulary,
    /** CSR offsets by bucket `first * keyCount + last` (size keyCount² + 1). */
    val bucketStart: IntArray,
    /** Vocabulary entry of each index entry. */
    val entry: IntArray,
    val seqStart: IntArray,
    val seqLen: ByteArray,
    /** Length of the ideal path (normalised units). */
    val idealLength: FloatArray,
    val seq: ByteArray,
) {
    val size: Int get() = entry.size

    fun bucket(first: Int, last: Int): Int = first * keyboard.keyCount + last

    companion object {
        fun build(keyboard: GestureKeyboard, vocabulary: GestureVocabulary): GestureIndex {
            val maxKeys = GestureKeyboard.MAX_KEYS
            var seqPool = ByteArray(vocabulary.size * 8 + maxKeys)
            val entries = IntArray(vocabulary.size * 2)
            val starts = IntArray(vocabulary.size * 2)
            val lens = ByteArray(vocabulary.size * 2)
            var count = 0
            var pool = 0
            for (v in 0 until vocabulary.size) {
                val form = vocabulary.form(v)
                val variants = if (keyboard.hasApostropheVariant(form)) 2 else 1
                for (variant in 0 until variants) {
                    if (pool + maxKeys > seqPool.size) seqPool = seqPool.copyOf(seqPool.size * 3 / 2 + maxKeys)
                    val n = keyboard.keySequence(form, variant == 1, seqPool, pool, maxKeys)
                    if (n < 2) continue // unknown char, too long, or a single key (not a gesture)
                    entries[count] = v; starts[count] = pool; lens[count] = n.toByte()
                    pool += n
                    count++
                }
            }
            // Bucket by (first key, last key): counting sort.
            val kc = keyboard.keyCount
            val bucketStart = IntArray(kc * kc + 1)
            for (i in 0 until count) {
                val s = starts[i]
                bucketStart[seqPool[s] * kc + seqPool[s + lens[i] - 1] + 1]++
            }
            for (b in 1..kc * kc) bucketStart[b] += bucketStart[b - 1]
            val fill = bucketStart.copyOf()
            val outEntry = IntArray(count)
            val outStart = IntArray(count)
            val outLen = ByteArray(count)
            val outLength = FloatArray(count)
            for (i in 0 until count) {
                val s = starts[i]
                val b = seqPool[s] * kc + seqPool[s + lens[i] - 1]
                val k = fill[b]++
                outEntry[k] = entries[i]; outStart[k] = s; outLen[k] = lens[i]
                outLength[k] = keyboard.pathLength(seqPool, s, lens[i].toInt())
            }
            return GestureIndex(keyboard, vocabulary, bucketStart, outEntry, outStart, outLen, outLength, seqPool.copyOf(pool))
        }
    }
}
