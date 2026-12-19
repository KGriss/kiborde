package dev.kiborde.feature.emoji

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentListTest {
    @Test fun movesToFrontWithoutDuplicates() {
        assertEquals(listOf("c", "a", "b"), RecentList.push(listOf("a", "b", "c"), "c", 10))
    }

    @Test fun capsSize() {
        assertEquals(listOf("z", "a"), RecentList.push(listOf("a", "b"), "z", 2))
    }
}
