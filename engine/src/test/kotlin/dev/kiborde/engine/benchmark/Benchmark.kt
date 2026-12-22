package dev.kiborde.engine.benchmark

import dev.kiborde.engine.SuggestionResult
import dev.kiborde.engine.RevisionRequest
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
    /** False to drop touch coordinates (an IME that only reports characters). */
    private val useTouches: Boolean = true,
    /** Systematic aim offset of the simulated typist (key units). */
    private val biasX: Float = 0f,
    private val biasY: Float = 0f,
    /** Commits are learnable (touch adaptation, history): for warm-up runs. */
    private val learn: Boolean = false,
    /** Re-examine each word once the next one is committed, as the IME does. */
    private val revise: Boolean = true,
    /** False to measure next-word predictions only (and keystroke savings): nothing is typed. */
    private val typing: Boolean = true,
    /** Diagnostic: another predictor's top-3 for the same contexts (lower case), see [Result.probeTop3]. */
    private val probe: ((List<String>) -> List<String>)? = null,
    /**
     * Keystroke savings: picking an elision merged with the right successor ("l'heure") writes
     * both words. Off by default, so that savings stay comparable with earlier measures.
     */
    private val creditMerges: Boolean = false,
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
        /** The slowest suggest() request (context and typed word). */
        val slowest: String = "",
        /** Words changed by the second look: total, wrong -> right, right -> wrong. */
        val revised: Int = 0,
        val revisedGood: Int = 0,
        val revisedBad: Int = 0,
        /** Next-word predictions by position of the word: count, top-1 and top-3 hits ([Position]). */
        val predByPosition: Array<IntArray> = Array(3) { IntArray(Position.entries.size) },
        /** Top-3 hits of the diagnostic probe, when there is one. */
        val probeTop3: Int = 0,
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

    /** Where a predicted word stands in its line (the line is one message). */
    enum class Position(val label: String) {
        MESSAGE_START("first word of the message"),
        SENTENCE_START("first word of a later sentence"),
        CLAUSE_START("first word after , ; :"),
        OTHER("other words"),
    }

    /** One unit typed by the user: a word, or an elision + word typed without its apostrophe. */
    private class Unit(val target: String, val context: List<String>, val sentenceStart: Boolean, val elisionLength: Int = 0)

    /** A committed unit waiting for the next word (second look) before being scored. */
    private class Pending(val unit: Unit, val typed: TypedWord, val r: SuggestionResult, var output: String, val autocorrected: Boolean)

    /** Runs [sentences]; keystroke savings are measured on every [kssEvery]-th sentence (0: never). */
    fun run(label: String, sentences: List<String>, kssEvery: Int = 4, examplesMax: Int = 40): Result {
        val random = Random(seed)
        // Independent streams: the typed input must not depend on the engine's outputs.
        val sim = TypingSimulator(geometry, Random(seed * 31 + 1), sigma, biasX = biasX, biasY = biasY)
        val sampling = Random(seed * 17 + 3)
        var units = 0; var typedCorrect = 0; var correctAfter = 0; var perfect = 0; var falseCorr = 0
        var corrupted = 0; var corruptedTop3 = 0; var corruptedFixed = 0
        var predictions = 0; var predTop1 = 0; var predTop3 = 0; var probeTop3 = 0
        val byPos = Array(3) { IntArray(Position.entries.size) }
        var kssTyped = 0L; var kssTotal = 0L
        val latencies = ArrayList<Long>(sentences.size * 12)
        var slowestMicros = -1L
        var slowest = ""
        val examples = ArrayList<String>()
        val causes = LinkedHashMap<String, Int>()
        var falseExamples = 0
        var missExamples = 0
        var pending: Pending? = null
        var revised = 0; var revisedGood = 0; var revisedBad = 0
        fun finalize(p: Pending) {
            val ok = CharFolding.lower(p.output) == CharFolding.lower(p.unit.target)
            val typedOk = CharFolding.lower(p.typed.text) == CharFolding.lower(p.unit.target)
            units++
            if (typedOk) typedCorrect++
            if (ok) correctAfter++
            if (typedOk) {
                perfect++
                if (!ok) {
                    falseCorr++
                    if (falseExamples < examplesMax) falseExamples++
                    if (falseExamples < examplesMax) examples += "FALSE  ${p.unit.context.joinToString(" ")} [${p.typed.text}] -> ${p.output}"
                }
            } else {
                corrupted++
                if (ok) corruptedFixed++
                val top3 = p.r.suggestions.filter { it.kind != SuggestionKind.EMOJI }.take(3).map { CharFolding.lower(it.text) }
                if (CharFolding.lower(p.unit.target) in top3) corruptedTop3++
                if (!ok) {
                    val inTop3 = CharFolding.lower(p.unit.target) in top3
                    val cause = when {
                        p.autocorrected -> "wrong autocorrection"
                        !inTop3 -> "target not in top 3"
                        p.r.typedWordIsValid -> "typed is a valid word (no AC)"
                        else -> "unknown typed, in top 3, no AC"
                    }
                    causes.merge(cause, 1, Int::plus)
                }
                if (!ok && missExamples < examplesMax && (examplesMax > 1000 || sampling.nextDouble() < 0.25)) {
                    missExamples++
                    examples += "MISS   ${p.unit.context.joinToString(" ")} [${p.typed.text}] -> ${p.output} (want ${p.unit.target}) ${p.r.suggestions.map { it.text }}"
                }
            }
        }
        /** Second look at [p] once [next] is written, or ([boundary]) the punctuation ending its segment. */
        fun revisePending(p: Pending, next: String, boundary: String? = null) {
            val nextTokens = boundary?.let(::listOf) ?: Tokenizer.segments(next).flatten().filter { !Tokenizer.isBoundary(it) }
            if (nextTokens.isEmpty() || p.output.contains('\'')) return
            val rev = engine.reviseWord(RevisionRequest(p.unit.context, p.output, nextTokens)) ?: return
            val wasOk = CharFolding.lower(p.output) == CharFolding.lower(p.unit.target)
            val nowOk = CharFolding.lower(rev.replacement) == CharFolding.lower(p.unit.target)
            revised++
            if (!wasOk && nowOk) {
                revisedGood++
                if (revisedGood <= examplesMax) examples += "REVISE+ ${p.unit.context.joinToString(" ")} [${p.output}] $next -> ${rev.replacement}"
            }
            if (wasOk && !nowOk) {
                revisedBad++
                if (falseExamples < examplesMax) examples += "REVISE ${p.unit.context.joinToString(" ")} [${p.output}] $next -> ${rev.replacement}"
            }
            if (!wasOk && !nowOk && missExamples < examplesMax) examples += "REVISE? ${p.unit.context.joinToString(" ")} [${p.output}] $next -> ${rev.replacement} (want ${p.unit.target})"
            p.output = rev.replacement
        }
        for ((si, sentence) in sentences.withIndex()) {
            // The line is one message: the tokens written so far, each segment with its marker.
            val message = ArrayList<String>()
            val segments = clauseSegments(sentence)
            for ((segIndex, segment) in segments.withIndex()) {
                val tokens = segment
                var i = if (Tokenizer.isBoundary(tokens[0])) 1 else 0
                message += if (i == 1) tokens[0] else Tokenizer.CLAUSE_START
                val position = when {
                    tokens[0] == Tokenizer.SENTENCE_START && segIndex == 0 -> Position.MESSAGE_START
                    tokens[0] == Tokenizer.SENTENCE_START -> Position.SENTENCE_START
                    else -> Position.CLAUSE_START
                }
                val firstWord = i
                var kssCovered = 0
                while (i < tokens.size) {
                    val context = Tokenizer.contextOf(ArrayList(message))
                    // Next-word prediction for every token.
                    val pred = engine.suggest(SuggestionRequest(context, TypedWord.EMPTY, capsFor(tokens, i), 3, learningAllowed = false))
                    val p = pred.suggestions.filter { it.kind == SuggestionKind.PREDICTION }.map { CharFolding.lower(it.text) }
                    predictions++
                    val lowerTok = CharFolding.lower(tokens[i])
                    // A predicted elision may come merged with its successor ("l'heure").
                    val merged = if (lowerTok.endsWith('\'') && i + 1 < tokens.size) lowerTok + CharFolding.lower(tokens[i + 1]) else null
                    // A phrase suggestion ("ce soir") counts when all its words come next.
                    val phrases = phraseTargets(tokens, i)
                    val hit = { s: String -> s == lowerTok || s == merged || s in phrases }
                    val pos = (if (i == firstWord) position else Position.OTHER).ordinal
                    byPos[0][pos]++
                    if (p.firstOrNull()?.let(hit) == true) { predTop1++; byPos[1][pos]++ }
                    if (p.take(3).any(hit)) { predTop3++; byPos[2][pos]++ }
                    if (probe != null && probe.invoke(context).any(hit)) probeTop3++
                    if (kssEvery > 0 && si % kssEvery == 0) {
                        if (kssCovered > 0) {
                            // Already written by a phrase picked before.
                            kssCovered--
                            kssTotal += tokens[i].length + 1
                        } else {
                            val (typedKeys, total, covered) = keystrokes(sim, tokens, i, context)
                            kssTyped += typedKeys; kssTotal += total
                            kssCovered = covered
                        }
                    }

                    val tok = tokens[i]
                    if (!typing) {
                        message += tok
                        i++
                        continue
                    }
                    val isElision = tok.endsWith('\'') && i + 1 < tokens.size
                    val unit: Unit
                    if (isElision && random.nextDouble() < 0.5) {
                        unit = Unit(tok + tokens[i + 1], context, i == 1 && tokens[0] == Tokenizer.SENTENCE_START, tok.length)
                        message += tok
                        message += tokens[i + 1]
                        i += 2
                    } else if (isElision) {
                        // Typed with its apostrophe: committed as-is by the IME.
                        engine.onWordCommitted(CommitEvent(context, tok, tok, wasAutoCorrected = false, wasPickedFromSuggestions = false, learningAllowed = learn))
                        if (revise) pending?.let { revisePending(it, tok + (tokens.getOrNull(i + 1) ?: "")) }
                        pending?.let(::finalize)
                        pending = null
                        message += tok
                        i += 1
                        continue
                    } else {
                        unit = Unit(tok, context, i == 1 && tokens[0] == Tokenizer.SENTENCE_START)
                        message += tok
                        i += 1
                    }
                    val target = unit.target
                    val capitalise = unit.sentenceStart || (target[0].isUpperCase() && random.nextDouble() < 0.5)
                    val typed = sim.type(target, capitalise, unit.elisionLength)
                        .let { if (useTouches) it else TypedWord(it.text) }
                    val caps = if (unit.sentenceStart) CapsMode.FIRST_LETTER else CapsMode.NONE
                    val t0 = System.nanoTime()
                    val r = engine.suggest(SuggestionRequest(unit.context, typed, caps, 3, learningAllowed = learn))
                    val micros = (System.nanoTime() - t0) / 1000
                    latencies += micros
                    if (micros > slowestMicros) {
                        slowestMicros = micros
                        slowest = "${unit.context.joinToString(" ")} [${typed.text}] ${micros / 1000.0} ms"
                    }
                    val output = r.autoCorrection?.text ?: typed.text
                    // As the IME does: the language mixer learns from committed words.
                    engine.onWordCommitted(CommitEvent(unit.context, output, typed.text, r.autoCorrection != null, false, learningAllowed = learn))
                    if (revise) pending?.let { revisePending(it, output) }
                    pending?.let(::finalize)
                    pending = Pending(unit, typed, r, output, r.autoCorrection != null)
                }
                // The punctuation after the segment (if the line has one at its end) commits the
                // last word: the IME takes its second look then.
                val boundary = segments.getOrNull(segIndex + 1)?.firstOrNull()?.takeIf(Tokenizer::isBoundary)
                    ?: Tokenizer.SENTENCE_START.takeIf { sentence.trimEnd().lastOrNull()?.let { it in ".!?…" } == true }
                if (revise && typing && boundary != null) pending?.let { revisePending(it, "", boundary) }
                pending?.let(::finalize)
                pending = null
            }
        }
        return Result(label, units, typedCorrect, correctAfter, perfect, falseCorr, corrupted, corruptedTop3, corruptedFixed,
            predictions, predTop1, predTop3, kssTyped, kssTotal, latencies.toLongArray(), examples, causes, slowest,
            revised, revisedGood, revisedBad, byPos, probeTop3)
    }

    /**
     * Keystrokes to enter tokens[i] with perfect taps when the user picks the target as soon as
     * it shows in the top-3 suggestions (picking inserts the word and the space). Returns
     * (keystrokes used, keystrokes without suggestions).
     */
    private fun keystrokes(sim: TypingSimulator, tokens: List<String>, i: Int, context: List<String>): Triple<Int, Int, Int> {
        val target = tokens[i]
        val lower = CharFolding.lower(target)
        val caps = capsFor(tokens, i)
        val total = target.length + 1
        val phrases = phraseTargets(tokens, i)
        val merged = if (creditMerges && lower.endsWith('\'') && i + 1 < tokens.size) lower + CharFolding.lower(tokens[i + 1]) else null
        for (k in 0 until target.length) {
            val prefix = target.substring(0, k)
            val r = engine.suggest(SuggestionRequest(context, if (k == 0) TypedWord.EMPTY else sim.perfect(prefix), caps, 3, learningAllowed = false))
            val top3 = r.suggestions.filter { it.kind != SuggestionKind.EMOJI && it.kind != SuggestionKind.TYPED }.take(3)
                .map { CharFolding.lower(it.text) }
            // The longest phrase on offer first: it writes the following words too, as an elision
            // merged with its successor does.
            for (p in phrases.indices.reversed()) if (phrases[p] in top3) return Triple(k + 1, total, p + 1)
            if (merged != null && merged in top3) return Triple(k + 1, total, 1)
            if (lower in top3) return Triple(k + 1, total, 0)
        }
        return Triple(total, total, 0)
    }

    /** Lower-case texts of the phrases starting at tokens[i]: 2 words, then 3 (within the segment). */
    private fun phraseTargets(tokens: List<String>, i: Int): List<String> =
        (2..3).filter { i + it <= tokens.size }.map { n -> CharFolding.lower(tokens.subList(i, i + n).joinToString(" ")) }

    /**
     * [Tokenizer.segments], except that a run starting right after `, ; :` begins with
     * [Tokenizer.CLAUSE_START], as [Tokenizer.previousTokens] gives the IME.
     */
    private fun clauseSegments(sentence: String): List<List<String>> {
        val pieces = sentence.split(',', ';', ':')
        val out = ArrayList<List<String>>()
        for ((k, piece) in pieces.withIndex()) {
            for ((j, seg) in Tokenizer.segments(piece).withIndex()) {
                out += if (k > 0 && j == 0 && seg[0] == Tokenizer.SENTENCE_START) listOf(Tokenizer.CLAUSE_START) + seg.drop(1) else seg
            }
        }
        return out
    }

    private fun capsFor(tokens: List<String>, i: Int) =
        if (i == 1 && tokens[0] == Tokenizer.SENTENCE_START) CapsMode.FIRST_LETTER else CapsMode.NONE

    companion object {
        fun pct(a: Int, b: Int) = if (b == 0) 0.0 else 100.0 * a / b
    }
}

