package dev.kiborde.engine

/**
 * Public contract of the Kiborde text engine.
 *
 * The engine is a pure JVM library (no Android dependency) so that the whole
 * correction / prediction pipeline can be unit-tested and benchmarked on the JVM.
 *
 * Threading: an engine instance is NOT thread-safe. The IME drives it from a single
 * background thread (single-threaded coroutine dispatcher).
 *
 * Coordinates: every coordinate (touch points, key boxes) is expressed in the same
 * pixel space – the keyboard view's local coordinates.
 */
interface SuggestionEngine {

    /** Called whenever the visible layout changes (layout switch, resize, rotation...). */
    fun setKeyboardGeometry(geometry: KeyboardGeometry)

    /**
     * Computes suggestions for the word being typed (or next-word predictions when
     * [SuggestionRequest.composing] is empty). Must be fast: target < 15 ms on a mid-range phone.
     */
    fun suggest(request: SuggestionRequest): SuggestionResult

    /**
     * Decodes a gesture (glide / swipe typing) trace into candidate words.
     * Engines without gesture support return an empty result.
     */
    fun decodeGesture(request: GestureRequest): SuggestionResult = SuggestionResult.EMPTY

    /** Notifies the engine that a word has been committed to the text field (for learning). */
    fun onWordCommitted(event: CommitEvent)

    /**
     * The user undid an autocorrection (typically: backspace right after it).
     * The engine should avoid replacing [typed] by [corrected] again. This does not count as a
     * use of [typed]: the IME reports the restored word through [onWordCommitted] once it is final.
     * Without [learningAllowed], it is only remembered until the engine is closed.
     */
    fun onAutocorrectReverted(typed: String, corrected: String, learningAllowed: Boolean = true)

    /** Adds a word to the personal dictionary (explicit user action). */
    fun addUserWord(word: String)

    /** Removes / blacklists a word so it is never suggested again (long-press on a suggestion). */
    fun blacklistWord(word: String)

    /** True if [word] is known (main dictionaries or personal dictionary). */
    fun isKnownWord(word: String): Boolean

    /** Persists learned data. Called when the keyboard is hidden and periodically. */
    fun flush()

    /**
     * Reloads the user-editable files (personal dictionary, blacklist, shortcuts) after the
     * settings screen changed them, and the learned files if they were replaced (restored backup).
     */
    fun reloadUserFiles() = Unit

    /** Forgets everything learned from typing (history, undone corrections, tap positions). */
    fun clearLearnedData() = Unit

    /**
     * Second look at the word before the last one, now that the word after it is known
     * ("je vais mange une" -> "manger"). Returns a replacement, or null to keep it. Undoing a
     * revision is reported like an autocorrection: `onAutocorrectReverted(word, replacement)`.
     */
    fun reviseWord(request: RevisionRequest): Revision? = null
}

data class RevisionRequest(
    /** Tokens before [word] (same convention as [SuggestionRequest.previousTokens]). */
    val previousTokens: List<String>,
    /** The committed word to re-examine. */
    val word: String,
    /**
     * Tokens committed after [word], oldest first (at least one). Segment starts (`<s>`, `<c>`,
     * see `Tokenizer`) are skipped; when there is nothing else, [word] ends its sentence or clause
     * (the punctuation after it was just typed: "elles sont parti." -> "parties").
     */
    val nextTokens: List<String>,
)

data class Revision(
    /** Replacement for the word, in the word's case. */
    val replacement: String,
    /** How much better it scores (ln units), for diagnostics. */
    val margin: Float,
    /** Also replaces the elision glued before the word ("c'" + "est" -> "s'" + "est"), if any. */
    val elision: String? = null,
)

/** One key of the current layout, used by the spatial model. */
data class KeyBox(
    /** Lower-case character produced by the key (e.g. 'a'). */
    val char: Char,
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
)

data class KeyboardGeometry(
    val keys: List<KeyBox>,
    /** Typical key width / height, used to scale the spatial model. */
    val mostCommonKeyWidth: Float,
    val mostCommonKeyHeight: Float,
) {
    companion object {
        val EMPTY = KeyboardGeometry(emptyList(), 1f, 1f)
    }
}

/** A touch point. [x]/[y] are NaN when the character did not come from a tap on a letter key. */
data class TouchPoint(val x: Float, val y: Float) {
    val isValid: Boolean get() = !x.isNaN() && !y.isNaN()

