package dev.kiborde.engine.lm

import dev.kiborde.engine.dict.Codebook

/**
 * Back-off trigram language model stored in CSR-like sorted arrays (natural-log probabilities,
 * 8-bit quantised). The smoothing (interpolated absolute discounting or stupid back-off) is
 * applied at build time, so queries are pure lookups:
 *
 *     P(w | u v) = P3(w | u v)                    if (u v w) is stored
 *                = α(u v) · P(w | v)               otherwise
 *     P(w | v)   = P2(w | v)                      if (v w) is stored
 *                = α(v) · P1(w)                   otherwise
 *
 * Word ids are the dictionary ids; [bos] (= wordCount) is the sentence-start token `<s>`.
 * Bigram rows (`biStart[v] until biStart[v + 1]`) and trigram rows are sorted by word id.
 */
internal class NgramModel(
    val wordCount: Int,
    internal val uniCode: ByteArray,
    internal val uniBook: Codebook,
    /** α(v) for v in 0..wordCount (including `<s>`). */
    internal val uniBackoff: ByteArray,
    internal val uniBackoffBook: Codebook,
    internal val biStart: IntArray,
    internal val biWord: IntArray,
    internal val biProb: ByteArray,
    internal val biBook: Codebook,
    /** Sorted bigram indices that have trigram continuations. */
    internal val triCtx: IntArray,
    internal val triBackoff: ByteArray,
    internal val triBackoffBook: Codebook,
    internal val triStart: IntArray,
    internal val triWord: IntArray,
    internal val triProb: ByteArray,
    internal val triBook: Codebook,
) {
    val bos: Int get() = wordCount
    val bigramCount: Int get() = biWord.size
    val trigramCount: Int get() = triWord.size

    /** ln P1(w). */
    fun unigramLogProb(w: Int): Float = uniBook.decode(uniCode[w])

    /** Index of bigram (v, w) in the bigram arrays, or -1. */
    fun bigramIndex(v: Int, w: Int): Int {
        if (v < 0 || v > wordCount) return -1
        val i = biWord.binarySearch(w, biStart[v], biStart[v + 1])
        return if (i >= 0) i else -1
    }

    /**
     * Points [ctx] at the context "u v" (oldest first). Pass -1 for unknown / absent tokens:
     * an unknown `v` means no usable context (unigram), an unknown `u` a bigram context.
     */
    fun setContext(ctx: LmContext, u: Int, v: Int) {
        ctx.u = u
        ctx.v = v
        ctx.hasBigram = false
        ctx.hasTrigram = false
        if (v < 0 || v > wordCount) return
        ctx.hasBigram = true
        ctx.biLo = biStart[v]
        ctx.biHi = biStart[v + 1]
        ctx.vBackoff = uniBackoffBook.decode(uniBackoff[v])
        if (u < 0) return
        val bi = bigramIndex(u, v)
        if (bi < 0) return
        val c = triCtx.binarySearch(bi)
        if (c < 0) return
        ctx.hasTrigram = true
        ctx.triLo = triStart[c]
        ctx.triHi = triStart[c + 1]
        ctx.uvBackoff = triBackoffBook.decode(triBackoff[c])
    }

    /** ln P(w | ctx). */
    fun logProb(ctx: LmContext, w: Int): Float {
        var acc = 0f
        if (ctx.hasTrigram) {
            val i = triWord.binarySearch(w, ctx.triLo, ctx.triHi)
            if (i >= 0) return triBook.decode(triProb[i])
            acc = ctx.uvBackoff
        }
        if (ctx.hasBigram) {
            val i = biWord.binarySearch(w, ctx.biLo, ctx.biHi)
            if (i >= 0) return acc + biBook.decode(biProb[i])
            acc += ctx.vBackoff
        }
        return acc + uniBook.decode(uniCode[w])
    }

    /**
     * Calls [sink] for every word stored in the context's trigram row, then its bigram row, with
     * ids in `[from, to)` (a prefix range of the trie). Each call receives the word id and its
     * exact ln P(w | ctx). Words of both rows are reported twice (the caller keeps the max).
     * At most [maxPerRow] entries are visited per row.
     */
    internal inline fun forEachStoredSuccessor(
        ctx: LmContext,
        from: Int,
        to: Int,
        maxPerRow: Int,
        sink: (word: Int, logProb: Float) -> Unit,
    ) {
        if (ctx.hasTrigram) {
            var i = lowerBound(triWord, ctx.triLo, ctx.triHi, from)
            val hi = lowerBound(triWord, i, ctx.triHi, to)
            val end = if (hi - i > maxPerRow) i + maxPerRow else hi
            while (i < end) {
                sink(triWord[i], triBook.decode(triProb[i]))
                i++
            }
        }
        if (ctx.hasBigram) {
            var i = lowerBound(biWord, ctx.biLo, ctx.biHi, from)
            val hi = lowerBound(biWord, i, ctx.biHi, to)
            val end = if (hi - i > maxPerRow) i + maxPerRow else hi
            while (i < end) {
                val w = biWord[i]
                sink(w, logProb(ctx, w))
                i++
            }
        }
    }

    companion object {
        /** First index in `a[from, to)` whose value is >= [key]. */
        fun lowerBound(a: IntArray, from: Int, to: Int, key: Int): Int {
            var lo = from
            var hi = to
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (a[mid] < key) lo = mid + 1 else hi = mid
            }
            return lo
        }
    }
}

/** Resolved LM context (mutable and reusable: no allocation per query). */
internal class LmContext {
    var u = -1
    var v = -1
    internal var hasBigram = false
    internal var hasTrigram = false
    internal var biLo = 0
    internal var biHi = 0
    internal var vBackoff = 0f
    internal var triLo = 0
    internal var triHi = 0
    internal var uvBackoff = 0f

    fun copyFrom(o: LmContext) {
        u = o.u; v = o.v; hasBigram = o.hasBigram; hasTrigram = o.hasTrigram
        biLo = o.biLo; biHi = o.biHi; vBackoff = o.vBackoff
        triLo = o.triLo; triHi = o.triHi; uvBackoff = o.uvBackoff
    }
}
