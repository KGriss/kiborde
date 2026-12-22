package dev.kiborde.engine.correction

/**
 * All tunable parameters of correction and ranking (error model, search bounds, scoring,
 * autocorrection thresholds). Defaults are the best values found with the benchmark
 * (`./gradlew :engine:benchmark`, see engine/BENCHMARK.md).
 */
data class CorrectionParams(
    val errors: ErrorModelParams = ErrorModelParams(),
    /** Second look at the previous word ([Reviser]). */
    val revision: RevisionParams = RevisionParams(),

    // ---- Search bounds (nats) ----
    /** Max error cost of a correction for a typed word of n chars: base + perChar * n, capped. */
    val maxCostBase: Float = 2.0f,
    val maxCostPerChar: Float = 1.3f,
    val maxCostCap: Float = 10.5f,
    /** Max cost of the typed word as a (fuzzy) prefix of a completion. */
    val maxCompletionPrefixCost: Float = 4.5f,

    // ---- Scoring ----
    /** Weight of ln P(word | context) against the error cost. */
    val lmWeight: Float = 1.0f,
    /** Score penalty of a prefix completion (the user has not typed the rest yet). */
    val completionPenalty: Float = 2.5f,
    /** Score penalty of vulgar words offered as corrections. */
    val vulgarPenalty: Float = 3.0f,
    /** Error cost of a missing space ("jesuis" -> "je suis"). */
    val missingSpaceCost: Float = 4.5f,
    /**
     * ln P that an unknown typed word was intended as-is (out-of-vocabulary word):
     * `unknownWordLogProb - unknownPerChar * length`. Long garbled strings are unlikely words.
     */
    val unknownWordLogProb: Float = -11.0f,
    val unknownPerChar: Float = 1.0f,
    /** ln P floor of user dictionary words, and history interpolation weight. */
    val userWordLogProb: Float = -10.0f,
    val historyWeight: Float = 0.15f,
    /** History interpolation weight of next-word predictions (the user's words and bigrams)... */
    val predictionHistoryWeight: Float = 0.15f,
    /** ...and of the user's phrases: what they write after the last two words. */
    val predictionPhraseWeight: Float = 0.6f,
    /** Share of the user's phrases (trigrams) in the history estimate when the pair was seen (0: off). */
    val historyPhraseShare: Float = 0.6f,
    /**
     * Phrase suggestions ("ce soir" after "tu fais quoi"): each word must have followed the
     * previous two at least this many times (decayed counts; 0 disables them)...
     */
    val phraseMinCount: Float = 2.5f,
    /** ...and as this share of what followed them. */
    val phraseMinShare: Float = 0.7f,
    /**
     * Weight of the neural language model in the mixture λ·P_neural + (1 − λ)·P_ngram, when the
     * dictionary has one and [dev.kiborde.engine.EngineConfig.neuralModel] is on (0 disables it).
     */
    val neuralWeight: Float = 0.75f,
    /** λ of the same mixture for next-word predictions (empty composing word). */
    val predictionNeuralWeight: Float = 0.75f,
    /** A predicted elision is shown merged with its best successor when ln P(successor) >= this. */
    val elisionMergeMinLogProb: Float = -0.7f,
    /** Multilingual priors: weight of the recent-language evidence (see LanguageMixer). */
    val languageEvidenceWeight: Float = 0.2f,
    /** Multilingual priors: per-word decay of the recent-language evidence. */
    val languageEvidenceDecay: Float = 0.6f,
    /**
     * Multilingual priors, for one request: weight of how well each language explains the previous
     * word (its unigram log-probability, relative to the best language). "Salut " must not predict
     * the English "the": "salut" is a rare English word, after which the English model falls back
     * to its most frequent words. 0: off.
     */
    val contextLanguageWeight: Float = 0.5f,
    /** Completions expanded per request: roots, and best words per root. */
    val completionRoots: Int = 6,
    val completionsPerRoot: Int = 6,

    // ---- Autocorrection (margins in nats, by strength MILD / NORMAL / AGGRESSIVE) ----
    /** Unknown typed word: best correction must beat the literal hypothesis by this margin. */
    val unknownMargin: FloatArray = floatArrayOf(3.0f, 1.0f, -0.5f),
    /** Extra margin for very short unknown words (1-2 chars). */
    val shortWordExtraMargin: Float = 3.0f,
    /** Extra margin for an unknown word capitalised in the middle of a sentence (likely a name). */
    val capitalizedExtraMargin: Float = 4.0f,
    /** Known typed word: an accent / apostrophe / case variant must beat it by this margin. */
    val knownVariantMargin: FloatArray = floatArrayOf(5.0f, 2.5f, 1.5f),
    /**
     * Known typed word replaced by a non-variant word at most one edit away ("que bous" ->
     * "vous"): margin by strength (MILD never).
     */
    val knownOtherMargin: FloatArray = floatArrayOf(Float.POSITIVE_INFINITY, 8.0f, 6.0f),
    /** Max error cost of such a real-word correction. */
    val knownOtherMaxCost: Float = 4.5f,
    /**
     * A word of another enabled language ("c'est trop cute") is as likely as in that language, less
     * this price of the switch, and only corrected like a known word. Rare words (ln P below
     * [foreignMinLogProb]) and very short ones are not trusted: many typos are one of those.
     */
    val foreignSwitchPenalty: Float = 3.0f,
    val foreignMinLogProb: Float = -12.0f,
    val foreignMinLength: Int = 3,
    /** Margin of a correction one edit away over such a word, by strength. */
    val foreignMargin: FloatArray = floatArrayOf(Float.POSITIVE_INFINITY, 8.0f, 6.0f),
)
