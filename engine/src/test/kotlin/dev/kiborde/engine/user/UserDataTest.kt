package dev.kiborde.engine.user

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserDataTest {
    @Test
    fun typographicApostropheOfAPersonalWord() {
        val dir = Files.createTempDirectory("userdata").toFile()
        File(dir, UserData.USER_WORDS).writeText("Tar’hel\n")
        assertEquals(setOf("Tar'hel"), UserData(dir).also { it.load() }.userWords)
    }

    @Test
    fun editableFilesRoundTrip() {
        val dir = Files.createTempDirectory("userdata").toFile()
        File(dir, UserData.SHORTCUTS).writeText("# comment\nbzr\tbizarre\nmalformed\n")
        File(dir, UserData.USER_WORDS).writeText("Kiborde\n\n")
        val data = UserData(dir).also { it.load() }
        assertEquals(mapOf("bzr" to "bizarre"), data.shortcuts)
        assertEquals(setOf("Kiborde"), data.userWords)
        data.addUserWord("wesh")
        data.blacklistWord("Kiborde")
        val reloaded = UserData(dir).also { it.load() }
        assertEquals(setOf("wesh"), reloaded.userWords)
        assertTrue("kiborde" in reloaded.blacklist)
        reloaded.addUserWord("kiborde")
        assertFalse("kiborde" in reloaded.blacklist)
    }

    @Test
    fun flushWritesHistoryAtomically() {
        val dir = Files.createTempDirectory("userdata").toFile()
        val data = UserData(dir).also { it.load() }
        data.history.recordCommit(null, "bonjour")
        data.markHistoryDirty()
        data.flush()
        assertTrue(File(dir, UserData.HISTORY).exists())
        assertFalse(File(dir, UserData.HISTORY + ".tmp").exists())
        assertEquals(1f, UserData(dir).also { it.load() }.history.count("bonjour"))
    }
}
