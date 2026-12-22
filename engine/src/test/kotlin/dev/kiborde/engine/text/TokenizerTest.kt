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
        assertEquals(listOf("<s>", "il", "fait"), Tokenizer.previousTokens("il fait "))
        assertEquals(listOf("<s>", "Alors", "je", "pense", "qu'"), Tokenizer.previousTokens("Alors je pense qu'"))
        assertEquals(listOf("je", "pense", "qu'"), Tokenizer.previousTokens("Alors je pense qu'", max = 3))
        val long = (1..50).joinToString(" ") { "mot" } + " "
        assertEquals(Tokenizer.MAX_CONTEXT, Tokenizer.previousTokens(long).size)
        // The context runs across sentences and clause breaks, each segment with its marker.
        assertEquals(listOf("<s>", "Bonjour", "<s>"), Tokenizer.previousTokens("Bonjour. "))
        assertEquals(listOf("<s>", "Bonjour", "<s>"), Tokenizer.previousTokens("Bonjour\n"))
        assertEquals(listOf("<s>", "Bonjour", "<c>"), Tokenizer.previousTokens("Bonjour, "))
        assertEquals(listOf("<s>", "Attention", "<c>"), Tokenizer.previousTokens("Attention ; "))
        assertEquals(listOf("<s>", "Voici", "la", "liste", "<c>"), Tokenizer.previousTokens("Voici la liste :"))
        assertEquals(listOf("<s>", "Salut", "<s>", "Tu", "vas", "bien", "<c>"), Tokenizer.previousTokens("Salut. Tu vas bien, "))
        assertEquals(listOf("<s>", "Ok", "<s>", "Je"), Tokenizer.previousTokens("Ok ! Je "))
        assertEquals(listOf("<s>", "Oui", "<c>", "on", "y", "va"), Tokenizer.previousTokens("Oui, on y va"))
        // Other breaks (quotes, digits) are clause breaks too.
        assertEquals(listOf("<s>", "Il", "a", "dit", "<c>"), Tokenizer.previousTokens("Il a dit « "))
        assertEquals(listOf("<s>", "Il", "a", "<c>"), Tokenizer.previousTokens("Il a 3 "))
        assertEquals(listOf("<s>", "J'", "ai", "<c>", "chats"), Tokenizer.previousTokens("J'ai 3 chats "))
        // A number may end with letters: "janvier" does not follow "le".
        assertEquals(listOf("<s>", "le", "<c>"), Tokenizer.previousTokens("le 1er "))
        assertEquals(listOf("<s>", "rdv", "à", "<c>"), Tokenizer.previousTokens("rdv à 10h "))
        // The dash of a list is not a word.
        assertEquals(listOf("<s>", "Courses", "<s>"), Tokenizer.previousTokens("Courses :\n- "))
        assertEquals(listOf("<s>"), Tokenizer.previousTokens("- "))
        assertEquals(listOf("<s>", "Paul", "<c>"), Tokenizer.previousTokens("Paul - "))
        assertEquals(listOf("<s>", "peut"), Tokenizer.previousTokens("peut-"))
        // A text longer than the window: its first word (maybe cut) and its start are unknown.
        assertEquals(listOf("un", "deux", "trois"), Tokenizer.previousTokens("a".repeat(310) + " un deux trois "))
        assertEquals(listOf("un", "deux", "<c>", "trois"), Tokenizer.previousTokens("a".repeat(310) + " un deux, trois "))
    }

    @Test
    fun currentSegment() {
        assertEquals(listOf("<c>", "tu"), Tokenizer.currentSegment(listOf("<s>", "Salut", "<c>", "tu")))
        assertEquals(listOf("<s>"), Tokenizer.currentSegment(listOf("<s>", "Salut", "<s>")))
        assertEquals(listOf("un", "deux"), Tokenizer.currentSegment(listOf("un", "deux")))
        assertEquals(listOf("<s>", "un"), Tokenizer.currentSegment(listOf("<s>", "un")))
    }

    @Test
    fun elisionPrefixes() {
        assertTrue(Tokenizer.isElisionPrefix("Qu"))
    }
}
