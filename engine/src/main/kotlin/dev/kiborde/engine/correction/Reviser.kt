package dev.kiborde.engine.correction

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.neural.NeuralBinding
import dev.kiborde.engine.neural.NeuralContext
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer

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
 *
 * When the dictionary has a grammar classifier (`Dictionary.attachGrammarModel`), the candidates
 * known to the network are scored by it instead (left context through the neural language
 * model, next word(s) through the classifier head), with [RevisionParams.neuralMargin], over wider
 * sets: the [ENDING_FAMILIES] (participle agreements, number and silent gender "chose" /
 * "choses", "parti" / "parties", person and tense "mange" / "mangent", "allais" / "allait") and
 * [NEURAL_HOMOPHONE_GROUPS]. The classifier also takes the look at the last word of a sentence or
 * clause, with a segment start as the next token ([RevisionParams.neuralEndMargin]). The n-gram
 * scoring remains for words outside the network vocabulary.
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
    fun revise(
        dict: Dictionary,
        word: String,
        u: Int,
        v: Int,
        n1: Int,
        n2: Int,
        blocked: (String) -> Boolean,
        previousTokens: List<String> = emptyList(),
        nextWords: List<String> = emptyList(),
    ): Result? {
        val lower = CharFolding.lower(word)
        // Last word of a sentence or clause ("elles sont parties."): the classifier alone decides,
        // and only after another word of the segment (a lone word has too little context).
        if (nextWords.firstOrNull()?.let(Tokenizer::isBoundary) == true) {
            val previous = previousTokens.lastOrNull()
            if (previous == null || Tokenizer.isBoundary(previous) || word[0].isUpperCase()) return null
            return reviseNeural(dict, lower, previousTokens, nextWords, blocked)?.result
        }
        if (n1 < 0) return null
        val lm = dict.lm
        val vocab = dict.vocab
        val own = vocab.resolveToken(word, lm.uniCode)
        if (own < 0) return null
        val leftWord = v >= 0 && v != lm.bos
        // A capitalised word after another word is most likely a name ("Marie", not "marié").
        val name = leftWord && word[0].isUpperCase()
        if (!name) reviseNeural(dict, lower, previousTokens, nextWords, blocked)?.let { return it.result }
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
        if (dict.language == "fr" && leftWord) {
            HOMOPHONES[lower]?.forEach { consider(it, params.homophonePenalty) }
            for (c in endingVariants(lower)) consider(c, params.endingPenalty)
        }
        return best?.let { Result(it, bestGain) }
    }

    private class NeuralOutcome(val result: Result?)

    private var neuralContext: NeuralContext? = null
    private var neuralBinding: NeuralBinding? = null
    private val netCandidates = IntArray(MAX_CANDIDATES)
    private val candidateText = arrayOfNulls<String>(MAX_CANDIDATES)
    private val candidatePenalty = FloatArray(MAX_CANDIDATES)
    private val netScores = FloatArray(MAX_CANDIDATES)

    /**
     * The grammar classifier's verdict, or null when it does not apply (no classifier, or the
     * word or the next one outside the network vocabulary): the n-gram scoring then decides.
     */
    private fun reviseNeural(
        dict: Dictionary,
        lower: String,
        previousTokens: List<String>,
        nextWords: List<String>,
        blocked: (String) -> Boolean,
    ): NeuralOutcome? {
        val grammar = dict.grammar ?: return null
        val binding = dict.neural ?: return null
        val net = binding.lm
        val own = net.idOf(lower)
        if (own < NeuralBinding.FIRST_WORD) return null
        // The next token may be a segment start (the word ends its sentence or clause).
        val n1 = nextWords.getOrNull(0)?.let(binding::tokenId) ?: return null
        if (n1 == NeuralBinding.UNK) return null
        val n2 = if (n1 < NeuralBinding.FIRST_WORD) -1
        else nextWords.getOrNull(1)?.let(binding::tokenId)?.takeIf { it >= NeuralBinding.FIRST_WORD } ?: -1

        var count = 0
        fun add(text: String, penalty: Float) {
            if (count >= MAX_CANDIDATES || text == lower) return
            val id = net.idOf(text)
            if (id < NeuralBinding.FIRST_WORD || blocked(text) || dict.vocab.resolveToken(text, dict.lm.uniCode) < 0) return
            for (k in 0 until count) if (netCandidates[k] == id) return
            netCandidates[count] = id; candidateText[count] = text; candidatePenalty[count] = penalty
            count++
        }
        // Slot 0: the word itself.
        netCandidates[0] = own; candidateText[0] = lower; candidatePenalty[0] = 0f
        count = 1
        // Same confusion sets as tools/lm/grammar.py (trained on them, sentence starts included).
        for (c in accentVariants(dict, lower)) add(c, params.neuralAccentPenalty)
        if (dict.language == "fr") {
            HOMOPHONES[lower]?.forEach { add(it, params.neuralHomophonePenalty) }
            NEURAL_ONLY_HOMOPHONES[lower]?.forEach { add(it, params.neuralAgreementPenalty) }
            endingFamily(lower) { form, family ->
                add(form, if (family == 0) params.neuralEndingPenalty else params.neuralAgreementPenalty)
            }
        }
        if (count == 1) return NeuralOutcome(null)

        if (neuralBinding !== binding) {
            neuralContext = NeuralContext(binding, predictions = false)
            neuralBinding = binding
        }
        val ctx = neuralContext!!
        ctx.set(previousTokens)
        grammar.score(net, ctx.features, n1, n2, netCandidates, count, netScores)
        var best = -1
        val end = n1 < NeuralBinding.FIRST_WORD
        var bestGain = if (end) params.neuralEndMargin else params.neuralMargin
        for (k in 1 until count) {
            val gain = netScores[k] - candidatePenalty[k] - netScores[0]
            if (gain > bestGain) { bestGain = gain; best = k }
        }
        return NeuralOutcome(if (best < 0) null else Result(candidateText[best]!!, bestGain))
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

    /**
     * The same stem with the other endings of each of [ENDING_FAMILIES] ("mangé" -> "manger",
     * "mangée"..., "chose" -> "choses"), in order: in each family, the longest ending of [lower]
     * that leaves a stem of [MIN_STEM] letters.
     */
    internal fun endingFamily(lower: String, out: (form: String, family: Int) -> Unit) {
        if (lower in NO_ENDING_FORMS) return
        for ((f, family) in ENDING_FAMILIES.withIndex()) {
            val ending = LONGEST_FIRST[f].firstOrNull { lower.endsWith(it) && lower.length - it.length >= MIN_STEM } ?: continue
            val stem = lower.substring(0, lower.length - ending.length)
            for (e in family) {
                if (e == ending) continue
                // A feminine "e" only where it is silent ("parti" / "partie", not "client" / "cliente").
                if (f == AGREEMENT_FAMILY && e.startsWith('e') != ending.startsWith('e') && stem.last() !in GENDER_STEM_ENDS) continue
                val form = stem + e
                if (form !in NO_ENDING_FORMS) out(form, f)
            }
        }
    }

    companion object {
        /**
         * Ending families of the classifier (`ENDING_FAMILIES` of tools/lm/grammar.py): a word is
         * confused with the same stem + each other ending of a family ([endingFamily]). Only forms
         * that sound alike, which are the ones people confuse ("petit" / "petits", not "petite").
         */
        internal val ENDING_FAMILIES: List<List<String>> = listOf(
            listOf("ées", "és", "ée", "er", "ez", "é", "e"), // infinitive / past participle and its agreements
            listOf("es", "s", "e", ""), // number, and gender after GENDER_STEM_ENDS: chose(s), parti(e)(s)
            listOf("ent", "es", "e"), // present: il mange, tu manges, ils mangent
            listOf("aient", "ais", "ait", "ai"), // imperfect / conditional / future: allais, allait, irai(s)
            listOf("s", "t"), // sais / sait, fais / fait, crois / croit
            listOf("eaux", "eau"), // bureau(x)
            listOf("eux", "eu"), // cheveu(x)
            listOf("elles", "els", "elle", "el"), // naturel / naturelle(s)
        )

        /** In this family a feminine "e" is added or dropped only after these letters (silent "e"). */
        internal const val AGREEMENT_FAMILY = 1
        internal const val GENDER_STEM_ENDS = "aàâäeéèêëiîïoôöuùûüyÿlr"
        /** Words whose ending is not an inflection ("comment" is not "comme" + "-ent"): no forms, never a form. */
        internal val NO_ENDING_FORMS: List<String> = listOf("comment", "régiment", "survient")
        private val LONGEST_FIRST = ENDING_FAMILIES.map { f -> f.sortedByDescending { it.length } }
        internal const val MAX_ACCENT_LENGTH = 20
        internal const val MAX_VARIANTS = 8
        internal const val MIN_STEM = 3
        /** Largest confusion set, the word included (`K` of tools/lm/grammar.py). */
        internal const val MAX_CANDIDATES = 12

        /** Ending -> endings it is revised to (longest endings first). */
        private val ENDING_TARGETS: List<Pair<String, List<String>>> = listOf(
            "ées" to listOf("er"), "és" to listOf("er"), "ée" to listOf("er"),
            "er" to listOf("é"), "ez" to listOf("er"), "é" to listOf("er"), "e" to listOf("er", "é"),
        )

        internal val ACCENTS: Map<Char, CharArray> = mapOf(
            'a' to "aàâä", 'c' to "cç", 'e' to "eéèêë", 'i' to "iîï", 'o' to "oôö", 'u' to "uùûü", 'y' to "yÿ",
        ).mapValues { it.value.toCharArray() }

        /** French words commonly confused with each other (symmetric), with or without classifier. */
        internal val HOMOPHONE_GROUPS: List<List<String>> = listOf(
            listOf("et", "est"), listOf("son", "sont"), listOf("on", "ont"), listOf("ce", "se"),
            listOf("ces", "ses"), listOf("mais", "mes"), listOf("peu", "peut", "peux"),
            listOf("sa", "ça"), listOf("leur", "leurs"), listOf("cet", "cette"),
            listOf("tout", "tous", "toute", "toutes"), listOf("quel", "quelle", "quels", "quelles"),
            listOf("davantage", "d'avantage"), listOf("près", "prêt"),
            listOf("voir", "voire"), listOf("quand", "quant"), listOf("sans", "s'en"), listOf("si", "s'y"),
            listOf("ni", "n'y"), listOf("dans", "d'en"),
        )

        /**
         * Groups the classifier alone looks at (`NEURAL_HOMOPHONE_GROUPS` of tools/lm/grammar.py):
         * person of irregular verbs, agreement of irregular adjectives, a few homophones.
         */
        internal val NEURAL_HOMOPHONE_GROUPS: List<List<String>> = listOf(
            listOf("dis", "dit"), listOf("veux", "veut"), listOf("met", "mets"), listOf("vaux", "vaut"),
            listOf("beau", "bel", "belle", "beaux", "belles"), listOf("nouveau", "nouvel", "nouvelle", "nouveaux", "nouvelles"),
            listOf("vieux", "vieil", "vieille", "vieilles"), listOf("fou", "fous", "folle", "folles"),
            listOf("foi", "fois", "foie"),
        )

        private fun lookAlikes(groups: List<List<String>>): Map<String, List<String>> {
            val m = HashMap<String, MutableSet<String>>()
            for (g in groups) for (a in g) for (b in g) if (a != b) m.getOrPut(a) { LinkedHashSet() } += b
            return m.mapValues { it.value.toList() }
        }

        private val HOMOPHONES: Map<String, List<String>> = lookAlikes(HOMOPHONE_GROUPS)
        private val NEURAL_ONLY_HOMOPHONES: Map<String, List<String>> = lookAlikes(NEURAL_HOMOPHONE_GROUPS)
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
    /** Margin and penalties when the grammar classifier scores the candidates. */
    val neuralMargin: Float = 3.0f,
    val neuralAccentPenalty: Float = 0f,
    val neuralHomophonePenalty: Float = 0f,
    val neuralEndingPenalty: Float = 0f,
    /** Penalty of the agreement / conjugation forms (ending families after the first, irregular groups). */
    val neuralAgreementPenalty: Float = 1.0f,
    /** Margin of the classifier for the last word of a sentence or clause (no next word). */
    val neuralEndMargin: Float = 4.0f,
)
