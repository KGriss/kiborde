package dev.kiborde.engine.dict

import dev.kiborde.engine.text.CharFolding

/** Bit flags attached to each dictionary word. */
object WordFlags {
    /** Validated by a lexicon (L). */
    const val LEXICON = 1

    /** Proper noun (P). */
    const val PROPER = 2

    /** Vulgar / offensive (X): never predicted proactively. */
    const val VULGAR = 4

    /** Slang, SMS or anglicism (S). */
    const val SLANG = 8

    /** Canonical text = lower-case form with the first letter capitalised ("Paris"). */
    const val CAP_FIRST = 16

    /** Canonical text stored in the case-exception table ("SNCF", "iPhone"). */
    const val CASE_EXCEPTION = 32

    /** Elided form ending with an apostrophe ("j'", "qu'"). */
    const val ELISION = 64

    /** Parses the TSV flag letters (L, P, X, S; "-" for none). */
    fun parse(letters: String): Int {
        var f = 0
        for (c in letters) {
            f = f or when (c) {
                'L' -> LEXICON
                'P' -> PROPER
                'X' -> VULGAR
                'S' -> SLANG
                else -> 0
            }
        }
        return f
    }
}

/**
 * Word strings and per-word attributes. Word texts are not stored: the lower-case form is the
 * trie path of the word id, and the canonical case is restored from [WordFlags.CAP_FIRST] or the
 * small case-exception table.
 */
class Vocabulary internal constructor(
    internal val trie: CharTrie,
    internal val flags: ByteArray,
    /** Sorted word ids of the case exceptions. */
    internal val exceptionIds: IntArray,
    /** Case-exception texts, parallel to [exceptionIds]. */
    internal val exceptionTexts: Array<String>,
) {
    val size: Int get() = flags.size

    fun flags(id: Int): Int = flags[id].toInt() and 0xFF

    fun hasFlag(id: Int, flag: Int): Boolean = (flags[id].toInt() and flag) != 0

    /** Canonical text of word [id] (allocates: call only for displayed candidates). */
    fun text(id: Int): String {
        val f = flags(id)
        if (f and WordFlags.CASE_EXCEPTION != 0) {
            val k = exceptionIds.binarySearch(id)
            if (k >= 0) return exceptionTexts[k]
        }
        val lower = lowerForm(id)
        return if (f and WordFlags.CAP_FIRST != 0) CharFolding.capitalizeFirst(lower) else lower
    }

    /** Lower-case form of word [id] (its trie path). */
    fun lowerForm(id: Int): String {
        val sb = StringBuilder(16)
        var node = 0
        val wordLo = trie.wordLo
        val nodeEnd = trie.nodeEnd
        while (!(id >= wordLo[node] && id < wordLo[node + 1])) {
            var ch = node + 1
            while (id >= wordLo[nodeEnd[ch]]) ch = nodeEnd[ch]
            sb.append(trie.nodeChar[ch])
            node = ch
        }
        return sb.toString()
    }

    /** Ids of the words whose lower-case form is [lowerForm] (empty range if unknown). */
    fun idsOf(lowerForm: CharSequence): IntRange {
        val node = trie.find(lowerForm)
        if (node < 0) return IntRange.EMPTY
        return trie.wordLo[node] until trie.wordLo[node + 1]
    }

    /**
     * Resolves a context token typed by the user to a word id: the exact case form if it
     * exists, otherwise the most frequent form with the same lower case (so "Je" at a sentence
     * start resolves to "je"). Returns -1 if unknown.
     */
    fun resolveToken(token: String, uniCodes: ByteArray): Int {
        val range = idsOf(CharFolding.lower(token))
        if (range.isEmpty()) return -1
        if (range.first == range.last) return range.first
        var best = -1
        var bestCode = -1
        for (id in range) {
            if (text(id) == token) return id
            val code = uniCodes[id].toInt() and 0xFF
            if (code > bestCode) { bestCode = code; best = id }
        }
        return best
    }
}
