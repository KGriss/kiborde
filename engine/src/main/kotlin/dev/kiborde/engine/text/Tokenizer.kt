package dev.kiborde.engine.text

/**
 * Tokenisation rules shared by the IME (context extraction), the engine and the corpus
 * pipeline (tools/corpus). ANY change here must be mirrored in tools/corpus.
 *
 * Rules:
 *  - The typographic apostrophe ’ (and ʼ, ‘) is normalised to '.
 *  - A word token is a maximal run of letters, with internal apostrophes and hyphens
 *    ("peut-être", "aujourd'hui", "c'est-à-dire"). Leading/trailing ' and - are trimmed.
 *  - Elisions are split: if the part before an apostrophe (lower-cased) is in [ELISIONS],
 *    the token is split into "x'" + rest, recursively ("jusqu'à" -> "jusqu'", "à";
 *    "qu'il" -> "qu'", "il"). Lexicalised words such as "aujourd'hui" or "quelqu'un" are kept.
 *  - Sentence terminators (. ! ? … and line breaks) start a new sentence: [SENTENCE_START].
 *  - Other punctuation (, ; : ( ) « » " / etc.) and tokens containing digits break the context
 *    (no n-gram spans them) but do not start a sentence.
 */
object Tokenizer {

    const val SENTENCE_START = "<s>"

    /**
     * Context token after a clause break (`, ; :`): the next word starts a clause. The language
     * model scores it like a sentence start, but it is not one (no capital, names stay names).
     */
    const val CLAUSE_START = "<c>"

    /**
     * Context tokens given to the engine: the last tokens of the text being written, across
     * commas and sentences, each segment introduced by its marker ([SENTENCE_START] or
     * [CLAUSE_START]). The n-gram model uses the last two tokens of the current segment, the
     * neural model up to 32 tokens (see `NeuralContext`).
     */
    const val MAX_CONTEXT = 40

    /** Elided forms (without the apostrophe), lower case. */
    val ELISIONS: Set<String> = setOf(
        "l", "d", "j", "m", "t", "s", "n", "c", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu",
    )

    /** Characters of text before the cursor that [previousTokens] looks at. */
    private const val WINDOW_CHARS = 300

    private val SENTENCE_TERMINATORS = charArrayOf('.', '!', '?', '…', '\n', '\r')
    private val CLAUSE_BREAKS = charArrayOf(',', ';', ':')

    /** True for [SENTENCE_START] and [CLAUSE_START]. */
    fun isBoundary(token: String?): Boolean = token == SENTENCE_START || token == CLAUSE_START

    fun normalizeApostrophes(s: String): String =
        if (s.none { it == '’' || it == 'ʼ' || it == '‘' }) s
        else s.replace('’', '\'').replace('ʼ', '\'').replace('‘', '\'')

    fun isWordChar(c: Char): Boolean = c.isLetter()

    /** True if a composing word followed by an apostrophe is an elision ("j" -> "j'"). */
    fun isElisionPrefix(word: String): Boolean = word.lowercase() in ELISIONS

    /**
     * Splits one raw word token (letters, ' and -) into tokens, separating elisions.
     * Example: "jusqu'aujourd'hui" -> ["jusqu'", "aujourd'hui"].
     */
    fun splitElisions(rawToken: String): List<String> {
        val token = normalizeApostrophes(rawToken).trimStart('\'', '-').trimEnd('-')
        if (token.isEmpty()) return emptyList()
        val out = ArrayList<String>(2)
        var rest = token
        while (true) {
            val idx = rest.indexOf('\'')
            if (idx <= 0 || idx == rest.length - 1) break
            val head = rest.substring(0, idx)
            if (head.lowercase() !in ELISIONS) break
            out += rest.substring(0, idx + 1)
            rest = rest.substring(idx + 1).trimStart('\'', '-')
            if (rest.isEmpty()) break
        }
        if (rest.endsWith('\'')) {
            // Trailing apostrophe: keep it only for an elision typed just before the cursor ("qu'").
            val core = rest.trimEnd('\'').trimEnd('-')
            if (core.isNotEmpty()) out += if (core.lowercase() in ELISIONS) "$core'" else core
        } else if (rest.isNotEmpty()) {
            out += rest
        }
        return out
    }

