package dev.kiborde.engine.neural

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln

/**
 * A neural language model file (`<lang>.knlm`, written by `tools/lm/export.py`), to attach to the
 * dictionary of its language with [Dictionary.attachNeuralModel].
 */
class NeuralLanguageModel internal constructor(internal val lm: NeuralLm) {
    companion object {
        fun load(file: File): NeuralLanguageModel = NeuralLanguageModel(NeuralLm.load(file))

        /**
         * Loads from [input] (not closed). Pass the exact [length] when known (an uncompressed
         * asset): the file is then read into one array of that size, instead of a growing buffer
         * that briefly needs ~3× the file in memory.
         */
        fun load(input: InputStream, length: Long = -1): NeuralLanguageModel {
            val bytes = if (length in 0..Int.MAX_VALUE) {
                ByteArray(length.toInt()).also { buf ->
                    var off = 0
                    while (off < buf.size) {
                        val n = input.read(buf, off, buf.size - off)
                        require(n > 0) { "Neural model truncated at $off of ${buf.size} bytes" }
                        off += n
                    }
                }
            } else {
                input.readBytes()
            }
            return NeuralLanguageModel(NeuralLm.load(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)))
        }
    }
}

/**
 * A neural model bound to a dictionary: word-id mappings both ways, and what is needed to give
 * a probability to dictionary words outside the network's vocabulary.
 */
internal class NeuralBinding(val dict: Dictionary, val model: NeuralLanguageModel) {
    val lm: NeuralLm get() = model.lm

    /** Dictionary word id -> network id (-1: outside the network vocabulary). */
    val toNet = IntArray(dict.vocab.size) { -1 }

    /** Network id -> dictionary word id (-1 for special tokens / words unknown to the dictionary). */
    val fromNet = IntArray(lm.vocabSize) { -1 }

    /**
     * ln of the unigram mass of the dictionary words outside the network vocabulary: such a word
     * gets P(<unk> | context) × P_unigram(word) / that mass.
     */
    val logOovMass: Float

    init {
        val vocab = dict.vocab
        for (net in FIRST_WORD until lm.vocabSize) {
            val word = lm.word(net)
            for (id in vocab.idsOf(CharFolding.lower(word))) {
                if (vocab.text(id) == word) {
                    toNet[id] = net
                    fromNet[net] = id
                    break
                }
            }
        }
        var mass = 0.0
        val uni = dict.lm
        for (id in 0 until vocab.size) if (toNet[id] < 0) mass += exp(uni.unigramLogProb(id).toDouble())
        logOovMass = ln(mass.coerceAtLeast(1e-12)).toFloat()
    }

    /** Network id of a context token (same mapping as `tools/lm/prepare.py`). */
    fun tokenId(token: String): Int = when (token) {
        Tokenizer.SENTENCE_START -> BOS
        Tokenizer.CLAUSE_START -> CLAUSE
        else -> lm.idOf(token).takeIf { it >= 0 } ?: lm.idOf(CharFolding.lower(token)).takeIf { it >= 0 } ?: UNK
    }

    companion object {
        const val UNK = 0
        const val BOS = 1
        const val CLAUSE = 2
        const val FIRST_WORD = 3
    }
}

/**
 * The network's view of the current context for one language slot: the LSTM states along the
 * current segment (reused while the user types: a new request usually shares its whole context
 * with the previous one) and the network's own best next words.
 *
 * The model is trained self-normalised (log Z ≈ 0, see `tools/lm/train.py`): a raw logit is used
 * as a log-probability, so a new context costs one LSTM step and no scan of the whole vocabulary
 * (which would dominate on a mid-range phone).
 */
internal class NeuralContext(private val binding: NeuralBinding, private val predictions: Boolean = true) {
    private val lm = binding.lm
    private val zero = lm.newState()
    private val states = Array(MAX_IDS) { lm.newState() }
    private val ids = IntArray(MAX_IDS)
    private var length = 0
    private val newIds = IntArray(MAX_IDS)
    private var z = FloatArray(0)
    private var logUnk = 0f
    private val topLogit = FloatArray(TOP_K)

    /** Dictionary ids of the network's [TOP_K] most likely next words (best first), see [topCount]. */
    val topWords = IntArray(TOP_K)
    var topCount = 0
        private set

    /** Points the network at [previousTokens] (the engine's context convention). */
    fun set(previousTokens: List<String>) {
        // Network input: the segment start token, then the segment's words.
        var n = 0
        val first = previousTokens.firstOrNull()
        newIds[n++] = if (first == Tokenizer.SENTENCE_START) NeuralBinding.BOS else NeuralBinding.CLAUSE
        val from = if (first == Tokenizer.SENTENCE_START || first == Tokenizer.CLAUSE_START) 1 else 0
        val skip = (previousTokens.size - from - (MAX_IDS - 1)).coerceAtLeast(0)
        for (k in from + skip until previousTokens.size) newIds[n++] = binding.tokenId(previousTokens[k])
        var common = 0
        while (common < n && common < length && ids[common] == newIds[common]) common++
        if (common == n && n == length) return
        for (k in common until n) {
            lm.copy(if (k == 0) zero else states[k - 1], states[k])
            lm.step(states[k], newIds[k])
            ids[k] = newIds[k]
        }
        length = n
        computeOutputs(states[n - 1])
    }

    /** The network's output features after the context (owned by the context; do not modify). */
    val features: FloatArray get() = z

    private fun computeOutputs(state: NeuralLm.State) {
        z = lm.features(state)
        logUnk = lm.logit(z, NeuralBinding.UNK)
        if (!predictions) return
        // Best next words among the most frequent ones (ids are by decreasing frequency), by
        // insertion into a small sorted array.
        topCount = 0
        val fromNet = binding.fromNet
        val end = minOf(lm.vocabSize, NeuralBinding.FIRST_WORD + TOP_SCAN)
        for (net in NeuralBinding.FIRST_WORD until end) {
            val dictId = fromNet[net]
            if (dictId < 0) continue
            val v = lm.logit(z, net)
            if (topCount == TOP_K && v <= topLogit[TOP_K - 1]) continue
            var p = if (topCount < TOP_K) topCount++ else TOP_K - 1
            while (p > 0 && topLogit[p - 1] < v) { topLogit[p] = topLogit[p - 1]; topWords[p] = topWords[p - 1]; p-- }
            topLogit[p] = v
            topWords[p] = dictId
        }
    }

    /** ln P(dictionary word | context) under the network. */
    fun logProb(dictWord: Int): Float {
        val net = binding.toNet[dictWord]
        if (net >= 0) return lm.logit(z, net)
        return logUnk + binding.dict.lm.unigramLogProb(dictWord) - binding.logOovMass
    }

    companion object {
        /** Segment start token + up to [Tokenizer.MAX_CONTEXT] words. */
        val MAX_IDS = Tokenizer.MAX_CONTEXT + 1
        const val TOP_K = 24

        /** Words scanned for the network's own predictions (the most frequent ones). */
        const val TOP_SCAN = 4000
    }
}
