package dev.kiborde.engine.gesture

import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.user.UserLexicon
import java.io.File
import kotlin.random.Random

/** Debug helper: explains how the decoder's pruning stages treat [word] for one trace. */
internal class GestureExplainer(dict: Dictionary, private val geometry: KeyboardGeometry, private val params: GestureParams) {
    private val kb = GestureKeyboard(geometry, params.yScale)
    private val vocab = GestureVocabulary.of(dict, params.dictionaryWords, params.successorsPerElision)
    private val index = GestureIndex.build(kb, vocab)
    private val n = params.samplePoints

    fun explain(word: String, trace: GestureSimulator.Trace): String = buildString {
        val xs = FloatArray(trace.points.size) { trace.points[it].x / kb.unit }
        val ys = FloatArray(trace.points.size) { trace.points[it].y / kb.unit * kb.yScale }
        val tx = FloatArray(n); val ty = FloatArray(n)
        val len = PathMath.resample(xs, ys, xs.size, n, tx, ty)
        val lower = word.lowercase().replace('’', '\'')
        val entries = (0 until index.size).filter { vocab.form(index.entry[it]).toString() == lower }
        append("      $word: keys ${trace.keys}, ${trace.points.size} pts, length %.2f, start (%.2f, %.2f) end (%.2f, %.2f)\n".format(len, tx[0], ty[0], tx[n - 1], ty[n - 1]))
        if (entries.isEmpty()) append("        not in the gesture vocabulary\n")
        for (k in entries) {
            val off = index.seqStart[k]; val l = index.seqLen[k].toInt()
            val first = index.seq[off].toInt(); val last = index.seq[off + l - 1].toInt()
            val dStart = Math.sqrt(PathMath.sq(kb.cx[first] - tx[0], kb.cy[first] - ty[0]).toDouble())
            val dEnd = Math.sqrt(PathMath.sq(kb.cx[last] - tx[n - 1], kb.cy[last] - ty[n - 1]).toDouble())
            val pass = PathMath.passesThrough(index.seq, off, l, kb.cx, kb.cy, tx, ty, n, params.passRadius * params.passRadius)
            append("        entry: ideal %.2f ratio %.2f, dStart %.2f dEnd %.2f pass %s |".format(kb.pathLength(index.seq, off, l), len / kb.pathLength(index.seq, off, l), dStart, dEnd, pass))
            for (i in 0 until l) {
                val key = index.seq[off + i].toInt()
                var best = Float.MAX_VALUE
                for (j in 0 until n) best = minOf(best, PathMath.sq(kb.cx[key] - tx[j], kb.cy[key] - ty[j]))
                append(" ${geometry.keys[key].char}:%.2f".format(Math.sqrt(best.toDouble())))
            }
            // Score components, as in GestureDecoder.gestureScore.
            val sx = FloatArray(n); val sy = FloatArray(n); PathMath.normaliseShape(tx, ty, n, sx, sy)
            val kx = FloatArray(l) { kb.cx[index.seq[off + it].toInt()] }
            val ky = FloatArray(l) { kb.cy[index.seq[off + it].toInt()] }
            val px = FloatArray(n); val py = FloatArray(n); PathMath.resample(kx, ky, l, n, px, py)
            val qx = FloatArray(n); val qy = FloatArray(n); PathMath.normaliseShape(px, py, n, qx, qy)
            val r0 = FloatArray(n); val r1 = FloatArray(n)
            val letters = PathMath.letterAlignment(index.seq, off, l, kb.cx, kb.cy, tx, ty, n, r0, r1, Float.MAX_VALUE)
            val shape = PathMath.proportionalDistance(sx, sy, qx, qy, n)
            val band = maxOf(1, Math.round(params.dtwBand * n))
            val dtw = PathMath.dtw(tx, ty, px, py, n, band, r0, r1, Float.MAX_VALUE)
            append(" | letters %.2f shape %.3f dtw %.3f -> %.1f".format(letters, shape, dtw,
                -(params.letterWeight * letters + params.shapeWeight * shape + params.locationWeight * dtw)))
            append('\n')
        }
    }
}

/** `java ... GestureDiagnosticsKt word1 word2 ...` (-Dtries=N): explains the failing traces. */
fun main(args: Array<String>) {
    val dict = Dictionary.load(File("../app/src/main/assets/dict/fr.kdict"))
    val geometry = StandardLayouts.azertyPhone()
    val params = GestureBenchmark.parseParams(System.getProperty("set"))
    val explainer = GestureExplainer(dict, geometry, params)
    val decoder = GestureDecoder(params)
    val slots = listOf(LanguageSlot(dict, 0))
    val sim = GestureSimulator(geometry, Random(42))
    val tries = System.getProperty("tries")?.toInt() ?: 20
    for (word in args) for (attempt in 0 until tries) {
        val trace = sim.trace(word) ?: continue
        val res = decoder.decode(GestureRequest(emptyList(), trace.points, trace.times, maxSuggestions = 8), geometry, slots, UserLexicon.EMPTY)
        if (res.suggestions.firstOrNull()?.text?.lowercase() == word) continue
        print(explainer.explain(word, trace))
        println("        -> ${res.suggestions.map { "%s %.1f".format(it.text, it.score) }}")
    }
}