    companion object {
        val NONE = TouchPoint(Float.NaN, Float.NaN)
    }
}

/**
 * The word currently being composed.
 * [touches] has exactly one entry per char of [text] (NONE for chars that were not tapped,
 * e.g. long-press accents, pasted text, or a word resumed from existing text).
 */
data class TypedWord(
    val text: String,
    val touches: List<TouchPoint> = List(text.length) { TouchPoint.NONE },
) {
    init {
        require(touches.size == text.length) { "touches (${touches.size}) must match text length (${text.length})" }
    }

    val isEmpty: Boolean get() = text.isEmpty()

    companion object {
        val EMPTY = TypedWord("", emptyList())
    }
}

enum class CapsMode {
    /** Lower case. */
    NONE,

    /** First letter upper case (sentence start, or shift pressed once). */
    FIRST_LETTER,

    /** All upper case (caps lock). */
    ALL,
}

data class SuggestionRequest(
    /**
     * Previous tokens, oldest first, as already present in the text field before the
     * composing word: [dev.kiborde.engine.text.Tokenizer.previousTokens] builds them. Elisions
     * are separate tokens ending with an apostrophe, e.g. "je pense qu'" -> ["je", "pense", "qu'"].
     * The list runs across commas and sentences: [SENTENCE_START] marks the beginning of a
     * sentence / field and `<c>` ([dev.kiborde.engine.text.Tokenizer.CLAUSE_START]) any other
     * break (`, ; :`, numbers...). The n-grams use the current segment (after the last marker),
     * the neural model the whole list (up to [dev.kiborde.engine.text.Tokenizer.MAX_CONTEXT] tokens).
     */
    val previousTokens: List<String>,
    val composing: TypedWord,
    val capsMode: CapsMode = CapsMode.NONE,
    val maxSuggestions: Int = 3,
    /** When false (password-like or no-personalised-learning fields) nothing is learned. */
    val learningAllowed: Boolean = true,
) {
    companion object {
        const val SENTENCE_START = "<s>"
    }
}

data class GestureRequest(
    val previousTokens: List<String>,
    /** Sampled trace points, in order. */
    val points: List<TouchPoint>,
    /** Timestamps (ms) for each point, same size as [points]. */
    val timesMillis: List<Long>,
    val capsMode: CapsMode = CapsMode.NONE,
    val maxSuggestions: Int = 3,
)

enum class SuggestionKind {
    /** The literal typed word. */
    TYPED,

    /** A correction of the typed word (typo, missing accent / apostrophe...). */
    CORRECTION,

    /** A completion of the typed prefix. */
    COMPLETION,

    /** Next-word prediction (composing word empty). */
    PREDICTION,

    /** Emoji matching the word / context. */
    EMOJI,

    /** Shortcut / abbreviation expansion (e.g. "stp" -> "s'il te plaît"). */
    SHORTCUT,
}

data class Suggestion(
    /** Text to insert, already capitalised according to the request's [CapsMode]. */
    val text: String,
    val kind: SuggestionKind,
    /** Higher is better. Only meaningful for comparisons within one result. */
    val score: Float,
    /** True if the word comes from the user's personal history (can be removed by long-press). */
    val fromUserHistory: Boolean = false,
)

data class SuggestionResult(
    /**
     * Ordered by display priority: index 0 is the best candidate. The IME's suggestion strip
     * decides the visual arrangement (e.g. best in the middle).
     */
    val suggestions: List<Suggestion>,
    /**
     * Candidate that should replace the typed word when the user types a separator
     * (space / punctuation), or null when the typed word must be kept as-is.
     * When non-null it is also present in [suggestions].
     */
    val autoCorrection: Suggestion?,
    /** True if the literal typed word is a known word. */
    val typedWordIsValid: Boolean,
) {
    companion object {
        val EMPTY = SuggestionResult(emptyList(), null, false)
    }
}

data class CommitEvent(
    /** Previous tokens before the committed word (same convention as [SuggestionRequest.previousTokens]). */
    val previousTokens: List<String>,
    /** The word finally committed (after possible autocorrection / suggestion pick). */
    val committed: String,
    /** What the user literally typed (may equal [committed]). */
    val typed: String,
    val wasAutoCorrected: Boolean,
    val wasPickedFromSuggestions: Boolean,
    val learningAllowed: Boolean = true,
)
