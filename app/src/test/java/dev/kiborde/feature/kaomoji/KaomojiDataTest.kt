package dev.kiborde.feature.kaomoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KaomojiDataTest {
    @Test fun curatedListIsLargeAndClean() {
        val all = KaomojiData.categories.flatMap { it.items }
        assertTrue("at least 250 kaomoji, got ${all.size}", all.size >= 250)
        assertEquals("no duplicates across categories", all.size, all.toSet().size)
        assertTrue(all.none { it.isBlank() })
        assertTrue(KaomojiData.categories.all { it.items.isNotEmpty() })
        assertTrue("¯\\_(ツ)_/¯" in all)
        assertTrue("(╯°□°)╯︵ ┻━┻" in all)
        assertTrue(":)" in all)
    }
}
