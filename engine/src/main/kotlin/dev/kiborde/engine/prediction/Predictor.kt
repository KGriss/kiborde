package dev.kiborde.engine.prediction

import dev.kiborde.engine.correction.BestFirstWords
import dev.kiborde.engine.correction.CandidateList
import dev.kiborde.engine.correction.CorrectionParams
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.dict.WordFlags
import dev.kiborde.engine.user.LearnedHistory
import dev.kiborde.engine.user.UserLexicon
import kotlin.math.ln

/**
 * Next-word prediction (empty composing word): successors of the context in the trigram and
 * bigram rows, the most frequent words, and the user's own successors from the history.
 * Elisions ("j'", "qu'") are legitimate predictions: the IME commits them without a space.
 */
internal class Predictor(private var params: CorrectionParams) {

    val candidates = CandidateList()
    private val bestFirst = BestFirstWords()

    fun updateParams(p: CorrectionParams) { params = p }

    /**
     * Fills [candidates]; [lastToken] is the last context token (null when there is none),
     * [beforeToken] the one before it in the same segment.
     */
    fun run(slots: List<LanguageSlot>, user: UserLexicon, history: LearnedHistory, lastToken: String?, blockOffensive: Boolean,
            beforeToken: String? = null) {
        candidates.clear()
        val hw = params.predictionHistoryWeight
        val pw = params.predictionPhraseWeight
        for (slot in slots) {
            val vocab = slot.vocab
            slot.lm.forEachStoredSuccessor(slot.ctx, 0, vocab.size, Int.MAX_VALUE) { w, lp ->
                if (!slot.isBlacklisted(w) && !(blockOffensive && vocab.hasFlag(w, WordFlags.VULGAR))) {
                    val lm = (if (slot.inHistory(w)) slot.logProb(w, -1, hw, pw) else slot.mixed(w, lp)) + slot.logPrior
                    candidates.add(slot.source, w, -1, -1, CandidateList.KIND_PREDICTION, 0f, lm, lm)
                }
            }
            // The neural model's own best next words (it sees the whole segment).
            slot.neuralContext?.let { nc ->
                for (k in 0 until nc.topCount) {
                    val w = nc.topWords[k]
                    if (slot.isBlacklisted(w) || (blockOffensive && vocab.hasFlag(w, WordFlags.VULGAR))) continue
                    val lm = slot.logProb(w, -1, hw, pw) + slot.logPrior
                    candidates.add(slot.source, w, -1, -1, CandidateList.KIND_PREDICTION, 0f, lm, lm)
                }
            }
            bestFirst.forEach(slot, 0, FREQUENT_WORDS, blockOffensive) { w ->
                val lm = slot.logProb(w, -1, hw, pw) + slot.logPrior
                candidates.add(slot.source, w, -1, -1, CandidateList.KIND_PREDICTION, 0f, lm, lm)
            }
        }
        if (lastToken == null) return
        // The user's own continuations (also covers learned words unknown to the dictionaries):
        // after the last two tokens (the user's phrases), then after the last one.
        if (beforeToken != null && params.historyPhraseShare > 0f) addSuccessors(slots, user, history.successors(beforeToken, lastToken), hw, pw, pw)
        addSuccessors(slots, user, history.successors(lastToken), hw, pw, hw)
    }

    /** Adds the user's [successors] of the context; [rowWeight] scores words only the user lexicon knows. */
    private fun addSuccessors(slots: List<LanguageSlot>, user: UserLexicon, successors: Map<String, Float>, hw: Float, pw: Float,
                              rowWeight: Float) {
        if (successors.isEmpty()) return
        val total = successors.values.sum()
        for ((word, count) in successors) {
            var found = false
            for (slot in slots) {
                val id = slot.dict.tokenId(word)
                if (id < 0 || slot.isBlacklisted(id)) continue
                found = true
                val lm = slot.logProb(id, -1, hw, pw) + slot.logPrior
                candidates.add(slot.source, id, -1, -1, CandidateList.KIND_PREDICTION, 0f, lm, lm)
            }
            if (!found) {
                val uid = user.find(word)
                if (uid >= 0) {
                    val lm = ln(rowWeight * count / (total + 5f))
                    candidates.add(CandidateList.SOURCE_USER, uid, -1, -1, CandidateList.KIND_PREDICTION, 0f, lm, lm)
                }
            }
        }
    }

    private companion object {
        const val FREQUENT_WORDS = 12
    }
}
