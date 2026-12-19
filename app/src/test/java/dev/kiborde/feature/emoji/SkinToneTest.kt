package dev.kiborde.feature.emoji

import org.junit.Assert.assertEquals
import org.junit.Test

class SkinToneTest {
    private val bases = EmojiDataTest.bases
    private val t = SkinTone.TONES[2] // medium

    @Test fun simpleEmoji() {
        assertEquals("👍$t", SkinTone.apply("👍", t, bases))
    }

    @Test fun defaultToneKeepsEmoji() {
        assertEquals("👍", SkinTone.apply("👍", "", bases))
    }

    @Test fun dropsPresentationSelector() {
        assertEquals("☝$t", SkinTone.apply("☝️", t, bases))
    }

    @Test fun genderedZwjSequence() {
        // 🏋️‍♂️ = 1F3CB FE0F 200D 2642 FE0F -> 1F3CB <tone> 200D 2642 FE0F
        assertEquals("🏋${t}‍♂️", SkinTone.apply("🏋️‍♂️", t, bases))
    }

    @Test fun coupleGetsSameToneOnBothPeople() {
        val couple = "👩‍❤️‍👨"
        assertEquals("👩$t‍❤️‍👨$t", SkinTone.apply(couple, t, bases))
    }

    @Test fun handshakeBetweenPeopleIsNotToned() {
        val holdingHands = "🧑‍🤝‍🧑"
        assertEquals("🧑$t‍🤝‍🧑$t", SkinTone.apply(holdingHands, t, bases))
    }

    @Test fun nonToneEmojiUnchangedAndIdempotent() {
        assertEquals("😂", SkinTone.apply("😂", t, bases))
        assertEquals("👍$t", SkinTone.apply("👍$t", SkinTone.TONES[4], bases))
    }

    @Test fun sanitize() {
        assertEquals("", SkinTone.sanitize("x"))
        assertEquals(t, SkinTone.sanitize(t))
    }

    @Test fun everyToneEmojiProducesChange() {
        for (e in EmojiDataTest.entries.filter { it.supportsSkinTone }) {
            val v = SkinTone.apply(e.emoji, t, bases)
            assert(v != e.emoji) { "no change for ${e.emoji}" }
        }
    }
}
