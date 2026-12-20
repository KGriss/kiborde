package dev.kiborde.engine.neural

import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.engine.testutil.MiniCorpus
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.ln
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The neural model bound to a dictionary and mixed into the engine's scores. */
class NeuralIntegrationTest {

    private val words = listOf("je", "vais", "à", "la", "plage", "maison", "il", "est", "parti", "Paris", "zzzinconnu")

    /** A KNLM file (format of tools/lm/export.py) for [vocab] with the given float weights. */
    private fun knlm(
        vocab: List<String>, e: Int, h: Int,
        emb: (Int, Int) -> Float, outBias: (Int) -> Float, w: (Int, Int, Int) -> Float,
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        fun i32(v: Int) = out.writeInt(Integer.reverseBytes(v))
        fun f32(v: Float) = i32(java.lang.Float.floatToIntBits(v))
        fun q8(rows: Int, cols: Int, value: (Int, Int) -> Float) {
            val scales = FloatArray(rows) { r -> ((0 until cols).maxOfOrNull { abs(value(r, it)) } ?: 0f).let { if (it == 0f) 1f else it / 127f } }
            scales.forEach(::f32)
            for (r in 0 until rows) for (c in 0 until cols) out.writeByte(Math.round(value(r, c) / scales[r]).coerceIn(-127, 127))
        }
        out.writeBytes("KNLM"); i32(1); i32(vocab.size); i32(e); i32(h); i32(1)
        for (word in vocab) {
            val b = word.toByteArray(Charsets.UTF_8)
            out.writeShort(java.lang.Short.reverseBytes(b.size.toShort()).toInt()); out.write(b)
        }
        q8(vocab.size, e, emb)
        for (i in vocab.indices) f32(outBias(i))
        q8(4 * h, e) { r, c -> w(0, r, c) }
        q8(4 * h, h) { r, c -> w(1, r, c) }
        repeat(4 * h) { f32(0f) }
        q8(e, h) { r, c -> w(2, r, c) }
        repeat(e) { f32(0f) }
        out.flush()
        return bytes.toByteArray()
    }

    private val vocab = listOf("<unk>", "<s>", "<c>") + words.filter { it != "maison" } // "maison": outside the network

    /** Context-free model: zero weights, so logit(w) = out_bias(w), self-normalised by construction. */
    private fun biasModel(prefer: String, p: Double = 0.9): NeuralLanguageModel {
        val rest = (1 - p) / (vocab.size - 1)
        val bytes = knlm(vocab, 4, 4, { _, _ -> 0f }, { i -> ln(if (vocab[i] == prefer) p else rest).toFloat() }, { _, _, _ -> 0f })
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
        val bytes = knlm(vocab, 6, 5, { _, _ -> rnd.nextFloat() - 0.5f }, { 0f }, { _, _, _ -> rnd.nextFloat() - 0.5f })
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
