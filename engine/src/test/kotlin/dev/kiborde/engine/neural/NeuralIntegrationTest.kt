package dev.kiborde.engine.neural

import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.engine.testutil.MiniCorpus
import java.io.ByteArrayInputStream
import java.nio.file.Files
import kotlin.math.ln
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The neural model bound to a dictionary and mixed into the engine's scores. */
class NeuralIntegrationTest {

    private val words = listOf("je", "vais", "à", "la", "plage", "maison", "il", "est", "parti", "Paris", "zzzinconnu")

    private val vocab = listOf("<unk>", "<s>", "<c>") + words.filter { it != "maison" } // "maison": outside the network

    /** Context-free model: zero weights, so logit(w) = out_bias(w), self-normalised by construction. */
    private fun biasModel(prefer: String, p: Double = 0.9): NeuralLanguageModel {
        val rest = (1 - p) / (vocab.size - 1)
        val bytes = NeuralFixtures.knlm(vocab, 4, 4, { _, _ -> 0f }, { i -> ln(if (vocab[i] == prefer) p else rest).toFloat() }, { _, _, _ -> 0f })
        return NeuralLanguageModel.load(ByteArrayInputStream(bytes))
    }

    @Test
    fun bindingMapsWordsAndGivesOutOfVocabularyWordsTheUnknownMass() {
        val dict = MiniCorpus.freshFrench()
        dict.attachNeuralModel(biasModel("plage"))
        val binding = checkNotNull(dict.neural)
        val plage = dict.tokenId("plage")
        val maison = dict.tokenId("maison")
        assertEquals("plage", binding.lm.word(binding.toNet[plage]))
        assertEquals(plage, binding.fromNet[binding.toNet[plage]])
        assertEquals(-1, binding.toNet[maison])
        assertEquals(-1, binding.fromNet[binding.lm.idOf("zzzinconnu")]) // not a dictionary word
        val ctx = NeuralContext(binding)
        ctx.set(Tokenizer.previousTokens("je vais à la "))
        assertEquals(ln(0.9f), ctx.logProb(plage), 1e-2f)
        val unk = ln(0.1 / (vocab.size - 1)).toFloat()
        assertEquals(unk + dict.lm.unigramLogProb(maison) - binding.logOovMass, ctx.logProb(maison), 1e-2f)
        assertEquals(plage, ctx.topWords[0])
    }

    @Test
    fun contextCacheGivesTheSameValuesAsAFreshContext() {
        val dict = MiniCorpus.freshFrench()
        val rnd = Random(3)
        val bytes = NeuralFixtures.knlm(vocab, 6, 5, { _, _ -> rnd.nextFloat() - 0.5f }, { 0f }, { _, _, _ -> rnd.nextFloat() - 0.5f })
        dict.attachNeuralModel(NeuralLanguageModel.load(ByteArrayInputStream(bytes)))
        val binding = checkNotNull(dict.neural)
        val a = Tokenizer.previousTokens("je vais à la ")
        val b = Tokenizer.previousTokens("il est parti ")
        val reused = NeuralContext(binding)
        reused.set(a); reused.set(b); reused.set(Tokenizer.previousTokens("je vais ")); reused.set(a)
        val fresh = NeuralContext(binding)
        fresh.set(a)
        for (w in listOf("plage", "maison", "il", "Paris")) {
            val id = dict.tokenId(w)
            assertEquals(fresh.logProb(id), reused.logProb(id), 1e-5f, w)
        }
        assertTrue(fresh.logProb(dict.tokenId("plage")) != NeuralContext(binding).also { it.set(b) }.logProb(dict.tokenId("plage")))
    }

