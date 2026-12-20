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
 * text being written (reused while the user types: a new request usually shares its whole context
 * with the previous one) and the network's own best next words.
 *
 * The context runs across commas and sentences (`<c>` and `<s>` tokens in the middle of it), from
 * a segment start, up to [MAX_IDS] ids as in training (`tools/lm/train.py`). Moving that start
 * forward would mean running the network again over the whole window, so a second track is
 * started near the end once the main one is half full and advanced with it: when the main track
 * is full, the second one takes over (it already holds the last half of the window). Each new word
 * thus costs one LSTM step, two in long texts, and never a whole window.
 *
 * The model is trained self-normalised (log Z ≈ 0, see `tools/lm/train.py`): a raw logit is used
 * as a log-probability, so a new context costs one LSTM step and no scan of the whole vocabulary
 * (which would dominate on a mid-range phone).
 */
internal class NeuralContext(private val binding: NeuralBinding, private val predictions: Boolean = true) {
    private val lm = binding.lm
    private val zero = lm.newState()

    /** Ids fed from a zero state: a start token (`<s>` / `<c>`), then tokens of the context. */
    private inner class Track {
        val states = Array(MAX_IDS) { lm.newState() }
        val ids = IntArray(MAX_IDS)
        var length = 0
        /** ids[0] is a `<c>` that stands for no token of the context (the track starts mid-segment). */
        var synthetic = false
        /** Index in the current request's tokens of ids[1]. */
        var at = 0

        /**
         * Follows the context from the previous request to this one: the previous tokens from
         * [shift] on are the first [common] tokens of this request. Returns how many ids of the
         * track are still valid (0: none).
         */
        fun follow(shift: Int, common: Int): Int {
            if (length == 0 || common == 0) return 0
            at -= shift
            // ids[k] (k >= 1) stands for token at + k - 1; ids[0] for token at - 1 unless synthetic.
            // A track that starts before the window is still right if the text only grew, or
            // only changed at the end (the window did not move: a look ahead, a deletion).
            val inside = at >= (if (synthetic) 0 else 1)
            if (!inside && shift != 0 && shift + common != previousCount) return 0
            // The tokens the track stands for (and, synthetic, the ones before) must be common.
            if (if (synthetic) at > common else at - 1 >= common) return 0
            return (1 + common - at).coerceIn(1, length)
        }

        /** Ids needed to run this track to the end of the context. */
        fun wanted(): Int = 1 + count - at

        /** Keeps the first [valid] states and runs the rest of the context; true if it changed. */
        fun extend(valid: Int): Boolean {
            val n = wanted()
            if (valid == n && n == length) return false
            for (k in valid until n) {
                steps++
                if (k > 0) ids[k] = tokens[at + k - 1]
                lm.copy(if (k == 0) zero else states[k - 1], states[k])
                lm.step(states[k], ids[k])
            }
            length = n
            return true
        }

        /** Starts this track over: from the marker at [a] - 1, or synthetic at [a]. */
        fun start(a: Int, fromMarker: Boolean) {
            at = a
            synthetic = !fromMarker
            ids[0] = if (fromMarker) tokens[a - 1] else NeuralBinding.CLAUSE
            length = 0
            extend(0)
        }
    }

    /** LSTM steps run so far (tests). */
    internal var steps = 0L
        private set

    /** Index in the last request's tokens where the network's window starts, and whether it starts with a marker (tests). */
    internal val window: Pair<Int, Boolean> get() = (if (main.synthetic) main.at else main.at - 1) to !main.synthetic

    private var main = Track()
    private var spare = Track()
    private var shadowActive = false

    /** The request's tokens (network ids), and which of them are segment markers. */
    private var tokens = IntArray(Tokenizer.MAX_CONTEXT)
    private var boundary = BooleanArray(Tokenizer.MAX_CONTEXT)
    private var count = 0
    private var previous = IntArray(Tokenizer.MAX_CONTEXT)
    private var previousCount = 0
    private var outputsValid = false

