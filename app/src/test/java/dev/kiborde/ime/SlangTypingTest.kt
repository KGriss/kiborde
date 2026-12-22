package dev.kiborde.ime

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Messages with slang and chat abbreviations, typed with the shipped dictionaries and strong correction. */
class SlangTypingTest {

    @Test
    fun slangStaysAsTyped() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        val typed = MESSAGES.map { typing.message("$it ").trim().lowercase() }
        assertEquals(MESSAGES.joinToString("\n"), typed.joinToString("\n"))
    }

    private companion object {
        val MESSAGES = """
            mdr t'es trop con
            wsh ça dit quoi
            tkt frère c'est rien
            wtf il fait quoi lui
            c'est chokbar ce truc
            ce tiktok c'est du brainrot
            ptdr j'en peux plus
            jpp de lui il est trop relou
            jsp si je viens ce soir
            osef de ce qu'il dit
            il est grave chelou ce mec
            frr viens on y va
            c'est cringe
            elle m'a ghosté
            t'as le seum
            askip il est parti
            on va se faire un kebab bro
            lol c'est golri
            tema la taille du rat
            c'est quoi les bails
            le gars est en pls
            c'est sus
            il est trop mid ce film
            no cap c'est le goat
            bruh
            omg c'est trop bien
            idk mec
            btw t'as mangé
            c'est un banger
            la hess
            quoi feur
            le rizz de ouf
            jsuis mort
            chui trop fatigué
            jvais dormir
            jpeux pas venir
            jtrouve ça nul
            jcrois que c'est bon
            c'est ok pr moi
            bjr mme
            j'ai fail mon exam
        """.trimIndent().lines()
    }
}
