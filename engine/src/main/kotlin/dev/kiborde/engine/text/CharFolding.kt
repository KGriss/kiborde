package dev.kiborde.engine.text

import java.text.Normalizer

/**
 * Character-level helpers used on the hot path (no allocation, table lookups only).
 *
 * "Folding" maps a letter to its unaccented base letter (é -> e, ç -> c, Ÿ -> y). Ligatures
 * (œ, æ) fold to themselves: they are handled as digraphs by the error model.
 */
object CharFolding {

    private const val TABLE_SIZE = 0x250

    private val LOWER = CharArray(TABLE_SIZE) { Character.toLowerCase(it.toChar()) }
    private val FOLD = CharArray(TABLE_SIZE) { computeFold(LOWER[it]) }

    private fun computeFold(c: Char): Char {
        if (c.code < 0x80 || !c.isLetter()) return c
        val nfd = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
        val base = nfd[0]
        return if (nfd.length > 1 && base.code < 0x80 && base.isLetter()) base else c
    }

    /** Lower-cases one char without changing the length of a string (unlike [String.lowercase]). */
    fun lower(c: Char): Char = if (c.code < TABLE_SIZE) LOWER[c.code] else Character.toLowerCase(c)

    /** Lower-case unaccented base letter of [c] (é -> e, À -> a). */
    fun fold(c: Char): Char = if (c.code < TABLE_SIZE) FOLD[c.code] else Character.toLowerCase(c)

    /** True if [c] is a letter carrying a diacritic (é, ç, ï...). */
    fun isAccented(c: Char): Boolean = fold(c) != lower(c)

    /** Char-wise lower case: same length as [s]. */
    fun lower(s: String): String {
        var i = 0
        while (i < s.length && lower(s[i]) == s[i]) i++
        if (i == s.length) return s
        val out = s.toCharArray()
        while (i < out.size) {
            out[i] = lower(out[i]); i++
        }
        return String(out)
    }

    /** Char-wise accent folding + lower case: same length as [s]. */
    fun fold(s: String): String {
        val out = CharArray(s.length) { fold(s[it]) }
        return String(out)
    }

    /**
     * "Skeleton" of a word: folded, without apostrophes / hyphens, ligatures expanded.
     * Two words with the same skeleton differ only by accents, case, apostrophes or hyphens
     * ("ou"/"où", "cest"/"c'est", "coeur"/"cœur", "peutetre"/"peut-être").
     */
    fun skeleton(s: String): String {
        val sb = StringBuilder(s.length + 2)
        for (c in s) {
            when (val f = fold(c)) {
                '\'', '-' -> Unit
                'œ' -> sb.append("oe")
                'æ' -> sb.append("ae")
                else -> sb.append(f)
            }
        }
        return sb.toString()
    }

    /** True if [s] contains an upper-case letter. */
    fun hasUpper(s: String): Boolean = s.any { it.isUpperCase() }

    /** Upper-cases the first letter of [s] ("j'ai" -> "J'ai", "élan" -> "Élan"). */
    fun capitalizeFirst(s: String): String {
        if (s.isEmpty() || s[0].isUpperCase()) return s
        val first = s[0].uppercaseChar()
        return if (first == s[0]) s else first + s.substring(1)
    }

    /** True if a word can follow an elided article / pronoun ("l'", "j'", "qu'"...). */
    fun canFollowElision(c: Char): Boolean = when (fold(c)) {
        'a', 'e', 'i', 'o', 'u', 'y', 'h', 'œ', 'æ' -> true
        else -> false
    }
}