    @Test
    fun longTextsKeepAWindowOfContextAtOneOrTwoStepsPerToken() {
        val dict = MiniCorpus.freshFrench()
        val rnd = Random(5)
        val bytes = NeuralFixtures.knlm(vocab, 6, 5, { _, _ -> rnd.nextFloat() - 0.5f }, { 0f }, { _, _, _ -> rnd.nextFloat() - 0.5f })
        dict.attachNeuralModel(NeuralLanguageModel.load(ByteArrayInputStream(bytes)))
        val binding = checkNotNull(dict.neural)
        val lm = binding.lm
        val ctx = NeuralContext(binding)
        val text = StringBuilder()
        var previous: List<String>? = null
        val pick = Random(8)
        repeat(220) { k ->
            // A new message from time to time (the field is cleared), sometimes without a marker.
            if (k == 150) text.setLength(0)
            if (k == 190) text.setLength(0).also { text.append("12 ") }
            // Sentences and clauses, then a long run without any break.
            val separator = if (k in 60..110) " " else if (k % 7 == 6) ". " else if (k % 5 == 4) ", " else " "
            text.append(words[pick.nextInt(words.size)]).append(separator)
            val tokens = Tokenizer.previousTokens(text.toString())
            val before = ctx.steps
            ctx.set(tokens)
            if (previous != null && k != 150 && k != 190) assertTrue(ctx.steps - before <= 2 * 3 + NeuralContext.SHADOW_LOOKBACK + 1, "word $k: ${ctx.steps - before} steps")
            if (k % 37 == 36) {
                // An unrelated short context in between (another field), then back.
                val other = Tokenizer.previousTokens("il est ")
                ctx.set(other)
                val fresh = NeuralContext(binding).also { it.set(other) }
                assertEquals(fresh.logProb(dict.tokenId("plage")), ctx.logProb(dict.tokenId("plage")), 1e-5f, "word $k, other field")
                ctx.set(tokens)
            }
            if (k % 3 == 1 && tokens.size < Tokenizer.MAX_CONTEXT) {
                // A look one word ahead (the engine's elision merge), then back: no re-run.
                val s0 = ctx.steps
                ctx.set(tokens + "la")
                ctx.set(tokens)
                assertTrue(ctx.steps - s0 <= 2 * (NeuralContext.SHADOW_LOOKBACK + 2), "word $k: look-ahead took ${ctx.steps - s0} steps")
            }
            previous = tokens
            // Same values as a fresh run over the window the context uses.
            val (start, marker) = ctx.window
            val covered = tokens.size - start
            assertTrue(covered >= minOf(tokens.size, 12) && covered <= NeuralContext.MAX_IDS, "word $k: window of $covered at $start $marker in $tokens")
            val s = lm.newState()
            if (!marker) lm.step(s, NeuralBinding.CLAUSE)
            for (t in tokens.subList(start, tokens.size)) lm.step(s, binding.tokenId(t))
            val z = lm.features(s)
            for (w in listOf("plage", "il", "Paris")) {
                val id = dict.tokenId(w)
                assertEquals(lm.logit(z, binding.toNet[id]), ctx.logProb(id), 1e-5f, "word $k, $w")
            }
        }
    }

    private fun predictions(engine: KibordeEngine, before: String): List<String> =
        engine.suggest(SuggestionRequest(Tokenizer.previousTokens(before), TypedWord.EMPTY))
            .suggestions.filter { it.kind == SuggestionKind.PREDICTION }.map { it.text }

    @Test
    fun theNetworkSteersPredictionsAndIsInertWhenDisabled() {
        val plain = KibordeEngine.create(listOf(MiniCorpus.freshFrench()), Files.createTempDirectory("kiborde").toFile())
        val dict = MiniCorpus.freshFrench()
        dict.attachNeuralModel(biasModel("parti", p = 0.95))
        val dir = Files.createTempDirectory("kiborde").toFile()
        val off = KibordeEngine.create(listOf(dict), dir, config = EngineConfig(neuralModel = false))
        val on = KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde").toFile())
        val before = "je vais à la "
        assertEquals(predictions(plain, before), predictions(off, before))
        assertEquals("plage", predictions(plain, before).first())
        assertEquals("parti", predictions(on, before).first())
    }
}
