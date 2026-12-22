package dev.kiborde.ime

import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.Revision
import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.SuggestionResult

/**
 * In-memory text field behaving like BaseInputConnection: composing region, selection, batch edits.
 * Selection updates are queued and delivered by [flushUpdates], like the asynchronous
 * onUpdateSelection of a real editor.
 */
class FakeEditor : TextConnector {
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0
    var compStart = -1
    var compEnd = -1
    private var batch = 0
    val actions = mutableListOf<Int>()
    val keys = mutableListOf<Int>()
    private val pending = ArrayDeque<IntArray>()
    private var lastReported = intArrayOf(0, 0, -1, -1)
    var onUpdate: ((Int, Int, Int, Int) -> Unit)? = null

    override fun toString(): String = text.toString()

    private fun changed() {
        if (batch > 0) return
        val now = intArrayOf(selStart, selEnd, compStart, compEnd)
        if (!now.contentEquals(lastReported)) {
            pending.addLast(now)
            lastReported = now
        }
    }

    fun flushUpdates() {
        while (pending.isNotEmpty()) {
            val u = pending.removeFirst()
            onUpdate?.invoke(u[0], u[1], u[2], u[3])
        }
    }

    /** Simulates the user tapping somewhere in the text. */
    fun userMoveCursor(pos: Int, end: Int = pos) {
        compStart = -1; compEnd = -1
        selStart = pos; selEnd = end
        changed()
        flushUpdates()
    }

    fun setTextExternally(s: String, cursor: Int = s.length) {
        text.setLength(0); text.append(s)
        compStart = -1; compEnd = -1
        selStart = cursor; selEnd = cursor
        changed()
    }

    private fun replace(start: Int, end: Int, s: CharSequence) {
        text.replace(start, end, s.toString())
    }

    /** Some apps report every step of a batch edit. */
    var ignoresBatches = false

    override fun beginBatchEdit() { if (!ignoresBatches) batch++ }
    override fun endBatchEdit() {
        if (ignoresBatches) return
        batch--
        if (batch == 0) changed()
    }

    override fun getTextBeforeCursor(n: Int): CharSequence = text.substring((selStart - n).coerceAtLeast(0), selStart)
    override fun getTextAfterCursor(n: Int): CharSequence = text.substring(selEnd, (selEnd + n).coerceAtMost(text.length))
    override fun getSelectedText(): CharSequence? = if (selStart == selEnd) null else text.substring(selStart, selEnd)

    override fun commitText(text: CharSequence) {
        val (s, e) = if (compStart >= 0) compStart to compEnd else selStart to selEnd
        replace(s, e, text)
        selStart = s + text.length; selEnd = selStart
        compStart = -1; compEnd = -1
        changed()
    }

    override fun setComposingText(text: CharSequence) {
        val (s, e) = if (compStart >= 0) compStart to compEnd else selStart to selEnd
        replace(s, e, text)
        compStart = s; compEnd = s + text.length
        selStart = compEnd; selEnd = compEnd
        changed()
    }

    override fun setComposingRegion(start: Int, end: Int) {
        compStart = start; compEnd = end
        changed()
    }

    override fun finishComposingText() {
        compStart = -1; compEnd = -1
        changed()
    }

    override fun deleteSurroundingText(before: Int, after: Int) {
        val aEnd = (selEnd + after).coerceAtMost(text.length)
        text.delete(selEnd, aEnd)
        val bStart = (selStart - before).coerceAtLeast(0)
        text.delete(bStart, selStart)
        val removed = selStart - bStart
        selStart -= removed; selEnd -= removed
        if (compStart >= 0) { compStart = -1; compEnd = -1 }
        changed()
    }

    override fun setSelection(start: Int, end: Int) {
        selStart = start.coerceIn(0, text.length); selEnd = end.coerceIn(0, text.length)
        changed()
    }

    override fun performEditorAction(action: Int) { actions += action }
    override fun performContextMenuAction(id: Int) = Unit

    override fun sendKey(keyCode: Int, metaState: Int) {
        keys += keyCode
        if (keyCode == android.view.KeyEvent.KEYCODE_DEL && selStart > 0) {
            text.deleteCharAt(selStart - 1); selStart--; selEnd = selStart
            changed()
        }
    }

    override fun getExtractedText(): CharSequence = text.toString()
}

/** Synchronous backend with scripted results. */
class FakeBackend : SuggestionBackend {
    /** typed (normalised) -> result. */
    val scripted = HashMap<String, SuggestionResult>()
    val commits = mutableListOf<CommitEvent>()
    val reverts = mutableListOf<Pair<String, String>>()
    val revertLearning = mutableListOf<Boolean>()
    val requests = mutableListOf<SuggestionRequest>()
    val blacklisted = mutableListOf<String>()
    /** "word next" -> replacement for [reviseNow]. */
    val revisions = HashMap<String, String>()
    val revisionRequests = mutableListOf<RevisionRequest>()

    private fun result(r: SuggestionRequest) = scripted[r.composing.text] ?: SuggestionResult.EMPTY

    override fun suggest(request: SuggestionRequest, callback: (SuggestionResult) -> Unit) {
        requests += request
        callback(result(request))
    }

    override fun suggestNow(request: SuggestionRequest, timeoutMs: Long): SuggestionResult = result(request)
    override fun reviseNow(request: RevisionRequest, timeoutMs: Long): Revision? {
        revisionRequests += request
        return revisions["${request.word} ${request.nextTokens.joinToString(" ")}"]?.let { Revision(it, 5f) }
    }
    override fun decodeGesture(request: GestureRequest, callback: (SuggestionResult) -> Unit) = callback(SuggestionResult.EMPTY)
    override fun setGeometry(geometry: KeyboardGeometry) = Unit
    override fun onWordCommitted(event: CommitEvent) { commits += event }
    override fun onAutocorrectReverted(typed: String, corrected: String, learningAllowed: Boolean) {
        reverts += typed to corrected
        revertLearning += learningAllowed
    }
    override fun blacklistWord(word: String) { blacklisted += word }
    override fun setConfig(config: EngineConfig) = Unit
    override fun flush() = Unit
}
