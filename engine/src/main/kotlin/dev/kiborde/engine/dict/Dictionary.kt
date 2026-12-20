package dev.kiborde.engine.dict

import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.lm.NgramModel
import dev.kiborde.engine.neural.GrammarModel
import dev.kiborde.engine.neural.NeuralBinding
import dev.kiborde.engine.neural.NeuralLanguageModel
import dev.kiborde.engine.text.Tokenizer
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

    /**
     * ln P(word | previous tokens) under the n-gram model (tools and diagnostics; allocates).
     * Context tokens follow the [dev.kiborde.engine.SuggestionRequest.previousTokens]
     * convention. Returns null if [word] is not in the vocabulary.
     */
    fun logProbability(previous: List<String>, word: String): Float? {
        val w = vocab.resolveToken(word, lm.uniCode)
        if (w < 0) return null
        val ctx = LmContext()
        lm.setContext(ctx, tokenId(previous.getOrNull(previous.size - 2)), tokenId(previous.lastOrNull()))
        return lm.logProb(ctx, w)
    }

    /** Word id of a context token (`<s>` included), or -1. */
    internal fun tokenId(token: String?): Int = when (token) {
        null -> -1
        Tokenizer.SENTENCE_START, Tokenizer.CLAUSE_START -> lm.bos
        else -> vocab.resolveToken(token, lm.uniCode)
    }

    /** Neural language model of this language, if one was attached. */
    @Volatile
    internal var neural: NeuralBinding? = null
        private set

    /**
     * Attaches the neural language model of this language: the engine then mixes it with the
     * n-gram model (see `CorrectionParams.neuralWeight`). Builds the word mappings (~50 ms).
     */
    fun attachNeuralModel(model: NeuralLanguageModel) {
        neural = NeuralBinding(this, model)
        grammar = null
    }

    /** Grammar classifier of this language (needs the neural model it was trained on). */
    @Volatile
    internal var grammar: GrammarModel? = null
        private set

    /**
     * Attaches the retroactive grammar classifier (`<lang>.kgrc`): the second look at the
     * previous word then uses it. Must come after [attachNeuralModel] with the network it was
     * trained on (checked: same vocabulary).
     */
    fun attachGrammarModel(model: GrammarModel) {
        val lm = requireNotNull(neural) { "Attach the neural model first" }.lm
        require(model.vocabSize == lm.vocabSize && model.embDim == lm.embDim && model.vocabCrc == lm.vocabCrc) {
            "Grammar model does not match the neural model"
        }
        grammar = model
    }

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
