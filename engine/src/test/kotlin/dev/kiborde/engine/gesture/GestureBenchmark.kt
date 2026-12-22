package dev.kiborde.engine.gesture

import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.engine.user.UserLexicon
import java.io.File
import kotlin.random.Random

/**
 * Gesture typing benchmark: synthesises traces ([GestureSimulator]) for frequent French words
 * (no context) and for the words of held-out sentences (with their context), decodes them and
 * measures top-1 / top-3 accuracy and latency. See engine/GESTURE.md.
 */
internal class GestureBenchmark(
    private val dict: Dictionary,
    private val geometry: KeyboardGeometry = StandardLayouts.azertyPhone(),
    private val params: GestureParams = GestureParams(),
    private val sigma: Float = 0.30f,
) {
    val decoder = GestureDecoder(params)
    private val slots = listOf(LanguageSlot(dict, 0))

    private val vocabulary: Set<String> by lazy {
        val v = GestureVocabulary.of(dict, params.dictionaryWords, params.successorsPerElision)
        (0 until v.size).mapTo(HashSet()) { v.form(it).toString() }
    }

    /** When set, misses that were pruned (not in the top 10) are explained. */
    var explainer: GestureExplainer? = null

    class Result(val label: String) {
        var units = 0
        var notSwipeable = 0
        var top1 = 0
        var top3 = 0
        var top10 = 0
        /** Targets that the decoder cannot produce (not among its swipeable words). */
        var outOfVocabulary = 0
        val latenciesMicros = ArrayList<Long>()
        var examined = 0L
        var scored = 0L
        val misses = ArrayList<String>()

        fun pct(a: Int) = if (units == 0) 0.0 else 100.0 * a / units
        fun latency(p: Double): Double {
            if (latenciesMicros.isEmpty()) return 0.0
            val s = latenciesMicros.sorted()
            return s[((s.size - 1) * p).toInt()] / 1000.0
        }

        fun summary() = "%-30s n=%5d (skipped %4d, oov %3d) | top1 %5.2f%% top3 %5.2f%% top10 %5.2f%% | lat mean %.2f p95 %.2f max %.1f ms | examined %d scored %d".format(
            label, units, notSwipeable, outOfVocabulary, pct(top1), pct(top3), pct(top10),
            if (latenciesMicros.isEmpty()) 0.0 else latenciesMicros.average() / 1000.0, latency(0.95), latency(1.0),
            if (units == 0) 0 else examined / units, if (units == 0) 0 else scored / units,
        )
    }

    /** One gesture to decode: [target] after [context]. */
    class Unit(val target: String, val context: List<String>, val caps: CapsMode = CapsMode.NONE)

    fun run(label: String, units: List<Unit>, seed: Int = 42, maxMisses: Int = 30): Result {
        val sim = GestureSimulator(geometry, Random(seed), sigma)
        val r = Result(label)
        for (u in units) {
            val trace = sim.trace(u.target)
            if (trace == null || !sim.triggersGesture(trace)) { r.notSwipeable++; continue }
            val t0 = System.nanoTime()
            val res = decoder.decode(GestureRequest(u.context, trace.points, trace.times, u.caps, 10), geometry, slots, UserLexicon.EMPTY)
            r.latenciesMicros += (System.nanoTime() - t0) / 1000
            r.examined += decoder.lastExamined
            r.scored += decoder.lastScored
            r.units++
            val want = norm(u.target)
            val got = res.suggestions.map { norm(it.text) }
            // Capitals often lose their accent in the source texts ("Egypte"): accept "Égypte".
            val rank = if (u.target[0].isUpperCase() && !CharFolding.isAccented(u.target[0])) {
                got.indexOfFirst { CharFolding.fold(it) == CharFolding.fold(want) && it.substring(1) == want.substring(1) }
            } else got.indexOf(want)
            if (rank == 0) r.top1++
            if (rank in 0..2) r.top3++
            if (rank >= 0) r.top10++
            if (want !in vocabulary && rank < 0) r.outOfVocabulary++
            if (rank != 0 && r.misses.size < maxMisses) {
                val a = trace.points.first(); val b = trace.points.last()
                r.misses += "%-24s %-14s rank %2d  %-40s (trace %s..%s, %d pts)".format(u.context.joinToString(" ").takeLast(24), u.target, rank,
                    got.take(4), nearest(a.x, a.y), nearest(b.x, b.y), trace.points.size)
                if (rank < 0) explainer?.let { r.misses += it.explain(u.target, trace).trimEnd() }
            }
        }
        return r
    }

    private fun nearest(x: Float, y: Float): Char =
        geometry.keys.minBy { (it.centerX - x) * (it.centerX - x) + (it.centerY - y) * (it.centerY - y) }.char

    private fun norm(s: String) = CharFolding.lower(Tokenizer.normalizeApostrophes(s))

    companion object {
        /** `build-data/out` of the nearest parent folder, with its test sentences; null in a fresh clone. */
        fun corpusFolder(): File? = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "build-data/out") }.firstOrNull { File(it, "fr/test_sentences.txt").exists() }

        /** The [count] most frequent swipeable words of the unigram list (elisions excluded). */
        fun frequentWords(unigrams: File, count: Int): List<Unit> =
            unigrams.useLines { lines ->
                lines.map { it.substringBefore('\t') }
                    .filter { w -> !w.endsWith('\'') && w.length >= 2 && w.all { it.isLetter() || it == '\'' || it == '-' } }
                    .take(count).map { Unit(it, emptyList()) }.toList()
            }

        /**
         * Words of [sentences] with their context (as the IME would send it). A leading elision
         * is swiped together with its word half of the time ("j'ai"); otherwise it is typed and
         * becomes context.
         */
        fun sentenceUnits(sentences: List<String>, seed: Int = 7): List<Unit> {
            val random = Random(seed)
            val out = ArrayList<Unit>()
            for (sentence in sentences) for (tokens in Tokenizer.segments(sentence)) {
                var i = if (tokens[0] == Tokenizer.SENTENCE_START) 1 else 0
                while (i < tokens.size) {
                    val context = tokens.subList(maxOf(0, i - 3), i)
                    val start = i == 1 && tokens[0] == Tokenizer.SENTENCE_START
                    val caps = if (start) CapsMode.FIRST_LETTER else CapsMode.NONE
                    val tok = tokens[i]
                    if (tok.endsWith('\'') && i + 1 < tokens.size) {
                        if (random.nextBoolean()) { out += Unit(tok + tokens[i + 1], context, caps); i += 2 } else i++
                        continue
                    }
                    out += Unit(tok, context, caps)
                    i++
                }
            }
            return out
        }

        fun parseParams(spec: String?, base: GestureParams = GestureParams()): GestureParams {
            if (spec.isNullOrBlank()) return base
            var p = base
            for (kv in spec.split(',')) {
                val (k, v) = kv.split('=').let { it[0].trim() to it[1].trim() }
                p = when (k) {
                    "samplePoints" -> p.copy(samplePoints = v.toInt())
                    "yScale" -> p.copy(yScale = v.toFloat())
                    "dictionaryWords" -> p.copy(dictionaryWords = v.toInt())
                    "successorsPerElision" -> p.copy(successorsPerElision = v.toInt())
                    "startRadius" -> p.copy(startRadius = v.toFloat())
                    "endRadius" -> p.copy(endRadius = v.toFloat())
                    "passRadius" -> p.copy(passRadius = v.toFloat())
                    "minLengthRatio" -> p.copy(minLengthRatio = v.toFloat())
                    "maxLengthRatio" -> p.copy(maxLengthRatio = v.toFloat())
                    "lengthSlack" -> p.copy(lengthSlack = v.toFloat())
                    "dtwBand" -> p.copy(dtwBand = v.toFloat())
                    "locationWeight" -> p.copy(locationWeight = v.toFloat())
                    "letterWeight" -> p.copy(letterWeight = v.toFloat())
                    "shapeWeight" -> p.copy(shapeWeight = v.toFloat())
                    "gestureMargin" -> p.copy(gestureMargin = v.toFloat())
                    "lmWeight" -> p.copy(lmWeight = v.toFloat())
                    "vulgarPenalty" -> p.copy(vulgarPenalty = v.toFloat())
                    else -> error("unknown parameter $k")
                }
            }
            return p
        }
    }
}

