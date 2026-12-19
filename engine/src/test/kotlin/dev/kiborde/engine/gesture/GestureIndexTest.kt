package dev.kiborde.engine.gesture

import dev.kiborde.engine.KeyBox
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.testutil.MiniCorpus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GestureIndexTest {

    private val azerty = GestureKeyboard(StandardLayouts.azertyPhone(), 1f)
    private val qwertyNoApostrophe = GestureKeyboard(StandardLayouts.qwertyPhone(), 1f)

    private fun keys(kb: GestureKeyboard, form: String, viaApostrophe: Boolean = false): String? {
        val out = ByteArray(GestureKeyboard.MAX_KEYS)
        val n = kb.keySequence(form, viaApostrophe, out, 0, out.size)
        if (n < 0) return null
        return (0 until n).map { kb.geometry.keys[out[it].toInt()].char }.joinToString("")
    }

    @Test
    fun pathBuilding() {
        assertEquals("ele", keys(azerty, "elle"))
        assertEquals("bone", keys(azerty, "bonne"))
        assertEquals("ete", keys(azerty, "été")) // accents use the base key
        assertEquals("garcon", keys(azerty, "garçon"))
        assertEquals("coeur", keys(azerty, "cœur"))
        assertEquals("peutetre", keys(azerty, "peut-être")) // hyphen skipped
        assertEquals("jai", keys(azerty, "j'ai"))
        assertEquals("j'ai", keys(azerty, "j'ai", viaApostrophe = true))
        assertEquals("aujourdhui", keys(azerty, "aujourd'hui"))
        assertEquals("jai", keys(qwertyNoApostrophe, "j'ai", viaApostrophe = true)) // no ' key: skipped
        assertEquals(null, keys(azerty, "r2d2"))
        assertTrue(azerty.hasApostropheVariant("j'ai"))
        assertTrue(!qwertyNoApostrophe.hasApostropheVariant("j'ai"))
    }

    @Test
    fun accentedKeysAreUsedWhenTheLayoutHasThem() {
        val bepo = GestureKeyboard(
            KeyboardGeometry(listOf(KeyBox('é', 50f, 50f, 100f, 100f), KeyBox('e', 150f, 50f, 100f, 100f), KeyBox('t', 250f, 50f, 100f, 100f)), 100f, 100f),
            1f,
        )
        assertEquals("été", keys(bepo, "été"))
        assertEquals("ete", keys(bepo, "êtes".dropLast(1))) // ê has no key: base key e
    }

    @Test
    fun idealPathLength() {
        val out = ByteArray(8)
        val n = azerty.keySequence("az", false, out, 0, 8)
        assertEquals(1f, azerty.pathLength(out, 0, n), 1e-4f) // neighbouring keys: one key width
    }

    @Test
    fun vocabularyAndBuckets() {
        val dict: Dictionary = MiniCorpus.french()
        val vocab = GestureVocabulary.of(dict, 10_000, 1_000)
        val forms = (0 until vocab.size).map { vocab.form(it).toString() }.toSet()
        assertTrue("bonjour" in forms)
        assertTrue("aujourd'hui" in forms)
        assertTrue("j'ai" in forms, "elided combination from the j' bigram row")
        assertTrue("qu'il" in forms)
        assertTrue("j'" !in forms, "elided forms alone are not swipeable")

        val index = GestureIndex.build(azerty, vocab)
        val kc = azerty.keyCount
        assertEquals(index.size, index.bucketStart[kc * kc])
        for (b in 0 until kc * kc) {
            for (k in index.bucketStart[b] until index.bucketStart[b + 1]) {
                val first = index.seq[index.seqStart[k]].toInt()
                val last = index.seq[index.seqStart[k] + index.seqLen[k] - 1].toInt()
                assertEquals(b, first * kc + last)
                assertTrue(index.seqLen[k] >= 2)
            }
        }
        // "j'ai" has two entries (through the ' key, and skipping it) in the (j, i) bucket.
        val j = azerty.keyOf('j'); val i = azerty.keyOf('i')
        val b = index.bucket(j, i)
        val jai = (index.bucketStart[b] until index.bucketStart[b + 1]).filter { vocab.form(index.entry[it]).toString() == "j'ai" }
        assertEquals(2, jai.size)
        // Most frequent forms first: a tiny cap keeps the frequent words.
        val small = GestureVocabulary.of(dict, 5, 0)
        assertEquals(5, small.size)
    }
}