    /**
     * Tokenises a text into sentences of word tokens. Each returned list is a run of tokens
     * without context break; it starts with [SENTENCE_START] if it begins a sentence.
     * Used by the corpus pipeline and tests.
     */
    fun segments(text: String): List<List<String>> {
        val s = normalizeApostrophes(text)
        val segments = ArrayList<List<String>>()
        var current = ArrayList<String>()
        current += SENTENCE_START
        var i = 0
        fun flush(sentenceEnd: Boolean) {
            if (current.any { it != SENTENCE_START }) segments += current
            current = ArrayList()
            if (sentenceEnd) current += SENTENCE_START
        }
        while (i < s.length) {
            val c = s[i]
            when {
                c.isLetter() || c.isDigit() -> {
                    val start = i
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '\'' || s[i] == '-')) i++
                    val raw = s.substring(start, i)
                    if (raw.any { it.isDigit() }) {
                        flush(sentenceEnd = false)
                    } else {
                        current.addAll(splitElisions(raw))
                    }
                    continue
                }
                c in SENTENCE_TERMINATORS -> flush(sentenceEnd = true)
                c.isWhitespace() -> Unit
                else -> flush(sentenceEnd = false)
            }
            i++
        }
        flush(sentenceEnd = false)
        return segments
    }

    /**
     * Extracts the context tokens preceding the cursor, for [dev.kiborde.engine.SuggestionRequest.previousTokens].
     * [textBeforeCursor] must NOT include the word being composed.
     * Returns at most [max] tokens, oldest first: the text's segments, each introduced by its
     * marker ([SENTENCE_START] at the start of the field and after `. ! ? …` or a line break,
     * [CLAUSE_START] after any other break: `, ; :`, other punctuation, a number), and a final
     * marker when the text ends with a break. "Salut. Tu vas bien, " gives
     * `[<s>, Salut, <s>, Tu, vas, bien, <c>]`. The oldest tokens are cut when there are too many;
     * a text longer than the window does not start with a marker (nor with its first word, which
     * may be cut).
     */
    fun previousTokens(textBeforeCursor: String, max: Int = MAX_CONTEXT): List<String> {
        val window = if (textBeforeCursor.length > WINDOW_CHARS) textBeforeCursor.takeLast(WINDOW_CHARS) else textBeforeCursor
        val fieldStart = window.length == textBeforeCursor.length
        var segs = segments(window)
        if (!fieldStart && segs.isNotEmpty()) {
            // The window starts at an unknown place, maybe inside a word: its first segment has
            // no known start and loses its first word.
            segs = listOf(segs[0].filter { it != SENTENCE_START }.drop(1)) + segs.drop(1)
        }
        val tokens = ArrayList<String>()
        for ((k, seg) in segs.withIndex()) {
            if (seg.isEmpty()) continue
            if (seg[0] != SENTENCE_START && (k > 0 || fieldStart)) tokens += CLAUSE_START
            tokens += seg
        }
        val trimmed = window.trimEnd()
        when {
            trimmed.isEmpty() -> if (fieldStart || tokens.isEmpty()) tokens += SENTENCE_START
            else -> {
                val lastChar = normalizeApostrophes(trimmed.last().toString())[0]
                val newLine = window.length > trimmed.length && window.substring(trimmed.length).any { it == '\n' || it == '\r' }
                val boundary = when {
                    newLine || lastChar in SENTENCE_TERMINATORS -> SENTENCE_START
                    lastChar.isLetter() || lastChar == '\'' || lastChar == '-' -> null
                    else -> CLAUSE_START
                }
                if (boundary != null && tokens.lastOrNull() != SENTENCE_START) {
                    if (tokens.lastOrNull() == CLAUSE_START) tokens[tokens.size - 1] = boundary else tokens += boundary
                }
            }
        }
        return contextOf(tokens, max)
    }

    /**
     * The engine's context for a word preceded by [tokens]: the tokens of the text so far, oldest
     * first, each segment introduced by its marker ([SENTENCE_START] or [CLAUSE_START]). This is
     * what [previousTokens] returns for the same text; benchmarks that work on tokens use it.
     */
    fun contextOf(tokens: List<String>, max: Int = MAX_CONTEXT): List<String> =
        if (tokens.size <= max) tokens else tokens.subList(tokens.size - max, tokens.size)

    /** The current segment of a context: from its last marker (included), or all of it. */
    fun currentSegment(context: List<String>): List<String> {
        val start = context.indexOfLast { isBoundary(it) }
        return if (start <= 0) context else context.subList(start, context.size)
    }

    private fun endsWithSentenceTerminator(s: String): Boolean {
        val t = s.trimEnd()
        return t.isNotEmpty() && t.last() in SENTENCE_TERMINATORS
    }
}
