package dev.kiborde.engine

import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.testutil.Typing
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
