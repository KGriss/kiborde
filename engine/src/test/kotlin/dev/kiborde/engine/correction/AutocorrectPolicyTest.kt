package dev.kiborde.engine.correction

import dev.kiborde.engine.CapsMode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutocorrectPolicyTest {
    private val known = setOf("oui", "non", "merci")
    private fun protected(s: String, caps: CapsMode = CapsMode.NONE) = AutocorrectPolicy.isProtected(s, caps) { it in known }

    @Test
    fun protectsSpecialTokens() {
        assertTrue(protected("2eme"))
        assertTrue(protected("a@b"))
        assertTrue(protected("#bonjour"))
        assertTrue(protected("McDo"))
        assertTrue(protected("ouiii"))
        assertTrue(protected("mdrrr"))
        assertTrue(protected("noooon"))
        assertTrue(protected("merciii"))
    }

    @Test
    fun ordinaryTyposAreNotProtected() {
        assertFalse(protected("bonjoir"))
        assertFalse(protected("trouveeed"))
        assertFalse(protected("SNCF", CapsMode.ALL))
        assertFalse(protected("Bonjour", CapsMode.FIRST_LETTER))
        assertFalse(protected("aujourd'hui"))
    }
}
