package dev.kiborde.engine.benchmark

import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.io.File
import kotlin.random.Random

/**
 * Second-look benchmark on grammar mistakes rather than typos: held-out sentences in which some
 * words are replaced by what people commonly write instead ("à" -> "a", "est" -> "et",
 * "manger" -> "mangé"), committed as is; each word is then re-examined once the next one is
 * known, as the IME does. With [endLook], the last word of each sentence or clause is also
 * re-examined when the punctuation after it is typed. Measures the mistakes fixed and the
 * correct words broken.
 *
 * [mistakes] gives the mistakes written for a (lower-case) word: [common] (the original set,
 * whose first known option is written), or the sets built from the Lexique lexicon ([Lexicon])
 * and [homophones] (one known option at random).
 */
class GrammarNoise(
    private val engine: KibordeEngine,
    private val mistakes: (String) -> List<String>,
    private val rate: Double = 0.5,
    seed: Int = 5,
    private val endLook: Boolean = false,
) {
    private val firstOption = mistakes === common
    private val random = Random(seed)

    class Result(
        val words: Int, val mistakes: Int, val fixed: Int, val correct: Int, val broken: Int, val examples: List<String>,
        /** Duration of each second look (µs). */
        val latencies: LongArray = LongArray(0),
    ) {
        val fixRate get() = Benchmark.pct(fixed, mistakes)
        val breakRate get() = Benchmark.pct(broken, correct)
        /** "mean / p95" in ms. */
        val latency: String get() {
            if (latencies.isEmpty()) return "-"
            val sorted = latencies.sorted()
            return "%.2f / %.2f ms".format(sorted.average() / 1000, sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.size - 1)] / 1000.0)
        }
    }

    /** The mistake written for [word], or null. */
    private fun mistake(word: String): String? {
        val options = mistakes(CharFolding.lower(word)).filter { engine.isKnownWord(it) }
        return when {
            options.isEmpty() -> null
            firstOption || options.size == 1 -> options[0]
            else -> options[random.nextInt(options.size)]
        }
    }

    fun run(sentences: List<String>): Result {
        var words = 0; var mistakes = 0; var fixed = 0; var correct = 0; var broken = 0
        val examples = ArrayList<String>()
        val misses = ArrayList<String>()
        val latencies = ArrayList<Long>()
        for (sentence in sentences) {
            val segments = Tokenizer.segments(sentence)
            for ((s, segment) in segments.withIndex()) {
                val start = if (Tokenizer.isBoundary(segment[0])) 1 else 0
                val head = segment.take(start)
                val target = segment.drop(start)
                // What follows the segment: the next one's start, or the end of the sentence.
                val after = segments.getOrNull(s + 1)?.firstOrNull()?.takeIf(Tokenizer::isBoundary) ?: Tokenizer.SENTENCE_START
                val written = target.toMutableList()
                val noised = BooleanArray(target.size)
                for (i in target.indices) {
                    if (random.nextDouble() >= rate) continue
                    val m = mistake(target[i]) ?: continue
                    written[i] = m
                    noised[i] = true
                }
                for (i in written.indices) {
                    // Second look at word i once word i + 1 is written, or the punctuation after the run.
                    val next = when {
                        i + 1 < written.size -> written[i + 1]
                        endLook -> after
                        else -> null
                    }
                    if (next != null && !written[i].endsWith('\'')) {
                        val context = (head + written.take(i)).takeLast(Tokenizer.MAX_CONTEXT)
                        val t0 = System.nanoTime()
                        val r = engine.reviseWord(RevisionRequest(context, written[i], listOf(next)))
                        latencies += (System.nanoTime() - t0) / 1000
                        r?.let { written[i] = it.replacement }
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
                            if (examples.size < 80) examples += "BROKE ${target.take(i + 2).joinToString(" ")} -> ${written[i]}"
                        }
                    }
                }
            }
        }
        return Result(words, mistakes, fixed, correct, broken, examples + misses, latencies.toLongArray())
    }

    companion object {
        private val SWAPS = mapOf(
            "à" to "a", "où" to "ou", "là" to "la", "dès" to "des", "ça" to "sa", "dû" to "du",
            "est" to "et", "et" to "est", "sont" to "son", "ont" to "on", "ses" to "ces", "ces" to "ses",
            "peut" to "peu", "leurs" to "leur", "tous" to "tout", "quelle" to "quel", "cette" to "cet",
        )
        private val ENDINGS = listOf("er" to "é", "é" to "er", "er" to "e", "é" to "e", "ée" to "é", "ez" to "er")

        /** The original set (accents, homophones, infinitive / participle endings): one mistake per word. */
        val common: (String) -> List<String> = { w ->
            SWAPS[w]?.let { listOf(it) }
                ?: ENDINGS.filter { (from, _) -> w.length - from.length >= 3 && w.endsWith(from) }.map { (from, to) -> w.dropLast(from.length) + to }
        }

        /** Homophones written for one another, both ways (ou / où, leur / leurs, quelque / quelques...). */
        val homophones: (String) -> List<String> = run {
            val pairs = listOf(
                "où" to "ou", "leur" to "leurs", "quelque" to "quelques", "ce" to "se", "ça" to "sa", "on" to "ont",
                "son" to "sont", "peu" to "peut", "peux" to "peut", "quand" to "quant", "près" to "prêt", "mais" to "mes",
                "ces" to "ses", "et" to "est", "tout" to "tous", "quel" to "quelle", "quels" to "quelles", "a" to "à",
                "la" to "là", "du" to "dû", "sur" to "sûr", "voir" to "voire",
            )
            val m = HashMap<String, MutableList<String>>()
            for ((a, b) in pairs) { m.getOrPut(a) { ArrayList() } += b; m.getOrPut(b) { ArrayList() } += a }
            ({ w: String -> m[w].orEmpty() })
        }
    }

    /**
     * Agreement and conjugation mistakes from Lexique 3 (`build-data/raw/fr/lexique/Lexique383.tsv`,
     * CC BY-SA): only the ones that sound the same, which are the ones people make.
     *  - [agreement]: a plural or feminine noun, adjective or past participle written as the
     *    form of the same word with fewer marks ("choses" -> "chose", "petits" -> "petit",
     *    "mangées" -> "mangé", "parties" -> "parti");
     *  - [conjugation]: a conjugated verb written as another person or tense of the same verb
     *    ("mangent" -> "mange", "allait" -> "allais", "mangerais" -> "mangerai", "fait" -> "fais").
     */
    class Lexicon(file: File) {
        private class Entry(val form: String, val phon: String, val lemma: String, val cat: String, val marks: Int, val finite: Boolean, val participle: Boolean)

        private val agreementMap = HashMap<String, List<String>>()
        private val conjugationMap = HashMap<String, List<String>>()

        val agreement: (String) -> List<String> = { agreementMap[it].orEmpty() }
        val conjugation: (String) -> List<String> = { conjugationMap[it].orEmpty() }

        init {
            val entries = ArrayList<Entry>()
            file.useLines { lines ->
                for (line in lines.drop(1)) {
                    val f = line.split('\t')
                    if (f.size < 11) continue
                    val form = f[0]
                    if (form.isEmpty() || form != CharFolding.lower(form) || !form.all { it.isLetter() }) continue
                    val cat = f[3]
                    val info = f[10]
                    val marks = (if (f[5] == "p") 1 else 0) + (if (f[4] == "f") 2 else 0)
                    val finite = FINITE.any { info.contains(it) }
                    entries += Entry(form, f[1], f[2], cat, marks, finite, info.contains("par:"))
                }
            }
            fun agreeable(e: Entry) = e.cat == "NOM" || e.cat == "ADJ" || (e.cat == "VER" && e.participle)
            val byLemma = entries.groupBy { it.lemma }
            val agreement = HashMap<String, MutableSet<String>>()
            val conjugation = HashMap<String, MutableSet<String>>()
            for ((_, group) in byLemma) {
                for (t in group) {
                    if (agreeable(t) && t.marks > 0) {
                        // The forms of the same word with a subset of its marks, as few as possible.
                        val options = group.filter {
                            it.form != t.form && it.cat == t.cat && agreeable(it) && it.phon == t.phon &&
                                it.marks < t.marks && (it.marks and t.marks) == it.marks
                        }
                        val fewest = options.minOfOrNull { it.marks }
                        if (fewest != null) agreement.getOrPut(t.form) { LinkedHashSet() } += options.filter { it.marks == fewest }.map { it.form }
                    }
                    if ((t.cat == "VER" || t.cat == "AUX") && t.finite) {
                        val options = group.filter {
                            it.form != t.form && (it.cat == "VER" || it.cat == "AUX") && it.finite && it.phon == t.phon
                        }
                        if (options.isNotEmpty()) conjugation.getOrPut(t.form) { LinkedHashSet() } += options.map { it.form }
                    }
                }
            }
            agreement.forEach { (k, v) -> agreementMap[k] = v.toList() }
            conjugation.forEach { (k, v) -> conjugationMap[k] = v.toList() }
        }

        private companion object {
            val FINITE = listOf("ind:", "sub:", "cnd:", "imp:")
        }
    }
}
