package dev.kiborde.keyboard

import dev.kiborde.keyboard.layout.KeyType
import dev.kiborde.keyboard.layout.KeyboardLayouts
import dev.kiborde.keyboard.layout.KeyboardMode
import dev.kiborde.keyboard.layout.LayoutRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomRowTest {
    private fun bottom(mode: KeyboardMode) =
        KeyboardLayouts.build(LayoutRequest(KeyboardLayouts.DEFAULT_LAYOUT, mode)).rows.last()

    @Test fun urlFieldsHaveNoDotComKey() {
        assertTrue(bottom(KeyboardMode.URL).keys.none { ".com" in it.output || ".com" in it.popup })
    }

    @Test fun rowKeepsItsWidthAndSpaceIsWide() {
        for (mode in listOf(KeyboardMode.TEXT, KeyboardMode.URL, KeyboardMode.EMAIL)) {
            val row = bottom(mode)
            assertEquals(10f, row.totalWidth, 0.01f)
            assertTrue(row.keys.first { it.type == KeyType.SPACE }.width >= 4.3f)
        }
    }

    @Test fun switchingPagesKeepsTheHeightAndTheBottomRow() {
        for (numberRow in listOf(true, false)) {
            fun build(mode: KeyboardMode) =
                KeyboardLayouts.build(LayoutRequest(KeyboardLayouts.DEFAULT_LAYOUT, mode, numberRow = numberRow))
            val letters = build(KeyboardMode.TEXT)
            for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE, KeyboardMode.NUMBER)) {
                val page = build(mode)
                assertEquals(letters.totalHeightFactor, page.totalHeightFactor, 0.001f)
                assertEquals(letters.rows.last().heightFactor, page.rows.last().heightFactor, 0f)
            }
        }
    }
}