    private var z = FloatArray(0)
    private var logUnk = 0f
    private val topLogit = FloatArray(TOP_K)

    /** Dictionary ids of the network's [TOP_K] most likely next words (best first), see [topCount]. */
    val topWords = IntArray(TOP_K)
    var topCount = 0
        private set

    /** Points the network at [previousTokens] (the engine's context convention). */
    fun set(previousTokens: List<String>) {
        val swap = previous; previous = tokens; tokens = swap
        previousCount = count
        val from = (previousTokens.size - Tokenizer.MAX_CONTEXT).coerceAtLeast(0)
        count = previousTokens.size - from
        for (k in 0 until count) {
            val t = previousTokens[from + k]
            tokens[k] = binding.tokenId(t)
            boundary[k] = Tokenizer.isBoundary(t)
        }
        // How the context moved: the previous tokens from `shift` on start this one (the oldest
        // tokens fall out of the window as the text grows).
        var shift = 0
        var common = -1
        for (d in 0..minOf(previousCount, MAX_SHIFT)) {
            var c = 0
            while (c < count && d + c < previousCount && tokens[c] == previous[d + c]) c++
            if (c > common) { common = c; shift = d }
        }
        val m = main.follow(shift, common)
        val s = if (shadowActive) spare.follow(shift, common) else 0
        var changed: Boolean
        if (m > 0 && main.wanted() <= MAX_IDS) {
            changed = main.extend(m)
        } else {
            if (s > 0 && spare.wanted() <= MAX_IDS) {
                // The second track takes over.
                val old = main; main = spare; spare = old
                main.extend(s)
            } else {
                startFresh()
            }
            shadowActive = false
            changed = true
        }
        if (shadowActive) {
            if (s > 0 && spare.wanted() <= MAX_IDS) spare.extend(s) else shadowActive = false
        }
        if (!shadowActive && main.length >= SHADOW_AT) startShadow()
        if (changed || !outputsValid) {
            computeOutputs(main.states[main.length - 1])
            outputsValid = true
        }
    }

    /**
     * Main track over as much of the context as fits, from a segment start when that keeps at
     * least half a window of context.
     */
    private fun startFresh() {
        if (count + 1 <= MAX_IDS) return if (count > 0 && boundary[0]) main.start(1, fromMarker = true) else main.start(0, fromMarker = false)
        for (b in 0 until count) {
            if (boundary[b] && count - b <= MAX_IDS) {
                if (count - b >= SHADOW_AT) return main.start(b + 1, fromMarker = true)
                break
            }
        }
        main.start(count - (MAX_IDS - 1), fromMarker = false)
    }

    /**
     * Second track, [SHADOW_AT] ids behind the main one: at the end of the context when the main
     * track just reached that length, further back after a fresh start over a long context. It
     * starts at a segment start a few tokens before that point if there is one.
     */
    private fun startShadow() {
        val target = (count - (main.length - SHADOW_AT)).coerceIn(0, count)
        var a = target
        var fromMarker = false
        for (b in target - 1 downTo maxOf(0, target - SHADOW_LOOKBACK)) {
            if (boundary[b]) { a = b + 1; fromMarker = true; break }
        }
        spare.start(a, fromMarker)
        shadowActive = true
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
        /** Start token + up to 32 tokens: the training rows' length (`train.py --window 33`). */
        const val MAX_IDS = 33

        /** The second track starts once the main one holds this many ids... */
        const val SHADOW_AT = 17

        /** ...at the last segment start among the last tokens, if any. */
        const val SHADOW_LOOKBACK = 4

        /** Oldest tokens that may fall out of the context between two requests. */
        const val MAX_SHIFT = 8
        const val TOP_K = 24

        /** Words scanned for the network's own predictions (the most frequent ones). */
        const val TOP_SCAN = 4000
    }
}