/**
 * `java ... dev.kiborde.engine.gesture.GestureBenchmarkKt [--words 3000] [--sentences 400]
 * [--sigma 0.3] [--set k=v,k=v] [--dict path] [--data dir]`, or the `GestureBenchmarkTest` test
 * with `KIBORDE_GESTURE_BENCH=full`.
 */
fun main(args: Array<String>) {
    val opts = args.toList().chunked(2).filter { it.size == 2 }.associate { it[0].removePrefix("--") to it[1] }
    val report = runGestureBenchmark(opts)
    opts["out"]?.let { File(it).writeText(report) }
}

internal fun runGestureBenchmark(opts: Map<String, String>, log: (String) -> kotlin.Unit = ::println): String {
    val sb = StringBuilder()
    fun out(s: String) { log(s); sb.append(s).append('\n') }
    val root = File(opts["root"] ?: "..").canonicalFile.let { if (File(it, "engine").exists()) it else File(".").canonicalFile.parentFile }
    val data = opts["data"]?.let(::File) ?: GestureBenchmark.corpusFolder() ?: error("test sentences not found: pass --data <dir with fr/test_sentences.txt>")
    val dictFile = File(opts["dict"] ?: "$root/app/src/main/assets/dict/fr.kdict")
    val dict = Dictionary.load(dictFile)
    val params = GestureBenchmark.parseParams(opts["set"])
    val sigmas = (opts["sigma"] ?: "0.30").split(';').map { it.toFloat() }
    val words = GestureBenchmark.frequentWords(File(data, "fr/unigrams.tsv"), opts["words"]?.toInt() ?: 3000)
    val sentences = File(data, "fr/test_sentences.txt").readLines().filter { it.isNotBlank() }
    val nSentences = opts["sentences"]?.toInt() ?: 400
    val sentenceUnits = GestureBenchmark.sentenceUnits(sentences.take(nSentences))
    for (sigma in sigmas) {
        val geometry = if (opts["layout"] == "qwerty") StandardLayouts.qwertyPhone() else StandardLayouts.azertyPhone()
        val bench = GestureBenchmark(dict, geometry, params, sigma)
        if (opts["explain"] == "1") bench.explainer = GestureExplainer(dict, geometry, params)
        val t0 = System.nanoTime()
        bench.decoder.prepare(geometry, listOf(LanguageSlot(dict, 0)), UserLexicon.EMPTY)
        out("index build: %.0f ms".format((System.nanoTime() - t0) / 1e6))
        if (sigma == sigmas.first()) {
            val v = GestureVocabulary.of(dict, params.dictionaryWords, params.successorsPerElision)
            val idx = GestureIndex.build(GestureKeyboard(geometry, params.yScale), v)
            val chars = (0 until v.size).sumOf { v.form(it).length }
            out("vocabulary: %d entries, %.1f MB; index: %d entries, %.1f MB".format(
                v.size, (v.size * 9L + chars * 2L) / 1e6, idx.size, (idx.size * 9L + idx.seq.size + idx.bucketStart.size * 4L) / 1e6))
        }
        // Warm-up (JIT), not measured: different sentences.
        bench.run("warmup", GestureBenchmark.sentenceUnits(sentences.takeLast(150), seed = 3), seed = 1)
        val results = listOf(
            bench.run("top-${words.size} words, no ctx σ=$sigma", words),
            bench.run("sentences, context σ=$sigma", sentenceUnits),
            bench.run("sentences, no ctx σ=$sigma", sentenceUnits.map { GestureBenchmark.Unit(it.target, emptyList(), it.caps) }),
        )
        for (r in results) out(r.summary())
        if (sigma == sigmas.first()) {
            // Worst cases: random letter strings of 2-30 letters (long, zig-zagging traces).
            val rnd = Random(5)
            val letters = "azertyuiopqsdfghjklmwxcvbn"
            val scribbles = List(500) { GestureBenchmark.Unit(String(CharArray(2 + rnd.nextInt(29)) { letters[rnd.nextInt(letters.length)] }), emptyList()) }
            out(bench.run("stress: random 2-30 letters", scribbles).summary().replace(Regex("top1.*\\| lat"), "| lat"))
            out(coldStart(dict))
        }
        if (opts["misses"] != "0") for (r in results.take(2)) {
            out("  misses (${r.label}):")
            r.misses.forEach { out("    $it") }
        }
    }
    return sb.toString()
}

