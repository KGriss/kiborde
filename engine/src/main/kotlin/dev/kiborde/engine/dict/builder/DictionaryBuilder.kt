package dev.kiborde.engine.dict.builder

import dev.kiborde.engine.dict.CharTrie
import dev.kiborde.engine.dict.Codebook
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.dict.DictionaryFormat
import dev.kiborde.engine.dict.DictionaryInfo
import dev.kiborde.engine.dict.Vocabulary
import dev.kiborde.engine.dict.WordFlags
import dev.kiborde.engine.lm.NgramModel
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.util.BitSet
import kotlin.math.ln
import kotlin.math.max

/** N-gram smoothing applied at build time. */
enum class Smoothing {
    /**
     * Interpolated absolute discounting with modified (count-dependent) discounts, stored in
     * back-off form and renormalised exactly after pruning.
     */
    ABSOLUTE_DISCOUNTING,

    /** Stupid back-off (relative frequencies, constant back-off 0.4): not normalised. */
    STUPID_BACKOFF,
}

/** Knobs of [DictionaryBuilder]. */
data class BuildOptions(
    val language: String,
    /** Vocabulary size cap (most frequent words kept). */
    val maxWords: Int = 250_000,
    /** Minimum count of a word flagged L / P / S. */
    val minWordCount: Long = 2,
    /** Minimum count of a word without any flag (not validated by a lexicon: may be a typo). */
    val minUnflaggedWordCount: Long = 20,
    val minBigramCount: Int = 2,
    val minTrigramCount: Int = 2,
    /** Size caps, enforced by weighted-difference pruning (count × log-ratio to the back-off estimate). */
    val maxBigrams: Int = 2_000_000,
    val maxTrigrams: Int = 1_500_000,
    val smoothing: Smoothing = Smoothing.ABSOLUTE_DISCOUNTING,
    /** Discounts for counts 1, 2 and 3+ (null: estimated from count-of-counts). */
    val discounts: DoubleArray? = null,
    /** Free-form metadata stored in the header. */
    val description: String = "",
    val buildTimeMillis: Long = System.currentTimeMillis(),
)

/**
 * Builds a [Dictionary] from raw n-gram counts: vocabulary selection, trie, smoothed back-off
 * trigram model, pruning to the size caps and 8-bit quantisation.
 */
class DictionaryBuilder(private val options: BuildOptions, private val log: (String) -> Unit = {}) {

    private class Vocab(val texts: List<String>, val counts: LongArray, val flags: IntArray) {
        val size get() = texts.size
        val ids = HashMap<String, Int>(texts.size * 2).also { m -> texts.forEachIndexed { i, t -> m[t] = i } }
    }

