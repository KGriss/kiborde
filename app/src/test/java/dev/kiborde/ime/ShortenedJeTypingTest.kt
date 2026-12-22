package dev.kiborde.ime

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** "je" reduced to "j", typed with the shipped dictionaries and strong correction. */
class ShortenedJeTypingTest {

    @Test
    fun shortenedJeStaysAsTyped() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        for (text in listOf("jten supplie", "la vidéo que jtai envoyée", "jlai vu hier", "jcherche un taf")) {
            assertEquals(text, typing.message("$text ").trim().lowercase())
        }
    }
}
