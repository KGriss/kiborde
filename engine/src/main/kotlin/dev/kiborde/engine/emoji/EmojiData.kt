package dev.kiborde.engine.emoji

import dev.kiborde.engine.text.CharFolding
import java.io.InputStream

/**
 * Emoji keyword index parsed from the emoji panel's TSV (`assets/emoji/emoji.tsv`):
 * `emoji \t group \t skinToneSupport(0|1) \t name_fr \t keywords_fr (separated by |)`.
 *
 * Keys are folded (lower-case, unaccented) keywords and single-word names; values keep the
 * file order (CLDR order: smileys first), which is a sensible default ranking.
 */
class EmojiData private constructor(
    private val index: Map<String, List<String>>,
    /** Whether the fonts of the phone have this emoji: a recent one would be an empty box. */
    val canDraw: (String) -> Boolean,
) {

    /** Emoji whose keyword or name is [word] (any case / accents), best first. */
    fun lookup(word: String): List<String> = index[CharFolding.fold(word)].orEmpty()

    companion object {
        fun parse(input: InputStream, canDraw: (String) -> Boolean = { true }): EmojiData =
            input.use { parse(it.reader(Charsets.UTF_8).readText(), canDraw) }

        fun parse(text: String, canDraw: (String) -> Boolean = { true }): EmojiData {
            val index = LinkedHashMap<String, MutableList<String>>()
            fun add(key: String, emoji: String) {
                val k = CharFolding.fold(key.trim())
                if (k.isEmpty()) return
                val list = index.getOrPut(k) { ArrayList(2) }
                if (emoji !in list) list += emoji
            }
            for (line in text.lineSequence()) {
                if (line.isBlank() || line.startsWith("#")) continue
                val f = line.split('\t')
                if (f.size < 4) continue
                val emoji = f[0].trim()
                val name = f[3].trim()
                if (' ' !in name) add(name, emoji)
                f.getOrNull(4)?.split('|')?.forEach { add(it, emoji) }
            }
            return EmojiData(index, canDraw)
        }
    }
}
