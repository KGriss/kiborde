package dev.kiborde.ime

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Messages without mistakes, typed with the shipped dictionaries and strong correction: nothing may change. */
class CorrectFrenchTest {

    @Test
    fun correctMessagesStayAsTyped() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        assertEquals(MESSAGES.joinToString("\n"), MESSAGES.joinToString("\n") { typing.message("$it ").trim() })
    }

    private companion object {
        val MESSAGES = """
            Je t'ai envoyé un message hier soir mais tu n'as pas répondu.
            Il faut que j'aille chercher les enfants à l'école avant 16h30.
            On se retrouve devant le cinéma, je suis déjà là.
            Tu peux me ramener du pain et du lait s'il te plaît ?
            C'est bon, j'ai réglé le problème avec la banque.
            Elle a dit qu'elle viendrait peut-être demain.
            Je ne sais pas encore si on part en vacances cet été.
            Ma mère a cuisiné un gratin dauphinois, c'était délicieux !
            Le prof de maths est absent aujourd'hui.
            On a pris un Uber pour rentrer, ça a coûté 12,50 euros.
            Tu connais Mbappé ? Il a encore marqué hier.
            Dis-moi quand t'arrives, je descends.
            Bah oui, évidemment que je viens !
            Hahaha trop drôle.
            Mouais, bof.
            Euh, je crois pas non.
            T'inquiète pas, ça va aller.
            Bisous ma chérie, à ce soir.
            On mange des sushis ou un tacos ?
            C'était ouf, la meilleure soirée de ma vie.
            Je suis allée chez le coiffeur ce matin.
            Ils se sont disputés toute la soirée.
            Les photos que tu as prises sont magnifiques.
            Tu veux que je t'appelle ?
            Y'a quelqu'un ?
            T'as vu l'heure ?
            Mets ton manteau, il caille.
            Il est où ? Il est là-bas.
        """.trimIndent().lines()
    }
}
