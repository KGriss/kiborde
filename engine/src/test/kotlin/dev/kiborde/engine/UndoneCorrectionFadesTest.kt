package dev.kiborde.engine

import dev.kiborde.engine.user.LearnedHistory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UndoneCorrectionFadesTest {

    /** One undone correction fades; one undone again and again stays much longer. */
    @Test
    fun undoneCorrectionsFade() {
        val file = File.createTempFile("history", ".tsv")
        try {
            var history = LearnedHistory()
            history.recordRevert("a", "à")
            repeat(3) { history.recordRevert("bjr", "bar") }
            repeat(5_000) { history.recordCommit(null, "bonjour") }
            history.save(file)
            history = LearnedHistory().also { it.load(file) }
            assertTrue(history.isRevertedPair("a", "à"))
            repeat(10_000) { history.recordCommit(null, "bonjour") }
            assertFalse(history.isRevertedPair("a", "à"))
            assertTrue(history.isRevertedPair("bjr", "bar"))
        } finally {
            file.delete()
        }
    }
}
