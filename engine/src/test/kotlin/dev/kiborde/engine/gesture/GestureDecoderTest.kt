package dev.kiborde.engine.gesture

import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.EngineConfig
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.engine.user.UserLexicon
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GestureDecoderTest {

    private val geometry = StandardLayouts.azertyPhone()
    private val dict = MiniCorpus.french()
    private val slots = listOf(LanguageSlot(dict, 0))
    private val decoder = GestureDecoder()

    /** A trace through the key centres of [word], with points every ~10 px. */
    private fun perfect(word: String, viaApostrophe: Boolean = false, g: KeyboardGeometry = geometry): GestureRequest {
        val keys = GestureSimulator(g, Random(0)).keyPath(word, viaApostrophe)!!
        val pts = ArrayList<TouchPoint>()
        for (i in 1 until keys.size) {
            val a = keys[i - 1]; val b = keys[i]
            val steps = maxOf(2, (Math.hypot((b.centerX - a.centerX).toDouble(), (b.centerY - a.centerY).toDouble()) / 10).toInt())
            for (s in 0 until steps) {
                val t = s.toFloat() / steps
                pts += TouchPoint(a.centerX + t * (b.centerX - a.centerX), a.centerY + t * (b.centerY - a.centerY))
            }
        }
        pts += TouchPoint(keys.last().centerX, keys.last().centerY)
        return GestureRequest(emptyList(), pts, List(pts.size) { it * 8L })
    }

    private fun decode(word: String, before: String = "", via: Boolean = false, caps: CapsMode = CapsMode.NONE): List<String> {
        val req = perfect(word, via).copy(previousTokens = Tokenizer.previousTokens(before), capsMode = caps)
        return decoder.decode(req, geometry, slots, UserLexicon.EMPTY).suggestions.map { it.text }
    }

    @Test
    fun perfectTracesDecodeToTheirWord() {
        for (w in listOf("bonjour", "maison", "merci", "beaucoup", "content", "travaille", "problème", "intéressant", "longtemps", "demain")) {
            assertEquals(w, decode(w).firstOrNull(), "trace of $w: ${decode(w)}")
        }
    }

    @Test
    fun apostrophesAndElisions() {
        // Through the apostrophe key, or skipping it.
        assertEquals("aujourd'hui", decode("aujourd'hui", via = true).first())
        assertEquals("aujourd'hui", decode("aujourd'hui", via = false).first())
        assertEquals("j'ai", decode("j'ai", before = "", via = false).first())
        assertEquals("j'ai", decode("j'ai", before = "", via = true).first())
        assertTrue("c'est" in decode("c'est", via = true).take(3), decode("c'est", via = true).toString())
        // Elision already typed: the word alone, in the elision context.
        assertEquals("ai", decode("ai", before = "j'").first())
    }

    @Test
    fun accentsAndDoubledLetters() {
        // "été" is swiped e-t-e; "elle" e-l-e.
        assertEquals("été", decode("été").first())
        assertEquals("elle", decode("elle").first())
        assertTrue("ça" in decode("ça").take(3), decode("ça").toString())
    }

    @Test
    fun contextChoosesBetweenSamePathWords() {
        // "ou" / "où" have the same path: the language model decides.
        val atStart = decode("ou", before = "")
        val afterThe = decode("ou", before = "tu veux du thé")
        assertEquals("où", atStart.first(), atStart.toString())
        assertEquals("ou", afterThe.first(), afterThe.toString())
    }

    @Test
    fun capsModes() {
        assertEquals("Bonjour", decode("bonjour", caps = CapsMode.FIRST_LETTER).first())
        assertEquals("BONJOUR", decode("bonjour", caps = CapsMode.ALL).first())
        assertEquals("J'ai", decode("j'ai", caps = CapsMode.FIRST_LETTER).first())
        // Proper nouns keep their canonical case.
        assertEquals("Paris", decode("paris", before = "il habite à").first())
    }

    @Test
    fun resultShape() {
        val r = decoder.decode(perfect("maison").copy(maxSuggestions = 4), geometry, slots, UserLexicon.EMPTY)
        assertTrue(r.suggestions.size in 1..4)
        assertTrue(r.suggestions.all { it.kind == SuggestionKind.CORRECTION })
        assertEquals(r.suggestions.size, r.suggestions.map { CharFolding.lower(it.text) }.toSet().size, "no duplicates")
        assertTrue(r.suggestions.zipWithNext().all { (a, b) -> a.score >= b.score })
        // Degenerate inputs.
        assertEquals(0, decoder.decode(GestureRequest(emptyList(), emptyList(), emptyList()), geometry, slots, UserLexicon.EMPTY).suggestions.size)
        assertEquals(0, decoder.decode(perfect("maison"), KeyboardGeometry.EMPTY, slots, UserLexicon.EMPTY).suggestions.size)
        val nan = GestureRequest(emptyList(), listOf(TouchPoint.NONE, TouchPoint.NONE), listOf(0L, 1L))
        assertEquals(0, decoder.decode(nan, geometry, slots, UserLexicon.EMPTY).suggestions.size)
    }

    @Test
    fun geometryChangesAreHandled() {
        val wide = StandardLayouts.azertyPhone(width = 2000f, rowHeight = 200f)
        val req = perfect("maison", g = wide)
        assertEquals("maison", decoder.decode(req, wide, slots, UserLexicon.EMPTY).suggestions.first().text)
        assertEquals("maison", decode("maison").first())
    }

    @Test
    fun engineIntegrationWithBlacklistAndUserWords() {
        val engine = KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde-gesture").toFile())
        engine.setKeyboardGeometry(geometry)
        assertEquals("maison", engine.decodeGesture(perfect("maison")).suggestions.first().text)
        engine.blacklistWord("maison")
        assertTrue(engine.decodeGesture(perfect("maison")).suggestions.none { it.text == "maison" })
        // A refused elided form too: "loin" stays, "c'est" goes.
        assertTrue(engine.decodeGesture(perfect("cest")).suggestions.any { it.text == "c'est" })
        engine.blacklistWord("c'est")
        assertTrue(engine.decodeGesture(perfect("cest")).suggestions.none { it.text == "c'est" })
        // A personal word becomes swipeable.
        assertTrue(engine.decodeGesture(perfect("kiborde")).suggestions.none { it.text == "Kiborde" })
        engine.addUserWord("Kiborde")
        assertEquals("Kiborde", engine.decodeGesture(perfect("kiborde")).suggestions.first().text)
        // No geometry yet: the default AZERTY layout is assumed.
        val fresh = KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde-gesture").toFile())
        assertEquals("bonjour", fresh.decodeGesture(perfect("bonjour")).suggestions.first().text)
    }

    @Test
    fun gesturesWorkWithoutPreparation() {
        val engine = KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde-gesture").toFile(), config = EngineConfig(gestureTyping = false))
        engine.setKeyboardGeometry(geometry)
        assertEquals("maison", engine.decodeGesture(perfect("maison")).suggestions.first().text)
        engine.updateConfig(EngineConfig())
        assertEquals("bonjour", engine.decodeGesture(perfect("bonjour")).suggestions.first().text)
    }

    @Test
    fun noisyTracesOnTheMiniDictionary() {
        val sim = GestureSimulator(geometry, Random(1), sigma = 0.25f)
        val words = listOf("bonjour", "maison", "merci", "beaucoup", "content", "demain", "travaille", "gentille", "vraiment", "problème")
        var ok = 0
        var total = 0
        for (w in words) repeat(5) {
            val t = sim.trace(w)!!
            total++
            val r = decoder.decode(GestureRequest(emptyList(), t.points, t.times), geometry, slots, UserLexicon.EMPTY)
            if (r.suggestions.firstOrNull()?.text == w) ok++
        }
        assertTrue(ok >= total * 0.9, "$ok / $total")
    }
}
