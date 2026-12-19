package dev.kiborde.suggestions

import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.ime.SuggestionsUpdate

/** One visible slot of the strip. */
data class StripSlot(
    val suggestion: Suggestion,
    /** Displayed text (the literal typed word is shown in « quotes »). */
    val display: String,
    /** Best candidate: drawn bold. */
    val isPrimary: Boolean = false,
    /** Will be applied by the next separator: highlighted with the accent color. */
    val isAutoCorrection: Boolean = false,
    /** The literal typed word kept verbatim. */
    val isVerbatim: Boolean = false,
)

/** SwiftKey-like arrangement: best in the center, 2nd on the left, 3rd on the right. */
data class StripArrangement(
    val left: StripSlot?,
    val center: StripSlot?,
    val right: StripSlot?,
    val emojis: List<Suggestion>,
) {
    val isEmpty: Boolean get() = left == null && center == null && right == null && emojis.isEmpty()

    companion object {
        val EMPTY = StripArrangement(null, null, null, emptyList())

        fun from(update: SuggestionsUpdate): StripArrangement {
            if (!update.enabled) return EMPTY
            val result = update.result
            val typed = update.typed
            val emojis = result.suggestions.filter { it.kind == SuggestionKind.EMOJI }.distinctBy { it.text }.take(2)
            val words = result.suggestions.filter { it.kind != SuggestionKind.EMOJI && it.text.isNotBlank() }
                .distinctBy { it.text }
            val ac = result.autoCorrection?.takeIf { it.kind != SuggestionKind.EMOJI }
            val best = ac ?: words.firstOrNull { it.text != typed || result.typedWordIsValid || typed.isEmpty() } ?: words.firstOrNull()
            if (best == null) return StripArrangement(null, null, null, emojis)
            val center = StripSlot(
                suggestion = best,
                display = best.text,
                isPrimary = true,
                isAutoCorrection = update.autocorrectActive && ac != null && best.text == ac.text,
            )
            val rest = words.filter { it.text != best.text }.toMutableList()
            var left: StripSlot? = null
            if (typed.isNotEmpty() && best.text != typed && !update.fromGesture) {
                // Keep-what-I-typed slot on the left, quoted when the word is unknown.
                rest.removeAll { it.text == typed }
                val verbatim = Suggestion(typed, SuggestionKind.TYPED, Float.MAX_VALUE)
                left = StripSlot(
                    suggestion = verbatim,
                    display = if (result.typedWordIsValid) typed else "« $typed »",
                    isVerbatim = true,
                )
            }
            if (left == null) {
                val l = rest.removeFirstOrNull()
                left = l?.let { StripSlot(it, it.text) }
            }
            val r = rest.removeFirstOrNull()
            val right = r?.let { StripSlot(it, it.text) }
            return StripArrangement(left, center, right, emojis)
        }
    }
}
