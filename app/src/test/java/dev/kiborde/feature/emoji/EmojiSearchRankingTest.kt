package dev.kiborde.feature.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ranking of everyday French queries on the real dataset. */
class EmojiSearchRankingTest {
    private val search = EmojiSearch(EmojiDataTest.entries)

    private fun first(query: String) = search.search(query, 1).single().emoji.replace("️", "")
    private fun top(query: String, n: Int) = search.search(query, n).map { it.emoji.replace("️", "") }

    @Test
    fun everydayQueriesGiveTheExpectedEmojiFirst() {
        assertEquals("👍", first("pouce"))
        assertEquals("🐱", first("chat"))
        assertEquals("🔥", first("feu"))
        assertEquals("🙏", first("merci"))
        assertEquals("❤", first("coeur"))
        assertEquals("❤", first("cœur"))
        assertTrue(first("chien") in setOf("🐶", "🐕"))
        assertTrue("😂" in top("rire", 3))
        assertTrue("🥳" in top("fête", 3))
        assertTrue("😘" in top("bisou", 3))
    }

    @Test
    fun englishWordsFindTheirEmoji() {
        for ((word, emoji) in mapOf("fire" to "🔥", "heart" to "❤", "rocket" to "🚀", "birthday" to "🎂", "skull" to "💀", "thumbs up" to "👍", "broccoli" to "🥦")) {
            assertTrue("$word: ${top(word, 5)}", emoji in top(word, 5))
        }
        assertTrue(top("dog", 4).any { it in setOf("🐶", "🐕") })
        assertTrue(first("cat") in setOf("🐱", "🐈"))
        // The same letters in both languages: French first.
        assertTrue(first("pain") in setOf("🍞", "🥖"))
    }

    @Test
    fun popularityNeverBeatsAnExactMatch() {
        // "chat" is an exact keyword of 🐱; the very popular 😂 must not sneak in through a prefix.
        assertTrue(top("chat", 5).none { it == "😂" })
    }
}
