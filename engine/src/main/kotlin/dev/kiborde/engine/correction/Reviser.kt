package dev.kiborde.engine.correction

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.text.CharFolding

/**
 * Second look at a committed word once the next word is known ("je vais mange une" ->
 * "manger"): the word is compared with a few look-alikes that users (or the autocorrection)
 * confuse, scored with the left context AND the following word(s), which the first decision
 * could not see.
 *
 * Candidates, each with an edit penalty (ln units):
 *  - the same letters with other accents ("a" / "à", "ou" / "où", "du" / "dû");
 *  - French homophone pairs ("et" / "est", "son" / "sont", "ces" / "ses"...);
 *  - French verb endings on the same stem, in the directions people get wrong: to the
 *    infinitive ("mange", "mangé", "mangez" -> "manger") and to the past participle ("mange",
 *    "manger" -> "mangé").
 * Homophones and endings need a real word on the left (not a sentence / clause start): measured
 * on the benchmark, they mostly broke correct words without one.
 * A replacement is proposed only when it beats the word by [RevisionParams.margin].
 */
internal class Reviser(private var params: RevisionParams = RevisionParams()) {

    fun updateParams(p: RevisionParams) { params = p }

    class Result(val text: String, val margin: Float)

    private val left = LmContext()
    private val right = LmContext()
    private val right2 = LmContext()

    /**
     * [u], [v]: ids of the two tokens before the word (-1 if absent), [n1], [n2]: ids of the
     * following tokens ([n2] -1 if absent). Returns the replacement (lower case) or null.
     */
    fun revise(dict: Dictionary, word: String, u: Int, v: Int, n1: Int, n2: Int, blocked: (String) -> Boolean): Result? {
        if (n1 < 0) return null
        val lower = CharFolding.lower(word)
        val lm = dict.lm
        val vocab = dict.vocab
        val own = vocab.resolveToken(word, lm.uniCode)
        if (own < 0) return null
        lm.setContext(left, u, v)
        val ownScore = score(dict, own, v, n1, n2)

        var best: String? = null
        var bestGain = params.margin
        fun consider(candidate: String, penalty: Float) {
            if (candidate == lower) return
            val id = vocab.resolveToken(candidate, lm.uniCode)
            if (id < 0 || blocked(candidate)) return
            val gain = score(dict, id, v, n1, n2) - penalty - ownScore
            if (gain > bestGain) { bestGain = gain; best = candidate }
        }
        for (c in accentVariants(dict, lower)) consider(c, params.accentPenalty)
        val leftWord = v >= 0 && v != lm.bos
        if (dict.language == "fr" && leftWord) {
            HOMOPHONES[lower]?.forEach { consider(it, params.homophonePenalty) }
            for (c in endingVariants(lower)) consider(c, params.endingPenalty)
        }
        return best?.let { Result(it, bestGain) }
    }

    private fun score(dict: Dictionary, id: Int, v: Int, n1: Int, n2: Int): Float {
        val lm = dict.lm
        var s = lm.logProb(left, id)
        lm.setContext(right, v, id)
        s += lm.logProb(right, n1)
        if (n2 >= 0) {
            lm.setContext(right2, id, n1)
            s += params.secondWordWeight * lm.logProb(right2, n2)
        }
        return s
    }

    /** Dictionary words with the same letters as [lower] up to accents (other than itself). */
    private fun accentVariants(dict: Dictionary, lower: String): List<String> {
        if (lower.length > MAX_ACCENT_LENGTH) return emptyList()
        val out = ArrayList<String>(2)
        val trie = dict.trie
        val sb = StringBuilder(lower.length)
        fun walk(node: Int, i: Int) {
            if (out.size >= MAX_VARIANTS) return
            if (i == lower.length) {
                if (trie.ownWordCount(node) > 0) out += sb.toString()
                return
            }
            val c = lower[i]
            for (alt in ACCENTS[CharFolding.fold(c)] ?: charArrayOf(c)) {
                val child = trie.child(node, alt)
                if (child < 0) continue
                sb.append(alt)
                walk(child, i + 1)
                sb.setLength(sb.length - 1)
            }
        }
        walk(0, 0)
        out.remove(lower)
        return out
    }

    /** Infinitive / past-participle forms of the same stem ([ENDING_TARGETS]). */
    private fun endingVariants(lower: String): List<String> {
        for ((ending, targets) in ENDING_TARGETS) {
            if (lower.endsWith(ending) && lower.length - ending.length >= MIN_STEM) {
                val stem = lower.substring(0, lower.length - ending.length)
                return targets.map { stem + it }
            }
        }
        return emptyList()
    }

    companion object {
        private const val MAX_ACCENT_LENGTH = 20
        private const val MAX_VARIANTS = 8
        private const val MIN_STEM = 3

        /** Ending -> endings it is revised to (longest endings first). */
        private val ENDING_TARGETS: List<Pair<String, List<String>>> = listOf(
            "ées" to listOf("er"), "és" to listOf("er"), "ée" to listOf("er"),
            "er" to listOf("é"), "ez" to listOf("er"), "é" to listOf("er"), "e" to listOf("er", "é"),
        )

        private val ACCENTS: Map<Char, CharArray> = mapOf(
            'a' to "aàâä", 'c' to "cç", 'e' to "eéèêë", 'i' to "iîï", 'o' to "oôö", 'u' to "uùûü", 'y' to "yÿ",
        ).mapValues { it.value.toCharArray() }

        /** French words commonly confused with each other (symmetric). */
        private val HOMOPHONES: Map<String, List<String>> = run {
            val groups = listOf(
                listOf("et", "est"), listOf("son", "sont"), listOf("on", "ont"), listOf("ce", "se"),
                listOf("ces", "ses"), listOf("mais", "mes"), listOf("peu", "peut", "peux"),
                listOf("sa", "ça"), listOf("leur", "leurs"), listOf("cet", "cette"),
                listOf("tout", "tous", "toute", "toutes"), listOf("quel", "quelle", "quels", "quelles"),
                listOf("davantage", "d'avantage"), listOf("près", "prêt"),
                listOf("voir", "voire"), listOf("quand", "quant"), listOf("sans", "s'en"), listOf("si", "s'y"),
                listOf("ni", "n'y"), listOf("dans", "d'en"),
            )
            val m = HashMap<String, MutableSet<String>>()
            for (g in groups) for (a in g) for (b in g) if (a != b) m.getOrPut(a) { LinkedHashSet() } += b
            m.mapValues { it.value.toList() }
        }
    }
}

/** Tuning of [Reviser] (ln units). */
data class RevisionParams(
    /** A replacement must beat the word by this much. */
    val margin: Float = 3.0f,
    val accentPenalty: Float = 0.5f,
    val homophonePenalty: Float = 1.5f,
    val endingPenalty: Float = 2.0f,
    /** Weight of the second following word when it is known. */
    val secondWordWeight: Float = 1.0f,
)
