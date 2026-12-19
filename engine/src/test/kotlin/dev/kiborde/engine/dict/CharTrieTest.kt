package dev.kiborde.engine.dict

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CharTrieTest {

    private val forms = listOf("a", "à", "ai", "aime", "bon", "bonjour", "bonsoir", "paris", "paris", "pierre")
        .sorted()
    private val trie = CharTrie.build(forms, ByteArray(forms.size) { (it * 10).toByte() })

    @Test
    fun findsWordsAndCountsCaseVariants() {
        val paris = trie.find("paris")
        assertTrue(paris > 0)
        assertEquals(2, trie.ownWordCount(paris))
        assertEquals(forms.indexOf("paris"), trie.firstWord(paris))
        assertEquals(-1, trie.find("pa").let { if (trie.ownWordCount(it) > 0) it else -1 })
        assertEquals(-1, trie.find("xyz"))
        assertEquals(1, trie.ownWordCount(trie.find("à")))
    }

    @Test
    fun subtreeWordRangeIsContiguous() {
        val bon = trie.find("bon")
        val range = trie.firstWord(bon) until trie.subtreeWordEnd(bon)
        assertEquals(listOf("bon", "bonjour", "bonsoir"), range.map { forms[it] })
        assertEquals(forms.size, trie.subtreeWordEnd(0))
    }

    @Test
    fun pathReconstruction() {
        for (f in forms.distinct()) assertEquals(f, trie.pathOf(trie.find(f)))
    }

    @Test
    fun maxProbIsSubtreeMax() {
        val b = trie.find("b")
        val expected = listOf("bon", "bonjour", "bonsoir").maxOf { (forms.indexOf(it) * 10) and 0xFF }
        assertEquals(expected, trie.nodeMaxProb[b].toInt() and 0xFF)
    }
}