    fun build(source: NgramCountSource): Dictionary {
        val vocab = selectVocabulary(source.unigrams())
        val v = vocab.size
        require(v + 1 < (1 shl BITS)) { "vocabulary too large for trigram key packing" }
        log("vocabulary: $v words")

        val total = vocab.counts.sum().toDouble()
        val p1 = DoubleArray(v) { vocab.counts[it] / total }

        // ---- Raw counts ------------------------------------------------------------------
        val rowTotal = LongArray(v + 1)
        val bigrams = LongIntList()
        val biCoc = LongArray(6)
        source.forEachBigram { a, b, c ->
            val w1 = if (a == Tokenizer.SENTENCE_START) v else vocab.ids[a] ?: return@forEachBigram
            rowTotal[w1] += c.toLong()
            val w2 = vocab.ids[b] ?: return@forEachBigram
            bigrams.add(key2(w1, w2), c)
            biCoc[minOf(c, 5)]++
        }
        bigrams.sortAndMerge()
        val trigrams = LongIntList()
        val triCoc = LongArray(6)
        source.forEachTrigram { a, b, c, n ->
            val w1 = if (a == Tokenizer.SENTENCE_START) v else vocab.ids[a] ?: return@forEachTrigram
            val w2 = vocab.ids[b] ?: return@forEachTrigram
            val w3 = vocab.ids[c] ?: return@forEachTrigram
            triCoc[minOf(n, 5)]++
            if (n >= options.minTrigramCount) trigrams.add(key3(w1, w2, w3), n)
        }
        trigrams.sortAndMerge()
        log("raw in-vocabulary bigrams: ${bigrams.size}, trigrams (count >= ${options.minTrigramCount}): ${trigrams.size}")

        // Every trigram context must exist as a bigram entry (it keys the trigram rows).
        addMissingContexts(bigrams, trigrams)

        val d2 = options.discounts ?: estimateDiscounts(biCoc)
        val d3 = options.discounts ?: estimateDiscounts(triCoc)
        log("discounts bigram=${d2.joinToString { "%.3f".format(it) }} trigram=${d3.joinToString { "%.3f".format(it) }}")

        val stupid = options.smoothing == Smoothing.STUPID_BACKOFF

        // ---- Bigram candidates -------------------------------------------------------------
        val required2 = contextsOf(trigrams, BitSet(), null, bigrams)
        val inS2 = BitSet(bigrams.size)
        for (i in 0 until bigrams.size) if (bigrams.values[i] >= options.minBigramCount || required2[i]) inS2.set(i)
        val den2 = DoubleArray(v + 1) { w -> if (w < v) max(vocab.counts[w], rowTotal[w]).toDouble() else rowTotal[w].toDouble() }
        val p2pre = DoubleArray(bigrams.size)
        val gamma2 = DoubleArray(v + 1) { 1.0 }
        forEachRow(bigrams, inS2, ::rowOf2) { w1, from, to ->
            var rowSum = 0L
            for (i in from until to) if (inS2[i]) rowSum += bigrams.values[i]
            den2[w1] = max(den2[w1], rowSum.toDouble())
            var mass = 0.0
            for (i in from until to) {
                if (!inS2[i]) continue
                val c = bigrams.values[i]
                val pStar = if (stupid) c / den2[w1] else (c - discount(d2, c)) / den2[w1]
                p2pre[i] = pStar
                mass += pStar
            }
            if (!stupid) {
                gamma2[w1] = (1.0 - mass).coerceAtLeast(1e-6)
                for (i in from until to) if (inS2[i]) p2pre[i] += gamma2[w1] * p1[w2Of2(bigrams.keys[i])]
            }
        }
        fun p2Pre(w2: Int, w3: Int): Double {
            val i = bigrams.indexOf(key2(w2, w3))
            if (i >= 0 && inS2[i]) return p2pre[i]
            return if (stupid) STUPID_ALPHA * p1[w3] else gamma2[w2] * p1[w3]
        }

        // ---- Trigram selection ---------------------------------------------------------------
        val allTri = BitSet(trigrams.size).also { it.set(0, trigrams.size) }
        val p3star = DoubleArray(trigrams.size)
        val gamma3 = DoubleArray(trigrams.size) // per entry (value of its context)
        val score3 = FloatArray(trigrams.size)
        forEachRow(trigrams, allTri, ::ctxOf3) { _, from, to ->
            val k = trigrams.keys[from]
            val w1 = w1Of3(k)
            val w2 = w2Of3(k)
            var rowSum = 0L
            for (i in from until to) rowSum += trigrams.values[i]
            val bi = bigrams.indexOf(key2(w1, w2))
            val den = max(rowSum, bigrams.values[bi].toLong()).toDouble()
            var mass = 0.0
            for (i in from until to) {
                val c = trigrams.values[i]
                p3star[i] = if (stupid) c / den else (c - discount(d3, c)) / den
                mass += p3star[i]
            }
            val g = if (stupid) STUPID_ALPHA else (1.0 - mass).coerceAtLeast(1e-6)
            for (i in from until to) {
                gamma3[i] = g
                val lower = p2Pre(w2, w3Of3(trigrams.keys[i]))
                val p = if (stupid) p3star[i] else p3star[i] + g * lower
                score3[i] = if (stupid) trigrams.values[i].toFloat() else (trigrams.values[i] * (ln(p) - ln(g * lower))).toFloat()
            }
        }
        val kept3 = selectTop(score3, allTri, options.maxTrigrams)

        // ---- Bigram selection -----------------------------------------------------------------
        val requiredFinal = contextsOf(trigrams, BitSet(), kept3, bigrams)
        val score2 = FloatArray(bigrams.size)
        for (i in 0 until bigrams.size) {
            if (!inS2[i]) continue
            val w1 = w1Of2(bigrams.keys[i])
            val lower = (if (stupid) STUPID_ALPHA else gamma2[w1]) * p1[w2Of2(bigrams.keys[i])]
            score2[i] = if (stupid) bigrams.values[i].toFloat() else (bigrams.values[i] * (ln(p2pre[i]) - ln(lower))).toFloat()
        }
        val candidates2 = (inS2.clone() as BitSet).also { it.andNot(requiredFinal) }
        val kept2 = selectTop(score2, candidates2, max(0, options.maxBigrams - requiredFinal.cardinality()))
        kept2.or(requiredFinal)

        // ---- Final bigram model (renormalised back-off) ------------------------------------------
        val nb = kept2.cardinality()
        val biStart = IntArray(v + 2)
        val biWord = IntArray(nb)
        val biProb = DoubleArray(nb)
        val alpha2 = DoubleArray(v + 1) { if (stupid) STUPID_ALPHA else 1.0 }
        run {
            var out = 0
            var i = kept2.nextSetBit(0)
            while (i >= 0) {
                val w1 = w1Of2(bigrams.keys[i])
                biWord[out] = w2Of2(bigrams.keys[i])
                biProb[out] = p2pre[i]
                biStart[w1 + 1]++
                out++
                i = kept2.nextSetBit(i + 1)
            }
            for (w in 1..v + 1) biStart[w] += biStart[w - 1]
            if (!stupid) {
                for (w1 in 0..v) {
                    var sumP = 0.0
                    var sumLower = 0.0
                    for (j in biStart[w1] until biStart[w1 + 1]) { sumP += biProb[j]; sumLower += p1[biWord[j]] }
                    if (biStart[w1 + 1] > biStart[w1]) alpha2[w1] = (1.0 - sumP).coerceAtLeast(1e-6) / (1.0 - sumLower).coerceAtLeast(1e-6)
                }
            }
        }
        fun p2Final(w2: Int, w3: Int): Double {
            val j = biWord.binarySearch(w3, biStart[w2], biStart[w2 + 1])
            return if (j >= 0) biProb[j] else alpha2[w2] * p1[w3]
        }

        // ---- Final trigram model -----------------------------------------------------------------
        val nt = kept3.cardinality()
        val ctxList = ArrayList<Int>()
        val triStartList = ArrayList<Int>()
        val alpha3List = ArrayList<Double>()
        val triWord = IntArray(nt)
        val triProb = DoubleArray(nt)
        run {
            var out = 0
            forEachRow(trigrams, kept3, ::ctxOf3) { _, from, to ->
                val k = trigrams.keys[from]
                val w1 = w1Of3(k)
                val w2 = w2Of3(k)
                val biIndex = biWord.binarySearch(w2, biStart[w1], biStart[w1 + 1])
                check(biIndex >= 0) { "trigram context missing from bigrams" }
                ctxList += biIndex
                triStartList += out
                var sumP = 0.0
                var sumLower = 0.0
                for (i in from until to) {
                    if (!kept3[i]) continue
                    val w3 = w3Of3(trigrams.keys[i])
                    val lower = p2Final(w2, w3)
                    val p = if (stupid) p3star[i] else p3star[i] + gamma3[i] * lower
                    triWord[out] = w3
                    triProb[out] = p
                    sumP += p
                    sumLower += lower
                    out++
                }
                alpha3List += if (stupid) STUPID_ALPHA else (1.0 - sumP).coerceAtLeast(1e-6) / (1.0 - sumLower).coerceAtLeast(1e-6)
            }
            triStartList += out
        }
        log("model: ${nb} bigrams, ${ctxList.size} trigram contexts, $nt trigrams (${options.smoothing})")

        // ---- Quantisation & assembly -------------------------------------------------------------
        val uniLog = FloatArray(v) { ln(p1[it]).toFloat() }
        val uniBook = Codebook.build(uniLog)
        val uniCode = ByteArray(v) { uniBook.encode(uniLog[it]) }
        val alpha2Log = FloatArray(v + 1) { ln(alpha2[it]).toFloat() }
        val alpha2Book = Codebook.build(alpha2Log)
        val biLog = FloatArray(nb) { ln(biProb[it]).toFloat() }
        val biBook = Codebook.build(biLog)
        val alpha3Log = FloatArray(alpha3List.size) { ln(alpha3List[it]).toFloat() }
        val alpha3Book = Codebook.build(alpha3Log)
        val triLog = FloatArray(nt) { ln(triProb[it]).toFloat() }
        val triBook = Codebook.build(triLog)

        val lm = NgramModel(
            wordCount = v,
            uniCode = uniCode, uniBook = uniBook,
            uniBackoff = ByteArray(v + 1) { alpha2Book.encode(alpha2Log[it]) }, uniBackoffBook = alpha2Book,
            biStart = biStart, biWord = biWord, biProb = ByteArray(nb) { biBook.encode(biLog[it]) }, biBook = biBook,
            triCtx = ctxList.toIntArray(), triBackoff = ByteArray(alpha3Log.size) { alpha3Book.encode(alpha3Log[it]) },
            triBackoffBook = alpha3Book, triStart = triStartList.toIntArray(), triWord = triWord,
            triProb = ByteArray(nt) { triBook.encode(triLog[it]) }, triBook = triBook,
        )
        val lowerForms = vocab.texts.map { CharFolding.lower(it) }
        val trie = CharTrie.build(lowerForms, uniCode)
        val exceptions = vocab.texts.indices.filter { vocab.flags[it] and WordFlags.CASE_EXCEPTION != 0 }
        val vocabulary = Vocabulary(
            trie,
            ByteArray(v) { vocab.flags[it].toByte() },
            exceptions.toIntArray(),
            exceptions.map { vocab.texts[it] }.toTypedArray(),
        )
        val description = buildString {
            append(options.description)
            if (isNotEmpty()) append("; ")
            append("smoothing=${options.smoothing}, maxWords=${options.maxWords}, minWordCount=${options.minWordCount}/")
            append("${options.minUnflaggedWordCount}, minBigram=${options.minBigramCount}, minTrigram=${options.minTrigramCount}, ")
            append("maxBigrams=${options.maxBigrams}, maxTrigrams=${options.maxTrigrams}")
        }
        val info = DictionaryInfo(options.language, DictionaryFormat.VERSION, options.buildTimeMillis, description, v, nb, nt)
        return Dictionary(info, trie, vocabulary, lm)
    }

