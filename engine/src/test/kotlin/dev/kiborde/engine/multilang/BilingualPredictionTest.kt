package dev.kiborde.engine.multilang

import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.LanguageConfig
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.text.Tokenizer
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/** French + English enabled together, as the app does by default. */
class BilingualPredictionTest {

    private fun predictions(engine: KibordeEngine, before: String): List<String> =
        engine.suggest(SuggestionRequest(Tokenizer.previousTokens(before), TypedWord("", emptyList()))).suggestions.map { it.text }

    @Test
    fun aRareWordInOneLanguageDoesNotBringItsMostFrequentWords() {
        val fr = MiniCorpus.realFrench() ?: return
        val en = MiniCorpus.realEnglish() ?: return
        val config = EngineConfig(learningEnabled = false, languages = listOf(LanguageConfig("fr", 1f), LanguageConfig("en", 0.5f)))
        val engine = KibordeEngine.create(listOf(fr, en), Files.createTempDirectory("kiborde-bi").toFile(), null, config)
        // "salut" is a (rare) English word too: on a fresh engine, the English model used to
        // fall back to "the" / "you" after it.
        val afterSalut = predictions(engine, "Salut ")
        assertTrue(afterSalut.none { it in setOf("the", "you", "to", "and") }, "$afterSalut")
        // English words still bring English predictions.
        val afterThank = predictions(engine, "Thank ")
        assertTrue("you" in afterThank, "$afterThank")
    }
}
