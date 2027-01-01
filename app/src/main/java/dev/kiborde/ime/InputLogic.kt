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
    val autoSpaceAfterPunctuation: Boolean = true,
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
 * The text around the cursor is tracked by [FieldText], which also tells the (possibly late)
 * reports of our own edits from the moves of the user; the spacing rules are in [SmartPunctuation].
 */
class InputLogic(
    private val connector: TextConnector,
    private val backend: SuggestionBackend,
    private val clock: () -> Long,
) {
    interface Listener {
        fun onSuggestions(update: SuggestionsUpdate)
        fun onShiftStateChanged(state: ShiftState)
        /** The cursor moved away from the phrase being dictated: the rest would land elsewhere. */
        fun onVoiceInterrupted() = Unit
    }

    var listener: Listener? = null
    var settings = TypingSettings()

    val shift = ShiftController(clock).apply { onChange = { listener?.onShiftStateChanged(it) } }

    var field: FieldConfig = FieldConfig.DEFAULT
        private set

    // ----------------------------------------------------------------------------- text and cursor
    /** The app's text as far as it is known here, and every edit of it outside the composing word. */
    private val doc = FieldText(connector)
    private val before: StringBuilder get() = doc.before
    val selStart: Int get() = doc.selStart
    val selEnd: Int get() = doc.selEnd

    // ----------------------------------------------------------------------------- composing word
    private val composing = StringBuilder()
    private val touches = ArrayList<TouchPoint>()

    /** Offset of the cursor inside the composing word (== length unless the word was re-opened mid-word). */
    private var composingCursor = 0

    /** Absolute start of the composing word, -1 when unknown. */
    private var composingStart = -1

    /** The composing word was re-opened from existing text (no autocorrect unless edited). */
    private var composingResumed = false

    /** The automatic space before the composing letter was removed: ":" + "D" may be a smiley. */
    private var composingMaybeSmiley = false
    private var composingModified = false

    /** The composing word follows a period and its automatic space: "exemple. " + "com". */
    private var composingAfterAutoPeriod = false
    private var composingFromGesture = false

    /** Live dictation: the composing text is the whole phrase heard so far. */
    private var composingFromVoice = false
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

    /** Text before the cursor when the backspace swipe started: the selection moves the cursor. */
    private var swipeText = ""

    /** Smart spacing, double-space period, typographic apostrophes: prose fields only. */
    private val smartTyping: Boolean get() = this.field.smartTyping

    val composingText: String get() = composing.toString()
    val textBeforeCursorMirror: String get() = before.toString() + composing.substring(0, composingCursor)

    // ============================================================================== lifecycle

    /** A field got the focus: its cursor, as the app declares it. Later moves are tracked here. */
    fun setInitialSelection(start: Int, end: Int) {
        doc.forgetExpected()
        doc.setSelection(start, end)
    }

    /**
     * The keyboard is shown for the field [config].
     * [restarting]: same field as before, whose text or type the app has just changed.
     */
    fun startInput(config: FieldConfig, restarting: Boolean = false) {
        field = config
        // The app may restart the input on the same text, with a word still being composed.
        connector.finishComposingText()
        resetComposingState()
        doc.forgetExpected()
        lastAutocorrect = null
        forgetRevisionState()
        phantomSpace = false
        lastSpaceTime = Long.MIN_VALUE / 2
        swipeSelectionOrigin = -1
        cursorGestureActive = false
        if (!restarting || shift.state != ShiftState.LOCKED) shift.reset()
        reloadText()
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
        when (doc.acknowledge(newSelStart, newSelEnd)) {
            FieldText.Report.EXPECTED, FieldText.Report.UNCHANGED -> return
            FieldText.Report.FIRST_KNOWN -> {
                if (composing.isNotEmpty()) composingStart = doc.selStart - composingCursor
                return
            }
            FieldText.Report.EXTERNAL -> Unit
        }
        // External change: the user moved the cursor, or the app edited the text.
        doc.forgetExpected()
        doc.setSelection(newSelStart, newSelEnd)
        val dictating = composingFromVoice
        if (composing.isNotEmpty()) {
            reportWordSentByTheApp()
            connector.finishComposingText()
            resetComposingState()
        }
        if (dictating) listener?.onVoiceInterrupted()
        phantomSpace = false
        lastAutocorrect = null
        forgetRevisionState()
        lastSpaceTime = Long.MIN_VALUE / 2
        reloadText()
        if (!cursorGestureActive && swipeSelectionOrigin < 0 && !doc.hasSelection) maybeReopenWordAtCursor()
        updateAutoCaps()
        requestSuggestions()
    }

    /**
     * The app's own Send button empties the field under the last word, which never got a separator:
     * it is a word of the user like the others, unless the engine sees a mistake in it.
     */
    private fun reportWordSentByTheApp() {
        if (doc.selStart != 0 || doc.hasSelection || !composingModified) return
        if (composingCursor < composing.length || resultForCurrentWord()?.autoCorrection != null) return
        if (!connector.getTextAfterCursor(1).isNullOrEmpty()) return
        val word = Tokenizer.normalizeApostrophes(composing.toString())
        backend.onWordCommitted(CommitEvent(previousTokens(), word, word, false, false, learningAllowed()))
    }

    /** Re-reads the text before the cursor from the editor (after external changes). */
    fun reloadText() {
        forgetRevisionState()
        doc.reload()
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
            if (composing.isNotEmpty() && composingCursor < composing.length || composingFromVoice) {
                // Typing in the middle of a re-opened word: plain insertion at the cursor.
                val beforeWord = composingCursor == 0 && !composingFromVoice && text[0].isLetter()
                finishComposing()
                if (!beforeWord) {
                    insertDirect(text)
                    return
                }
            }
            if (composing.isEmpty()) {
                if (!digit && !doc.hasSelection && isInsideWord()) {
                    phantomSpace = false
                    insertDirect(text)
                    return
                }
                startWord(text[0])
            } else if (composingMaybeSmiley && !digit) {
                splitSmiley()
            }
            if (composingFromGesture) {
                composingFromGesture = false
                suppressAutocorrect = true
            }
            composing.append(text)
            repeat(text.length) { touches.add(if (it == 0) touch else TouchPoint.NONE) }
            composingCursor = composing.length
            composingModified = true
            showComposing()
        } finally {
            connector.endBatchEdit()
        }
        if (!hyphen) shift.onLetterTyped()
        updateAutoCaps()
        requestSuggestions()
    }

    /** The space before the cursor was added automatically. */
    private fun followsAutoSpace(): Boolean = phantomSpace && doc.charBefore() == ' '

    /** Prepares a new composing word, about to start with [first], at the cursor. */
    private fun startWord(first: Char) {
        composingAfterAutoPeriod = smartTyping && followsAutoSpace() && doc.charBefore(1) == '.' && doc.charBefore(2)?.isLetterOrDigit() == true
        composingResumed = false
        if (smartTyping && followsAutoSpace() && SmartPunctuation.isSmileyEyes(doc.charBefore(1)) && SmartPunctuation.isSmileyLetter(first)) {
            doc.delete(1)
            composingMaybeSmiley = true
        }
        phantomSpace = false
        composingStart = doc.selStart // The composing text replaces the selection, if any.
        // A word glued to a digit, a dot, a slash... ("2e", "file.txt", "a/b") is never autocorrected.
        val last = doc.charBefore()
        suppressAutocorrect = last != null && (last.isLetterOrDigit() || last in "./@_:\\#")
    }

    /** ":D" goes on as a word ("Exemple: Donc"): gives its automatic space back. */
    private fun splitSmiley() {
        connector.commitText("")
        doc.cursorAt(composingStart)
        doc.insert(" ")
        composingStart = doc.selStart
        composingMaybeSmiley = false
        suppressAutocorrect = false
    }

    /** Shows the composing word in the editor, with the cursor at its end. */
    private fun showComposing() {
        connector.setComposingText(composing)
        doc.cursorAt(if (composingStart >= 0) composingStart + composing.length else -1)
    }

    /** Removes the composing word from the editor. */
    private fun dropComposing() {
        connector.commitText("")
        val start = composingStart
        resetComposingState()
        doc.cursorAt(start)
    }

    /** Inserts text directly (no composing), e.g. inside an existing word. */
    private fun insertDirect(text: String) {
        doc.insert(text)
        shift.onLetterTyped()
        updateAutoCaps()
        requestSuggestions()
    }

    /** False right before a word ("Salut, |oui"): what is typed there is a new word, corrected like any other. */
    private fun isInsideWord(): Boolean =
        doc.charBefore()?.let(TextHelpers::isWordContinuation) == true && cursorTouchesWordAfter()

    private fun cursorTouchesWordAfter(): Boolean {
        val after = connector.getTextAfterCursor(1) ?: return false
        return after.isNotEmpty() && TextHelpers.isWordChar(after[0])
    }

    private fun typeApostrophe(touch: TouchPoint) {
        val apostrophe = if (settings.typographicApostrophe && smartTyping) "’" else "'"
        if (composing.isEmpty()) {
            if (followsAutoSpace()) {
                // "qu " (picked) + ' -> "qu'"
                connector.beginBatchEdit()
                doc.delete(1)
                phantomSpace = false
                doc.insert(apostrophe)
                connector.endBatchEdit()
            } else {
                commitLiteral(apostrophe)
            }
            return
        }
        if (composingMaybeSmiley) {
            connector.beginBatchEdit()
            splitSmiley()
            showComposing()
            connector.endBatchEdit()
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
        doc.insert(text)
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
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
        val record = if (composing.isNotEmpty()) commitComposingForSeparator(sep[0]) else null
        if (record == null) lastAutocorrect = null
        val revision = secondLook(previousWord, segmentBoundary(sep))
        val inserted = insertSeparator(sep)
        lastAutocorrect = record?.copy(insertedAfter = inserted)
        lastRevision = revision?.let { it.copy(tail = it.tail + inserted) }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    /**
     * The words that the separator just typed lets us judge: the one before the word it ends
     * ([previousWord]) and, when it closes a sentence or clause ([boundary]), that word itself.
     */
    private fun secondLook(previousWord: WordRecord?, boundary: String?): RevisionRecord? {
        previousWord?.let { revisePrevious(it) }?.let { return it }
        return if (boundary == null) null else lastWord?.let { reviseLast(it, boundary) }
    }

    /**
     * Commits the composing word before the separator [sep], applying the autocorrection when allowed.
     * @return the autocorrection record if the word was replaced.
     */
    private fun commitComposingForSeparator(sep: Char): AutocorrectRecord? {
        if (composingMaybeSmiley) {
            finishComposing()
            return null
        }
        if (composingCursor < composing.length) {
            finishComposing()
            return null
        }
        if (composingFromVoice) {
            finishComposing()
            return null
        }
        // "in|utile" sent as is: the start of a longer word, not a word of its own.
        if (sep == '\n' && field.enterAction != EnterAction.NEWLINE && cursorTouchesWordAfter()) {
            finishComposing()
            return null
        }
        val typed = composing.toString()
        if (composingAfterAutoPeriod && (sep == '@' || SmartPunctuation.endsDomain(typed))) {
            joinToPrevious()
            return null
        }
        val prev = previousTokens()
        var final = typed
        var corrected = false
        var expanded = false
        // "moi@": the word before an "@" is a name of the user's, not a word to correct.
        if (sep != '@' && separatorMayCorrect() && (!composingResumed || composingModified)) {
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
        // "2eme", "file.txt", "@paul92": the end of something else, not a word to learn.
        val glued = doc.charBefore().let { it != null && (it.isLetterOrDigit() || it in "./@_:\\#") }
        connector.commitText(final)
        commitComposingBookkeeping(final)
        backend.onWordCommitted(
            CommitEvent(
                previousTokens = prev,
                committed = Tokenizer.normalizeApostrophes(final),
                typed = Tokenizer.normalizeApostrophes(typed),
                wasAutoCorrected = corrected,
                wasPickedFromSuggestions = false,
                learningAllowed = learningAllowed() && !glued,
            ),
        )
        // Accents typed on purpose are never second-guessed (only completed: "mangé" -> "mangées").
        lastWord = WordRecord(final, prev, revisable = !expanded && typed.all { it.code < 0x80 })
        return if (corrected) AutocorrectRecord(typed, final, "") else null
    }

    /** "exemple. Com " -> "exemple.com ", "jean. Dupont@" -> "jean.dupont@": an address, not a sentence. */
    private fun joinToPrevious() {
        val word = composing.toString().lowercase()
        dropComposing()
        doc.replace(1, word)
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
        // "il c'est trompé": the elision glued to the word changes with it.
        val elision = if (revision.elision == null) "" else previous.previousTokens.last()
        if (start < elision.length) return null
        val original = before.substring(start - elision.length, start) + previous.text
        val replacement = withApostrophePref(revision.elision.orEmpty() + revision.replacement)
        if (replacement == original) return null
        doc.replace(original.length + tailAfter.length, replacement + tailAfter)
        // The current word now follows the replacement.
        val kept = if (elision.isEmpty()) previous.previousTokens else previous.previousTokens.dropLast(1)
        lastWord = current.copy(previousTokens = kept + Tokenizer.splitElisions(replacement))
        return RevisionRecord(original, replacement, tailAfter)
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
        // Accents typed on purpose are only completed ("mangé" -> "mangées").
        if (replacement == word.text || !word.revisable && !replacement.startsWith(word.text)) return null
        doc.replace(word.text.length, replacement)
        lastWord = null
        return RevisionRecord(word.text, replacement, "")
    }

    /** The segment start that [sep] opens (`<s>` after . ! ? …, `<c>` after , ; :), or null. */
    private fun segmentBoundary(sep: String): String? = when (sep) {
        ".", "!", "?", "…", "\n" -> Tokenizer.SENTENCE_START
        ",", ";", ":" -> Tokenizer.CLAUSE_START
        else -> null
    }

    private fun forgetRevisionState() {
        lastWord = null
        lastRevision = null
    }

    /** Backspace right after a second look: restores the original word. */
    private fun undoRevision(r: RevisionRecord) {
        doc.replace(r.replacement.length + r.tail.length, r.original + r.tail)
        reportRevert(r.original, r.replacement)
    }

    private fun reportRevert(typed: String, corrected: String) = backend.onAutocorrectReverted(
        Tokenizer.normalizeApostrophes(typed), Tokenizer.normalizeApostrophes(corrected), learningAllowed(),
    )

    /** Updates the known text after the composing word was replaced by [committed] with commitText. */
    private fun commitComposingBookkeeping(committed: String) {
        doc.append(committed)
        doc.cursorAt(if (composingStart >= 0) composingStart + committed.length else -1)
        resetComposingState()
        // The result belongs to that word in its context, not to the next one spelled the same.
        lastResultWord = null
    }

    private fun resultForCurrentWord(): SuggestionResult? =
        if (lastResultWord == composing.toString()) lastResult else null

    /**
     * Inserts a separator with smart spacing. Returns the exact text inserted after the previous
     * word (used to revert an autocorrection).
     */
    private fun insertSeparator(sep: String): String {
        val c = sep[0]
        if (c == ' ') return insertSpace()
        val autoSpaced = smartTyping && followsAutoSpace()
        phantomSpace = false
        if (autoSpaced && SmartPunctuation.isSmileyEyes(doc.charBefore(1)) && SmartPunctuation.isSmileyMouth(c)) {
            doc.replace(1, sep)
            return sep
        }
        val french = settings.language == "fr"
        val absorbed = autoSpaced && SmartPunctuation.absorbsAutoSpace(c, doc.charBefore(1), french)
        if (absorbed) doc.delete(1)
        if (!smartTyping) {
            doc.insert(sep)
            return sep
        }
        if (SmartPunctuation.isInsideAddress(doc.lastToken(), c)) {
            doc.insert(sep)
            return sep
        }
        val sb = StringBuilder()
        val noBreakSpaces = french && settings.frenchPunctuationSpacing
        val spaced = french && SmartPunctuation.isSpacedInFrench(c)
        val afterSpacedMark = before.trimEnd { it == ' ' }.lastOrNull()?.let(SmartPunctuation::isSpacedInFrench) == true
        if (SmartPunctuation.isStuckToWord(c) || spaced && afterSpacedMark) dropSpacesBeforeMark()
        val prev = doc.charBefore()
        when {
            noBreakSpaces && SmartPunctuation.wantsNoBreakSpace(c) -> {
                if (prev == ' ') {
                    doc.delete(1)
                    sb.append(TextHelpers.NNBSP)
                } else if (prev != null && (prev.isLetter() || prev in "»)\"")) {
                    sb.append(TextHelpers.NNBSP)
                }
                sb.append(c)
            }
            // "Quoi ?!": a space before the first mark only.
            spaced -> {
                if (SmartPunctuation.needsSpaceBefore(prev)) sb.append(' ')
                sb.append(c)
            }
            noBreakSpaces && c == '»' -> {
                if (prev == ' ') doc.delete(1)
                if (prev == ' ' || prev != null && !TextHelpers.isSpace(prev) && prev != '\n') sb.append(TextHelpers.NBSP)
                sb.append(c)
            }
            noBreakSpaces && c == '«' -> sb.append(c).append(TextHelpers.NBSP)
            else -> sb.append(c)
        }
        if (absorbed || settings.autoSpaceAfterPunctuation && SmartPunctuation.wantsSpaceAfter(c)) {
            sb.append(' ')
            phantomSpace = true
        }
        val text = sb.toString()
        doc.insert(text)
        return text
    }

    /** "Salut ," -> "Salut,": also removes the spaces typed by hand, except at the start of a line. */
    private fun dropSpacesBeforeMark() {
        if (doc.hasSelection) return
        val n = before.length - before.trimEnd { it == ' ' }.length
        val previous = doc.charBefore(n)
        if (n == 0 || previous == null || previous == '\n') return
        doc.delete(n)
    }

    /**
     * "3." + auto space + "5" -> "3.5": a digit right after the space added behind a mark that
     * follows a digit (decimals, times, thousands) removes that space.
     */
    private fun dropAutoSpaceInNumber() {
        if (!smartTyping || !settings.autoSpaceAfterPunctuation || !phantomSpace || composing.isNotEmpty()) return
        if (doc.charBefore() != ' ' || doc.charBefore(1)?.let { it in ".,:" } != true) return
        if (doc.charBefore(2)?.isDigit() != true) return
        doc.delete(1)
        phantomSpace = false
    }

    private fun insertSpace(): String {
        val now = clock()
        val afterSpace = doc.charBefore() == ' '
        if (followsAutoSpace()) {
            // The space is already there (added after a suggestion): don't double it.
            phantomSpace = false
            lastSpaceTime = now
            return ""
        }
        phantomSpace = false
        if (settings.doubleSpacePeriod && smartTyping && afterSpace && now - lastSpaceTime < DOUBLE_SPACE_MS) {
            val beforeSpace = doc.charBefore(1)
            if (beforeSpace != null && (beforeSpace.isLetterOrDigit() || beforeSpace in "»)\"'’")) {
                doc.delete(1)
                lastSpaceTime = Long.MIN_VALUE / 2
                doc.insert(". ")
                return ". "
            }
        }
        lastSpaceTime = now
        doc.insert(" ")
        return " "
    }

    fun onEnter() {
        if (field.isRawKeys) {
            connector.sendKey(KeyEvent.KEYCODE_ENTER)
            return
        }
        connector.beginBatchEdit()
        val previousWord = lastWord
        forgetRevisionState()
        val record = if (composing.isNotEmpty()) commitComposingForSeparator('\n') else null
        // A message is about to be sent (or a line ended): last chance for the second look.
        val prose = field.enterAction == EnterAction.NEWLINE || field.enterAction == EnterAction.SEND
        val revision = if (prose) secondLook(previousWord, segmentBoundary("\n")) else null
        if (followsAutoSpace()) doc.delete(1)
        phantomSpace = false
        lastAutocorrect = null
        forgetRevisionState()
        when (field.enterAction) {
            EnterAction.NEWLINE -> {
                doc.insert("\n")
                lastAutocorrect = record?.copy(insertedAfter = "\n")
                lastRevision = revision?.let { it.copy(tail = it.tail + "\n") }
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
            if (doc.hasSelection) {
                finishComposing()
                connector.commitText("")
                doc.cursorAt(selStart)
                return
            }
            if (composing.isNotEmpty()) {
                if (composingCursor < composing.length) {
                    finishComposing()
                    deleteBeforeCursor()
                    return
                }
                if (composingFromGesture || composingFromVoice) {
                    composing.setLength(0)
                    touches.clear()
                } else {
                    val n = TextHelpers.lastGraphemeLength(composing).coerceAtLeast(1)
                    composing.setLength(composing.length - n)
                    repeat(n) { if (touches.isNotEmpty()) touches.removeAt(touches.size - 1) }
                }
                composingCursor = composing.length
                composingModified = true
                if (composing.isEmpty()) dropComposing() else showComposing()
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
            if (doc.isFieldStart || selStart == 0) return // Empty field: nothing to delete.
            connector.sendKey(KeyEvent.KEYCODE_DEL)
            if (selStart > 0) doc.cursorAt(selStart - 1)
            return
        }
        val tail = before.subSequence((before.length - 32).coerceAtLeast(0), before.length)
        val n = TextHelpers.lastGraphemeLength(tail).coerceAtLeast(1)
        doc.delete(n, last = true)
        // Deleting back into a word re-opens it so that suggestions show up for it.
        val last = doc.charBefore()
        if (last != null && last.isLetter()) maybeReopenWordAtCursor()
    }

    private fun revertAutocorrect(record: AutocorrectRecord) {
        doc.delete(record.corrected.length + record.insertedAfter.length)
        // A plain space is consumed by the undo (like Gboard): the typed word is restored and
        // re-opened, so typing a space keeps it as-is (the engine no longer corrects it) and the
        // user never ends up with a double space. Punctuation separators are kept.
        val consumeSeparator = record.insertedAfter.isBlank()
        val restored = if (consumeSeparator) record.typed else record.typed + record.insertedAfter
        val prev = if (consumeSeparator) emptyList() else previousTokens()
        doc.insert(restored)
        reportRevert(record.typed, record.corrected)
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
            dropComposing()
        } else {
            finishComposing()
            val n = TextHelpers.previousWordDeleteLength(before)
            if (n > 0) {
                doc.delete(n, last = true)
            } else if (!doc.isFieldStart) {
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
            swipeText = before.toString()
        }
        val len = TextHelpers.wordsBackLength(swipeText, words).coerceAtMost(swipeSelectionOrigin)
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
        if (!active && !doc.hasSelection && selStart >= 0 && composing.isEmpty()) {
            maybeReopenWordAtCursor()
            updateAutoCaps()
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
        // The next step of the swipe starts from here, without waiting for the editor's report.
        if (delta < 0) {
            if (before.isEmpty() && !doc.isFieldStart) doc.reload()
            val chars = TextHelpers.charsBack(before, -delta).coerceAtMost(selStart)
            if (chars > 0 || doc.hasSelection) doc.moveCursor(-chars)
        } else {
            val after = connector.getTextAfterCursor(2 * delta) ?: return
            val chars = TextHelpers.charsForward(after, delta)
            if (chars > 0 || doc.hasSelection) doc.moveCursor(chars, after.subSequence(0, chars))
        }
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
            dropWordOfEmoji()
            phantomSpace = false
            doc.insert(s.text)
            doc.insert(" ")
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
            if (followsAutoSpace()) {
                // keep it: the prediction follows the space
            } else if (needsSpaceBeforePrediction()) {
                text = " $text"
            }
            phantomSpace = false
            doc.insert(text)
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
                doc.insert(" ")
                phantomSpace = true
            }
        }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    /**
     * The emoji picked in the strip takes the place of its word: the one being written, or the last
     * one ("pizza |"). Its elision goes too ("j'aime" -> "❤️"). Any other text before the cursor stays.
     */
    private fun dropWordOfEmoji() {
        when {
            composingFromVoice -> finishComposing() // A whole phrase: only its last word is the emoji's.
            composing.isNotEmpty() -> {
                dropComposing()
                val elision = before.takeLastWhile(TextHelpers::isWordContinuation)
                if (elision.endsWith('\'') || elision.endsWith('’')) doc.delete(elision.length)
                return
            }
        }
        if (doc.hasSelection) return
        val text = before.trimEnd(TextHelpers::isSpace)
        val word = text.takeLastWhile(TextHelpers::isWordContinuation)
        if (word.any(TextHelpers::isWordChar)) {
            doc.delete(before.length - text.length + word.length)
        } else if (before.isNotEmpty() && !TextHelpers.isSpace(before.last()) && before.last() != '\n') {
            doc.insert(" ")
        }
    }

    private fun needsSpaceBeforePrediction(): Boolean {
        val last = doc.charBefore() ?: return false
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
            if (record) doc.insert(" ")
        }
        val last = doc.charBefore()
        if (last != null && !TextHelpers.isSpace(last) && last != '\n' && last !in "'’(«\"-/[{") {
            doc.insert(" ")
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
        showComposing()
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
        settings.autocorrect && field.autocorrectAllowed && !suppressAutocorrect && !composingFromGesture && !composingFromVoice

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
        if (composingFromGesture || composingFromVoice) return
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
        if (settings.typographicApostrophe && smartTyping) s.replace('\'', '’') else s

    // ============================================================================== caps

    fun updateAutoCaps() {
        if (field.isRawKeys || !settings.autoCapitalization || field.capsFlags == 0) {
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
        shift.setAuto(TextHelpers.shouldCapitalize(before, field.capsFlags, doc.isFieldStart))
    }

    // ============================================================================== shift passthrough

    fun onShiftDown() = shift.onShiftDown()
    fun onShiftUp() = shift.onShiftUp()
    fun onShiftLongPress() = shift.onShiftLongPress()

    // ============================================================================== external text (panels, voice)

    /** Text inserted by a panel (emoji, clipboard...): finishes the composing word first. */
    fun commitExternalText(text: String) = commitLiteral(text)

    /** Live dictation: [text] is the whole phrase heard so far, shown as composing text. */
    fun setVoiceComposing(text: String) {
        lastAutocorrect = null
        forgetRevisionState()
        connector.beginBatchEdit()
        if (!composingFromVoice) {
            finishComposing()
            phantomSpace = false
            val last = doc.charBefore()
            if (last != null && !TextHelpers.isSpace(last) && last != '\n' && text.isNotEmpty()) doc.insert(" ")
            composingStart = selStart
            composingFromVoice = true // A block: no autocorrection, deleted as a whole.
        }
        composing.setLength(0)
        touches.clear()
        composing.append(if (startsSentence()) text.replaceFirstChar { it.titlecase() } else text)
        repeat(text.length) { touches.add(TouchPoint.NONE) }
        composingCursor = composing.length
        showComposing()
        connector.endBatchEdit()
    }

    /** Recognizers rarely write the capital of a sentence: the keyboard adds it. */
    private fun startsSentence(): Boolean =
        settings.autoCapitalization && TextHelpers.shouldCapitalize(before, field.capsFlags, doc.isFieldStart)

    /** Final dictation result: commits it followed by a space. */
    fun commitVoice(text: String) {
        setVoiceComposing(text)
        connector.beginBatchEdit()
        connector.finishComposingText()
        commitComposingBookkeeping(composing.toString())
        if (text.isNotEmpty()) {
            doc.insert(" ")
            phantomSpace = true
        }
        connector.endBatchEdit()
        updateAutoCaps()
        requestSuggestions()
    }

    fun cancelVoiceComposing() {
        if (!composingFromVoice) return
        dropComposing()
        updateAutoCaps()
        requestSuggestions()
    }

    // ============================================================================== helpers

    /** Commits the composing word as typed (cursor moves, panels...). */
    fun finishComposing() {
        if (composing.isEmpty()) return
        connector.finishComposingText()
        doc.append(composing.substring(0, composingCursor))
        resetComposingState()
    }

    private fun resetComposingState() {
        composing.setLength(0)
        touches.clear()
        composingCursor = 0
        composingStart = -1
        composingResumed = false
        composingMaybeSmiley = false
        composingModified = false
        composingAfterAutoPeriod = false
        composingFromGesture = false
        composingFromVoice = false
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
        doc.drop(b)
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
        const val MAX_WORD = 48
        const val MAX_SUGGESTIONS = 5
        const val DOUBLE_SPACE_MS = 450L
        const val SEPARATOR_WAIT_MS = 80L
    }
}
