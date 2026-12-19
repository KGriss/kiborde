package dev.kiborde.engine.dict

import dev.kiborde.engine.lm.NgramModel
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Header information of a `.kdict` file. */
data class DictionaryInfo(
    /** ISO 639-1 code, e.g. "fr". */
    val language: String,
    val formatVersion: Int,
    val buildTimeMillis: Long,
    /** Free-form build metadata (sources, pruning options, smoothing). */
    val description: String,
    val wordCount: Int,
    val bigramCount: Int,
    val trigramCount: Int,
)

/**
 * A loaded language dictionary: vocabulary + trie + n-gram language model, all in primitive
 * arrays. Immutable, hence safe to share between threads once loaded.
 *
 * Load from an Android asset with `Dictionary.load(assets.open("dict/fr.kdict"))` on any thread.
 */
class Dictionary internal constructor(
    val info: DictionaryInfo,
    internal val trie: CharTrie,
    internal val vocab: Vocabulary,
    internal val lm: NgramModel,
) {
    val language: String get() = info.language

    /** Ids of the word that the elision forms (`j'`, `qu'`...) map to, indexed like [ELISIONS]. */
    internal val elisionIds: IntArray = IntArray(ELISIONS.size) { k ->
        val range = vocab.idsOf(ELISIONS[k] + "'")
        if (range.isEmpty()) -1 else range.first
    }

    /** True if [lowerForm] (lower case) is a word of this dictionary. */
    fun contains(lowerForm: String): Boolean = trie.find(lowerForm).let { it >= 0 && trie.ownWordCount(it) > 0 }

    /** Writes this dictionary in `.kdict` format. */
    fun writeTo(out: OutputStream) = DictionaryFormat.write(this, out)

    companion object {
        /** Elided forms, without the apostrophe (same set as the tokenizer). */
        internal val ELISIONS = arrayOf(
            "l", "d", "j", "m", "t", "s", "n", "c", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu",
        )

        /**
         * Loads a `.kdict` stream (closed afterwards). Thread-safe. Set [verifyChecksum] to check
         * the trailing CRC32 (slower; useful in tools and tests).
         */
        fun load(input: InputStream, verifyChecksum: Boolean = false): Dictionary =
            input.use { DictionaryFormat.read(it, verifyChecksum) }

        fun load(file: File, verifyChecksum: Boolean = false): Dictionary = load(file.inputStream(), verifyChecksum)
    }
}
