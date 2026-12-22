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
 *    "mange" → "mangé") with strong contextual evidence, or by a word one edit away with
 *    overwhelming evidence (real-word typo "que bous" → "vous"; never in MILD). Homophones such
 *    as et / est or son / sont have comparable probabilities and are only suggested. Accents
 *    the user typed are deliberate: a known word typed with accents is never re-accented.
 *  - A lone elision ("n'") is suggested but never applied on a separator.
 *  - Protected words are never replaced (see [isProtected]).
 */
internal class AutocorrectPolicy(private val params: CorrectionParams) {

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
            // A lone elision ("n'") is committed without a space by the IME: suggest it, never
            // apply it on a separator.
            if (text.endsWith('\'')) continue
            best = i
            bestText = text
            break
        }
        if (best < 0) return -1
        val s = strength.ordinal
        val score = cand.score[best]
        val trustLiteral = c.literalKnown &&
            (!c.literalOnlySecondary || c.literalScore >= unknownLogProb(params, c.typedLength) + SECONDARY_TRUST_MARGIN)
        if (trustLiteral) {
            val gap = score - c.literalScore
            if (CharFolding.skeleton(bestText) == CharFolding.skeleton(typed)) {
                // Accents the user typed are deliberate ("il est vénère" stays).
                if (typed.any(CharFolding::isAccented)) return -1
                return if (gap >= params.knownVariantMargin[s]) best else -1
            }
            val realWordError = cand.cost[best] <= params.knownOtherMaxCost && gap >= params.knownOtherMargin[s]
            return if (realWordError) best else -1
        }
        val longEnough = c.typedLength >= params.foreignMinLength || c.literalInMainLanguage
        if (c.literalOnlySecondary && longEnough && c.literalForeignLogProb >= params.foreignMinLogProb &&
            CharFolding.skeleton(bestText) != CharFolding.skeleton(typed)
        ) {
            val foreign = maxOf(c.literalScore, params.lmWeight * (c.literalForeignLogProb - params.foreignSwitchPenalty))
            val typo = cand.cost[best] <= params.knownOtherMaxCost && score - foreign >= params.foreignMargin[s]
            return if (typo) best else -1
        }
        val reference = maxOf(unknownLogProb(params, c.typedLength), c.literalScore)
        var margin = params.unknownMargin[s]
        if (c.typedLength <= 2) margin += params.shortWordExtraMargin
        // A capital typed in the middle of a sentence usually starts a name the dictionary lacks.
        if (capitalizedMidSentence) margin += params.capitalizedExtraMargin
        return if (score - reference >= margin) best else -1
    }

    companion object {
        /** ln P that an unknown word of [length] chars was intended as typed. */
        fun unknownLogProb(p: CorrectionParams, length: Int): Float = p.unknownWordLogProb - p.unknownPerChar * length

        /** A literal known only in a secondary language is trusted if this much above the unknown prior. */
        private const val SECONDARY_TRUST_MARGIN = 4f

        /**
         * Typed words that are never autocorrected: digits, symbols (e-mails, hashtags, URLs),
         * deliberate mid-word capitals ("McDo"), and expressive lengthening ("ouiii", "mdrrr",
         * "noooon"): a run of 3+ identical letters at the end of the word, or whose removal
         * gives a known word ([isKnown] checks a lower-case form).
         */
        fun isProtected(typed: String, caps: CapsMode, isKnown: (String) -> Boolean): Boolean {
            var run = 1
            for (i in typed.indices) {
                val ch = typed[i]
                if (!ch.isLetter() && ch != '\'' && ch != '-' && ch != '’') return true
                if (i == 0) continue
                if (ch.isUpperCase() && caps != CapsMode.ALL && !isAllCaps(typed)) return true
                run = if (CharFolding.lower(ch) == CharFolding.lower(typed[i - 1])) run + 1 else 1
                if (run == 3) {
                    var end = i
                    while (end + 1 < typed.length && CharFolding.lower(typed[end + 1]) == CharFolding.lower(ch)) end++
                    if (end == typed.length - 1) return true
                    val lower = CharFolding.lower(typed)
                    val collapsed = lower.substring(0, i - 1) + lower.substring(end + 1)
                    val doubled = lower.substring(0, i) + lower.substring(end + 1)
                    if (isKnown(collapsed) || isKnown(doubled)) return true
                }
            }
            return false
        }

        private fun isAllCaps(s: String) = s.length >= 2 && s.none { it.isLowerCase() }
    }
}
