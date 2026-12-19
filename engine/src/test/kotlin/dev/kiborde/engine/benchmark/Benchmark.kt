package dev.kiborde.engine.benchmark

import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.LanguageConfig
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.correction.CorrectionParams
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/**
 * Quality benchmark: types held-out sentences with a noisy [TypingSimulator] and measures what
 * a user would get (autocorrection applied on each separator, as the IME does).
 */
class Benchmark(
    private val engine: KibordeEngine,
    private val geometry: KeyboardGeometry,
    private val sigma: Float,
    private val seed: Int = 42,
) {
    class Result(
        val label: String,
        val units: Int,
        val typedCorrect: Int,
        val correctAfter: Int,
        val perfectUnits: Int,
        val falseCorrections: Int,
        val corruptedUnits: Int,
        val corruptedTop3: Int,
        val corruptedFixed: Int,
        val predictions: Int,
        val predTop1: Int,
        val predTop3: Int,
        val kssTyped: Long,
        val kssTotal: Long,
        val latenciesMicros: LongArray,
        val examples: List<String>,
        /** Uncorrected corrupted units by cause. */
        val missCauses: Map<String, Int> = emptyMap(),
    ) {
        val accuracyBefore get() = pct(typedCorrect, units)
        val accuracyAfter get() = pct(correctAfter, units)
        val falseCorrectionRate get() = pct(falseCorrections, perfectUnits)
        val top3Recall get() = pct(corruptedTop3, corruptedUnits)
        val fixRate get() = pct(corruptedFixed, corruptedUnits)
        val predTop1Rate get() = pct(predTop1, predictions)
        val predTop3Rate get() = pct(predTop3, predictions)
        val keystrokeSavings get() = if (kssTotal == 0L) 0.0 else 100.0 * (1.0 - kssTyped.toDouble() / kssTotal)
        fun latency(p: Double): Double {
            if (latenciesMicros.isEmpty()) return 0.0
            val s = latenciesMicros.sortedArray()
            return s[((s.size - 1) * p).toInt()] / 1000.0
        }
        val latencyMean get() = if (latenciesMicros.isEmpty()) 0.0 else latenciesMicros.average() / 1000.0

        fun summary() = "%-34s acc %5.2f%% -> %5.2f%% | false corr %4.2f%% | fixed %5.2f%% top3 %5.2f%% | pred@1 %5.2f%% @3 %5.2f%% | KSS %5.2f%% | lat mean %.2f p95 %.2f max %.1f ms".format(
            label, accuracyBefore, accuracyAfter, falseCorrectionRate, fixRate, top3Recall, predTop1Rate, predTop3Rate,
            keystrokeSavings, latencyMean, latency(0.95), latency(1.0),
        )
    }

    /** One unit typed by the user: a word, or an elision + word typed without its apostrophe. */
    private class Unit(val target: String, val context: List<String>, val sentenceStart: Boolean, val elisionLength: Int = 0)

    fun run(label: String, sentences: List<String>, kssEvery: Int = 4, examplesMax: Int = 40): Result {
        val random = Random(seed)
        // Independent streams: the typed input must not depend on the engine's outputs.
        val sim = TypingSimulator(geometry, Random(seed * 31 + 1), sigma)
        val sampling = Random(seed * 17 + 3)
        var units = 0; var typedCorrect = 0; var correctAfter = 0; var perfect = 0; var falseCorr = 0
        var corrupted = 0; var corruptedTop3 = 0; var corruptedFixed = 0
        var predictions = 0; var predTop1 = 0; var predTop3 = 0
        var kssTyped = 0L; var kssTotal = 0L
        val latencies = ArrayList<Long>(sentences.size * 12)
        val examples = ArrayList<String>()
        val causes = LinkedHashMap<String, Int>()
        var falseExamples = 0
        var missExamples = 0
        for ((si, sentence) in sentences.withIndex()) {
            for (segment in Tokenizer.segments(sentence)) {
                val tokens = segment
                var i = if (tokens[0] == Tokenizer.SENTENCE_START) 1 else 0
                while (i < tokens.size) {
                    val context = tokens.subList(maxOf(0, i - 3), i)
                    // Next-word prediction for every token.
                    val pred = engine.suggest(SuggestionRequest(context, TypedWord.EMPTY, capsFor(tokens, i), 3, learningAllowed = false))
                    val p = pred.suggestions.filter { it.kind == SuggestionKind.PREDICTION }.map { CharFolding.lower(it.text) }
                    predictions++
                    val lowerTok = CharFolding.lower(tokens[i])
                    // A predicted elision may come merged with its successor ("l'heure").
                    val merged = if (lowerTok.endsWith('\'') && i + 1 < tokens.size) lowerTok + CharFolding.lower(tokens[i + 1]) else null
                    val hit = { s: String -> s == lowerTok || s == merged }
                    if (p.firstOrNull()?.let(hit) == true) predTop1++
                    if (p.take(3).any(hit)) predTop3++
                    if (si % kssEvery == 0) {
                        val (typedKeys, total) = keystrokes(sim, tokens, i, context)
                        kssTyped += typedKeys; kssTotal += total
                    }

                    val tok = tokens[i]
                    val isElision = tok.endsWith('\'') && i + 1 < tokens.size
                    val unit: Unit
                    if (isElision && random.nextDouble() < 0.5) {
                        unit = Unit(tok + tokens[i + 1], context, i == 1 && tokens[0] == Tokenizer.SENTENCE_START, tok.length)
                        i += 2
                    } else if (isElision) {
                        // Typed with its apostrophe: committed as-is by the IME.
                        engine.onWordCommitted(CommitEvent(context, tok, tok, wasAutoCorrected = false, wasPickedFromSuggestions = false, learningAllowed = false))
                        i += 1
                        continue
                    } else {
                        unit = Unit(tok, context, i == 1 && tokens[0] == Tokenizer.SENTENCE_START)
                        i += 1
                    }
                    val target = unit.target
                    val capitalise = unit.sentenceStart || (target[0].isUpperCase() && random.nextDouble() < 0.5)
                    val typed = sim.type(target, capitalise, unit.elisionLength)
                    val caps = if (unit.sentenceStart) CapsMode.FIRST_LETTER else CapsMode.NONE
                    val t0 = System.nanoTime()
                    val r = engine.suggest(SuggestionRequest(unit.context, typed, caps, 3, learningAllowed = false))
                    latencies += (System.nanoTime() - t0) / 1000
                    val output = r.autoCorrection?.text ?: typed.text
                    // As the IME does: the language mixer learns from committed words.
                    engine.onWordCommitted(CommitEvent(unit.context, output, typed.text, r.autoCorrection != null, false, learningAllowed = false))
                    val ok = CharFolding.lower(output) == CharFolding.lower(target)
                    val typedOk = CharFolding.lower(typed.text) == CharFolding.lower(target)
                    units++
                    if (typedOk) typedCorrect++
                    if (ok) correctAfter++
                    if (typedOk) {
                        perfect++
                        if (!ok) {
                            falseCorr++
                            if (falseExamples < examplesMax) falseExamples++
                            if (falseExamples < examplesMax) examples += "FALSE  ${unit.context.joinToString(" ")} [${typed.text}] -> ${output}"
                        }
                    } else {
                        corrupted++
                        if (ok) corruptedFixed++
                        val top3 = r.suggestions.filter { it.kind != SuggestionKind.EMOJI }.take(3).map { CharFolding.lower(it.text) }
                        if (CharFolding.lower(target) in top3) corruptedTop3++
                        if (!ok) {
                            val inTop3 = CharFolding.lower(target) in top3
                            val cause = when {
                                r.autoCorrection != null -> "wrong autocorrection"
                                !inTop3 -> "target not in top 3"
                                r.typedWordIsValid -> "typed is a valid word (no AC)"
                                else -> "unknown typed, in top 3, no AC"
                            }
                            causes.merge(cause, 1, Int::plus)
                        }
                        if (!ok && missExamples < examplesMax && sampling.nextDouble() < 0.25) {
                            missExamples++
                            examples += "MISS   ${unit.context.joinToString(" ")} [${typed.text}] -> $output (want $target) ${r.suggestions.map { it.text }}"
                        }
                    }
                }
            }
        }
        return Result(label, units, typedCorrect, correctAfter, perfect, falseCorr, corrupted, corruptedTop3, corruptedFixed,
            predictions, predTop1, predTop3, kssTyped, kssTotal, latencies.toLongArray(), examples, causes)
    }

    /**
     * Keystrokes to enter tokens[i] with perfect taps when the user picks the target as soon as
     * it shows in the top-3 suggestions (picking inserts the word and the space). Returns
     * (keystrokes used, keystrokes without suggestions).
     */
    private fun keystrokes(sim: TypingSimulator, tokens: List<String>, i: Int, context: List<String>): Pair<Int, Int> {
        val target = tokens[i]
        val lower = CharFolding.lower(target)
        val caps = capsFor(tokens, i)
        val total = target.length + 1
        for (k in 0 until target.length) {
            val prefix = target.substring(0, k)
            val r = engine.suggest(SuggestionRequest(context, if (k == 0) TypedWord.EMPTY else sim.perfect(prefix), caps, 3, learningAllowed = false))
            val top3 = r.suggestions.filter { it.kind != SuggestionKind.EMOJI && it.kind != SuggestionKind.TYPED }.take(3)
            if (top3.any { CharFolding.lower(it.text) == lower }) return (k + 1) to total
        }
        return total to total
    }

    private fun capsFor(tokens: List<String>, i: Int) =
        if (i == 1 && tokens[0] == Tokenizer.SENTENCE_START) CapsMode.FIRST_LETTER else CapsMode.NONE

    companion object {
        fun pct(a: Int, b: Int) = if (b == 0) 0.0 else 100.0 * a / b
    }
}

