package dev.kiborde.settings

import dev.kiborde.prefs.Prefs.K
import dev.kiborde.settings.data.BackupManager
import dev.kiborde.settings.data.PrivacyCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupAndPrivacyTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun engineWithFiles(name: String): File {
        val d = File(tmp.root, name).also { it.mkdirs() }
        File(d, "user_words.txt").writeText("été\nKiborde\n")
        File(d, "blacklist.txt").writeText("zut\n")
        File(d, "shortcuts.tsv").writeText("stp\ts'il te plaît\n")
        File(d, "learned_history.tsv").writeText("secret")
        File(d, "touch_offsets.tsv").writeText("taps")
        return d
    }

    private val prefs = mapOf<String, Any?>(
        K.LAYOUT to "fr_bepo", K.AUTOCORRECT to false, K.KEY_HEIGHT_PERCENT to 120,
        K.LIBRETRANSLATE_API_KEY to "SECRET", K.ONBOARDING_DONE to true, K.USER_DICT_VERSION to 7,
        K.THEME to 42, // wrong type
    )

    @Test fun roundTripWithoutHistory() {
        val src = engineWithFiles("src")
        val out = ByteArrayOutputStream()
        BackupManager.export(out, prefs, src, includeHistory = false)

        val dst = File(tmp.root, "dst")
        val res = BackupManager.import(ByteArrayInputStream(out.toByteArray()), dst)
        assertEquals("fr_bepo", res.prefs[K.LAYOUT])
        assertEquals(false, res.prefs[K.AUTOCORRECT])
        assertEquals(120, res.prefs[K.KEY_HEIGHT_PERCENT])
        assertFalse(K.THEME in res.prefs)
        assertFalse(K.LIBRETRANSLATE_API_KEY in res.prefs)
        assertFalse(K.ONBOARDING_DONE in res.prefs)
        assertFalse(K.USER_DICT_VERSION in res.prefs)
        assertEquals(listOf("blacklist.txt", "shortcuts.tsv", "user_words.txt"), res.restoredFiles)
        assertEquals("été\nKiborde\n", File(dst, "user_words.txt").readText(Charsets.UTF_8))
        assertFalse(File(dst, "learned_history.tsv").exists())
        assertFalse(File(dst, "touch_offsets.tsv").exists())
    }

    @Test fun historyOnlyWhenRequested() {
        val src = engineWithFiles("src")
        val out = ByteArrayOutputStream()
        BackupManager.export(out, prefs, src, includeHistory = true)
        val dst = File(tmp.root, "dst")
        BackupManager.import(ByteArrayInputStream(out.toByteArray()), dst)
        assertEquals("secret", File(dst, "learned_history.tsv").readText())
        assertEquals("taps", File(dst, "touch_offsets.tsv").readText())
    }

    @Test fun rejectsArchiveWithoutPrefs() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { it.putNextEntry(ZipEntry("hello.txt")); it.write(1); it.closeEntry() }
        try {
            BackupManager.import(ByteArrayInputStream(out.toByteArray()), File(tmp.root, "x"))
            throw AssertionError("expected failure")
        } catch (_: BackupManager.InvalidBackupException) {
        }
    }

    @Test fun ignoresPathTraversalEntries() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("prefs.json")); it.write("""{"format":1,"prefs":{}}""".toByteArray()); it.closeEntry()
            it.putNextEntry(ZipEntry("engine/../evil.txt")); it.write(1); it.closeEntry()
            it.putNextEntry(ZipEntry("engine/history/../../evil.txt")); it.write(1); it.closeEntry()
        }
        val dst = File(tmp.root, "dst")
        val res = BackupManager.import(ByteArrayInputStream(out.toByteArray()), dst)
        assertTrue(res.restoredFiles.isEmpty())
        assertFalse(File(tmp.root, "evil.txt").exists())
    }

    @Test(expected = BackupManager.InvalidBackupException::class)
    fun refusesAnArchiveOfManyFiles() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            for (i in 0..60) { zip.putNextEntry(java.util.zip.ZipEntry("photo$i.jpg")); zip.closeEntry() }
        }
        BackupManager.import(ByteArrayInputStream(out.toByteArray()), File(tmp.root, "many"))
    }

    @Test fun clearLearnedDataKeepsUserFiles() {
        val files = File(tmp.root, "files").also { it.mkdirs() }
        val eng = File(files, "engine").also { it.mkdirs() }
        // The real names written by the engine (a previous version looked for "history*").
        File(eng, "learned_history.tsv").writeText("a"); File(eng, "touch_offsets.tsv").writeText("b")
        File(eng, "user_words.txt").writeText("x\n")
        assertEquals(2, PrivacyCleaner.clearLearnedData(files))
        assertTrue(File(eng, "user_words.txt").exists())
        assertEquals(listOf("user_words.txt"), eng.list()!!.toList())
    }
}
