package dev.kiborde.engine.gesture

import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.user.UserLexicon
import java.io.File
import kotlin.random.Random

/** Debug tool: why is a word not found? `java ... GestureDiagnosticsKt word1 word2 ...` */
fun main(args: Array<String>) {
    val dict = Dictionary.load(File("../app/src/main/assets/dict/fr.kdict"))
    val geometry = StandardLayouts.azertyPhone()
    val params = GestureParams()
    val kb = GestureKeyboard(geometry, params.yScale)
    val vocab = GestureVocabulary.of(dict, params.dictionaryWords, params.successorsPerElision)
    val index = GestureIndex.build(kb, vocab)
    val decoder = GestureDecoder(params)
    val slots = listOf(LanguageSlot(dict, 0))
    val sim = GestureSimulator(geometry, Random(42))
    val n = params.samplePoints
    for (word in args) {
        val trace = sim.trace(word) ?: run { println("$word: no trace"); return@run null } ?: continue
        val xs = FloatArray(trace.points.size) { trace.points[it].x / kb.unit }
        val ys = FloatArray(trace.points.size) { trace.points[it].y / kb.unit * kb.yScale }
        val tx = FloatArray(n); val ty = FloatArray(n)
        val len = PathMath.resample(xs, ys, xs.size, n, tx, ty)
        val entries = (0 until index.size).filter { vocab.form(index.entry[it]).toString() == word }
        println("$word: keys ${trace.keys}, ${trace.points.size} pts, length %.2f, start (%.2f, %.2f) end (%.2f, %.2f)".format(len, tx[0], ty[0], tx[n - 1], ty[n - 1]))
        if (entries.isEmpty()) println("  not in the gesture vocabulary")
        for (k in entries) {
            val off = index.seqStart[k]; val l = index.seqLen[k].toInt()
            val first = index.seq[off].toInt(); val last = index.seq[off + l - 1].toInt()
            val dStart = Math.sqrt(PathMath.sq(kb.cx[first] - tx[0], kb.cy[first] - ty[0]).toDouble())
            val dEnd = Math.sqrt(PathMath.sq(kb.cx[last] - tx[n - 1], kb.cy[last] - ty[n - 1]).toDouble())
            val pass = PathMath.passesThrough(index.seq, off, l, kb.cx, kb.cy, tx, ty, n, params.passRadius * params.passRadius)
            println("  entry: ideal %.2f ratio %.2f, dStart %.2f dEnd %.2f pass %s".format(index.idealLength[k], len / index.idealLength[k], dStart, dEnd, pass))
            for (i in 0 until l) {
                val key = index.seq[off + i].toInt()
                var best = Float.MAX_VALUE
                for (j in 0 until n) best = minOf(best, PathMath.sq(kb.cx[key] - tx[j], kb.cy[key] - ty[j]))
                print("    ${geometry.keys[key].char}:%.2f".format(Math.sqrt(best.toDouble())))
            }
            println()
        }
        val res = decoder.decode(GestureRequest(emptyList(), trace.points, trace.times, maxSuggestions = 8), geometry, slots, UserLexicon.EMPTY)
        println("  -> ${res.suggestions.map { "%s %.1f".format(it.text, it.score) }}")
    }
}
