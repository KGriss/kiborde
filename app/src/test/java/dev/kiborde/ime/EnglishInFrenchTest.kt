package dev.kiborde.ime

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** English words inside French messages, typed with the shipped dictionaries and strong correction. */
class EnglishInFrenchTest {

    @Test
    fun englishWordsStayAsTyped() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        val typed = MESSAGES.map { typing.message("$it ").trim().lowercase() }
        assertEquals(MESSAGES.joinToString("\n"), typed.joinToString("\n"))
    }

    private companion object {
        val MESSAGES = """
            on se fait un meeting demain matin
            j'ai besoin d'un feedback rapide
            c'est un game changer
            let's go on y va
            je suis en call avec le boss
            t'as vu le dernier update
            c'est trop cute
            il est vraiment awesome ce jeu
            nice job mec
            on fait une pull request
            j'ai push sur main
            what the fuck il est sérieux
            oh my god c'est beau
            sorry je suis en retard
            thank you beaucoup
            c'est vraiment weird
            on est late
            my bad j'avais pas vu
            c'est pas fair
            il a rage quit
            je suis full
            on part en road trip
            i don't know what you mean
            this is not what i want
            see you later
            un random dans la rue
            c'est mon mood
            let me know si t'es dispo
            on verra step by step
            faut que je check mes mails
            la deadline est demain
        """.trimIndent().lines()
    }
}
