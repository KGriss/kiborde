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
    fun capitalOfASentenceStartIsNotKept() {
        val h = LearnedHistory()
        h.recordCommit("ce", "soir")
        h.recordCommit("<s>", "Soir")
        h.recordCommit("ce", "SOIR")
        assertEquals("soir", h.formOf("soir"))
        h.recordCommit("<s>", "Zbouloute")
        h.recordCommit("la", "zbouloute")
        assertEquals("zbouloute", h.formOf("zbouloute"))
        h.recordCommit("avec", "Kiki")
        h.recordCommit("<s>", "Kiki")
        assertEquals("Kiki", h.formOf("kiki"))
    }

    @Test
    fun learnsPhrasesAndReadsOlderFiles() {
        val h = LearnedHistory()
        h.recordCommit("fais", "quoi", previous2 = "tu")
        h.recordCommit("quoi", "ce", previous2 = "fais")
        h.recordCommit("quoi", "ce", previous2 = "Fais")
        assertEquals(2f, h.trigramCount("fais", "quoi", "CE"))
        assertEquals(mapOf("ce" to 2f), h.successors("fais", "quoi"))
        val file = Files.createTempFile("history", ".tsv").toFile()
        h.save(file)
        val r = LearnedHistory().also { it.load(file) }
        assertEquals(2f, r.trigramCount("fais", "quoi", "ce"))
        assertEquals(1f, r.trigramCount("tu", "fais", "quoi"))
        r.forget("quoi")
        assertTrue(r.successors("fais", "quoi").isEmpty())
        assertEquals(0f, r.trigramCount("tu", "fais", "quoi"))
        // A file of the previous version (no trigrams) still loads.
        file.writeText("#kiborde-history\t1\nu\tsalut\t3.0\nb\t<s>\tsalut\t2.0\n")
        val old = LearnedHistory().also { it.load(file) }
        assertEquals(3f, old.count("salut"))
        assertEquals(2f, old.bigramCount("<s>", "salut"))
        assertTrue(old.successors("<s>", "salut").isEmpty())
    }

    @Test
    fun decayKeepsSizeBounded() {
        val h = LearnedHistory()
        repeat(2000) { h.recordCommit("le", "mot$it", previous2 = "de") }
        // Counts decay periodically, so old words weigh less than recent ones.
        assertTrue(h.count("mot0") < h.count("mot1999"))
        assertTrue(h.total < 2000f)
        assertTrue(h.trigramCount("de", "le", "mot0") < h.trigramCount("de", "le", "mot1999"))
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
