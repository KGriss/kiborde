package dev.kiborde.engine.spatial

import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.correction.ErrorModelParams
import dev.kiborde.engine.correction.TypedInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpatialModelTest {
    private val geometry = StandardLayouts.azertyPhone()
    private val params = ErrorModelParams()
    private val model = SpatialModel(geometry, params)
    private val keys = geometry.keys.associateBy { it.char }

    private fun input(text: String, touches: List<TouchPoint>) = TypedInput(params).also { it.set(TypedWord(text, touches), model) }

    @Test
    fun touchNearBorderMakesNeighbourCheap() {
        val e = keys.getValue('e')
        val r = keys.getValue('r')
        val centre = input("e", listOf(TouchPoint(e.centerX, e.centerY)))
        val border = input("e", listOf(TouchPoint((e.centerX + r.centerX) / 2 - 1f, e.centerY)))
        assertEquals(0f, centre.substitution(0, 'e'))
        assertTrue(border.substitution(0, 'r') < 0.5f, "border cost ${border.substitution(0, 'r')}")
        assertTrue(centre.substitution(0, 'r') > 2.5f)
        assertTrue(centre.substitution(0, 'p') >= centre.substitution(0, 'r'))
    }

    @Test
    fun accentedLettersWithTheirOwnKey() {
        val bepo = StandardLayouts.bepoPhone()
        val at = bepo.keys.associateBy { it.char }
        val model = SpatialModel(bepo, params)
        fun typed(c: Char) = TypedInput(params).also {
            it.set(TypedWord(c.toString(), listOf(TouchPoint(at.getValue(c).centerX, at.getValue(c).centerY))), model)
        }
        // "e" is on the middle row, "é" on the top one: a tap on "e" is far from "p".
        assertTrue(typed('e').substitution(0, 'p') > 2.5f)
        assertEquals(params.accentOmitted, typed('e').substitution(0, 'é'))
        assertEquals(0f, typed('é').substitution(0, 'é'))
        // "b" is next to "é": no accent was forgotten.
        assertTrue(typed('b').substitution(0, 'é') < typed('b').substitution(0, 'e'))
    }

    @Test
    fun keyOfAnAccentedLetter() {
        val bepo = StandardLayouts.bepoPhone()
        val onBepo = KeyIndex(bepo)
        for (c in "eéèaà") assertEquals(c, bepo.keys[onBepo.of(c)].char)
        assertEquals('e', bepo.keys[onBepo.of('ê')].char)
        val onAzerty = KeyIndex(geometry)
        assertEquals('e', geometry.keys[onAzerty.of('é')].char)
        assertEquals(-1, onAzerty.own('é'))
    }

    @Test
    fun accentsAreNearlyFree() {
        val e = keys.getValue('e')
        val typed = input("e", listOf(TouchPoint(e.centerX, e.centerY)))
        assertEquals(params.accentOmitted, typed.substitution(0, 'é'))
        val accented = input("é", listOf(TouchPoint.NONE))
        assertEquals(params.accentWrong, accented.substitution(0, 'è'))
        assertEquals(params.accentAdded, accented.substitution(0, 'e'))
        // "cour" must not match "cœur" for free.
        val o = input("o", listOf(TouchPoint.NONE))
        assertTrue(o.substitution(0, 'œ') >= params.ligatureAsOneLetter)
    }

    @Test
    fun noTouchUsesKeyDistances() {
        val typed = input("a", listOf(TouchPoint.NONE))
        assertEquals(params.noTouchNeighbourSubstitution, typed.substitution(0, 'z'), 0.01f)
        assertTrue(typed.substitution(0, 'p') > typed.substitution(0, 'z'))
    }
}
