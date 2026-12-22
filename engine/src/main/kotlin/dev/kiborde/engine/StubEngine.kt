package dev.kiborde.engine

/**
 * Trivial engine used until the real dictionaries are loaded (and in UI tests).
 * Suggests completions from a small in-memory word list.
 */
class StubEngine(private val words: List<String> = DEFAULT_WORDS) : SuggestionEngine {

    override fun setKeyboardGeometry(geometry: KeyboardGeometry) = Unit

    override fun suggest(request: SuggestionRequest): SuggestionResult {
        val typed = request.composing.text
        if (typed.isEmpty()) {
            return SuggestionResult(
                listOf("je", "le", "la").map { Suggestion(it, SuggestionKind.PREDICTION, 0f) },
                autoCorrection = null,
                typedWordIsValid = false,
            )
        }
        val lower = typed.lowercase()
        val matches = words.filter { it.startsWith(lower) && it != lower }
            .take(request.maxSuggestions - 1)
            .map { Suggestion(it, SuggestionKind.COMPLETION, 0f) }
        val valid = lower in words
        return SuggestionResult(
            listOf(Suggestion(typed, SuggestionKind.TYPED, 1f)) + matches,
            autoCorrection = null,
            typedWordIsValid = valid,
        )
    }

    override fun onWordCommitted(event: CommitEvent) = Unit
    override fun onAutocorrectReverted(typed: String, corrected: String, learningAllowed: Boolean) = Unit
    override fun addUserWord(word: String) = Unit
    override fun blacklistWord(word: String) = Unit
    override fun isKnownWord(word: String): Boolean = word.lowercase() in words
    override fun flush() = Unit

    companion object {
        val DEFAULT_WORDS = listOf(
            "bonjour", "bonsoir", "merci", "beaucoup", "salut", "comment", "ça", "va", "je", "tu",
            "il", "elle", "nous", "vous", "ils", "elles", "est", "suis", "être", "avoir", "faire",
            "aujourd'hui", "demain", "hier", "maintenant", "toujours", "jamais", "très", "bien",
        )
    }
}
