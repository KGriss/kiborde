package dev.kiborde.ime

import android.text.InputType
import android.view.KeyEvent
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.SuggestionResult
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.keyboard.layout.KeyboardMode

/** Snapshot of the typing-related preferences (rebuilt by the service when a preference changes). */
data class TypingSettings(
    val autoCapitalization: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val autocorrect: Boolean = true,
    val showSuggestions: Boolean = true,
    val nextWordPrediction: Boolean = true,
    val autoSpaceAfterSuggestion: Boolean = true,
    val frenchPunctuationSpacing: Boolean = false,
    /** Adds a space after . , ! ? ; : … (a following punctuation mark absorbs it: "?!? "). */
    val autoSpaceAfterPunctuation: Boolean = false,
    val typographicApostrophe: Boolean = false,
    /** learnWords && !incognito. */
    val learning: Boolean = true,
    /** Language of the current layout ("fr", "en"...): French typography only applies to "fr". */
    val language: String = "fr",
)

/** What the suggestion strip should display. */
data class SuggestionsUpdate(
    /** The composing word as typed ("" when showing next-word predictions). */
    val typed: String,
    val result: SuggestionResult,
    /** True when a separator would apply [SuggestionResult.autoCorrection]. */
    val autocorrectActive: Boolean,
    /** False when the field forbids suggestions (password...) or they are disabled. */
    val enabled: Boolean,
    /** True for gesture results (best candidate already inserted as composing text). */
    val fromGesture: Boolean = false,
    /** Nothing typed before the cursor (empty field): the strip shows the toolbar instead. */
    val contextEmpty: Boolean = false,
) {
    companion object {
        val NONE = SuggestionsUpdate("", SuggestionResult.EMPTY, autocorrectActive = false, enabled = false)
    }
}

/**
 * The heart of the keyboard: turns key presses into InputConnection edits.
 *
 * Responsibilities: composing word (with touch points), autocorrection on separators and its
 * revert on backspace, suggestion picks with "phantom" space, French typography, elisions,
 * auto-capitalisation and shift, double-space period, grapheme-aware deletion, cursor tracking
 * and re-opening of words ("recorrection").
 *
 * Main-thread only. All text-field access goes through [TextConnector]; the engine is reached
 * asynchronously through [SuggestionBackend].
 *
 * Cursor tracking: the logic keeps a local mirror of the text before the cursor ([before], text
 * before the composing word) and the absolute selection. Every edit made by the logic pushes the
 * cursor position it expects; [onUpdateSelection] recognises these (possibly late) notifications
 * and treats anything else as an external move (user tap, app edit).
 */
