package dev.kiborde.engine.correction

import dev.kiborde.engine.spatial.SpatialModel
import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.testutil.Typing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrieSearcherTest {
    private val dict = MiniCorpus.french()
    private val params = ErrorModelParams()
    private val spatial = SpatialModel(Typing.AZERTY, params)

    private fun search(word: String, maxCost: Float = 8f): Map<String, Float> {
        val input = TypedInput(params).also { it.set(Typing.tapped(word), spatial) }
        val hits = SearchHits()
        TrieSearcher(params).search(dict.trie, input, hits, maxCost, 4.5f, dict.elisionIds)
        val out = HashMap<String, Float>()
        for (h in 0 until hits.wordCount) {
            val e = hits.wordElision[h].toInt()
            val text = (if (e >= 0) dict.vocab.text(dict.elisionIds[e]) else "") + dict.trie.pathOf(hits.wordNode[h])
            out[text] = minOf(out[text] ?: Float.MAX_VALUE, hits.wordCost[h])
        }
        return out
    }

    @Test
    fun exactWordCostsNothing() {
        assertEquals(0f, search("bonjour")["bonjour"])
    }

    @Test
    fun findsTyposAccentsApostrophesHyphens() {
        assertTrue("bonjour" in search("bonjoir"))
        assertTrue(search("tres").getValue("très") < 1f)
        assertTrue(search("garcon").getValue("garçon") < 1f)
        assertTrue(search("coeur").getValue("cœur") < 1f)
        assertTrue(search("aujourdhui").getValue("aujourd'hui") < 1f)
        assertTrue(search("peutetre").getValue("peut-être") < 2f)
        assertTrue("comment" in search("comemnt"))
    }

    @Test
    fun findsElidedCandidates() {
        assertTrue(search("jai").getValue("j'ai") < 1f)
        assertTrue(search("cest").getValue("c'est") < 1f)
        assertTrue(search("quil").getValue("qu'il") < 1f)
        assertTrue(search("jusqua").getValue("jusqu'à") < 2f)
    }

    @Test
    fun completionRootsForPrefixes() {
        val input = TypedInput(params).also { it.set(Typing.tapped("bonj"), spatial) }
        val hits = SearchHits()
        TrieSearcher(params).search(dict.trie, input, hits, 6f, 4.5f, null)
        val roots = (0 until hits.rootCount).associate { dict.trie.pathOf(hits.rootNode[it]) to hits.rootCost[it] }
        assertEquals(0f, roots["bonj"])
    }
}
