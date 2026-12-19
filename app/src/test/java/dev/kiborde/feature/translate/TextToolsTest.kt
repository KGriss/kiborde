package dev.kiborde.feature.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {

    private fun roundTrip(chunks: List<TextTools.Chunk>) = chunks.joinToString("") { it.leading + it.body + it.trailing }

    @Test
    fun shortText_isOneChunk() {
        val c = TextTools.chunk("Bonjour tout le monde", 450)
        assertEquals(1, c.size)
        assertEquals("Bonjour tout le monde", c[0].body)
    }

    @Test
    fun splitsAtSentences_andPreservesLayout() {
        val text = "Salut ! Comment ça va ?\nTrès bien merci. À bientôt…"
        val c = TextTools.chunk(text, 24)
        assertTrue(c.size > 1)
        assertTrue(c.all { it.body.length <= 24 })
        assertEquals(text, roundTrip(c))
    }

    @Test
    fun longTextWithoutPunctuation_splitsAtSpaces() {
        val text = (1..200).joinToString(" ") { "mot$it" }
        val c = TextTools.chunk(text, 100)
        assertTrue(c.all { it.body.length <= 100 })
        assertEquals(text, roundTrip(c))
    }

    @Test
    fun unbrokenString_isHardSplit() {
        val text = "a".repeat(1050)
        val c = TextTools.chunk(text, 450)
        assertEquals(3, c.size)
        assertEquals(text, roundTrip(c))
    }

    @Test
    fun doesNotSplitSurrogatePairs() {
        val text = "😀".repeat(100)
        val c = TextTools.chunk(text, 51)
        assertEquals(text, roundTrip(c))
        assertTrue(c.all { it.body.codePointCount(0, it.body.length) * 2 == it.body.length })
    }

    @Test
    fun emptyAndBlank() {
        assertTrue(TextTools.chunk("", 10).isEmpty())
        assertEquals("   ", roundTrip(TextTools.chunk("   ", 10)))
    }

    @Test
    fun decodeEntities() {
        assertEquals("l'été & \"toi\" <3", TextTools.decodeEntities("l&#39;&#xE9;t&#233; &amp; &quot;toi&quot; &lt;3"))
        assertEquals("rien", TextTools.decodeEntities("rien"))
        assertEquals("&unknown;", TextTools.decodeEntities("&unknown;"))
    }
}
