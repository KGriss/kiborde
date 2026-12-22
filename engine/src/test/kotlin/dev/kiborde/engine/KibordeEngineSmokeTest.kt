package dev.kiborde.engine

import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.engine.testutil.Typing
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KibordeEngineSmokeTest {

    private val engine = KibordeEngine.create(listOf(MiniCorpus.french()), Files.createTempDirectory("kiborde").toFile())

    private fun auto(before: String, word: String): String? = engine.suggest(Typing.request(before, word)).autoCorrection?.text

    @Test
    fun basics() {
        val r = engine.suggest(Typing.request("", "bonjoir"))
        println(r)
        println(engine.suggest(Typing.request("je vais ", "a")))
        println(engine.suggest(Typing.request("", "jai")))
        println(engine.suggest(Typing.request("", "")))
        println(engine.suggest(Typing.request("je ", "")))
        println(engine.suggest(Typing.request("", "bonj")))
        assertEquals("bonjour", auto("", "bonjoir")?.lowercase())
    }

    @Test
    fun undoingACorrectionOnlyBlocksThatCorrection() {
        assertEquals("bonjour", auto("", "bonjoir")?.lowercase())
        engine.onAutocorrectReverted("bonjoir", "bonjour")
        assertNull(auto("", "bonjoir"))
    }

    @Test
    fun learnsTapPositionsAndPersistsThem() {
        val dir = Files.createTempDirectory("kiborde-touch").toFile()
        val e = KibordeEngine.create(listOf(MiniCorpus.french()), dir)
        e.setKeyboardGeometry(Typing.AZERTY)
        val kw = Typing.AZERTY.mostCommonKeyWidth
        repeat(40) {
            // "bonjour" tapped a third of a key to the right of every centre.
            val t = Typing.tapped("bonjour")
            val shifted = TypedWord(t.text, t.touches.map { TouchPoint(it.x + kw / 3, it.y) })
            e.suggest(SuggestionRequest(listOf("<s>"), shifted))
            e.onWordCommitted(CommitEvent(listOf("<s>"), "bonjour", "bonjour", false, false))
        }
        e.flush()
        val saved = java.io.File(dir, "touch_offsets.tsv")
        // One global line and one line per key of "bonjour", each with a positive x offset.
        val keyLines = saved.readLines().filter { it.startsWith("k\t") }
        assertEquals("bjnoru".toSet(), keyLines.map { it.split('\t')[2].toInt().toChar() }.toSet())
        assertTrue(keyLines.all { it.split('\t')[3].toFloat() > 0f })
        // Incognito commits teach nothing.
        val before = saved.readText()
        val t = Typing.tapped("bonjour")
        e.suggest(SuggestionRequest(listOf("<s>"), t, learningAllowed = false))
        e.onWordCommitted(CommitEvent(listOf("<s>"), "bonjour", "bonjour", false, false, learningAllowed = false))
        e.flush()
        assertEquals(before, saved.readText())
    }

    @Test
    fun clearingLearnedDataForgetsMemoryAndFiles() {
        val dir = Files.createTempDirectory("kiborde-clear").toFile()
        val e = KibordeEngine.create(listOf(MiniCorpus.french()), dir)
        e.setKeyboardGeometry(Typing.AZERTY)
        repeat(3) {
            e.suggest(SuggestionRequest(listOf("<s>"), Typing.tapped("kiborde")))
            e.onWordCommitted(CommitEvent(listOf("<s>"), "kiborde", "kiborde", false, false))
        }
        e.onAutocorrectReverted("bonjoir", "bonjour")
        e.flush()
        assertTrue(java.io.File(dir, EngineFiles.HISTORY).exists())
        assertTrue(e.isKnownWord("kiborde"))
        // Unsaved learning must go too.
        e.onWordCommitted(CommitEvent(listOf("<s>"), "zorglub", "zorglub", false, false))
        e.clearLearnedData()
        e.flush()
        assertTrue(EngineFiles.LEARNED.none { java.io.File(dir, it).exists() })
        assertTrue(!e.isKnownWord("kiborde"))
        assertEquals("bonjour", auto("", "bonjoir")?.lowercase())
        assertEquals("bonjour", KibordeEngine.create(listOf(MiniCorpus.french()), dir)
            .suggest(Typing.request("", "bonjoir")).autoCorrection?.text?.lowercase())
    }

    @Test
    fun learnsTheUsersPhrases() {
        val e = KibordeEngine.create(listOf(MiniCorpus.french()), Files.createTempDirectory("kiborde-phrases").toFile())
        fun commit(text: String) {
            var before = ""
            for (w in text.split(' ')) {
                e.onWordCommitted(CommitEvent(Tokenizer.previousTokens(before), w, w, false, false))
                before += "$w "
            }
        }
        // "est" is followed by both words; the word before tells them apart.
        repeat(4) { commit("Pierre est venu"); commit("Paris est grande") }
        fun predictions(before: String) =
            e.suggest(SuggestionRequest(Tokenizer.previousTokens(before), TypedWord.EMPTY, maxSuggestions = 8)).suggestions.map { it.text.lowercase() }
        val afterPierre = predictions("Pierre est ")
        val afterParis = predictions("Paris est ")
        assertTrue(afterPierre.indexOf("venu") in 0 until afterPierre.indexOf("grande").let { if (it < 0) 99 else it }, "$afterPierre")
        assertTrue(afterParis.indexOf("grande") in 0 until afterParis.indexOf("venu").let { if (it < 0) 99 else it }, "$afterParis")
    }

    @Test
    fun offersThePhraseTheUserAlwaysWrites() {
        val e = KibordeEngine.create(listOf(MiniCorpus.french()), Files.createTempDirectory("kiborde-phrase").toFile())
        fun predictions(before: String) =
            e.suggest(SuggestionRequest(Tokenizer.previousTokens(before), TypedWord.EMPTY)).suggestions.map { it.text.lowercase() }
        fun commit(text: String) {
            var before = ""
            for (w in text.split(' ')) {
                e.onWordCommitted(CommitEvent(Tokenizer.previousTokens(before), w, w, false, false))
                before += "$w "
            }
        }
        commit("Salut tu viens ce soir")
        assertTrue(predictions("Salut tu viens ").none { ' ' in it })
        repeat(2) { commit("Salut tu viens ce soir") }
        assertTrue("ce soir" in predictions("Salut tu viens "), "${predictions("Salut tu viens ")}")
        // Written once as a title, it is still an ordinary word.
        commit("Soir de match")
        val offered = e.suggest(SuggestionRequest(Tokenizer.previousTokens("Salut tu viens "), TypedWord.EMPTY)).suggestions.map { it.text }
        assertTrue("ce soir" in offered, "$offered")
        // Not in another context, nor without learning.
        assertTrue(predictions("Je vais ").none { ' ' in it })
        e.updateConfig(EngineConfig(learningEnabled = false))
        assertTrue(predictions("Salut tu viens ").none { ' ' in it })
    }

    @Test
    fun reloadPicksUpARestoredHistory() {
        val src = Files.createTempDirectory("kiborde-src").toFile()
        KibordeEngine.create(listOf(MiniCorpus.french()), src).apply {
            repeat(3) { onWordCommitted(CommitEvent(listOf("<s>"), "kiborde", "kiborde", false, false)) }
            flush()
        }
        val dst = Files.createTempDirectory("kiborde-dst").toFile()
        val e = KibordeEngine.create(listOf(MiniCorpus.french()), dst)
        assertTrue(!e.isKnownWord("kiborde"))
        Thread.sleep(20)
        java.io.File(src, EngineFiles.HISTORY).copyTo(java.io.File(dst, EngineFiles.HISTORY))
        e.reloadUserFiles()
        assertTrue(e.isKnownWord("kiborde"))
    }
}
