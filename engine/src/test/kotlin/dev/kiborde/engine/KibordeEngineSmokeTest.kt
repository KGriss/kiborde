package dev.kiborde.engine

import dev.kiborde.engine.testutil.MiniCorpus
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
}
