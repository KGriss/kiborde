package dev.kiborde.settings

import dev.kiborde.settings.screens.MdBlock
import dev.kiborde.settings.screens.moved
import dev.kiborde.settings.screens.parseMarkdown
import dev.kiborde.settings.ui.csv
import org.junit.Assert.assertEquals
import org.junit.Test

class UiHelpersTest {
    @Test fun movedSwapsNeighbours() {
        assertEquals(listOf("b", "a", "c"), listOf("a", "b", "c").moved(0, 1))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moved(2, 0))
    }

    @Test fun movedIgnoresOutOfRange() {
        val l = listOf("a", "b")
        assertEquals(l, l.moved(0, -1))
        assertEquals(l, l.moved(1, 2))
    }

    @Test fun csvTrimsAndDropsEmpty() {
        assertEquals(listOf("fr", "en"), " fr, en,, ".csv())
        assertEquals(emptyList<String>(), "".csv())
    }

    @Test fun markdownBlocks() {
        val blocks = parseMarkdown("# Titre\n\nTexte\n## Sous\n- un\n- deux\n")
        assertEquals(
            listOf(
                MdBlock.Heading(1, "Titre"), MdBlock.Paragraph("Texte"), MdBlock.Heading(2, "Sous"),
                MdBlock.Bullet("un"), MdBlock.Bullet("deux"),
            ),
            blocks,
        )
    }
}
