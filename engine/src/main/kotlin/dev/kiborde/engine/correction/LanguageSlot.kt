package dev.kiborde.engine.correction

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.neural.NeuralContext
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.user.LearnedHistory
import dev.kiborde.engine.util.LongFloatMap
import java.util.BitSet
import kotlin.math.exp
import kotlin.math.ln

/**
 * One enabled language during a request: its dictionary, the resolved LM context, the
 * user-history counts mapped to this dictionary's word ids, and its blacklist.
 */
internal class LanguageSlot(val dict: Dictionary, val source: Int) {
    val trie get() = dict.trie
    val vocab get() = dict.vocab
    val lm get() = dict.lm
    /** Elided candidates ("jai" -> "j'ai") for languages that use elisions (French). */
    val supportsElisions: Boolean = dict.elisionIds.count { it >= 0 } >= MIN_ELISIONS

    /** ln of the language prior (multilingual typing); 0 for a single language. */
    var logPrior = 0f

    /** Weight λ of the neural model in the mixture (0: n-gram only). */
    var neuralWeight = 0f
    private val neural: NeuralContext? = dict.neural?.let { NeuralContext(it) }
    private var neuralActive = false
    private var logLambda = 0f
    private var logOneMinusLambda = 0f

    /** The neural model's view of the context, when active. */
    val neuralContext: NeuralContext? get() = if (neuralActive) neural else null

    val ctx = LmContext()
    private val elisionCtx = Array(Dictionary.ELISIONS.size) { LmContext() }
    private var elisionCtxReady = 0

    /** Id of the last context token (`<s>` = bos), or -1. */
    var lastToken = -1
        private set

    // ---- User history, by word id --------------------------------------------------------------
    private val historyUni = LongFloatMap()
    private val historyBi = LongFloatMap()
    private val historyPrevTotal = LongFloatMap()
    private var historyTotal = 0f

    /** Words removed by the user (by word id). */
    private var blacklist = BitSet()

    fun setContext(previousTokens: List<String>) {
        val n = previousTokens.size
        lastToken = dict.tokenId(previousTokens.getOrNull(n - 1))
        val before = if (lastToken >= 0) dict.tokenId(previousTokens.getOrNull(n - 2)) else -1
        lm.setContext(ctx, before, lastToken)
        elisionCtxReady = 0
        neuralActive = neural != null && neuralWeight > 0f
        if (neuralActive) {
            neural!!.set(previousTokens)
            val l = neuralWeight.coerceIn(1e-4f, 1f - 1e-4f)
            logLambda = ln(l)
            logOneMinusLambda = ln(1f - l)
        }
    }

    /**
     * ln P(word | context) of the n-gram/neural mixture, from the n-gram value [ngram] (returned
     * as is when the neural model is inactive). Only for a word directly after the context.
     */
    fun mixed(word: Int, ngram: Float): Float {
        if (!neuralActive) return ngram
        val a = logLambda + neural!!.logProb(word)
        val b = logOneMinusLambda + ngram
        return if (a > b) a + ln(1f + exp(b - a)) else b + ln(1f + exp(a - b))
    }

    /** Context "last token, elision e" for the word following an elision candidate. */
    fun elisionContext(e: Int): LmContext {
        val c = elisionCtx[e]
        if (elisionCtxReady and (1 shl e) == 0) {
            lm.setContext(c, lastToken, dict.elisionIds[e])
            elisionCtxReady = elisionCtxReady or (1 shl e)
        }
        return c
    }

    /**
     * ln P(word | context), for a word optionally preceded by elision [e] (P(e | ctx) ×
     * P(word | last, e)), boosted by the user history.
     */
    fun logProb(word: Int, e: Int, historyWeight: Float): Float {
        val base: Float
        val prev: Int
        if (e < 0) {
            base = mixed(word, lm.logProb(ctx, word))
            prev = lastToken
        } else {
            val eid = dict.elisionIds[e]
            base = mixed(eid, lm.logProb(ctx, eid)) + lm.logProb(elisionContext(e), word)
            prev = eid
        }
        if (historyUni.size == 0) return base
        val cu = historyUni[word.toLong()]
        if (cu <= 0f) return base
        val pUni = cu / (historyTotal + 50f)
        val pBi = if (prev >= 0) historyBi[(prev.toLong() shl 32) or word.toLong()] / (historyPrevTotal[prev.toLong()] + 5f) else 0f
        val pHist = if (pBi > 0f) 0.6f * pBi + 0.4f * pUni else pUni
        return ln(exp(base) + historyWeight * pHist)
    }

    /** True if the user has used this word (it carries a history boost). */
    fun inHistory(word: Int): Boolean = historyUni[word.toLong()] > 0f

    fun isBlacklisted(word: Int): Boolean = blacklist[word]

    fun rebuildBlacklist(words: Collection<String>) {
        val b = BitSet()
        for (w in words) for (id in vocab.idsOf(CharFolding.lower(w))) b.set(id)
        blacklist = b
    }

    fun rebuildHistory(history: LearnedHistory) {
        historyUni.clear(); historyBi.clear(); historyPrevTotal.clear(); historyTotal = 0f
        history.forEachUnigram { form, count ->
            val id = dict.tokenId(form)
            if (id >= 0) historyUni.add(id.toLong(), count)
            historyTotal += count
        }
        history.forEachBigram { prev, word, count -> addBigram(prev, word, count) }
    }

    /** Incremental update after a commit (mirrors [LearnedHistory.recordCommit]). */
    fun recordCommit(previous: String?, word: String, weight: Float) {
        historyTotal += weight
        val id = dict.tokenId(word)
        if (id >= 0) historyUni.add(id.toLong(), weight)
        if (previous != null) addBigram(previous, word, weight)
    }

    private companion object {
        const val MIN_ELISIONS = 8
    }

    private fun addBigram(prev: String, word: String, count: Float) {
        val p = dict.tokenId(prev)
        val w = dict.tokenId(word)
        if (p < 0 || w < 0) return
        historyBi.add((p.toLong() shl 32) or w.toLong(), count)
        historyPrevTotal.add(p.toLong(), count)
    }
}
