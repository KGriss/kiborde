package dev.kiborde.feature.emoji

/** Emoji categories, in display order. [id] is the value used in `emoji.tsv`. */
enum class EmojiGroup(val id: String, val label: String) {
    SMILEYS("smileys", "Smileys et émotions"),
    PEOPLE("people", "Personnes et corps"),
    ANIMALS("animals", "Animaux et nature"),
    FOOD("food", "Nourriture et boissons"),
    TRAVEL("travel", "Voyages et lieux"),
    ACTIVITIES("activities", "Activités"),
    OBJECTS("objects", "Objets"),
    SYMBOLS("symbols", "Symboles"),
    FLAGS("flags", "Drapeaux");

    companion object {
        fun fromId(id: String): EmojiGroup? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One line of `assets/emoji/emoji.tsv`.
 * [keywords] are lower-case and may contain several words ("mort de rire").
 */
class EmojiEntry(
    val emoji: String,
    val group: EmojiGroup,
    val supportsSkinTone: Boolean,
    val name: String,
    val keywords: List<String>,
    /** English name, then English keywords. */
    val english: List<String> = emptyList(),
)

/** Parser of the `emoji.tsv` contract: `emoji \t group \t skinTone(0|1) \t name_fr \t kw1|kw2|... \t en1|en2|...`. */
object EmojiTsv {
    fun parse(lines: Sequence<String>): List<EmojiEntry> {
        val out = ArrayList<EmojiEntry>(2000)
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t')
            if (f.size < 4) continue
            val group = EmojiGroup.fromId(f[1]) ?: continue
            val keywords = if (f.size > 4 && f[4].isNotEmpty()) f[4].split('|') else emptyList()
            out += EmojiEntry(
                emoji = f[0],
                group = group,
                supportsSkinTone = f[2] == "1",
                name = f[3],
                keywords = keywords,
                english = f.getOrNull(5)?.split('|').orEmpty(),
            )
        }
        return out
    }

    /** Parses `modifier_bases.txt` (one hexadecimal code point per line). */
    fun parseModifierBases(lines: Sequence<String>): Set<Int> =
        lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { it.toIntOrNull(16) }.toSet()
}
