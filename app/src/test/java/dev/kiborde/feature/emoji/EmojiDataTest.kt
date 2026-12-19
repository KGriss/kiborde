package dev.kiborde.feature.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Tests on the real generated assets (the TSV is a cross-module contract). */
class EmojiDataTest {
    companion object {
        private val dir = File("src/main/assets/emoji")
        val entries: List<EmojiEntry> by lazy { EmojiTsv.parse(File(dir, "emoji.tsv").readLines().asSequence()) }
        val bases: Set<Int> by lazy { EmojiTsv.parseModifierBases(File(dir, "modifier_bases.txt").readLines().asSequence()) }
        val search: EmojiSearch by lazy { EmojiSearch(entries) }
    }

    @Test fun tsvHasExpectedShape() {
        for (line in File(dir, "emoji.tsv").readLines()) {
            assertEquals("5 fields: $line", 5, line.split('\t').size)
        }
        assertTrue("many emoji", entries.size > 1800)
        assertEquals("all groups present", EmojiGroup.entries.toSet(), entries.map { it.group }.toSet())
        assertTrue("no skin-tone variants", entries.none { e -> e.emoji.codePoints().anyMatch { SkinTone.isTone(it) } })
    }

    @Test fun knownEntries() {
        val thumbs = entries.first { it.emoji == "👍" }
        assertTrue(thumbs.supportsSkinTone)
        assertEquals(EmojiGroup.PEOPLE, thumbs.group)
        assertTrue("ok" in thumbs.keywords)
        val heart = entries.first { it.emoji == "❤️" }
        assertTrue("coeur" in heart.keywords && "cœur" in heart.keywords)
        assertFalse(entries.first { it.emoji == "😂" }.supportsSkinTone)
    }

    @Test fun searchFrenchSlangAndAccents() {
        assertEquals("😂", search.search("mdr").first().emoji)
        assertEquals("🙏", search.search("merci").first().emoji)
        assertTrue(search.search("coeur").any { it.emoji == "❤️" })
        assertTrue(search.search("cœur").any { it.emoji == "❤️" })
        assertTrue(search.search("CŒUR").any { it.emoji == "❤️" })
        assertTrue(search.search("fete").any { it.emoji == "🎉" })
        assertTrue(search.search("fête").any { it.emoji == "🎉" })
        assertTrue(search.search("bisou").take(5).any { it.emoji == "😘" })
        assertTrue(search.search("pouce").take(5).any { it.emoji == "👍" })
    }

    @Test fun searchPrefixAndMultiWord() {
        assertTrue(search.search("anniv").any { it.emoji == "🎂" })
        assertTrue(search.search("chat sou").isNotEmpty())
        assertTrue(search.search("   ").isEmpty())
        assertTrue(search.search("zzzzqqq").isEmpty())
    }

    @Test fun exactKeywordRanksAboveWordPrefix() {
        val ranked = search.search("pizza")
        assertEquals("🍕", ranked.first().emoji)
    }

    @Test fun foldText() {
        assertEquals("coeur d'ete", foldText("Cœur d’été"))
    }
}
