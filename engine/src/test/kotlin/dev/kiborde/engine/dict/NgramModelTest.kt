package dev.kiborde.engine.dict

import dev.kiborde.engine.dict.builder.BuildOptions
import dev.kiborde.engine.dict.builder.DictionaryBuilder
import dev.kiborde.engine.dict.builder.TextNgramSource
import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.testutil.MiniCorpus
import kotlin.math.abs
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertTrue

class NgramModelTest {

    private val d = MiniCorpus.french()
    private fun id(w: String) = d.vocab.resolveToken(w, d.lm.uniCode)

    private fun totalMass(dict: Dictionary, u: Int, v: Int): Double {
        val ctx = LmContext()
        dict.lm.setContext(ctx, u, v)
        return (0 until dict.vocab.size).sumOf { exp(dict.lm.logProb(ctx, it).toDouble()) }
    }

    @Test
    fun distributionsAreNormalised() {
        // Quantisation adds a few percent of error at most.
        for ((u, v) in listOf(-1 to -1, -1 to id("je"), id("je") to id("vais"), d.lm.bos to id("je"), -1 to d.lm.bos)) {
            val mass = totalMass(d, u, v)
            assertTrue(abs(mass - 1.0) < 0.06, "mass $mass for ($u, $v)")
        }
    }

    @Test
    fun contextSharpensPredictions() {
        val ctx = LmContext()
        d.lm.setContext(ctx, id("je"), id("vais"))
        val pA = d.lm.logProb(ctx, id("à"))
        val pa = d.lm.logProb(ctx, id("a"))
        assertTrue(pA > pa + 1f, "P(à|je vais)=$pA P(a|je vais)=$pa")
        d.lm.setContext(ctx, id("j'"), id("ai"))
        assertTrue(d.lm.logProb(ctx, id("mangé")) > d.lm.logProb(ctx, id("mange")))
    }

    @Test
    fun pruningKeepsModelNormalised() {
        val pruned = DictionaryBuilder(
            BuildOptions(language = "fr", minWordCount = 1, minUnflaggedWordCount = 1, minBigramCount = 1, minTrigramCount = 1, maxBigrams = 60, maxTrigrams = 40),
        ).build(TextNgramSource(MiniCorpus.FRENCH))
        assertTrue(pruned.lm.bigramCount <= 60 + pruned.lm.triCtx.size)
        assertTrue(pruned.lm.trigramCount <= 40)
        val je = pruned.vocab.resolveToken("je", pruned.lm.uniCode)
        val vais = pruned.vocab.resolveToken("vais", pruned.lm.uniCode)
        assertTrue(abs(totalMass(pruned, je, vais) - 1.0) < 0.06)
        assertTrue(abs(totalMass(pruned, -1, je) - 1.0) < 0.06)
    }

    @Test
    fun prefixSuccessorsAreFound() {
        val ctx = LmContext()
        d.lm.setContext(ctx, -1, id("je"))
        val node = d.trie.find("v")
        val found = HashSet<String>()
        d.lm.forEachStoredSuccessor(ctx, d.trie.firstWord(node), d.trie.subtreeWordEnd(node), 100) { w, _ -> found += d.vocab.text(w) }
        assertTrue("vais" in found, found.toString())
        assertTrue(found.all { it.startsWith("v") })
    }
}
