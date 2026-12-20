package dev.kiborde.engine.benchmark

import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import kotlin.random.Random

/**
 * Second-look benchmark on grammar mistakes rather than typos: held-out sentences in which some
 * words are replaced by what people commonly write instead ("à" -> "a", "est" -> "et",
 * "manger" -> "mangé"), committed as is; each word is then re-examined once the next one is
 * known, as the IME does. Measures the mistakes fixed and the correct words broken.
 */
class GrammarNoise(private val engine: KibordeEngine, private val rate: Double = 0.5, seed: Int = 5) {
    private val random = Random(seed)

    class Result(val words: Int, val mistakes: Int, val fixed: Int, val correct: Int, val broken: Int, val examples: List<String>) {
        val fixRate get() = Benchmark.pct(fixed, mistakes)
        val breakRate get() = Benchmark.pct(broken, correct)
    }

    /** The mistake people make for [word], or null. */
    private fun mistake(word: String): String? {
        val w = CharFolding.lower(word)
        SWAPS[w]?.let { return it }
        for ((from, to) in ENDINGS) {
            if (w.length - from.length >= 3 && w.endsWith(from)) {
                val m = w.dropLast(from.length) + to
                if (engine.isKnownWord(m)) return m
            }
        }
        return null
    }

    fun run(sentences: List<String>): Result {
        var words = 0; var mistakes = 0; var fixed = 0; var correct = 0; var broken = 0
        val examples = ArrayList<String>()
        val misses = ArrayList<String>()
        for (sentence in sentences) for (segment in Tokenizer.segments(sentence)) {
            val start = if (Tokenizer.isBoundary(segment[0])) 1 else 0
            val head = segment.take(start)
            val target = segment.drop(start)
            val written = target.toMutableList()
            val noised = BooleanArray(target.size)
            for (i in target.indices) {
                if (random.nextDouble() >= rate) continue
                val m = mistake(target[i]) ?: continue
                written[i] = m
                noised[i] = true
            }
            for (i in written.indices) {
                // Second look at word i once word i + 1 is written (never at the end of a run).
                if (i + 1 < written.size && !written[i].endsWith('\'')) {
                    val context = (head + written.take(i)).takeLast(Tokenizer.MAX_CONTEXT)
                    engine.reviseWord(RevisionRequest(context, written[i], listOf(written[i + 1])))?.let { written[i] = it.replacement }
                }
                words++
                val ok = CharFolding.lower(written[i]) == CharFolding.lower(target[i])
                if (noised[i]) {
                    mistakes++
                    if (ok) fixed++
                    else if (misses.size < 40) misses += "MISSED ${(target.take(i) + "[" + written[i] + "]" + target.drop(i + 1).take(1)).joinToString(" ")} (want ${target[i]})"
                } else {
                    correct++
                    if (!ok) {
                        broken++
                        if (examples.size < 30) examples += "BROKE ${target.take(i + 2).joinToString(" ")} -> ${written[i]}"
                    }
                }
            }
        }
        return Result(words, mistakes, fixed, correct, broken, examples + misses)
    }

    companion object {
        private val SWAPS = mapOf(
            "à" to "a", "où" to "ou", "là" to "la", "dès" to "des", "ça" to "sa", "dû" to "du",
            "est" to "et", "et" to "est", "sont" to "son", "ont" to "on", "ses" to "ces", "ces" to "ses",
            "peut" to "peu", "leurs" to "leur", "tous" to "tout", "quelle" to "quel", "cette" to "cet",
        )
        private val ENDINGS = listOf("er" to "é", "é" to "er", "er" to "e", "é" to "e", "ée" to "é", "ez" to "er")
    }
}