    private fun selectVocabulary(raw: List<RawUnigram>): Vocab {
        val merged = LinkedHashMap<String, Pair<Long, Int>>()
        for (u in raw) {
            val w = Tokenizer.normalizeApostrophes(u.word.trim())
            if (!isValidWord(w)) continue
            val f = WordFlags.parse(u.flags)
            val validated = f and (WordFlags.LEXICON or WordFlags.PROPER or WordFlags.SLANG) != 0
            val isElision = isElision(w)
            if (!isElision && u.count < if (validated) options.minWordCount else options.minUnflaggedWordCount) continue
            val prev = merged[w]
            merged[w] = if (prev == null) u.count to f else (prev.first + u.count) to (prev.second or f)
        }
        val kept = merged.entries.sortedByDescending { it.value.first }.take(options.maxWords)
            .sortedWith(compareBy({ CharFolding.lower(it.key) }, { it.key }))
        val texts = kept.map { it.key }
        val flags = IntArray(kept.size) { i ->
            val text = texts[i]
            val lower = CharFolding.lower(text)
            var f = kept[i].value.second
            if (text != lower) f = f or if (text == CharFolding.capitalizeFirst(lower)) WordFlags.CAP_FIRST else WordFlags.CASE_EXCEPTION
            if (isElision(text)) f = f or WordFlags.ELISION
            f
        }
        return Vocab(texts, LongArray(kept.size) { kept[it].value.first }, flags)
    }

