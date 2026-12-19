package dev.kiborde.engine.shortcuts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShortcutsTest {
    @Test
    fun builtInAndUserShortcuts() {
        val s = Shortcuts(mapOf("bzr" to "bizarre", "stp" to "s'il te plaît beaucoup"))
        assertEquals("pourquoi", s.expansion("pk"))
        assertEquals("beaucoup", s.expansion("BCP"))
        assertEquals("bizarre", s.expansion("bzr"))
        assertEquals("s'il te plaît beaucoup", s.expansion("stp"))
        assertNull(s.expansion("mdr"))
        assertNull(s.expansion("ok"))
        assertTrue(Shortcuts.FRENCH.size >= 60)
    }
}
