package dev.kiborde.ime

import android.text.InputType
import java.text.BreakIterator

/** Pure text helpers shared by the input logic (JVM-testable, no Android runtime needed). */
object TextHelpers {

    const val NNBSP = ' '
    const val NBSP = ' '

    /** Characters that end a sentence. */
    private const val SENTENCE_END = ".!?…"

    /** Opening quotes / brackets that may sit between a sentence end and the next word. */
    private const val OPENING = "\"'«“‘([{¿¡"

    fun isSpace(c: Char): Boolean = c == ' ' || c == NBSP || c == NNBSP || c == '\t'

    fun isWordChar(c: Char): Boolean = c.isLetter()

    /** Characters that make up a composing word once it started (letters, digits, ' ’ -). */
    fun isWordContinuation(c: Char): Boolean = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-'

    /**
     * Should the next letter be capitalised? Re-implementation of TextUtils.getCapsMode semantics
     * on the text before the cursor (more predictable across apps than InputConnection#getCursorCapsMode).
     * @param fieldStartKnown true when [textBefore] starts at the beginning of the field.
     */
    fun shouldCapitalize(textBefore: CharSequence, capsFlags: Int, fieldStartKnown: Boolean): Boolean {
        if (capsFlags and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) return true
        val words = capsFlags and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0
        val sentences = capsFlags and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        if (!words && !sentences) return false
        var i = textBefore.length
        // Skip opening quotes / parens just before the cursor: «|, (|
        while (i > 0 && OPENING.indexOf(textBefore[i - 1]) >= 0) i--
        if (i == 0) return fieldStartKnown || textBefore.isEmpty()
        val lastBeforeQuotes = textBefore[i - 1]
        if (!isSpace(lastBeforeQuotes) && lastBeforeQuotes != '\n') {
            return false // In the middle of a word / right after punctuation without space.
        }
        if (words) return true
        // Sentences: skip spaces, then look for a terminator.
        while (i > 0 && (isSpace(textBefore[i - 1]))) i--
        if (i == 0) return fieldStartKnown
        val c = textBefore[i - 1]
        if (c == '\n') return true
        // Skip closing quotes / parens after the terminator: `fin.» Suite`, `(fin.) Suite`
        var j = i
        while (j > 0 && ("\"'»”’)]}".indexOf(textBefore[j - 1]) >= 0 || isSpace(textBefore[j - 1]))) j--
        if (j == 0) return false
        // Like other keyboards, abbreviations ("M. Dupont") are treated as sentence ends.
        return SENTENCE_END.indexOf(textBefore[j - 1]) >= 0
    }

    /** Length (in chars) of the last grapheme cluster of [text] (emoji ZWJ sequences, flags, skin tones...). */
    fun lastGraphemeLength(text: CharSequence): Int {
        if (text.isEmpty()) return 0
        if (text.length == 1) return 1
        val s = text.toString()
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        val end = it.last()
        val start = it.previous()
        val len = if (start == BreakIterator.DONE) end else end - start
        // Never split a surrogate pair even if the iterator misbehaves.
        if (len <= 0) return if (Character.isLowSurrogate(s.last()) && s.length >= 2) 2 else 1
        return len
    }

    /** Chars in the last [n] characters of [text] (an emoji or an accented letter counts as one). */
    fun charsBack(text: CharSequence, n: Int): Int = steps(text, n, back = true)

    /** Chars in the first [n] characters of [text]. */
    fun charsForward(text: CharSequence, n: Int): Int = steps(text, n, back = false)

    private fun steps(text: CharSequence, n: Int, back: Boolean): Int {
        val s = if (back) text.takeLast(n * 12).toString() else text.toString()
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        if (back) it.last() else it.first()
        var pos = it.current()
        repeat(n) { _ ->
            val next = if (back) it.previous() else it.next()
            if (next == BreakIterator.DONE) return@repeat
            pos = next
        }
        return if (back) s.length - pos else pos
    }

    /**
     * Number of chars to delete for a "delete previous word" action: trailing spaces, then a run of
     * word chars, or else a run of other non-space chars.
     */
    fun previousWordDeleteLength(text: CharSequence): Int {
        var i = text.length
        while (i > 0 && (isSpace(text[i - 1]) || text[i - 1] == '\n')) i--
        if (i > 0 && isWordContinuation(text[i - 1])) {
            while (i > 0 && isWordContinuation(text[i - 1])) i--
        } else {
            while (i > 0 && !isSpace(text[i - 1]) && text[i - 1] != '\n' && !isWordContinuation(text[i - 1])) i--
        }
        return text.length - i
    }

    /** Chars to select for [n] words before the cursor (backspace swipe). */
    fun wordsBackLength(text: CharSequence, n: Int): Int {
        var total = 0
        var rest: CharSequence = text
        repeat(n) {
            val len = previousWordDeleteLength(rest)
            if (len == 0) return total
            total += len
            rest = rest.subSequence(0, rest.length - len)
        }
        return total
    }

    /**
     * Finds the word touching the end of [before] / start of [after] (cursor between them), for
     * re-opening it as composing text. Returns (charsBefore, charsAfter) or null if the cursor does
     * not touch a word. Elided prefixes are excluded: "j'aime|" gives "aime".
     */
    fun wordAroundCursor(before: CharSequence, after: CharSequence): Pair<Int, Int>? {
        var b = before.length
        while (b > 0 && isWordContinuation(before[b - 1])) b--
        var a = 0
        while (a < after.length && isWordContinuation(after[a])) a++
        var start = b
        // Trim leading apostrophes / hyphens.
        while (start < before.length && (before[start] == '\'' || before[start] == '’' || before[start] == '-')) start++
        var end = a
        while (end > 0 && (after[end - 1] == '\'' || after[end - 1] == '’' || after[end - 1] == '-')) end--
        var beforeLen = before.length - start
        if (beforeLen <= 0 && end <= 0) return null
        val word = before.subSequence(start, before.length).toString() + after.subSequence(0, maxOf(end, 0))
        if (word.none { it.isLetter() } || word.any { it.isDigit() }) return null
        // Skip elided prefixes ("qu'", "l'", "jusqu'").
        val beforePart = before.subSequence(start, before.length).toString()
        var cut = 0
        while (true) {
            val idx = indexOfApostrophe(beforePart, cut)
            if (idx < 0) break
            val head = beforePart.substring(cut, idx).lowercase()
            if (head in dev.kiborde.engine.text.Tokenizer.ELISIONS) cut = idx + 1 else break
        }
        beforeLen -= cut
        if (beforeLen <= 0 && end <= 0) return null
        if (word.length > 48) return null
        return beforeLen to maxOf(end, 0)
    }

    private fun indexOfApostrophe(s: String, from: Int): Int {
        for (i in from until s.length) if (s[i] == '\'' || s[i] == '’') return i
        return -1
    }
}
