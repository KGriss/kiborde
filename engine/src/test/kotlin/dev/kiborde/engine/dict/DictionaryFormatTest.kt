package dev.kiborde.engine.dict

import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.testutil.MiniCorpus
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DictionaryFormatTest {

    @Test
    fun roundTripPreservesEverything() {
        val d = MiniCorpus.french()
        val bytes = ByteArrayOutputStream().also { d.writeTo(it) }.toByteArray()
        val r = Dictionary.load(ByteArrayInputStream(bytes), verifyChecksum = true)
        assertEquals(d.info, r.info)
        assertContentEquals(d.trie.nodeChar, r.trie.nodeChar)
        assertContentEquals(d.trie.wordLo, r.trie.wordLo)
        assertContentEquals(d.vocab.flags, r.vocab.flags)
        for (id in 0 until d.vocab.size) assertEquals(d.vocab.text(id), r.vocab.text(id))
        val c1 = LmContext()
        val c2 = LmContext()
        val je = d.vocab.resolveToken("je", d.lm.uniCode)
        val vais = d.vocab.resolveToken("vais", d.lm.uniCode)
        d.lm.setContext(c1, je, vais)
        r.lm.setContext(c2, je, vais)
        for (w in 0 until d.vocab.size) assertEquals(d.lm.logProb(c1, w), r.lm.logProb(c2, w))
    }

    @Test
    fun detectsCorruption() {
        val bytes = ByteArrayOutputStream().also { MiniCorpus.french().writeTo(it) }.toByteArray()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        assertFailsWith<IOException> { Dictionary.load(ByteArrayInputStream(bytes), verifyChecksum = true) }
        assertFailsWith<IOException> { Dictionary.load(ByteArrayInputStream(ByteArray(16))) }
    }

    @Test
    fun canonicalCaseIsRestored() {
        val d = MiniCorpus.french()
        val ids = d.vocab.idsOf("paris")
        assertEquals(listOf("Paris"), ids.map { d.vocab.text(it) })
        val pierre = d.vocab.idsOf("pierre").map { d.vocab.text(it) }.toSet()
        assertEquals(setOf("Pierre", "pierre"), pierre)
        assertTrue(d.vocab.hasFlag(d.vocab.idsOf("j'").first, WordFlags.ELISION))
        assertEquals("aujourd'hui", d.vocab.text(d.vocab.idsOf("aujourd'hui").first))
    }
}
