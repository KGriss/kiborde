package dev.kiborde.engine.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CharFoldingTest {
    @Test
    fun foldsFrenchAccents() {
        assertEquals("eeeeaaiioouuucy", CharFolding.fold("éèêëàâîïôöùûüçÿ"))
        assertEquals('e', CharFolding.fold('É'))
        assertEquals('œ', CharFolding.fold('Œ'))
        assertTrue(CharFolding.isAccented('ç'))
        assertFalse(CharFolding.isAccented('c'))
    }

    @Test
    fun skeletonIgnoresAccentsApostrophesHyphensAndLigatures() {
        assertEquals(CharFolding.skeleton("cest"), CharFolding.skeleton("c'est"))
        assertEquals(CharFolding.skeleton("coeur"), CharFolding.skeleton("cœur"))
        assertEquals(CharFolding.skeleton("peutetre"), CharFolding.skeleton("peut-être"))
        assertEquals(CharFolding.skeleton("ou"), CharFolding.skeleton("Où"))
        assertTrue(CharFolding.skeleton("et") != CharFolding.skeleton("est"))
    }

    @Test
    fun caseHelpersKeepLength() {
        assertEquals("j'ai", CharFolding.lower("J'AI"))
        assertEquals("Élan", CharFolding.capitalizeFirst("élan"))
        assertEquals("J'ai", CharFolding.capitalizeFirst("j'ai"))
        assertTrue(CharFolding.canFollowElision('h'))
        assertTrue(CharFolding.canFollowElision('é'))
        assertFalse(CharFolding.canFollowElision('s'))
    }
}
