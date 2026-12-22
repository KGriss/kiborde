package dev.kiborde.engine.user

import dev.kiborde.engine.dict.CharTrie
import dev.kiborde.engine.text.CharFolding

/**
 * Words known only to this user (personal dictionary + learned words that no dictionary
 * contains), searchable with the same trie search as the main dictionaries.
 */
internal class UserLexicon private constructor(
    internal val trie: CharTrie,
    /** Display forms, by word id. */
    private val forms: Array<String>,
    /** ln P of each word (unigram prior). */
    private val logProbs: FloatArray,
    /** True for the words the keyboard itself adds (slang): the user never wrote them. */
    private val builtIn: BooleanArray,
) {
    val size: Int get() = forms.size

    fun text(id: Int): String = forms[id]

    fun logProb(id: Int): Float = logProbs[id]

    fun isBuiltIn(id: Int): Boolean = builtIn[id]

    /** Id of the word whose lower-case form is [lowerForm], or -1. */
    fun find(lowerForm: String): Int {
        val node = trie.find(lowerForm)
        return if (node >= 0 && trie.ownWordCount(node) > 0) trie.firstWord(node) else -1
    }

    /** Entry used to build a lexicon. */
    data class Entry(val form: String, val logProb: Float, val builtIn: Boolean = false)

    companion object {
        val EMPTY = build(emptyList())

        /** Builds a lexicon; entries with the same lower-case form are merged (first wins). */
        fun build(entries: List<Entry>): UserLexicon {
            val unique = entries
                .filter { it.form.isNotEmpty() && it.form.length <= CharTrie.MAX_DEPTH }
                .distinctBy { CharFolding.lower(it.form) }
                .sortedBy { CharFolding.lower(it.form) }
            val lower = unique.map { CharFolding.lower(it.form) }
            val trie = CharTrie.build(lower, ByteArray(unique.size))
            return UserLexicon(
                trie,
                unique.map { it.form }.toTypedArray(),
                FloatArray(unique.size) { unique[it].logProb },
                BooleanArray(unique.size) { unique[it].builtIn },
            )
        }
    }
}
