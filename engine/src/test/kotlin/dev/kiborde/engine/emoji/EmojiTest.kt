package dev.kiborde.engine.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EmojiTest {
    private val sample = """
        # emoji	group	skin	name	keywords
        😀	smileys	0	visage souriant	sourire|content|joie
        🐱	animaux	0	tête de chat	chat|chaton
        🐈	animaux	0	chat	animal|chat
        👍	gestes	1	pouce levé	ok|oui|super|d’accord
        malformed line
    """.trimIndent()

    @Test
    fun parsesKeywordsAndNames() {
        val data = EmojiData.parse(sample)
        assertEquals(listOf("🐱", "🐈"), data.lookup("Chat"))
        assertEquals(listOf("😀"), data.lookup("joie"))
        assertTrue(data.lookup("visage").isEmpty()) // multi-word names are not single keywords
    }

    @Test
    fun emojiThePhoneCannotDrawAreSkipped() {
        val s = EmojiSuggester(EmojiData.parse(sample) { it != "🐱" && it != "👌" })
        assertEquals(listOf("🐈"), s.suggest("chat"))
        assertEquals(listOf("👍"), s.suggest("ok"))
    }

    @Test
    fun curatedChoicesComeFirst() {
        val s = EmojiSuggester(EmojiData.parse(sample))
        assertEquals("🙏", s.suggest("merci").first())
        assertEquals("🐱", s.suggest("chat").first())
        assertEquals("❤️", s.suggest("cœur").first())
        assertEquals("😂", s.suggest("mdr").first())
        assertEquals("👏", EmojiSuggester(null).suggest("Bravo").first())
        assertTrue(s.suggest("chaise").isEmpty())
        assertTrue(s.suggest("ok").size <= 2)
    }

    @Test
    fun smallWordsCallForNoEmoji() {
        val s = EmojiSuggester(EmojiData.parse("🎲\tjeux\t0\tdé\tjeu|dé"))
        assertEquals(listOf("🎲"), s.suggest("jeu"))
        assertTrue(s.suggest("de").isEmpty())
    }

    @Test
    fun englishWordsServeWhenFrenchHasNothing() {
        val tsv = "😺\tsmileys\t0\tchat souriant\tchat\tgrinning cat|cat|grinning\n" +
            "🐈\tanimals\t0\tchat\tchat\tcat|pet\n🥖\tfood\t0\tbaguette\tpain\tbaguette bread|bread\n" +
            "😣\tsmileys\t0\tvisage\tvisage\tface|pain"
        assertEquals(listOf("🐈", "😺"), EmojiData.parse(tsv).lookupEnglish("Cat"))
        val s = EmojiSuggester(EmojiData.parse(tsv))
        assertEquals(listOf("🐈"), s.suggest("pet"))
        assertEquals(listOf("🥖"), s.suggest("pain")) // French first
        assertTrue(s.suggest("pet", english = false).isEmpty())
        assertTrue(EmojiSuggester(EmojiData.parse("♂️\tsymbols\t0\tx\tx\tno entry|no")).suggest("no").isEmpty())
    }
}
