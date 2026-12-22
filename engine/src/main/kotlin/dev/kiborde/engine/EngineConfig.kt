package dev.kiborde.engine

/** How eagerly typed words are replaced when a separator is typed. */
enum class AutocorrectStrength { MILD, NORMAL, AGGRESSIVE }

/**
 * One enabled language: [code] must match a loaded dictionary's language ("fr", "en").
 * [weight] is the prior preference (the primary language should have the highest weight);
 * the engine adapts the effective weights to the language of the recently committed words.
 */
data class LanguageConfig(val code: String, val weight: Float = 1f)

/** User-facing engine settings (see `KibordeEngine.updateConfig`). */
data class EngineConfig(
    val autocorrectEnabled: Boolean = true,
    val autocorrectStrength: AutocorrectStrength = AutocorrectStrength.NORMAL,
    val nextWordPrediction: Boolean = true,
    val emojiSuggestions: Boolean = true,
    val learningEnabled: Boolean = true,
    /** Use the neural language model of the dictionaries that have one. */
    val neuralModel: Boolean = true,
    /** Re-examine the previous word once the next one is typed ([SuggestionEngine.reviseWord]). */
    val revisePreviousWord: Boolean = true,
    /** Learn where the user taps each key (needs [learningEnabled]). */
    val touchAdaptation: Boolean = true,
    /** Suggest the "je suis" split for "jesuis" (missing space). */
    val splitMissingSpace: Boolean = true,
    /** Never predict / complete to offensive words (they are still corrected when typed). */
    val blockOffensiveWords: Boolean = true,
    /** Enabled languages, primary first. Languages without a loaded dictionary are ignored. */
    val languages: List<LanguageConfig> = listOf(LanguageConfig("fr", 1f)),
    /** Prepare gesture typing in advance (about 7 MB per language); otherwise on the first gesture. */
    val gestureTyping: Boolean = true,
)
