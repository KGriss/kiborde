package dev.kiborde.engine.neural

import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.text.Tokenizer
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The grammar classifier file, its scores, and how the second look uses it. */
class GrammarModelTest {

    private val vocab = listOf("<unk>", "<s>", "<c>", "il", "et", "est", "parti", "je", "vais", "à", "a", "la", "plage")
    private val e = 4
    private val hidden = 3

    private fun network(rnd: Random? = null): NeuralLanguageModel {
        val v = { rnd?.let { it.nextFloat() - 0.5f } ?: 0f }
        val bytes = NeuralFixtures.knlm(vocab, e, 5, { _, _ -> v() }, { 0f }, { _, _, _ -> v() })
        return NeuralLanguageModel.load(ByteArrayInputStream(bytes))
    }

    private fun grammar(
        net: NeuralLanguageModel,
        crc: Int = net.lm.vocabCrc,
        w: (Int, Int) -> Float = { _, _ -> 0f },
        bias: (Int) -> Float = { 0f },
        candBias: (String) -> Float = { 0f },
    ) = GrammarModel.load(
        ByteBuffer.wrap(NeuralFixtures.kgrc(vocab.size, e, hidden, crc, w, bias, w, bias) { candBias(vocab[it]) }),
    )

    /** Values exactly representable in a row-wise int8 matrix whose rows all reach ±0.1. */
    private fun onGrid(rnd: Random): (Int, Int) -> Float {
        val cache = HashMap<Pair<Int, Int>, Float>()
        return { r, c -> cache.getOrPut(r to c) { if (c == 0) 0.1f else Math.round((rnd.nextFloat() * 2 - 1) * 127) / 127f * 0.1f } }
    }

    @Test
    fun scoresMatchTheFormula() {
        val net = network(Random(1))
        val lm = net.lm
        val rnd = Random(2)
        val w = onGrid(rnd)
        val b = { i: Int -> 0.01f * i }
        val g = GrammarModel.load(ByteBuffer.wrap(NeuralFixtures.kgrc(vocab.size, e, hidden, lm.vocabCrc, w, b, w, b) { 0.1f * it }))
        val state = lm.newState()
        lm.step(state, NeuralBinding.BOS); lm.step(state, lm.idOf("il"))
        val z = lm.features(state)
        val n1 = lm.idOf("parti")
        val n2 = lm.idOf("la")
        val cands = intArrayOf(lm.idOf("et"), lm.idOf("est"))
        val out = FloatArray(2)
        g.score(lm, z, n1, n2, cands, 2, out)

        val emb = { id: Int -> FloatArray(e).also { lm.embedding(id, it) } }
        val x = z.copyOf() + emb(n1) + emb(n2) + floatArrayOf(1f)
        val h = FloatArray(hidden) { i -> maxOf(0f, b(i) + x.indices.sumOf { (w(i, it) * x[it]).toDouble() }.toFloat()) }
        val q = FloatArray(e) { j -> b(j) + h.indices.sumOf { (w(j, it) * h[it]).toDouble() }.toFloat() }
        for (k in cands.indices) {
            val ec = emb(cands[k])
            val expected = lm.logit(z, cands[k]) + q.indices.sumOf { (q[it] * ec[it]).toDouble() }.toFloat() + 0.1f * cands[k]
            assertEquals(expected, out[k], 1e-4f)
        }
    }

    @Test
    fun refusesAClassifierTrainedOnAnotherNetwork() {
        val dict = MiniCorpus.freshFrench()
        val net = network()
        dict.attachNeuralModel(net)
        assertFailsWith<IllegalArgumentException> { dict.attachGrammarModel(grammar(net, crc = net.lm.vocabCrc + 1)) }
    }

    private fun revise(dict: dev.kiborde.engine.dict.Dictionary, before: String, word: String, next: String): String? {
        val engine = KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde").toFile(), null, EngineConfig(learningEnabled = false))
        return engine.reviseWord(RevisionRequest(Tokenizer.previousTokens(before), word, listOf(next)))?.replacement
    }

    @Test
    fun theClassifierDecidesTheSecondLook() {
        // Without it, the n-grams fix "il et parti".
        assertEquals("est", revise(MiniCorpus.freshFrench(), "il ", "et", "parti"))
        // A neutral classifier (all candidates equal) keeps the word...
        val neutral = MiniCorpus.freshFrench()
        neutral.attachNeuralModel(network())
        neutral.attachGrammarModel(grammar(neutral.neural!!.model))
        assertNull(revise(neutral, "il ", "et", "parti"))
        // ...and one that prefers "est" replaces it.
        val sure = MiniCorpus.freshFrench()
        sure.attachNeuralModel(network())
        sure.attachGrammarModel(grammar(sure.neural!!.model, candBias = { if (it == "est") 8f else 0f }))
        assertEquals("est", revise(sure, "il ", "et", "parti"))
        // Re-attaching the network drops the classifier trained on the old one.
        sure.attachNeuralModel(network())
        assertNull(sure.grammar)
    }
}
