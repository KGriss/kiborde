package dev.kiborde.ime

/**
 * What [InputLogic] knows of the text field without asking it at every key: a local copy of the
 * text before the cursor (before the composing word when there is one) and the absolute selection.
 *
 * Every edit goes through the [connector] and updates the copy. The cursor positions it leads to
 * are remembered: the editor reports them later through onUpdateSelection ([acknowledge]), and
 * anything it reports that was not expected is a move of the user or of the app.
 */
class FieldText(private val connector: TextConnector) {

    /** Text before the composing word (or before the selection start), at most ~[KEEP] chars. */
    val before = StringBuilder()

    /** True if [before] starts at the beginning of the field. */
    var isFieldStart = false
        private set

    /** Absolute selection, -1 when unknown. */
    var selStart = -1
        private set
    var selEnd = -1
        private set

    val hasSelection: Boolean get() = selStart != selEnd

    private val expectedCursors = ArrayDeque<Int>()
    private var unknownOpsPending = 0

    // ------------------------------------------------------------------------------ selection

    /** Takes a selection reported by the editor (its ends may come in any order). */
    fun setSelection(start: Int, end: Int) {
        selStart = minOf(start, end)
        selEnd = maxOf(start, end)
    }

    /** The cursor is now at [pos] (or unknown, -1) because of an edit of ours: expect its report. */
    fun cursorAt(pos: Int) {
        if (pos >= 0) {
            selStart = pos
            selEnd = pos
        }
        expect(pos)
    }

    /** Forgets the pending reports (new field, or the user moved the cursor). */
    fun forgetExpected() {
        expectedCursors.clear()
        unknownOpsPending = 0
    }

    private fun expect(pos: Int) {
        if (pos < 0) {
            unknownOpsPending++
            return
        }
        expectedCursors.addLast(pos)
        while (expectedCursors.size > 32) expectedCursors.removeFirst()
    }

    enum class Report { EXPECTED, FIRST_KNOWN, UNCHANGED, EXTERNAL }

    /** Sorts out a selection reported by the editor; only [Report.EXTERNAL] changes nothing here. */
    fun acknowledge(start: Int, end: Int): Report {
        if (unknownOpsPending > 0) {
            unknownOpsPending--
            setSelection(start, end)
            return Report.FIRST_KNOWN
        }
        if (start == end) {
            val i = expectedCursors.indexOf(start)
            if (i >= 0) {
                repeat(i + 1) { expectedCursors.removeFirst() }
                return Report.EXPECTED
            }
        }
        if (minOf(start, end) == selStart && maxOf(start, end) == selEnd) return Report.UNCHANGED
        return Report.EXTERNAL
    }

    // ------------------------------------------------------------------------------ local copy

    /** Re-reads the text before the cursor from the editor. */
    fun reload() {
        before.setLength(0)
        val text = connector.getTextBeforeCursor(READ)
        if (text != null) {
            before.append(text)
            isFieldStart = text.length < READ || (selStart >= 0 && text.length >= selStart)
        } else {
            isFieldStart = selStart == 0
        }
    }

    /** [s] is now before the cursor (the caller tells where the cursor went). */
    fun append(s: CharSequence) {
        before.append(s)
        if (before.length > KEEP * 2) {
            before.delete(0, before.length - KEEP)
            isFieldStart = false
        }
    }

    /** The last [n] chars are no longer before the cursor. */
    fun drop(n: Int) = before.setLength((before.length - n).coerceAtLeast(0))

    /** The char [offset] places before the last one, or null. */
    fun charBefore(offset: Int = 0): Char? = if (before.length > offset) before[before.length - 1 - offset] else null

    fun endsWith(s: String): Boolean = before.endsWith(s)

    /** The run of non-space chars before the cursor ("https://exemple.fr"). */
    fun lastToken(): String {
        var i = before.length
        while (i > 0 && !TextHelpers.isSpace(before[i - 1]) && before[i - 1] != '\n') i--
        return before.substring(i)
    }

    // ------------------------------------------------------------------------------ edits

    /** Inserts [text] at the cursor, replacing the selection if any. */
    fun insert(text: String) {
        connector.commitText(text)
        append(text)
        cursorAt(if (selStart >= 0) selStart + text.length else -1)
    }

    /**
     * Deletes the [n] chars before the cursor. The position is expected even when another edit of
     * the same batch follows ([last] false): some apps report every step, and it is not a move of
     * the user.
     */
    fun delete(n: Int, last: Boolean = false) {
        connector.deleteSurroundingText(n, 0)
        drop(n)
        if (selStart >= 0) cursorAt((selStart - n).coerceAtLeast(0)) else if (last) expect(-1)
    }

    /** Replaces the [length] chars before the cursor by [text]. */
    fun replace(length: Int, text: String) {
        delete(length)
        insert(text)
    }

    /** Moves the cursor by [delta] chars, to the left or over [skipped], the text on its right. */
    fun moveCursor(delta: Int, skipped: CharSequence = "") {
        if (delta < 0) drop(-delta) else append(skipped)
        val target = (if (delta < 0) selStart else selEnd) + delta
        connector.setSelection(target, target)
        cursorAt(target)
    }

    companion object {
        /** Chars read from the editor at once. */
        const val READ = 1000
        private const val KEEP = 1000
    }
}
