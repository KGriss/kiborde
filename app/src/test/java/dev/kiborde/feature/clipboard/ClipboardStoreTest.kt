package dev.kiborde.feature.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardStoreTest {
    private class MemStorage(var items: List<ClipItem> = emptyList()) : ClipStorage {
        var saves = 0
        override fun load() = items
        override fun save(items: List<ClipItem>) { this.items = items; saves++ }
    }

    private class Settings(
        override var historyEnabled: Boolean = true,
        override var retentionMinutes: Int = 60,
    ) : ClipSettings

    private var now = 1_000_000_000L
    private val storage = MemStorage()
    private val settings = Settings()
    private fun store(max: Int = 50) = ClipboardStore(storage, settings, { now }, maxUnpinned = max)

    private val minute = 60_000L

    @Test fun recordsMostRecentFirst() {
        val s = store()
        s.record("a"); now += 1000; s.record("b")
        assertEquals(listOf("b", "a"), s.snapshot().map { it.text })
    }

    @Test fun duplicateMovesToTopAndKeepsIdAndPin() {
        val s = store()
        val a = s.record("a")!!
        now += 10; s.record("b")
        s.setPinned(a.id, true)
        now += 10; val again = s.record("a")!!
        assertEquals(a.id, again.id)
        assertTrue(again.pinned)
        assertEquals(listOf("a", "b"), s.snapshot().map { it.text })
        assertEquals(2, s.snapshot().size)
    }

    @Test fun ignoresBlankSensitiveAndDisabled() {
        val s = store()
        assertNull(s.record("  \n"))
        assertNull(s.record("secret", sensitive = true))
        settings.historyEnabled = false
        assertNull(s.record("x"))
        assertTrue(s.snapshot().isEmpty())
    }

    @Test fun clearAllForgetsPinnedItemsToo() {
        val s = store()
        s.setPinned(s.record("a")!!.id, true); s.record("b")
        s.clearAll()
        assertTrue(s.snapshot().isEmpty())
        assertTrue(storage.items.isEmpty())
    }

    @Test fun ignoresOversizedText() {
        val s = ClipboardStore(storage, settings, { now }, maxTextLength = 5)
        assertNull(s.record("123456"))
        assertNotNull(s.record("12345"))
    }

    @Test fun capsUnpinnedButNeverDropsPinned() {
        val s = store(max = 3)
        val first = s.record("p")!!
        s.setPinned(first.id, true)
        for (i in 1..6) { now += 10; s.record("t$i") }
        val items = s.snapshot()
        assertEquals(listOf("t6", "t5", "t4", "p"), items.map { it.text })
        assertTrue(items.last().pinned)
    }

    @Test fun unpinningBeyondCapDropsOldest() {
        val s = store(max = 1)
        val a = s.record("a")!!
        s.setPinned(a.id, true)
        now += 10; s.record("b")
        now += 10; s.record("c")
        assertEquals(listOf("c", "a"), s.snapshot().map { it.text })
        s.setPinned(a.id, false)
        assertEquals(listOf("c"), s.snapshot().map { it.text })
    }

    @Test fun retentionPurgesOldUnpinnedOnly() {
        val s = store()
        s.record("old")
        s.record("oldPinned").also { s.setPinned(it!!.id, true) }
        now += 61 * minute
        s.record("fresh")
        val texts = s.snapshot().map { it.text }
        assertFalse("old" in texts)
        assertTrue("oldPinned" in texts)
        assertTrue("fresh" in texts)
    }

    @Test fun retentionAppliesOnSnapshotWithoutNewClip() {
        val s = store()
        s.record("a")
        now += 30 * minute
        assertEquals(1, s.snapshot().size)
        now += 31 * minute
        assertTrue(s.snapshot().isEmpty())
    }

    @Test fun zeroRetentionKeepsEverything() {
        settings.retentionMinutes = 0
        val s = store()
        s.record("a")
        now += 10_000 * minute
        assertEquals(1, s.snapshot().size)
    }

    @Test fun clearUnpinnedKeepsPinned() {
        val s = store()
        s.record("a").also { s.setPinned(it!!.id, true) }
        s.record("b")
        s.clearUnpinned()
        assertEquals(listOf("a"), s.snapshot().map { it.text })
    }

    @Test fun deleteRemovesItem() {
        val s = store()
        val a = s.record("a")!!
        s.delete(a.id)
        assertTrue(s.snapshot().isEmpty())
        s.delete(999) // no-op
    }

    @Test fun recentClipHonoursAge() {
        val s = store()
        assertNull(s.recent(30_000))
        s.record("hello")
        now += 10_000
        assertEquals("hello", s.recent(30_000)?.text)
        now += 25_000
        assertNull(s.recent(30_000))
    }

    @Test fun persistsAndReloads() {
        val s = store()
        val a = s.record("a")!!
        s.setPinned(a.id, true)
        now += 10; s.record("b")
        val reloaded = store()
        assertEquals(listOf("b", "a"), reloaded.snapshot().map { it.text })
        assertTrue(reloaded.snapshot().first { it.text == "a" }.pinned)
        // New ids never collide with loaded ones.
        val c = reloaded.record("c")!!
        assertTrue(reloaded.snapshot().count { it.id == c.id } == 1)
    }

    @Test fun relativeAgeFormatting() {
        val t = 10_000_000_000L
        assertEquals("À l'instant", relativeAge(t, t - 20_000))
        assertEquals("il y a 5 min", relativeAge(t, t - 5 * minute))
        assertEquals("il y a 3 h", relativeAge(t, t - 3 * 60 * minute))
        assertEquals("hier", relativeAge(t, t - 30 * 60 * minute))
        assertEquals("il y a 4 j", relativeAge(t, t - 4 * 24 * 60 * minute))
    }
}
