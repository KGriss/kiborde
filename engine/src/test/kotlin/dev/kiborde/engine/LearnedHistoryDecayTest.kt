package dev.kiborde.engine

import dev.kiborde.engine.user.LearnedHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LearnedHistoryDecayTest {

    /** The keyboard is often stopped long before 500 words: the count must go on after a restart. */
    @Test
    fun oldWordsFadeEvenWhenTheKeyboardIsOftenRestarted() {
        val file = File.createTempFile("history", ".tsv")
        try {
            var decayed = 0
            var history = LearnedHistory()
            repeat(6) {
                repeat(100) { if (history.recordCommit(null, "bonjour")) decayed++ }
                history.save(file)
                history = LearnedHistory().also { it.load(file) }
            }
            assertEquals(1, decayed)
            assertTrue(history.count("bonjour") < 600f)
        } finally {
            file.delete()
        }
    }
}
