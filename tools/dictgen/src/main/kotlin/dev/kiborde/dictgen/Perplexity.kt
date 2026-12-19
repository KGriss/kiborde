package dev.kiborde.dictgen

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.text.Tokenizer
import java.io.File
import kotlin.math.exp

/** Perplexity of a dictionary's language model on held-out sentences (OOV words excluded). */
object Perplexity {

    fun report(dict: Dictionary, sentences: File) {
        var logSum = 0.0
        var n = 0
        var oov = 0
        sentences.forEachLine { line ->
            for (segment in Tokenizer.segments(line)) {
                for (i in 1 until segment.size) {
                    val lp = dict.logProbability(segment.subList(maxOf(0, i - 2), i), segment[i])
                    if (lp == null) oov++ else { logSum += lp; n++ }
                }
                if (segment[0] != Tokenizer.SENTENCE_START) {
                    // First token of a segment without sentence start: unigram context.
                    val lp = dict.logProbability(emptyList(), segment[0])
                    if (lp == null) oov++ else { logSum += lp; n++ }
                }
            }
        }
        val ppl = exp(-logSum / maxOf(n, 1))
        println("  perplexity: ${"%.1f".format(ppl)} on $n tokens, OOV rate ${"%.2f".format(100.0 * oov / maxOf(1, n + oov))}%")
    }
}