/** Command-line entry point: `./gradlew :engine:benchmark [-Pargs="..."]`. */
fun main(args: Array<String>) {
    val opts = args.toList().chunked(2).filter { it.size == 2 }.associate { it[0].removePrefix("--") to it[1] }
    val root = File(opts["root"] ?: "..").canonicalFile
    val data = File(opts["data"] ?: "/path/to/kiborde/build-data/out")
    val frDictFile = File(opts["fr"] ?: "$root/app/src/main/assets/dict/fr.kdict")
    val enDictFile = File(opts["en"] ?: "$root/app/src/main/assets/dict/en.kdict")
    val limit = opts["limit"]?.toInt() ?: 5000
    val sigma = opts["sigma"]?.toFloat() ?: 0.30f
    val params = ParamOverrides.apply(CorrectionParams(), opts["set"])
    val report = StringBuilder()
    fun log(s: String) { println(s); report.append(s).append('\n') }

    val runtime = Runtime.getRuntime()
    System.gc(); Thread.sleep(200)
    val heapBefore = runtime.totalMemory() - runtime.freeMemory()
    val t0 = System.nanoTime()
    val fr = Dictionary.load(frDictFile)
    val loadMs = (System.nanoTime() - t0) / 1e6
    System.gc(); Thread.sleep(200)
    val heapFr = (runtime.totalMemory() - runtime.freeMemory() - heapBefore) / 1e6
    val en = if (enDictFile.exists()) Dictionary.load(enDictFile) else null
    log("fr.kdict: %.1f MB, load %.0f ms, heap +%.1f MB, %d words, %d bigrams, %d trigrams".format(
        frDictFile.length() / 1e6, loadMs, heapFr, fr.info.wordCount, fr.info.bigramCount, fr.info.trigramCount))

    val frSentences = File(data, "fr/test_sentences.txt").readLines().filter { it.isNotBlank() }.take(limit)
    val geometryFr = StandardLayouts.azertyPhone()
    val userDir = Files.createTempDirectory("kiborde-bench").toFile()
    val modes = (opts["modes"] ?: "fr").split(',')
    val results = ArrayList<Benchmark.Result>()
    if ("fr" in modes) {
        val engine = KibordeEngine.create(listOf(fr), userDir, null, EngineConfig(learningEnabled = false), params)
        engine.setKeyboardGeometry(geometryFr)
        // Warm-up (JIT) on a few sentences, not measured.
        Benchmark(engine, geometryFr, sigma, seed = 7).run("warmup", frSentences.take(100), kssEvery = 1000)
        results += Benchmark(engine, geometryFr, sigma).run(opts["label"] ?: "fr σ=$sigma", frSentences, opts["kss"]?.toInt() ?: 4)
    }
    if ("frsigma" in modes) {
        val engine = KibordeEngine.create(listOf(fr), userDir, null, EngineConfig(learningEnabled = false), params)
        engine.setKeyboardGeometry(geometryFr)
        for (s in listOf(0.2f, 0.35f, 0.45f)) results += Benchmark(engine, geometryFr, s).run("fr σ=$s", frSentences, kssEvery = 1_000_000)
    }
    if (en != null && "fren" in modes) {
        val engine = KibordeEngine.create(listOf(fr, en), userDir, null,
            EngineConfig(learningEnabled = false, languages = listOf(LanguageConfig("fr", 1f), LanguageConfig("en", opts["enweight"]?.toFloat() ?: 0.5f))), params)
        engine.setKeyboardGeometry(geometryFr)
        results += Benchmark(engine, geometryFr, sigma).run("fr text, fr+en dicts σ=$sigma", frSentences, kssEvery = 1_000_000)
        val enFile = File(data, "en/test_sentences.txt")
        if (enFile.exists()) {
            val enSentences = enFile.readLines().filter { it.isNotBlank() }.take(opts["enlimit"]?.toInt() ?: 500)
            // A bilingual French user types English on the same AZERTY layout.
            results += Benchmark(engine, geometryFr, sigma).run("en text, fr+en dicts σ=$sigma", enSentences, kssEvery = 1_000_000)
            // Code switching: French and English sentences alternate.
            val mixed = enSentences.indices.flatMap { listOf(frSentences[it % frSentences.size], enSentences[it]) }
            results += Benchmark(engine, geometryFr, sigma).run("alternating fr/en sentences", mixed, kssEvery = 1_000_000)
            val enOnly = KibordeEngine.create(listOf(en), userDir, null, EngineConfig(learningEnabled = false, languages = listOf(LanguageConfig("en"))), params)
            enOnly.setKeyboardGeometry(geometryFr)
            results += Benchmark(enOnly, geometryFr, sigma).run("en text, en dict σ=$sigma", enSentences, kssEvery = 1_000_000)
        }
    }
    for (r in results) {
        log(r.summary())
        if (opts["causes"] == "1") log("    misses: " + r.missCauses.entries.joinToString { "${it.key}=${"%.2f".format(Benchmark.pct(it.value, r.units))}%" })
    }
    if (opts["examples"] != "0") results.firstOrNull()?.examples?.forEach { log("  $it") }
    opts["out"]?.let { File(it).writeText(report.toString()) }
    userDir.deleteRecursively()
}
