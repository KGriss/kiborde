package dev.kiborde.engine.testutil

import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer

/** Helpers to build requests as the IME would. */
object Typing {
    val AZERTY: KeyboardGeometry = StandardLayouts.azertyPhone()

    /** [word] tapped exactly at the key centres (accented chars: no touch, like a long-press). */
    fun tapped(word: String, geometry: KeyboardGeometry = AZERTY): TypedWord {
        val keys = geometry.keys.associateBy { it.char }
        val touches = word.map { c ->
            keys[CharFolding.lower(c)]?.let { TouchPoint(it.centerX, it.centerY) } ?: TouchPoint.NONE
        }
        return TypedWord(word, touches)
    }

    /** Request for [word] typed after [before] (raw text before the word). */
    fun request(before: String, word: String, caps: CapsMode = CapsMode.NONE, max: Int = 3) =
        SuggestionRequest(Tokenizer.previousTokens(before), tapped(word), caps, max)
}
