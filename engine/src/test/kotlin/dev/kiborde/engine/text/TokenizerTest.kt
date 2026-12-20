package dev.kiborde.engine.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TokenizerTest {

    @Test
    fun splitsElisions() {
        assertEquals(listOf("j'", "ai"), Tokenizer.splitElisions("j'ai"))
        assertEquals(listOf("qu'", "il"), Tokenizer.splitElisions("qu’il"))
        assertEquals(listOf("jusqu'", "à"), Tokenizer.splitElisions("jusqu'à"))
        assertEquals(listOf("L'", "homme"), Tokenizer.splitElisions("L'homme"))
        assertEquals(listOf("jusqu'", "aujourd'hui"), Tokenizer.splitElisions("jusqu'aujourd'hui"))
    }

    @Test
    fun keepsLexicalisedWords() {
        assertEquals(listOf("aujourd'hui"), Tokenizer.splitElisions("aujourd'hui"))
        assertEquals(listOf("quelqu'un"), Tokenizer.splitElisions("quelqu'un"))
        assertEquals(listOf("peut-être"), Tokenizer.splitElisions("peut-être"))
        assertEquals(listOf("c'", "est-à-dire"), Tokenizer.splitElisions("c'est-à-dire"))
    }

    @Test
    fun trailingApostrophe() {
        assertEquals(listOf("qu'"), Tokenizer.splitElisions("qu'"))
        assertEquals(listOf("aujourd"), Tokenizer.splitElisions("aujourd'"))
        assertEquals(listOf("les"), Tokenizer.splitElisions("les'"))
    }

    @Test
    fun segments() {
        val segs = Tokenizer.segments("Salut, ça va ? Moi j'ai 3 chats et toi.")
        assertEquals(
            listOf(
                listOf("<s>", "Salut"),
                listOf("ça", "va"),
                listOf("<s>", "Moi", "j'", "ai"),
                listOf("chats", "et", "toi"),
            ),
            segs,
        )
    }

    @Test
    fun previousTokens() {
        assertEquals(listOf("<s>"), Tokenizer.previousTokens(""))
        assertEquals(listOf("<s>"), Tokenizer.previousTokens("Bonjour. "))
        assertEquals(listOf("<s>", "il", "fait"), Tokenizer.previousTokens("il fait "))
        // The whole segment by default (the neural model uses it), capped by max.
        assertEquals(listOf("<s>", "Alors", "je", "pense", "qu'"), Tokenizer.previousTokens("Alors je pense qu'"))
        assertEquals(listOf("je", "pense", "qu'"), Tokenizer.previousTokens("Alors je pense qu'", max = 3))
        val long = (1..40).joinToString(" ") { "mot" } + " "
        assertEquals(Tokenizer.MAX_CONTEXT, Tokenizer.previousTokens(long).size)
        assertEquals(listOf("<c>"), Tokenizer.previousTokens("Bonjour, "))
        assertEquals(listOf("<c>"), Tokenizer.previousTokens("Attention ; "))
        assertEquals(listOf("<c>"), Tokenizer.previousTokens("Voici la liste :"))
        // Other breaks (quotes, digits) still give no context.
        assertEquals(emptyList(), Tokenizer.previousTokens("Il a dit « "))
        assertEquals(emptyList(), Tokenizer.previousTokens("Il a 3 "))
        assertEquals(listOf("<s>", "Je"), Tokenizer.previousTokens("Ok ! Je "))
        assertTrue(Tokenizer.isElisionPrefix("Qu"))
    }
}
