package dev.kiborde.engine.benchmark

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.io.File

/** Upper bound of next-word prediction: exact top-k of the LM over the whole vocabulary. */
fun main(args: Array<String>) {
    val dict = Dictionary.load(File(args[0]))
    val sentences = File(args[1]).readLines().take(args.getOrNull(2)?.toInt() ?: 300)
    val lm = dict.lm
    val ctx = LmContext()
    var n = 0; var top1 = 0; var top3 = 0
    val scores = FloatArray(dict.vocab.size)
    for (s in sentences) for (seg in Tokenizer.segments(s)) {
        val start = if (seg[0] == Tokenizer.SENTENCE_START) 1 else 0
        for (i in start until seg.size) {
            val prev = seg.subList(maxOf(0, i - 2), i)
            val v = dict.tokenId(prev.lastOrNull())
            val u = if (v >= 0) dict.tokenId(prev.getOrNull(prev.size - 2)) else -1
            lm.setContext(ctx, u, v)
            for (w in scores.indices) scores[w] = lm.logProb(ctx, w)
            val best = scores.indices.sortedByDescending { scores[it] }.take(3).map { CharFolding.lower(dict.vocab.text(it)) }
            val target = CharFolding.lower(seg[i])
            n++
            if (best[0] == target) top1++
            if (target in best) top3++
        }
    }
    println("exact LM next-word: n=$n top1=${"%.2f".format(100.0 * top1 / n)}% top3=${"%.2f".format(100.0 * top3 / n)}%")
}