/** First gesture through a fresh [KibordeEngine], after its warm-up thread had time to run, and without it. */
private fun coldStart(dict: Dictionary): String {
    val geometry = StandardLayouts.azertyPhone()
    val trace = GestureSimulator(geometry, Random(9)).trace("bonjour")!!
    val request = GestureRequest(listOf(Tokenizer.SENTENCE_START), trace.points, trace.times)
    val dir = java.nio.file.Files.createTempDirectory("kiborde-gesture").toFile()
    val engine = KibordeEngine.create(listOf(dict), dir, null, EngineConfig(learningEnabled = false))
    engine.setKeyboardGeometry(StandardLayouts.azertyPhone(width = 1080f, rowHeight = 165f)) // same layout, other size
    Thread.sleep(1500)
    var t0 = System.nanoTime()
    engine.decodeGesture(request)
    val warmed = (System.nanoTime() - t0) / 1e6
    val decoder = GestureDecoder()
    t0 = System.nanoTime()
    decoder.decode(request, geometry, listOf(LanguageSlot(dict, 0)), UserLexicon.EMPTY)
    val lazy = (System.nanoTime() - t0) / 1e6
    dir.deleteRecursively()
    return "first gesture: %.1f ms after the engine's background warm-up, %.0f ms with lazy index building".format(warmed, lazy)
}
