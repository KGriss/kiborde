package dev.kiborde.engine.gesture

import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.user.UserLexicon
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * Gesture quality / latency regression test on the real French dictionary (skipped when it has
 * not been generated). By default a quick subset runs (a few seconds); set
 * `KIBORDE_GESTURE_BENCH=full` for the full benchmark (report in `engine/build/gesture-benchmark.txt`).
 */
class GestureBenchmarkTest {

    @Test
    fun benchmark() {
        val dict = MiniCorpus.realFrench()
        val data = System.getenv("KIBORDE_DATA")?.let(::File) ?: GestureBenchmark.corpusFolder()
        // Without the corpora (a fresh clone, the CI), reported as skipped rather than passed.
        assumeTrue("no build-data/out", dict != null && data != null)
        val unigrams = File(data, "fr/unigrams.tsv")
        val sentencesFile = File(data, "fr/test_sentences.txt")
        val full = System.getenv("KIBORDE_GESTURE_BENCH") == "full"
        val bench = GestureBenchmark(dict!!)
        // Index building (done in the background by KibordeEngine) is not part of the latency.
        bench.decoder.prepare(StandardLayouts.azertyPhone(), listOf(LanguageSlot(dict, 0)), UserLexicon.EMPTY)
        val sentences = sentencesFile.readLines().filter { it.isNotBlank() }
        val words = bench.run("words", GestureBenchmark.frequentWords(unigrams, if (full) 3000 else 600))
        val withContext = bench.run("sentences", GestureBenchmark.sentenceUnits(sentences.take(if (full) 1000 else 120)))
        val report = listOf(words, withContext).joinToString("\n") { it.summary() }
        File("build").mkdirs()
        File("build/gesture-benchmark.txt").writeText(report + "\n")
        println(report)
        // Targets: top-1 >= 80 % and top-3 >= 92 % with context (the quick subset is noisier).
        assertTrue(withContext.pct(withContext.top1) >= 85.0, report)
        assertTrue(withContext.pct(withContext.top3) >= 92.0, report)
        assertTrue(words.pct(words.top3) >= 90.0, report)
        assertTrue(withContext.latency(0.95) < 40.0 && words.latency(0.95) < 40.0, report)
    }
}
