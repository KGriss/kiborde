package dev.kiborde.settings

import dev.kiborde.settings.data.Shortcut
import dev.kiborde.settings.data.UserDictionaryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UserDictionaryRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    private var changes = 0
    private lateinit var repo: UserDictionaryRepository

    @Before fun setUp() {
        dir = File(tmp.root, "engine")
        repo = UserDictionaryRepository(dir) { changes++ }
    }

    @Test fun emptyWhenNoFile() {
        assertTrue(repo.words().isEmpty())
        assertTrue(repo.blacklist().isEmpty())
        assertTrue(repo.shortcuts().isEmpty())
    }

    @Test fun addsWordsSortedAndNotifies() {
        assertTrue(repo.addWord("zèbre"))
        assertTrue(repo.addWord("  Kiborde "))
        assertTrue(repo.addWord("été"))
        assertEquals(listOf("été", "Kiborde", "zèbre"), repo.words())
        assertEquals(3, changes)
        assertEquals("été\nKiborde\nzèbre\n", File(dir, "user_words.txt").readText(Charsets.UTF_8))
    }

    @Test fun rejectsDuplicatesAndBlank() {
        assertTrue(repo.addWord("mot"))
        assertFalse(repo.addWord("mot"))
        assertFalse(repo.addWord("   "))
        assertEquals(1, changes)
    }

    @Test fun editAndRemove() {
        repo.addWord("alpha"); repo.addWord("beta")
        assertFalse(repo.editWord("alpha", "beta"))
        assertTrue(repo.editWord("alpha", "gamma"))
        assertEquals(listOf("beta", "gamma"), repo.words())
        repo.removeWord("beta")
        assertEquals(listOf("gamma"), repo.words())
    }

    @Test fun anEditedWordIsNeverBothKnownAndRefused() {
        repo.addWord("alpha"); repo.addBlacklisted("zut")
        assertTrue(repo.editWord("alpha", "Zut"))
        assertEquals(listOf("Zut"), repo.words())
        assertTrue(repo.blacklist().isEmpty())
        repo.addBlacklisted("flûte")
        assertTrue(repo.editBlacklisted("flûte", "zut"))
        assertEquals(listOf("zut"), repo.blacklist())
        assertTrue(repo.words().isEmpty())
    }

    @Test fun blacklistIsIndependentFromWords() {
        repo.addWord("a"); repo.addBlacklisted("zut")
        assertEquals(listOf("a"), repo.words())
        assertEquals(listOf("zut"), repo.blacklist())
        assertTrue(File(dir, "blacklist.txt").isFile)
    }

    @Test fun shortcutsRoundTripTsv() {
        assertTrue(repo.putShortcut("stp", "s'il te plaît"))
        assertTrue(repo.putShortcut("mdr", "mort de rire"))
        assertFalse(repo.putShortcut("a b", "x"))
        assertFalse(repo.putShortcut("x", " "))
        assertEquals(listOf(Shortcut("mdr", "mort de rire"), Shortcut("stp", "s'il te plaît")), repo.shortcuts())
        assertEquals("mdr\tmort de rire\nstp\ts'il te plaît\n", File(dir, "shortcuts.tsv").readText())
        // Replace an existing one, and rename another.
        assertTrue(repo.putShortcut("stp", "s'il vous plaît"))
        assertTrue(repo.putShortcut("mdrr", "mort de rire", replacing = "mdr"))
        assertEquals(listOf("mdrr", "stp"), repo.shortcuts().map { it.abbreviation })
        repo.removeShortcut("stp")
        assertEquals(1, repo.shortcuts().size)
    }

    @Test fun ignoresMalformedLinesAndNeutralisesControlChars() {
        dir.mkdirs()
        File(dir, "shortcuts.tsv").writeText("bad line\nok\tfine\n\t\n")
        assertEquals(listOf(Shortcut("ok", "fine")), repo.shortcuts())
        assertTrue(repo.addWord("deux\nlignes"))
        assertEquals(listOf("deux lignes"), repo.words())
    }

    @Test fun noTmpFileLeftBehind() {
        repo.addWord("x")
        assertEquals(listOf("user_words.txt"), dir.list()!!.toList())
    }

    @Test fun lastChoiceWinsBetweenWordsAndBlacklist() {
        repo.addBlacklisted("ça")
        assertFalse(repo.addBlacklisted("Ça"))
        assertTrue(repo.addWord("Ça"))
        assertTrue(repo.blacklist().isEmpty())
        assertTrue(repo.addBlacklisted("ça"))
        assertTrue(repo.words().isEmpty())
    }

    @Test fun shortcutsIgnoreCaseAndMustBeTypeable() {
        assertTrue(repo.putShortcut("Ca", "cela"))
        assertTrue(repo.putShortcut("ca", "ça"))
        assertEquals(listOf(Shortcut("ca", "ça")), repo.shortcuts())
        assertFalse(repo.putShortcut("2m", "deux mètres"))
        assertFalse(repo.putShortcut("a+", "à plus"))
    }
}