class InputLogic(
    private val connector: TextConnector,
    private val backend: SuggestionBackend,
    private val clock: () -> Long,
) {
    interface Listener {
        fun onSuggestions(update: SuggestionsUpdate)
        fun onShiftStateChanged(state: ShiftState)
    }

    var listener: Listener? = null
    var settings = TypingSettings()

    val shift = ShiftController(clock).apply { onChange = { listener?.onShiftStateChanged(it) } }

    var field: FieldConfig = FieldConfig.DEFAULT
        private set

    // ----------------------------------------------------------------------------- text mirror
    /** Text before the composing word (or before the selection start), at most ~[MIRROR_MAX] chars. */
    private val before = StringBuilder()

    /** True if [before] starts at the beginning of the field. */
    private var beforeIsFieldStart = false

    /** Absolute selection, -1 when unknown. */
    var selStart = -1
        private set
    var selEnd = -1
        private set

    private val expectedCursors = ArrayDeque<Int>()
    private var unknownOpsPending = 0

    // ----------------------------------------------------------------------------- composing word
    private val composing = StringBuilder()
    private val touches = ArrayList<TouchPoint>()

    /** Offset of the cursor inside the composing word (== length unless the word was re-opened mid-word). */
    private var composingCursor = 0

    /** Absolute start of the composing word, -1 when unknown. */
    private var composingStart = -1

    /** The composing word was re-opened from existing text (no autocorrect unless edited). */
    private var composingResumed = false
    private var composingModified = false
    private var composingFromGesture = false
    private var suppressAutocorrect = false

    // ----------------------------------------------------------------------------- suggestions
    private var seq = 0
    private var lastResult: SuggestionResult? = null
    private var lastResultWord: String? = null

    // ----------------------------------------------------------------------------- transient states
    private data class AutocorrectRecord(val typed: String, val corrected: String, val insertedAfter: String)

    private var lastAutocorrect: AutocorrectRecord? = null

    /** The last word committed with a separator, candidate for a second look ([reviseNow]). */
    private data class WordRecord(val text: String, val previousTokens: List<String>, val revisable: Boolean)

    /** A second look replaced [original] by [replacement]; [tail] is the text that followed it. */
    private data class RevisionRecord(val original: String, val replacement: String, val tail: String)

    private var lastWord: WordRecord? = null
    private var lastRevision: RevisionRecord? = null

    /** A space was added automatically after a suggestion pick: punctuation may "absorb" it. */
    var phantomSpace = false
        private set
    private var lastSpaceTime = Long.MIN_VALUE / 2
    private var cursorGestureActive = false
    private var swipeSelectionOrigin = -1
    private var swipeSelectionLength = 0

    val composingText: String get() = composing.toString()
    val textBeforeCursorMirror: String get() = before.toString() + composing.substring(0, composingCursor)

    // ============================================================================== lifecycle

    fun startInput(config: FieldConfig) {
        field = config
        resetComposingState()
        lastAutocorrect = null
        forgetRevisionState()
        phantomSpace = false
        lastSpaceTime = Long.MIN_VALUE / 2
        expectedCursors.clear()
        unknownOpsPending = 0
        selStart = config.initialSelStart
        selEnd = config.initialSelEnd
        shift.reset()
        reloadMirror()
        updateAutoCaps()
        requestSuggestions()
    }

    fun finishInput() {
        if (composing.isNotEmpty()) {
            connector.finishComposingText()
            resetComposingState()
        }
        lastAutocorrect = null
        forgetRevisionState()
        phantomSpace = false
        seq++
        backend.flush()
    }

    // ============================================================================== cursor tracking

    fun onUpdateSelection(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        if (unknownOpsPending > 0) {
            unknownOpsPending--
            selStart = newSelStart
            selEnd = newSelEnd
            if (composing.isNotEmpty()) composingStart = newSelStart - composingCursor
            return
        }
        if (newSelStart == newSelEnd) {
            val idx = expectedCursors.indexOf(newSelStart)
            if (idx >= 0) {
                repeat(idx + 1) { expectedCursors.removeFirst() }
                return
            }
        }
        if (newSelStart == selStart && newSelEnd == selEnd) return
        // External change: the user moved the cursor, or the app edited the text.
        expectedCursors.clear()
        selStart = newSelStart
        selEnd = newSelEnd
        if (composing.isNotEmpty()) {
            connector.finishComposingText()
            resetComposingState()
        }
        phantomSpace = false
        lastAutocorrect = null
        forgetRevisionState()
        lastSpaceTime = Long.MIN_VALUE / 2
        reloadMirror()
        if (!cursorGestureActive && swipeSelectionOrigin < 0 && selStart == selEnd) maybeReopenWordAtCursor()
        updateAutoCaps()
        requestSuggestions()
    }

    private fun expectCursor(pos: Int) {
        if (pos < 0) {
            unknownOpsPending++
            return
        }
        expectedCursors.addLast(pos)
        while (expectedCursors.size > 32) expectedCursors.removeFirst()
    }

    /** Re-reads the text before the cursor from the editor (after external changes). */
    fun reloadMirror() {
        lastWord = null
        lastRevision = null
        before.setLength(0)
        val text = connector.getTextBeforeCursor(MIRROR_RELOAD)
        if (text != null) {
            before.append(text)
            beforeIsFieldStart = text.length < MIRROR_RELOAD || (selStart >= 0 && text.length >= selStart)
        } else {
            beforeIsFieldStart = selStart == 0
        }
    }

    private fun mirrorAppend(s: CharSequence) {
        before.append(s)
        if (before.length > MIRROR_MAX * 2) {
            before.delete(0, before.length - MIRROR_MAX)
            beforeIsFieldStart = false
        }
    }

    private fun mirrorDelete(n: Int) {
        before.setLength((before.length - n).coerceAtLeast(0))
    }

    private fun lastCharBefore(offset: Int = 0): Char? =
        if (before.length > offset) before[before.length - 1 - offset] else null

    /** Moves the tracked cursor after an insertion of [len] chars at the cursor (replacing any selection). */
    private fun advanceCursor(len: Int) {
        if (selStart >= 0) {
            selStart += len
            selEnd = selStart
        }
        expectCursor(selStart)
    }

    /**
     * Deletes the [n] characters before the cursor, ahead of another edit of the same batch. The
     * position in between is expected too: some apps report it, and it is not a user's move.
     */
    private fun deleteBeforeCursorTracked(n: Int) {
        connector.deleteSurroundingText(n, 0)
        mirrorDelete(n)
        if (selStart >= 0) {
            selStart -= n
            selEnd = selStart
            expectCursor(selStart)
        }
    }

    // ============================================================================== key input

    /** Text produced by a CHARACTER key (already cased by the keyboard view). */
    fun onCharacter(text: String, touch: TouchPoint = TouchPoint.NONE) {
        if (text.isEmpty()) return
        lastRevision = null
        if (field.isRawKeys) {
            sendRaw(text)
            return
        }
        if (text.length > 1 && !(text.length == 2 && Character.isSurrogatePair(text[0], text[1]))) {
            commitLiteral(text)
            return
        }
        val c = text[0]
        if (c.isDigit()) dropAutoSpaceInNumber()
        when {
            c.isLetter() -> typeLetter(text, touch)
            c.isDigit() && composing.isNotEmpty() -> typeLetter(text, touch, digit = true)
            c == '\'' || c == '’' -> typeApostrophe(touch)
            c == '-' && composing.isNotEmpty() && composingCursor == composing.length -> typeLetter("-", touch, hyphen = true)
            c.isDigit() -> commitLiteral(text)
            c == ' ' -> onSpace()
            c == '\n' -> onEnter()
            else -> typeSeparator(text)
        }
    }

    private fun typeLetter(text: String, touch: TouchPoint, digit: Boolean = false, hyphen: Boolean = false) {
        lastAutocorrect = null
        connector.beginBatchEdit()
        try {
            if (composing.isNotEmpty() && composingCursor < composing.length) {
                // Typing in the middle of a re-opened word: plain insertion at the cursor.
                finishComposing()
                insertDirect(text)
                return
            }
            if (composing.isEmpty()) {
                phantomSpace = false
                if (selStart != selEnd && selStart >= 0) {
                    // The composing text replaces the selection.
                    selEnd = selStart
                } else if (!digit && cursorTouchesWordAfter()) {
                    insertDirect(text)
                    return
                }
                composingStart = selStart
                composingResumed = false
                // A word glued to a digit, a dot, a slash... ("2e", "file.txt", "a/b") is never autocorrected.
                val last = lastCharBefore()
                suppressAutocorrect = last != null && (last.isLetterOrDigit() || last in "./@_:\\#")
            }
            if (composingFromGesture) {
                composingFromGesture = false
                suppressAutocorrect = true
            }
            composing.append(text)
            repeat(text.length) { touches.add(if (it == 0) touch else TouchPoint.NONE) }
            composingCursor = composing.length
            composingModified = true
            connector.setComposingText(composing)
            expectCursor(if (composingStart >= 0) composingStart + composing.length else -1)
            if (composingStart >= 0) {
                selStart = composingStart + composing.length
                selEnd = selStart
            }
        } finally {
            connector.endBatchEdit()
        }
        if (!hyphen) shift.onLetterTyped()
        updateAutoCaps()
        requestSuggestions()
    }

    /** Inserts text directly (no composing), e.g. inside an existing word. */
    private fun insertDirect(text: String) {
        connector.commitText(text)
        mirrorAppend(text)
        advanceCursor(text.length)
        shift.onLetterTyped()
        updateAutoCaps()
        requestSuggestions()
    }

    private fun cursorTouchesWordAfter(): Boolean {
        val after = connector.getTextAfterCursor(1) ?: return false
        return after.isNotEmpty() && TextHelpers.isWordChar(after[0])
    }

    private fun typeApostrophe(touch: TouchPoint) {
        val apostrophe = if (settings.typographicApostrophe) "’" else "'"
        if (composing.isEmpty()) {
            if (phantomSpace && lastCharBefore() == ' ') {
                // "qu " (picked) + ' -> "qu'"
                connector.beginBatchEdit()
                deleteBeforeCursorTracked(1)
                phantomSpace = false
                commitAndTrack(apostrophe)
                connector.endBatchEdit()
            } else {
                commitLiteral(apostrophe)
            }
            return
        }
        if (composingCursor == composing.length && Tokenizer.isElisionPrefix(composing.toString())) {
            // Elision: "j" + ' -> commit "j'" as its own token and start a new word.
            lastAutocorrect = null
            val prev = previousTokens()
            val word = composing.toString() + apostrophe
            connector.beginBatchEdit()
            connector.commitText(word)
            commitComposingBookkeeping(word)
            connector.endBatchEdit()
            backend.onWordCommitted(
                CommitEvent(prev, Tokenizer.normalizeApostrophes(word), Tokenizer.normalizeApostrophes(word), false, false, learningAllowed()),
            )
            updateAutoCaps()
            requestSuggestions()
            return
        }
        // Part of the word (aujourd'hui, quelqu'un).
        typeLetter(apostrophe, touch, hyphen = true)
    }

    /** Commits arbitrary text at the cursor after finishing the composing word as typed. */
    fun commitLiteral(text: String) {
        if (field.isRawKeys) {
            sendRaw(text)
            return
        }
        lastAutocorrect = null
        forgetRevisionState()
        connector.beginBatchEdit()
        finishComposing()
        phantomSpace = false
        commitAndTrack(text)
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    private fun commitAndTrack(text: String) {
        connector.commitText(text)
        mirrorAppend(text)
        advanceCursor(text.length)
    }

    // ============================================================================== separators

    fun onSpace() {
        if (field.isRawKeys) {
            sendRaw(" ")
            return
        }
        typeSeparator(" ")
    }

    private fun typeSeparator(sep: String) {
        connector.beginBatchEdit()
        lastRevision = null
        val previousWord = lastWord
        lastWord = null
        val record = if (composing.isNotEmpty()) commitComposingForSeparator() else null
        if (record == null) lastAutocorrect = null
        var revision = previousWord?.let { revisePrevious(it) }
        // The word just committed ends its sentence or clause: its own second look, now.
        val boundary = segmentBoundary(sep)
        if (revision == null && boundary != null) revision = lastWord?.let { reviseLast(it, boundary) }
        val inserted = insertSeparator(sep)
        lastAutocorrect = record?.copy(insertedAfter = inserted)
        lastRevision = revision?.let { it.copy(tail = it.tail + inserted) }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    /**
     * Commits the composing word before a separator, applying the autocorrection when allowed.
     * @return the autocorrection record if the word was replaced.
     */
    private fun commitComposingForSeparator(): AutocorrectRecord? {
        if (composingCursor < composing.length) {
            finishComposing()
            return null
        }
        val typed = composing.toString()
        val prev = previousTokens()
        var final = typed
        var corrected = false
        var expanded = false
        if (separatorMayCorrect() && (!composingResumed || composingModified)) {
            val result = resultForCurrentWord() ?: backend.suggestNow(buildRequest(), SEPARATOR_WAIT_MS)
            val ac = result?.autoCorrection?.takeIf { autocorrectActive() || it.kind == SuggestionKind.SHORTCUT }
            if (ac != null && ac.kind != SuggestionKind.EMOJI && ac.text.isNotEmpty() &&
                Tokenizer.normalizeApostrophes(ac.text) != Tokenizer.normalizeApostrophes(typed)
            ) {
                final = withApostrophePref(ac.text)
                corrected = true
                expanded = ac.kind == SuggestionKind.SHORTCUT
            }
        }
        connector.commitText(final)
        commitComposingBookkeeping(final)
        backend.onWordCommitted(
            CommitEvent(
                previousTokens = prev,
                committed = Tokenizer.normalizeApostrophes(final),
                typed = Tokenizer.normalizeApostrophes(typed),
                wasAutoCorrected = corrected,
                wasPickedFromSuggestions = false,
                learningAllowed = learningAllowed(),
            ),
        )
        // Accents typed on purpose are never second-guessed (only completed: "mangé" -> "mangées").
        lastWord = WordRecord(final, prev, revisable = !expanded && typed.all { it.code < 0x80 })
        return if (corrected) AutocorrectRecord(typed, final, "") else null
    }

    /**
     * Second look at [previous] now that the word after it was just committed ("je vais mange
     * une" -> "manger"). Only when the two words are separated by a single space, so that the
     * replacement is unambiguous. Returns the revision applied, if any.
     */
    private fun revisePrevious(previous: WordRecord): RevisionRecord? {
        val current = lastWord ?: return null
        if (!previous.revisable || !settings.autocorrect || !field.autocorrectAllowed) return null
        val tailAfter = " " + current.text
        if (!before.endsWith(previous.text + tailAfter)) return null
        val start = before.length - previous.text.length - tailAfter.length
        if (start > 0 && before[start - 1].isLetterOrDigit()) return null
        val request = RevisionRequest(
            previous.previousTokens,
            Tokenizer.normalizeApostrophes(previous.text),
            listOf(Tokenizer.normalizeApostrophes(current.text)),
        )
        val revision = backend.reviseNow(request, SEPARATOR_WAIT_MS) ?: return null
        val replacement = withApostrophePref(revision.replacement)
        if (replacement == previous.text || !previous.revisable && !replacement.startsWith(previous.text)) return null
        replaceBeforeCursor(previous.text.length + tailAfter.length, replacement + tailAfter)
        // The current word now follows the replacement.
        lastWord = current.copy(previousTokens = previous.previousTokens + Tokenizer.normalizeApostrophes(replacement))
        return RevisionRecord(previous.text, replacement, tailAfter)
    }

    /**
     * Second look at [word], just committed by a punctuation mark that ends its sentence or clause
     * ([boundary]: `<s>` or `<c>`), before the mark is inserted ("elles sont parti." -> "parties").
     */
    private fun reviseLast(word: WordRecord, boundary: String): RevisionRecord? {
        if (!settings.autocorrect || !field.autocorrectAllowed || !before.endsWith(word.text)) return null
        val start = before.length - word.text.length
        if (start > 0 && before[start - 1].isLetterOrDigit()) return null
        val request = RevisionRequest(word.previousTokens, Tokenizer.normalizeApostrophes(word.text), listOf(boundary))
        val revision = backend.reviseNow(request, SEPARATOR_WAIT_MS) ?: return null
        val replacement = withApostrophePref(revision.replacement)
        if (replacement == word.text || !word.revisable && !replacement.startsWith(word.text)) return null
        replaceBeforeCursor(word.text.length, replacement)
        lastWord = null
        return RevisionRecord(word.text, replacement, "")
    }

    /** The segment start that [sep] opens (`<s>` after . ! ? …, `<c>` after , ; :), or null. */
    private fun segmentBoundary(sep: String): String? = when (sep) {
        ".", "!", "?", "…" -> Tokenizer.SENTENCE_START
        ",", ";", ":" -> Tokenizer.CLAUSE_START
        else -> null
    }

    private fun forgetRevisionState() {
        lastWord = null
        lastRevision = null
    }

    /** Replaces the last [length] chars before the cursor by [text]. */
    private fun replaceBeforeCursor(length: Int, text: String) {
        connector.deleteSurroundingText(length, 0)
        mirrorDelete(length)
        if (selStart >= 0) {
            selStart -= length
            selEnd = selStart
        }
        commitAndTrack(text)
    }

    /** Backspace right after a second look: restores the original word. */
    private fun undoRevision(r: RevisionRecord) {
        replaceBeforeCursor(r.replacement.length + r.tail.length, r.original + r.tail)
        backend.onAutocorrectReverted(Tokenizer.normalizeApostrophes(r.original), Tokenizer.normalizeApostrophes(r.replacement))
    }

    /** Updates mirror / cursor after the composing word was replaced by [committed] with commitText. */
    private fun commitComposingBookkeeping(committed: String) {
        mirrorAppend(committed)
        if (composingStart >= 0) {
            selStart = composingStart + committed.length
            selEnd = selStart
        }
        expectCursor(if (composingStart >= 0) selStart else -1)
        resetComposingState()
    }

    private fun resultForCurrentWord(): SuggestionResult? =
        if (lastResultWord == composing.toString()) lastResult else null

    /**
     * Inserts a separator with smart spacing. Returns the exact text inserted after the previous
     * word (used to revert an autocorrection).
     */
    private fun insertSeparator(sep: String): String {
        val c = sep[0]
        val french = settings.frenchPunctuationSpacing && settings.language == "fr"
        if (c == ' ') return insertSpace()

        val absorbs = c in PHANTOM_ABSORBING
        val hadPhantom = phantomSpace && lastCharBefore() == ' '
        phantomSpace = false
        val sb = StringBuilder()
        if (hadPhantom && absorbs) {
            deleteBeforeCursorTracked(1)
        }
        val spacedMark = c in SPACED_MARKS && settings.language == "fr" && field.keyboardMode == KeyboardMode.TEXT
        if (c in NO_SPACE_BEFORE || spacedMark && before.trimEnd { it == ' ' }.lastOrNull()?.let { it in SPACED_MARKS } == true) {
            dropSpacesBeforeMark()
        }
        val prev = lastCharBefore()
        if (spacedMark && !french) {
            // "Quoi ?!": a space before the first mark only.
            if (prev != null && !prev.isWhitespace() && !TextHelpers.isSpace(prev) && prev !in SPACED_MARKS && prev !in OPENING_MARKS) sb.append(' ')
            sb.append(c)
        } else if (french && c in FRENCH_SPACED) {
            if (prev == ' ') {
                deleteBeforeCursorTracked(1)
                sb.append(TextHelpers.NNBSP)
            } else if (prev != null && (prev.isLetter() || prev == '»' || prev == ')' || prev == '"')) {
                sb.append(TextHelpers.NNBSP)
            }
            sb.append(c)
        } else if (french && c == '»') {
            if (prev == ' ') {
                deleteBeforeCursorTracked(1)
                sb.append(TextHelpers.NBSP)
            } else if (prev != null && !TextHelpers.isSpace(prev) && prev != '\n') {
                sb.append(TextHelpers.NBSP)
            }
            sb.append(c)
        } else if (french && c == '«') {
            sb.append(c).append(TextHelpers.NBSP)
        } else {
            sb.append(c)
        }
        if (hadPhantom && absorbs && c in SPACE_AFTER) {
            sb.append(' ')
            phantomSpace = true
        } else if (settings.autoSpaceAfterPunctuation && field.keyboardMode == KeyboardMode.TEXT && c in AUTO_SPACE_AFTER) {
            sb.append(' ')
            phantomSpace = true
        }
        val text = sb.toString()
        commitAndTrack(text)
        return text
    }

    /** "Salut ," -> "Salut,": also removes the spaces typed by hand, except at the start of a line. */
    private fun dropSpacesBeforeMark() {
        if (field.keyboardMode != KeyboardMode.TEXT || selStart != selEnd) return
        val n = before.length - before.trimEnd { it == ' ' }.length
        val previous = lastCharBefore(n)
        if (n == 0 || previous == null || previous == '\n') return
        deleteBeforeCursorTracked(n)
    }

    /**
     * "3." + auto space + "5" -> "3.5": a digit right after the space added behind a mark that
     * follows a digit (decimals, times, thousands) removes that space.
     */
    private fun dropAutoSpaceInNumber() {
        if (!settings.autoSpaceAfterPunctuation || !phantomSpace || composing.isNotEmpty()) return
        if (lastCharBefore() != ' ' || lastCharBefore(1)?.let { it in ".,:" } != true) return
        if (lastCharBefore(2)?.isDigit() != true) return
        deleteBeforeCursorTracked(1)
        phantomSpace = false
    }

    private fun insertSpace(): String {
        val now = clock()
        val prev = lastCharBefore()
        if (settings.doubleSpacePeriod && prev == ' ' && (phantomSpace || now - lastSpaceTime < DOUBLE_SPACE_MS)) {
            val beforeSpace = lastCharBefore(1)
            if (beforeSpace != null && (beforeSpace.isLetterOrDigit() || beforeSpace in "»)\"'’")) {
                deleteBeforeCursorTracked(1)
                phantomSpace = false
                lastSpaceTime = Long.MIN_VALUE / 2
                commitAndTrack(". ")
                return ". "
            }
        }
        if (phantomSpace && prev == ' ') {
            // The space is already there (added after a suggestion): don't double it.
            phantomSpace = false
            lastSpaceTime = now
            return ""
        }
        phantomSpace = false
        lastSpaceTime = now
        commitAndTrack(" ")
        return " "
    }

    fun onEnter() {
        if (field.isRawKeys) {
            connector.sendKey(KeyEvent.KEYCODE_ENTER)
            return
        }
        connector.beginBatchEdit()
        val record = if (composing.isNotEmpty()) commitComposingForSeparator() else null
        if (phantomSpace && lastCharBefore() == ' ') {
            deleteBeforeCursorTracked(1)
        }
        phantomSpace = false
        lastAutocorrect = null
        forgetRevisionState()
        when (field.enterAction) {
            EnterAction.NEWLINE -> {
                commitAndTrack("\n")
                lastAutocorrect = record?.copy(insertedAfter = "\n")
            }
            EnterAction.ENTER_KEY -> connector.sendKey(KeyEvent.KEYCODE_ENTER)
            else -> connector.performEditorAction(field.enterAction.imeAction)
        }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    // ============================================================================== deletion

    /** Backspace. [repeat] is true for auto-repeat events (no autocorrect revert then). */
    fun onDelete(repeat: Boolean = false) {
        if (field.isRawKeys) {
            connector.sendKey(KeyEvent.KEYCODE_DEL)
            return
        }
        phantomSpace = false
        lastSpaceTime = Long.MIN_VALUE / 2
        lastWord = null
        val revision = lastRevision
        lastRevision = null
        if (!repeat && revision != null && composing.isEmpty() && selStart == selEnd &&
            before.endsWith(revision.replacement + revision.tail)
        ) {
            // The autocorrection of the word after it (if any) can still be undone next.
            connector.beginBatchEdit()
            undoRevision(revision)
            connector.endBatchEdit()
            updateAutoCaps()
            requestSuggestions()
            return
        }
        val record = lastAutocorrect
        lastAutocorrect = null
        connector.beginBatchEdit()
        try {
            if (!repeat && record != null && before.endsWith(record.corrected + record.insertedAfter) && composing.isEmpty()) {
                revertAutocorrect(record)
                return
            }
            if (selStart >= 0 && selEnd > selStart) {
                finishComposing()
                connector.commitText("")
                selEnd = selStart
                expectCursor(selStart)
                return
            }
            if (composing.isNotEmpty()) {
                if (composingCursor < composing.length) {
                    finishComposing()
                    deleteBeforeCursor()
                    return
                }
                if (composingFromGesture) {
                    composing.setLength(0)
                    touches.clear()
                } else {
                    val n = TextHelpers.lastGraphemeLength(composing).coerceAtLeast(1)
                    composing.setLength(composing.length - n)
                    repeat(n) { if (touches.isNotEmpty()) touches.removeAt(touches.size - 1) }
                }
                composingCursor = composing.length
                composingModified = true
                if (composing.isEmpty()) {
                    connector.commitText("")
                    val start = composingStart
                    resetComposingState()
                    if (start >= 0) { selStart = start; selEnd = start }
                    expectCursor(start)
                } else {
                    connector.setComposingText(composing)
                    if (composingStart >= 0) {
                        selStart = composingStart + composing.length
                        selEnd = selStart
                    }
                    expectCursor(if (composingStart >= 0) selStart else -1)
                }
                return
            }
            deleteBeforeCursor()
        } finally {
            connector.endBatchEdit()
            updateAutoCaps()
            requestSuggestions()
        }
    }

    private fun deleteBeforeCursor() {
        if (before.isEmpty()) {
            if (beforeIsFieldStart || selStart == 0) return // Empty field: nothing to delete.
            connector.sendKey(KeyEvent.KEYCODE_DEL)
            if (selStart > 0) {
                selStart--; selEnd = selStart
                expectCursor(selStart)
            }
            return
        }
        val tail = before.subSequence((before.length - 32).coerceAtLeast(0), before.length)
        val n = TextHelpers.lastGraphemeLength(tail).coerceAtLeast(1)
        connector.deleteSurroundingText(n, 0)
        mirrorDelete(n)
        if (selStart >= 0) {
            selStart -= n
            selEnd = selStart
        }
        expectCursor(selStart)
        // Deleting back into a word re-opens it so that suggestions show up for it.
        val last = lastCharBefore()
        if (last != null && last.isLetter()) maybeReopenWordAtCursor()
    }

    private fun revertAutocorrect(record: AutocorrectRecord) {
        val removeLen = record.corrected.length + record.insertedAfter.length
        connector.deleteSurroundingText(removeLen, 0)
        mirrorDelete(removeLen)
        if (selStart >= 0) {
            selStart -= removeLen
            selEnd = selStart
        }
        // A plain space is consumed by the undo (like Gboard): the typed word is restored and
        // re-opened, so typing a space keeps it as-is (the engine no longer corrects it) and the
        // user never ends up with a double space. Punctuation separators are kept.
        val consumeSeparator = record.insertedAfter.isBlank()
        val restored = if (consumeSeparator) record.typed else record.typed + record.insertedAfter
        val prev = if (consumeSeparator) emptyList() else previousTokens()
        connector.commitText(restored)
        mirrorAppend(restored)
        advanceCursor(restored.length)
        backend.onAutocorrectReverted(
            Tokenizer.normalizeApostrophes(record.typed),
            Tokenizer.normalizeApostrophes(record.corrected),
        )
        if (consumeSeparator) {
            // Re-opened: its commit is reported when the user moves on.
            maybeReopenWordAtCursor()
        } else {
            val word = Tokenizer.normalizeApostrophes(record.typed)
            backend.onWordCommitted(CommitEvent(prev, word, word, false, false, learningAllowed()))
        }
    }

    /** Deletes the word before the cursor (accelerated backspace repeat). */
    fun onDeleteWord() {
        if (field.isRawKeys) {
            connector.sendKey(KeyEvent.KEYCODE_DEL)
            return
        }
        phantomSpace = false
        lastAutocorrect = null
        forgetRevisionState()
        connector.beginBatchEdit()
        if (composing.isNotEmpty() && composingCursor == composing.length) {
            // Drop the whole composing word.
            connector.commitText("")
            val start = composingStart
            resetComposingState()
            if (start >= 0) { selStart = start; selEnd = start }
            expectCursor(start)
        } else {
            finishComposing()
            val n = TextHelpers.previousWordDeleteLength(before)
            if (n > 0) {
                connector.deleteSurroundingText(n, 0)
                mirrorDelete(n)
                if (selStart >= 0) { selStart -= n; selEnd = selStart }
                expectCursor(selStart)
            } else if (!beforeIsFieldStart) {
                connector.sendKey(KeyEvent.KEYCODE_DEL)
            }
        }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    // ============================================================================== backspace swipe

    /** Backspace swipe: selects the [words] words before the cursor (0 = restore the cursor). */
    fun selectWordsBackward(words: Int) {
        if (field.isRawKeys) return
        if (swipeSelectionOrigin < 0) {
            finishComposing()
            phantomSpace = false
            lastAutocorrect = null
            forgetRevisionState()
            if (selStart < 0) return
            swipeSelectionOrigin = selStart
        }
        val len = TextHelpers.wordsBackLength(before, words).coerceAtMost(swipeSelectionOrigin)
        swipeSelectionLength = len
        connector.setSelection(swipeSelectionOrigin - len, swipeSelectionOrigin)
    }

    /** End of the backspace swipe: deletes the selected words (if any). */
    fun endBackspaceSwipe() {
        if (swipeSelectionOrigin < 0) return
        val origin = swipeSelectionOrigin
        val len = swipeSelectionLength
        swipeSelectionOrigin = -1
        swipeSelectionLength = 0
        if (len > 0) {
            connector.beginBatchEdit()
            connector.setSelection(origin - len, origin)
            connector.commitText("")
            connector.endBatchEdit()
        } else {
            connector.setSelection(origin, origin)
        }
        // The resulting onUpdateSelection is handled as an external change (mirror reload).
    }

    // ============================================================================== cursor moves

    fun setCursorGestureActive(active: Boolean) {
        cursorGestureActive = active
        if (!active && selStart == selEnd && selStart >= 0 && composing.isEmpty()) {
            maybeReopenWordAtCursor()
            requestSuggestions()
        }
    }

    /** Moves the cursor by [delta] characters (space-bar swipe). */
    fun moveCursor(delta: Int) {
        if (delta == 0) return
        if (composing.isNotEmpty()) finishComposing()
        phantomSpace = false
        lastAutocorrect = null
        forgetRevisionState()
        if (field.isRawKeys || selStart < 0) {
            val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(kotlin.math.abs(delta)) { connector.sendKey(code) }
            return
        }
        val pos = selEnd.coerceAtLeast(selStart)
        val target = if (delta < 0) {
            var t = selStart
            var steps = -delta
            while (steps > 0 && t > 0) {
                val idx = before.length - (selStart - t) - 1
                t -= if (idx >= 1 && Character.isLowSurrogate(before[idx]) && Character.isHighSurrogate(before[idx - 1])) 2 else 1
                steps--
            }
            t.coerceAtLeast(0)
        } else {
            val after = connector.getTextAfterCursor(delta + 1) ?: return
            var t = 0
            var steps = delta
            while (steps > 0 && t < after.length) {
                t += if (t + 1 < after.length && Character.isHighSurrogate(after[t]) && Character.isLowSurrogate(after[t + 1])) 2 else 1
                steps--
            }
            pos + t
        }
        if (target == selStart && target == selEnd) return
        connector.setSelection(target, target)
    }

    // ============================================================================== suggestions

    /** The user tapped a suggestion of the strip. */
    fun pickSuggestion(s: Suggestion) {
        if (field.isRawKeys) return
        lastAutocorrect = null
        lastRevision = null
        lastWord = null
        val prev = previousTokens()
        val typed = composing.toString()
        connector.beginBatchEdit()
        if (s.kind == SuggestionKind.EMOJI) {
            if (composing.isNotEmpty()) {
                finishComposing()
                if (lastCharBefore()?.let { TextHelpers.isSpace(it) } != true) commitAndTrack(" ")
            }
            phantomSpace = false
            commitAndTrack(s.text)
            commitAndTrack(" ")
            phantomSpace = true
            connector.endBatchEdit()
            updateAutoCaps()
            requestSuggestions()
            return
        }
        var text = withApostrophePref(s.text)
        if (composing.isNotEmpty()) {
            connector.commitText(text)
            commitComposingBookkeeping(text)
        } else {
            if (phantomSpace && lastCharBefore() == ' ') {
                // keep it: the prediction follows the space
            } else if (needsSpaceBeforePrediction()) {
                text = " $text"
            }
            phantomSpace = false
            commitAndTrack(text)
        }
        backend.onWordCommitted(
            CommitEvent(
                previousTokens = prev,
                committed = Tokenizer.normalizeApostrophes(s.text),
                typed = Tokenizer.normalizeApostrophes(typed.ifEmpty { s.text }),
                wasAutoCorrected = false,
                wasPickedFromSuggestions = true,
                learningAllowed = learningAllowed(),
            ),
        )
        val endsWithApostrophe = s.text.endsWith('\'') || s.text.endsWith('’')
        phantomSpace = false
        if (!endsWithApostrophe && settings.autoSpaceAfterSuggestion) {
            val after = connector.getTextAfterCursor(1)
            if (after.isNullOrEmpty() || !TextHelpers.isSpace(after[0])) {
                commitAndTrack(" ")
                phantomSpace = true
            }
        }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    private fun needsSpaceBeforePrediction(): Boolean {
        val last = lastCharBefore() ?: return false
        if (TextHelpers.isSpace(last) || last == '\n') return false
        return last !in "'’(«\"-/[{¿¡@#"
    }

    /** Removes a word (long-press on a suggestion, after confirmation). */
    fun blacklist(word: String) {
        backend.blacklistWord(Tokenizer.normalizeApostrophes(word))
        lastResultWord = null
        requestSuggestions()
    }

    /** Gesture typing: decodes the trace and inserts the best candidate. */
    fun onGesture(points: List<TouchPoint>, times: List<Long>) {
        if (field.isRawKeys || points.size < 2) return
        val request = GestureRequest(
            previousTokens = previousTokensForGesture(),
            points = points,
            timesMillis = times,
            capsMode = if (shift.state == ShiftState.LOCKED) CapsMode.ALL else if (shift.state.isUpper) CapsMode.FIRST_LETTER else CapsMode.NONE,
            maxSuggestions = 5,
        )
        val mySeq = ++seq
        backend.decodeGesture(request) { result ->
            if (mySeq == seq) applyGestureResult(result)
        }
    }

    private fun previousTokensForGesture(): List<String> {
        val text = if (composing.isNotEmpty()) before.toString() + composing + " " else before.toString()
        return Tokenizer.previousTokens(text)
    }

    private fun applyGestureResult(result: SuggestionResult) {
        val best = result.suggestions.firstOrNull { it.kind != SuggestionKind.EMOJI } ?: return
        lastAutocorrect = null
        forgetRevisionState()
        connector.beginBatchEdit()
        if (composing.isNotEmpty()) {
            val record = commitComposingForSeparatorNoCorrection()
            if (record) commitAndTrack(" ")
        }
        val last = lastCharBefore()
        if (last != null && !TextHelpers.isSpace(last) && last != '\n' && last !in "'’(«\"-/[{") {
            commitAndTrack(" ")
        }
        phantomSpace = false
        composingStart = selStart
        val word = withApostrophePref(best.text)
        composing.append(word)
        repeat(word.length) { touches.add(TouchPoint.NONE) }
        composingCursor = composing.length
        composingFromGesture = true
        composingResumed = false
        composingModified = false
        suppressAutocorrect = true
        connector.setComposingText(composing)
        if (composingStart >= 0) {
            selStart = composingStart + composing.length
            selEnd = selStart
        }
        expectCursor(if (composingStart >= 0) selStart else -1)
        connector.endBatchEdit()
        shift.onLetterTyped()
        updateAutoCaps()
        lastResult = result
        lastResultWord = composing.toString()
        listener?.onSuggestions(SuggestionsUpdate(composing.toString(), result, autocorrectActive = false, enabled = true, fromGesture = true))
    }

    /** Commits the composing word as typed (gesture follow-up). Returns true if something was committed. */
    private fun commitComposingForSeparatorNoCorrection(): Boolean {
        if (composing.isEmpty()) return false
        val prev = previousTokens()
        val word = composing.toString()
        connector.finishComposingText()
        commitComposingBookkeeping(word)
        backend.onWordCommitted(CommitEvent(prev, Tokenizer.normalizeApostrophes(word), Tokenizer.normalizeApostrophes(word), false, true, learningAllowed()))
        return true
    }

    private fun suggestionsEnabled(): Boolean = settings.showSuggestions && field.suggestionsAllowed && !field.isRawKeys

    private fun autocorrectActive(): Boolean =
        separatorMayCorrect() && composing.none { it.isDigit() }

    /** Also true for words with digits, that only the user's shortcuts replace ("a2"). */
    private fun separatorMayCorrect(): Boolean =
        settings.autocorrect && field.autocorrectAllowed && !suppressAutocorrect && !composingFromGesture

    private fun learningAllowed(): Boolean = settings.learning && field.learningAllowed

    private fun buildRequest(): SuggestionRequest = SuggestionRequest(
        previousTokens = previousTokens(),
        composing = TypedWord(Tokenizer.normalizeApostrophes(composing.toString()), touches.toList()),
        capsMode = capsModeForRequest(),
        maxSuggestions = MAX_SUGGESTIONS,
        learningAllowed = learningAllowed(),
    )

    /** Asks the engine for suggestions for the current state (asynchronous, stale results dropped). */
    fun requestSuggestions() {
        val mySeq = ++seq
        if (!suggestionsEnabled()) {
            listener?.onSuggestions(SuggestionsUpdate.NONE)
            return
        }
        val typed = composing.toString()
        if (composingFromGesture) return
        if (typed.isEmpty() && (!settings.nextWordPrediction || selStart != selEnd)) {
            lastResult = null
            lastResultWord = null
            listener?.onSuggestions(SuggestionsUpdate("", SuggestionResult.EMPTY, false, enabled = true, contextEmpty = before.isEmpty()))
            return
        }
        val request = buildRequest()
        val hasDigit = typed.any { it.isDigit() }
        backend.suggest(request) { answer ->
            if (mySeq != seq) return@suggest
            // A word with digits has nothing to suggest but a shortcut.
            val result = if (hasDigit && answer.suggestions.none { it.kind == SuggestionKind.SHORTCUT }) SuggestionResult.EMPTY else answer
            lastResult = result
            lastResultWord = typed
            listener?.onSuggestions(
                SuggestionsUpdate(
                    typed = typed,
                    result = result,
                    autocorrectActive = typed.isNotEmpty() && separatorMayCorrect() && (!composingResumed || composingModified) &&
                        result.autoCorrection?.let { Tokenizer.normalizeApostrophes(it.text) != Tokenizer.normalizeApostrophes(typed) } == true,
                    enabled = true,
                    contextEmpty = typed.isEmpty() && before.isBlank(),
                ),
            )
        }
    }

    private fun previousTokens(): List<String> = Tokenizer.previousTokens(before.toString())

    private fun capsModeForRequest(): CapsMode {
        if (shift.state == ShiftState.LOCKED) return CapsMode.ALL
        if (composing.isNotEmpty()) {
            val first = composing[0]
            if (!first.isUpperCase()) return CapsMode.NONE
            val letters = composing.filter { it.isLetter() }
            return if (letters.length >= 2 && letters.all { it.isUpperCase() }) CapsMode.ALL else CapsMode.FIRST_LETTER
        }
        return if (shift.state.isUpper) CapsMode.FIRST_LETTER else CapsMode.NONE
    }

    private fun withApostrophePref(s: String): String =
        if (settings.typographicApostrophe) s.replace('\'', '’') else s

    // ============================================================================== caps

    fun updateAutoCaps() {
        if (field.isRawKeys || !field.keyboardMode.let { it == dev.kiborde.keyboard.layout.KeyboardMode.TEXT }) {
            shift.setAuto(false)
            return
        }
        if (!settings.autoCapitalization || field.capsFlags == 0) {
            shift.setAuto(false)
            return
        }
        if (field.capsFlags and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) {
            shift.setAuto(true)
            return
        }
        if (composing.isNotEmpty() || selStart != selEnd) {
            shift.setAuto(false)
            return
        }
        shift.setAuto(TextHelpers.shouldCapitalize(before, field.capsFlags, beforeIsFieldStart))
    }

    // ============================================================================== shift passthrough

    fun onShiftDown() = shift.onShiftDown()
    fun onShiftUp() = shift.onShiftUp()
    fun onShiftLongPress() = shift.onShiftLongPress()

    // ============================================================================== external text (panels, voice)

    /** Text inserted by a panel (emoji, clipboard...): finishes the composing word first. */
    fun commitExternalText(text: String) {
        if (field.isRawKeys) {
            sendRaw(text)
            return
        }
        lastAutocorrect = null
        forgetRevisionState()
        connector.beginBatchEdit()
        finishComposing()
        phantomSpace = false
        commitAndTrack(text)
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    /** Live voice-recognition partial result shown as composing text. */
    fun setVoiceComposing(text: String) {
        lastAutocorrect = null
        forgetRevisionState()
        connector.beginBatchEdit()
        if (composing.isEmpty() && !composingFromGesture) {
            phantomSpace = false
            val last = lastCharBefore()
            if (last != null && !TextHelpers.isSpace(last) && last != '\n' && text.isNotEmpty()) commitAndTrack(" ")
            composingStart = selStart
        }
        composing.setLength(0)
        touches.clear()
        composing.append(text)
        repeat(text.length) { touches.add(TouchPoint.NONE) }
        composingCursor = composing.length
        composingFromGesture = true // behaves as a block: no autocorrect, delete as a whole
        connector.setComposingText(composing)
        if (composingStart >= 0) { selStart = composingStart + composing.length; selEnd = selStart }
        expectCursor(if (composingStart >= 0) selStart else -1)
        connector.endBatchEdit()
    }

    /** Final voice result: commits it followed by a space. */
    fun commitVoice(text: String) {
        setVoiceComposing(text)
        connector.beginBatchEdit()
        val word = composing.toString()
        connector.finishComposingText()
        commitComposingBookkeeping(word)
        if (word.isNotEmpty()) {
            commitAndTrack(" ")
            phantomSpace = true
        }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    fun cancelVoiceComposing() {
        if (composing.isNotEmpty() && composingFromGesture) {
            connector.commitText("")
            val start = composingStart
            resetComposingState()
            if (start >= 0) { selStart = start; selEnd = start }
            expectCursor(start)
            requestSuggestions()
        }
    }

    // ============================================================================== helpers

    /** Commits the composing word as typed (cursor moves, panels...). */
    fun finishComposing() {
        if (composing.isEmpty()) return
        connector.finishComposingText()
        mirrorAppend(composing.substring(0, composingCursor))
        resetComposingState()
    }

    private fun resetComposingState() {
        composing.setLength(0)
        touches.clear()
        composingCursor = 0
        composingStart = -1
        composingResumed = false
        composingModified = false
        composingFromGesture = false
        suppressAutocorrect = false
    }

    /** Re-opens the word touching the cursor as composing text (suggestions can then replace it). */
    private fun maybeReopenWordAtCursor() {
        if (!suggestionsEnabled() || composing.isNotEmpty() || selStart < 0 || selStart != selEnd) return
        if (before.isEmpty()) return
        val last = before.last()
        val after = connector.getTextAfterCursor(MAX_WORD) ?: ""
        if (!TextHelpers.isWordContinuation(last) && (after.isEmpty() || !TextHelpers.isWordContinuation(after[0]))) return
        val tail = before.subSequence((before.length - MAX_WORD).coerceAtLeast(0), before.length)
        val (b, a) = TextHelpers.wordAroundCursor(tail, after) ?: return
        if (b == 0 && a == 0) return
        val start = selStart - b
        val end = selStart + a
        if (start < 0) return
        val word = before.substring(before.length - b) + after.subSequence(0, a)
        connector.setComposingRegion(start, end)
        mirrorDelete(b)
        composing.append(word)
        repeat(word.length) { touches.add(TouchPoint.NONE) }
        composingCursor = b
        composingStart = start
        composingResumed = true
        composingModified = false
    }

    private fun sendRaw(text: String) {
        for (ch in text) {
            when {
                ch == '\n' -> connector.sendKey(KeyEvent.KEYCODE_ENTER)
                ch in '0'..'9' -> connector.sendKey(KeyEvent.KEYCODE_0 + (ch - '0'))
                else -> connector.commitText(ch.toString())
            }
        }
    }

    companion object {
        const val MIRROR_RELOAD = 1000
        const val MIRROR_MAX = 1000
        const val MAX_WORD = 48
        const val MAX_SUGGESTIONS = 5
        const val DOUBLE_SPACE_MS = 450L
        const val SEPARATOR_WAIT_MS = 80L

        /** Punctuation that pulls a phantom space after itself ("mot ." -> "mot. "). */
        private const val PHANTOM_ABSORBING = ".,!?:;)]}»…"

        /** Of those, the ones followed by a space. */
        private const val SPACE_AFTER = ".,!?:;)]}»…"

        /** Marks followed by an automatic space when [TypingSettings.autoSpaceAfterPunctuation] is on. */
        private const val AUTO_SPACE_AFTER = ".,!?:;…"

        /** Marks always stuck to the word before them. */
        private const val NO_SPACE_BEFORE = ",."

        /** French: a space before these, except after another one of them. */
        private const val SPACED_MARKS = "?!"
        private const val OPENING_MARKS = "([{«¿¡"

        /** French typography: narrow no-break space before these. */
        private const val FRENCH_SPACED = "?!;:"
    }
}
