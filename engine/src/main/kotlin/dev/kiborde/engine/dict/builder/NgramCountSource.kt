package dev.kiborde.engine.dict.builder

import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.io.File

/** One line of `unigrams.tsv`. */
data class RawUnigram(val word: String, val count: Long, val flags: String = "-")

/** Raw n-gram counts, as produced by the corpus pipeline. */
interface NgramCountSource {
    fun unigrams(): List<RawUnigram>
    fun forEachBigram(action: (w1: String, w2: String, count: Int) -> Unit)
    fun forEachTrigram(action: (w1: String, w2: String, w3: String, count: Int) -> Unit)
}

/**
 * Reads `unigrams.tsv` (`word\tcount\tflags`), `bigrams.tsv` (`w1\tw2\tcount`) and
 * `trigrams.tsv` (`w1\tw2\tw3\tcount`) from [dir]. Malformed lines are skipped.
 */
class TsvNgramSource(private val dir: File) : NgramCountSource {

    override fun unigrams(): List<RawUnigram> {
        val out = ArrayList<RawUnigram>()
        forEachLine("unigrams.tsv", 2) { f ->
            val count = f[1].toLongOrNull() ?: return@forEachLine
            out += RawUnigram(f[0], count, f.getOrElse(2) { "-" })
        }
        return out
    }

    override fun forEachBigram(action: (String, String, Int) -> Unit) =
        forEachLine("bigrams.tsv", 3) { f -> f[2].toIntOrNull()?.let { action(f[0], f[1], it) } }

    override fun forEachTrigram(action: (String, String, String, Int) -> Unit) {
        val file = File(dir, "trigrams.tsv")
        if (!file.exists()) return
        forEachLine("trigrams.tsv", 4) { f -> f[3].toIntOrNull()?.let { action(f[0], f[1], f[2], it) } }
    }

    private inline fun forEachLine(name: String, minFields: Int, action: (List<String>) -> Unit) {
        File(dir, name).bufferedReader(Charsets.UTF_8, 1 shl 16).useLines { lines ->
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                val fields = line.split('\t')
                if (fields.size >= minFields) action(fields)
            }
        }
    }
}

/**
 * Counts n-grams from raw text with the shared [Tokenizer] rules (tests and small tools).
 * [flags] optionally gives the TSV flags of some words (default "L").
 */
class TextNgramSource(text: String, private val flags: Map<String, String> = emptyMap()) : NgramCountSource {
    private val uni = LinkedHashMap<String, Long>()
    private val bi = LinkedHashMap<Pair<String, String>, Int>()
    private val tri = LinkedHashMap<Triple<String, String, String>, Int>()

    init {
        for (raw in Tokenizer.segments(text)) {
            // Canonical case: a sentence-initial word is lower-cased unless flagged as a proper noun.
            val segment = raw.mapIndexed { i, tok ->
                val first = i == 1 && raw[0] == Tokenizer.SENTENCE_START
                if (first && 'P' !in flags[tok].orEmpty()) CharFolding.lower(tok) else tok
            }
            for ((i, tok) in segment.withIndex()) {
                if (tok != Tokenizer.SENTENCE_START) uni.merge(tok, 1L, Long::plus)
                if (i >= 1) bi.merge(segment[i - 1] to tok, 1, Int::plus)
                if (i >= 2) tri.merge(Triple(segment[i - 2], segment[i - 1], tok), 1, Int::plus)
            }
        }
    }

    override fun unigrams() = uni.entries.sortedByDescending { it.value }.map { RawUnigram(it.key, it.value, flags[it.key] ?: "L") }
    override fun forEachBigram(action: (String, String, Int) -> Unit) = bi.forEach { (k, c) -> action(k.first, k.second, c) }
    override fun forEachTrigram(action: (String, String, String, Int) -> Unit) =
        tri.forEach { (k, c) -> action(k.first, k.second, k.third, c) }
}
