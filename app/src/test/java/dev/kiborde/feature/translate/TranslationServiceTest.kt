package dev.kiborde.feature.translate

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationServiceTest {

    private class Fake(override val id: String) : Translator {
        override val displayName = id
        override val maxChars = 100
        override suspend fun translate(text: String, source: String, target: String) = TranslationResult(text, null, id)
    }

    private fun order(selected: String) =
        TranslationService({ listOf("mymemory", "lingva", "libretranslate").map(::Fake) }, { selected }).orderedProviders().map { it.id }

    @Test
    fun theSelectedProviderComesFirst() {
        assertEquals(listOf("lingva", "mymemory", "libretranslate"), order("lingva"))
    }

    @Test
    fun ownServerIsNeverReplacedByAPublicOne() {
        assertEquals(listOf("libretranslate"), order("libretranslate"))
    }
}
