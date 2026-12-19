package dev.kiborde.engine.user

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LearnedHistoryTest {
    @Test
    fun countsAndPersists() {
        val h = LearnedHistory()
        h.recordCommit("<s>", "Kiborde")
        h.recordCommit("je", "kiborde")
        h.recordRevert("ptdrr", "potier")
        h.recordRevert("cetait", "était")
        assertEquals(2f, h.count("KIBORDE"))
        assertEquals(1f, h.bigramCount("je", "Kiborde"))
        assertEquals("kiborde", h.formOf("kiborde"))
        val file = Files.createTempFile("history", ".tsv").toFile()
        h.save(file)
        val r = LearnedHistory().also { it.load(file) }
        assertEquals(2f, r.count("kiborde"))
        assertEquals(1f, r.bigramCount("<s>", "kiborde"))
        assertTrue(r.isRevertedPair("PTDRR", "Potier"))
        // Only the undone correction is remembered: another one stays possible.
        assertTrue(r.isRevertedPair("cetait", "était"))
        assertFalse(r.isRevertedPair("cetait", "c’était"))
        assertFalse(r.isReverted("cetait"))
        r.forget("kiborde")
        assertEquals(0f, r.count("kiborde"))
        assertTrue(r.successors("je").isEmpty())
    }

    @Test
    fun decayKeepsSizeBounded() {
        val h = LearnedHistory()
        repeat(2000) { h.recordCommit("le", "mot$it") }
        // Counts decay periodically, so old words weigh less than recent ones.
        assertTrue(h.count("mot0") < h.count("mot1999"))
        assertTrue(h.total < 2000f)
    }

    @Test
    fun twoDifferentUndosProtectTheWord() {
        val h = LearnedHistory()
        h.recordRevert("cetait", "était")
        assertFalse(h.isReverted("cetait"))
        h.recordRevert("cetait", "c'était")
        assertTrue(h.isReverted("cetait"))
        assertTrue(h.isRevertedPair("cetait", "cotait"))
    }

    @Test
    fun legacyRevertEntriesStillProtectTheWholeWord() {
        val file = Files.createTempFile("history", ".tsv").toFile()
        file.writeText("#kiborde-history\t1\nr\tptdrr\n")
        val h = LearnedHistory().also { it.load(file) }
        assertTrue(h.isReverted("ptdrr"))
    }
}
