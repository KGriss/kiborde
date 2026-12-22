package dev.kiborde.engine

import dev.kiborde.engine.user.LearnedHistory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UndoneCorrectionTest {

    @Test
    fun undoneCorrectionIsNotWrittenWhereNothingMayBeLearned() {
        val file = File.createTempFile("history", ".tsv")
        try {
            val history = LearnedHistory()
            history.recordRevert("secret", "secrets", keep = false)
            history.recordRevert("bjr", "bar", keep = true)
            assertTrue(history.isRevertedPair("secret", "secrets"))
            history.save(file)
            assertFalse("secret" in file.readText())
            val reloaded = LearnedHistory().also { it.load(file) }
            assertFalse(reloaded.isRevertedPair("secret", "secrets"))
            assertTrue(reloaded.isRevertedPair("bjr", "bar"))
        } finally {
            file.delete()
        }
    }
}
