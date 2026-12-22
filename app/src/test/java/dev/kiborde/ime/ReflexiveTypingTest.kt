package dev.kiborde.ime

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** "il c'est trompé": two tokens change at once, and one backspace gives them back. */
class ReflexiveTypingTest {

    @Test
    fun wholeMessages() {
        assumeTrue(RealTyping.available)
        val typing = RealTyping()
        assertEquals("Il s'est trompé ", typing.message("il c'est trompé "))
        assertEquals("Elle c'est lui ", typing.message("elle c'est lui "))
        assertEquals("Il c'est trompé ", typing.message("il c'est trompé <"))
    }
}
