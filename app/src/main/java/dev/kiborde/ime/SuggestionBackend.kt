package dev.kiborde.ime

import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.Revision
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.SuggestionResult

/**
 * User settings that influence the engine, mapped by [EngineManager] to the engine's own
 * configuration type.
 */
data class EngineConfig(
    /** "mild", "normal" or "aggressive". */
    val autocorrectStrength: String = "normal",
    val nextWordPrediction: Boolean = true,
    val emojiSuggestions: Boolean = true,
    /** Global learning switch (learnWords && !incognito); fields can still forbid it per request. */
    val learning: Boolean = true,
    /** Language codes used simultaneously ("fr", "en"...). */
    val languages: List<String> = listOf("fr"),
    val gestureTyping: Boolean = true,
)

/**
 * Asynchronous facade over the (single-threaded, non thread-safe) engine, as seen by [InputLogic].
 * Callbacks are always delivered on the caller (main) thread.
 */
interface SuggestionBackend {
    /** Computes suggestions in the background; [callback] runs on the main thread. */
    fun suggest(request: SuggestionRequest, callback: (SuggestionResult) -> Unit)

    /**
     * Computes suggestions synchronously, waiting at most [timeoutMs] (used when a separator is typed
     * before the asynchronous result for the current word arrived). Returns null on timeout.
     */
    fun suggestNow(request: SuggestionRequest, timeoutMs: Long): SuggestionResult?

    /** Second look at the previous word, synchronously, waiting at most [timeoutMs]. */
    fun reviseNow(request: RevisionRequest, timeoutMs: Long): Revision? = null

    fun decodeGesture(request: GestureRequest, callback: (SuggestionResult) -> Unit)
    fun setGeometry(geometry: KeyboardGeometry)
    fun onWordCommitted(event: CommitEvent)
    /** The user undid a correction; only remembered for this session without [learningAllowed]. */
    fun onAutocorrectReverted(typed: String, corrected: String, learningAllowed: Boolean)
    fun blacklistWord(word: String)
    fun setConfig(config: EngineConfig)

    /** The settings screens edited the user's dictionary files: reload them. */
    fun reloadUserFiles() {}
    /** The user cleared what was learned from typing (privacy settings). */
    fun clearLearnedData() {}
    fun flush()
}
