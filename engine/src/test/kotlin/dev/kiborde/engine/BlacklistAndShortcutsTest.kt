package dev.kiborde.engine

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.testutil.Typing
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The user's explicit orders (blacklist, own shortcuts) on the real French dictionary. */
class BlacklistAndShortcutsTest {

    @Before
    fun needsDictionary() = assumeTrue("fr.kdict not generated", DICTIONARY != null)

    private fun engine(blacklist: String = "", shortcuts: String = ""): KibordeEngine {
        val dir = Files.createTempDirectory("kiborde-orders").toFile()
        File(dir, "blacklist.txt").writeText(blacklist)
        File(dir, "shortcuts.tsv").writeText(shortcuts)
        return KibordeEngine.create(listOf(DICTIONARY!!), dir, null, EngineConfig(autocorrectStrength = AutocorrectStrength.AGGRESSIVE))
    }

    private fun KibordeEngine.auto(before: String, typed: String, caps: CapsMode = CapsMode.NONE) =
        suggest(Typing.request(before, typed, caps)).autoCorrection

    @Test
    fun blacklistedWordIsNeverReplacedByAnotherWord() {
        val e = engine(blacklist = "ça\n")
        for (before in listOf("", "je pense que ", "comment ", "il ")) {
            assertNull(e.auto(before, "ça"), "ça after '$before'")
            // "ça" was refused: "va" would be worse.
            assertNull(e.auto(before, "ca"), "ca after '$before'")
        }
        val offered = e.suggest(Typing.request("comment ", "ca")).suggestions
        assertTrue(offered.none { it.text == "ça" }, offered.toString())
    }

    @Test
    fun blacklistedWordGetsItsAccentsEvenAfterAnUndo() {
        val e = engine(blacklist = "ca\n")
        e.onAutocorrectReverted("ca", "ça")
        for (before in listOf("", "il ", "comment ")) assertEquals("ça", e.auto(before, "ca")?.text)
    }

    @Test
    fun blacklistedTypoIsStillCorrected() {
        assertEquals("bonjour", engine(blacklist = "bonjoir\n").auto("", "bonjoir")?.text?.lowercase())
    }

    @Test
    fun wholeSuggestionsCanBeBlacklisted() {
        // Curly apostrophe and capital, as typed in the settings screen.
        val e = engine(blacklist = "C’est\n")
        val r = e.suggest(Typing.request("", "cest"))
        assertTrue(r.suggestions.none { it.text.equals("c'est", ignoreCase = true) }, r.toString())
        assertNull(r.autoCorrection)
    }

    @Test
    fun ownShortcutIsAppliedAndSurvivesAnUndo() {
        val e = engine(shortcuts = "ca\tça\nadr\t12 rue des Lilas\nmel\tmoi@exemple.fr\na2\tà deux\n")
        assertEquals("ça", e.auto("il ", "ca")?.text)
        assertEquals("Ça", e.auto("", "ca", CapsMode.FIRST_LETTER)?.text)
        e.onAutocorrectReverted("ca", "ça")
        assertEquals(SuggestionKind.SHORTCUT, e.auto("", "ca")?.kind)
        assertEquals("12 rue des Lilas", e.auto("", "adr")?.text)
        assertEquals("moi@exemple.fr", e.auto("", "Mel", CapsMode.FIRST_LETTER)?.text)
        assertEquals("à deux", e.auto("", "a2")?.text)
    }

    @Test
    fun builtInShortcutIsOnlyOfferedAndObeysTheBlacklist() {
        fun offers(e: KibordeEngine) = e.suggest(Typing.request("", "cv")).suggestions.any { it.text == "ça va" }
        assertNull(engine().auto("", "cv"))
        assertTrue(offers(engine()))
        for (refused in listOf("cv", "ça va", "ça")) assertTrue(!offers(engine(blacklist = refused)), refused)
    }

    private companion object {
        val DICTIONARY: Dictionary? = File("../app/src/main/assets/dict/fr.kdict").takeIf { it.isFile }
            ?.inputStream()?.use { Dictionary.load(it) }
    }
}
