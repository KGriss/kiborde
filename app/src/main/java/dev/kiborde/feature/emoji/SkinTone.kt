package dev.kiborde.feature.emoji

/** Fitzpatrick skin tone modifiers (U+1F3FB..U+1F3FF). */
object SkinTone {
    const val FE0F = 0xFE0F
    const val ZWJ = 0x200D
    private const val HANDSHAKE = 0x1F91D

    /** The five tones in display order (light to dark). */
    val TONES: List<String> = (0x1F3FB..0x1F3FF).map { String(Character.toChars(it)) }

    val NAMES: List<String> = listOf(
        "Peau claire", "Peau moyennement claire", "Peau légèrement mate", "Peau mate", "Peau foncée",
    )

    fun isTone(cp: Int) = cp in 0x1F3FB..0x1F3FF

    /** Returns [pref] if it is one of [TONES], else "" (default yellow). */
    fun sanitize(pref: String): String = if (pref in TONES) pref else ""

    /**
     * Inserts [tone] after every skin-tone-capable base of [emoji] (same tone for all persons of a
     * ZWJ sequence, e.g. couples). A handshake in the middle of a ZWJ sequence (people holding
     * hands) is left alone, as in the Unicode RGI sequences. The U+FE0F that follows a base is
     * dropped (☝️ -> ☝🏽). Returns [emoji] unchanged when [tone] is empty or already toned.
     *
     * [modifierBases] is the set of code points that accept a tone (`modifier_bases.txt`).
     */
    fun apply(emoji: String, tone: String, modifierBases: Set<Int>): String {
        if (tone.isEmpty()) return emoji
        val cps = emoji.codePoints().toArray()
        if (cps.any { isTone(it) }) return emoji
        val sb = StringBuilder(emoji.length + 4)
        var applied = false
        var i = 0
        while (i < cps.size) {
            val cp = cps[i]
            sb.appendCodePoint(cp)
            val afterZwj = i > 0 && cps[i - 1] == ZWJ
            if (cp in modifierBases && !(cp == HANDSHAKE && afterZwj)) {
                sb.append(tone)
                applied = true
                if (i + 1 < cps.size && cps[i + 1] == FE0F) i++ // drop the presentation selector
            }
            i++
        }
        return if (applied) sb.toString() else emoji
    }
}