    private fun isValidWord(w: String): Boolean {
        if (w.isEmpty() || w.length > CharTrie.MAX_DEPTH || w == Tokenizer.SENTENCE_START) return false
        if (!w[0].isLetter()) return false
        return w.all { it.isLetter() || it == '\'' || it == '-' }
    }

    private fun isElision(w: String) = w.length >= 2 && w.endsWith('\'') && Tokenizer.isElisionPrefix(w.dropLast(1))

    /** Adds a bigram entry (count = sum of its trigrams) for trigram contexts absent from [bigrams]. */
    private fun addMissingContexts(bigrams: LongIntList, trigrams: LongIntList) {
        // Apart: the search below needs [bigrams] sorted.
        val missing = LongIntList()
        var i = 0
        while (i < trigrams.size) {
            val ctx = ctxOf3(trigrams.keys[i])
            var sum = 0L
            var j = i
            while (j < trigrams.size && ctxOf3(trigrams.keys[j]) == ctx) { sum += trigrams.values[j]; j++ }
            val k2 = key2(w1Of3(trigrams.keys[i]), w2Of3(trigrams.keys[i]))
            if (bigrams.indexOf(k2) < 0) missing.add(k2, sum.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            i = j
        }
        if (missing.size > 0) {
            for (m in 0 until missing.size) bigrams.add(missing.keys[m], missing.values[m])
            bigrams.sortAndMerge()
            log("added ${missing.size} missing trigram contexts as bigrams")
        }
    }

    /** Marks in [out] the bigram indices that are contexts of the trigrams in [subset] (all if null). */
    private fun contextsOf(trigrams: LongIntList, out: BitSet, subset: BitSet?, bigrams: LongIntList): BitSet {
        var lastCtx = -1L
        for (i in 0 until trigrams.size) {
            if (subset != null && !subset[i]) continue
            val ctx = ctxOf3(trigrams.keys[i])
            if (ctx == lastCtx) continue
            lastCtx = ctx
            val bi = bigrams.indexOf(key2(w1Of3(trigrams.keys[i]), w2Of3(trigrams.keys[i])))
            if (bi >= 0) out.set(bi)
        }
        return out
    }

    /** Iterates the runs of entries sharing the same [group] key, restricted to [subset]. */
    private inline fun forEachRow(list: LongIntList, subset: BitSet, group: (Long) -> Long, action: (Int, Int, Int) -> Unit) {
        var i = subset.nextSetBit(0)
        while (i >= 0 && i < list.size) {
            val g = group(list.keys[i])
            var j = i + 1
            while (j < list.size && group(list.keys[j]) == g) j++
            action(g.toInt(), i, j)
            i = subset.nextSetBit(j)
        }
    }

    /** The [max] entries of [subset] with the highest [scores]. */
    private fun selectTop(scores: FloatArray, subset: BitSet, max: Int): BitSet {
        val n = subset.cardinality()
        if (n <= max) return subset.clone() as BitSet
        val values = FloatArray(n)
        var k = 0
        var i = subset.nextSetBit(0)
        while (i >= 0) { values[k++] = scores[i]; i = subset.nextSetBit(i + 1) }
        values.sort()
        val threshold = values[n - max]
        val out = BitSet(scores.size)
        var budget = max
        // Strictly above the threshold first, then ties until the budget is spent.
        i = subset.nextSetBit(0)
        while (i >= 0) { if (scores[i] > threshold) { out.set(i); budget-- }; i = subset.nextSetBit(i + 1) }
        i = subset.nextSetBit(0)
        while (i >= 0 && budget > 0) { if (scores[i] == threshold) { out.set(i); budget-- }; i = subset.nextSetBit(i + 1) }
        return out
    }

    private fun estimateDiscounts(coc: LongArray): DoubleArray {
        val (n1, n2, n3, n4) = listOf(coc[1], coc[2], coc[3], coc[4]).map { it.toDouble() }
        if (n1 <= 0 || n2 <= 0 || n3 <= 0 || n4 <= 0) return DEFAULT_DISCOUNTS.copyOf()
        val y = n1 / (n1 + 2 * n2)
        return doubleArrayOf(
            (1 - 2 * y * n2 / n1).coerceIn(0.05, 0.95),
            (2 - 3 * y * n3 / n2).coerceIn(0.05, 1.95),
            (3 - 4 * y * n4 / n3).coerceIn(0.05, 2.95),
        )
    }

    private fun discount(d: DoubleArray, c: Int): Double = when (c) {
        0 -> 0.0
        1 -> d[0]
        2 -> d[1]
        else -> d[2]
    }

    private companion object {
        const val BITS = 20
        const val MASK = (1L shl BITS) - 1
        const val STUPID_ALPHA = 0.4
        val DEFAULT_DISCOUNTS = doubleArrayOf(0.7, 1.0, 1.3)

        fun key2(w1: Int, w2: Int): Long = (w1.toLong() shl 32) or w2.toLong()
        fun w1Of2(k: Long): Int = (k ushr 32).toInt()
        fun rowOf2(k: Long): Long = k ushr 32
        fun w2Of2(k: Long): Int = (k and 0xFFFFFFFFL).toInt()
        fun key3(w1: Int, w2: Int, w3: Int): Long = (w1.toLong() shl (2 * BITS)) or (w2.toLong() shl BITS) or w3.toLong()
        fun ctxOf3(k: Long): Long = k ushr BITS
        fun w1Of3(k: Long): Int = (k ushr (2 * BITS)).toInt()
        fun w2Of3(k: Long): Int = ((k ushr BITS) and MASK).toInt()
        fun w3Of3(k: Long): Int = (k and MASK).toInt()
    }
}
