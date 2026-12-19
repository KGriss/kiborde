package dev.kiborde.engine.correction

import dev.kiborde.engine.AutocorrectStrength
import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.text.CharFolding

/**
 * Decides whether the typed word is replaced when a separator is typed. The guiding
 * principle: almost never break a correct word, yet fix real typos reliably.
 *
 *  - Unknown typed word: replace by the best full-word candidate when its score beats the
 *    "intended unknown word" hypothesis by a strength-dependent margin.
 *  - Known typed word: replace only by an accent / apostrophe / case variant ("a" → "à",
 *    "mange" → "mangé") with overwhelming contextual evidence. Other homophones (et / est,
 *    son / sont…) are only suggested, except in AGGRESSIVE mode with a huge margin.
 *  - Protected words are never replaced (see [isProtected]).
 */
internal class AutocorrectPolicy(private var params: CorrectionParams) {

    fun updateParams(p: CorrectionParams) { params = p }

    /**
     * Index in [c]'s candidates of the autocorrection, or -1. [textOf] returns the canonical
     * text of a candidate; [order] lists candidate indices by decreasing score.
     * [capitalizedMidSentence]: the user typed a capital outside a sentence start.
     */
    fun choose(
        c: Corrector,
        order: IntArray,
        orderSize: Int,
        textOf: (Int) -> String,
        strength: AutocorrectStrength,
        capitalizedMidSentence: Boolean,
    ): Int {
        val cand = c.candidates
        val typed = c.typedLower
        var best = -1
        var bestText = ""
        for (k in 0 until orderSize) {
            val i = order[k]
            if (cand.kind[i].toInt() != CandidateList.KIND_WORD) continue
            val text = textOf(i)
            val lower = CharFolding.lower(text)
            // The literal itself is not a correction, unless only its case is wrong ("paris" -> "Paris").
            if (lower == typed && (c.literalKnown || text == typed)) continue
            best = i
            bestText = text
            break
        }
        if (best < 0) return -1
        val s = strength.ordinal
        val score = cand.score[best]
        val trustLiteral = c.literalKnown &&
            (!c.literalOnlySecondary || c.literalScore >= params.unknownWordLogProb + SECONDARY_TRUST_MARGIN)
        if (trustLiteral) {
            val gap = score - c.literalScore
            if (CharFolding.skeleton(bestText) == CharFolding.skeleton(typed)) {
                return if (gap >= params.knownVariantMargin[s]) best else -1
            }
            val aggressiveOk = strength == AutocorrectStrength.AGGRESSIVE &&
                cand.cost[best] <= params.errors.omission + 0.5f && gap >= params.knownOtherMarginAggressive
            return if (aggressiveOk) best else -1
        }
        val reference = maxOf(params.unknownWordLogProb, c.literalScore)
        var margin = params.unknownMargin[s]
        if (c.typedLength <= 2) margin += params.shortWordExtraMargin
        // A capital typed in the middle of a sentence usually starts a name the dictionary lacks.
        if (capitalizedMidSentence) margin += params.capitalizedExtraMargin
        return if (score - reference >= margin) best else -1
    }

    companion object {
        /** A literal known only in a secondary language is trusted if this much above the unknown prior. */
        private const val SECONDARY_TRUST_MARGIN = 4f

        /**
         * Typed words that are never autocorrected: digits, symbols (e-mails, hashtags, URLs),
         * expressive repetitions ("ouiii", "mdrrr"), deliberate mid-word capitals ("McDo").
         */
        fun isProtected(typed: String, caps: CapsMode): Boolean {
            var run = 1
            for (i in typed.indices) {
                val ch = typed[i]
                if (!ch.isLetter() && ch != '\'' && ch != '-' && ch != '’') return true
                if (i > 0) {
                    run = if (CharFolding.lower(ch) == CharFolding.lower(typed[i - 1])) run + 1 else 1
                    if (run >= 3 && ch.isLetter()) return true
                    if (ch.isUpperCase() && caps != CapsMode.ALL && !isAllCaps(typed)) return true
                }
            }
            return false
        }

        private fun isAllCaps(s: String) = s.length >= 2 && s.none { it.isLowerCase() }
    }
}
