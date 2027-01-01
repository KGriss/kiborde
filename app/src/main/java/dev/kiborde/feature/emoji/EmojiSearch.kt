package dev.kiborde.feature.emoji

import java.text.Normalizer

/** Accent-insensitive, lower-case, straight-apostrophe folding ("Cœur" -> "coeur"). */
fun foldText(text: String): String {
    val lower = text.lowercase().replace('’', '\'').replace("œ", "oe").replace("æ", "ae")
    val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
    val sb = StringBuilder(decomposed.length)
    for (c in decomposed) {
        if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
    }
    return sb.toString()
}

/**
 * Search index over French and English names and keywords; English only comes in after an equal French match.
 * Matching is accent-insensitive; ranking:
 * exact keyword > keyword prefix > exact word inside a multi-word keyword > prefix of such a word
 * > name contains; within a class, keywords listed earlier (hand-made ones first) rank higher.
 * Several query words must all match; scores are summed. Popular emoji get a small bonus (up to
 * [POPULARITY_MAX], less than the gap between an exact and a prefix match) so that "pouce" gives
 * 👍 before 🫹. Ties: simpler emoji first, then Unicode (keyboard) order.
 */
class EmojiSearch(private val entries: List<EmojiEntry>) {

    private class Doc(
        val phrases: Array<String>,
        val words: Array<String>,
        val name: String,
        /** English name, then keywords. */
        val english: Array<String>,
        val englishWords: Array<String>,
    )

    private val popularity: IntArray = IntArray(entries.size) { i ->
        EmojiPopularity.rankOf(entries[i].emoji)?.let { r ->
            POPULARITY_MAX - r * POPULARITY_MAX / EmojiPopularity.size
        } ?: 0
    }

    private val docs: List<Doc> = entries.map { e ->
        val phrases = e.keywords.map { foldText(it).trim() }.filter { it.isNotEmpty() }.distinct()
        val english = e.english.map { foldText(it).trim() }.filter { it.isNotEmpty() }.distinct()
        Doc(phrases.toTypedArray(), wordsOf(phrases), foldText(e.name), english.toTypedArray(), wordsOf(english))
    }

    private fun wordsOf(phrases: List<String>): Array<String> = phrases.flatMap(::tokenize).distinct().toTypedArray()

    fun search(query: String, limit: Int = 200): List<EmojiEntry> {
        val tokens = tokenize(foldText(query))
        if (tokens.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, Int>>() // (score, index)
        for (i in docs.indices) {
            val d = docs[i]
            var total = 0
            var ok = true
            for (t in tokens) {
                val s = scoreToken(d, t)
                if (s == 0) { ok = false; break }
                total += s
            }
            if (ok) scored += total + popularity[i] to i
        }
        // Ties: simpler emoji first (fewer UTF-16 units: no ZWJ sequences before the plain one), then Unicode order.
        scored.sortWith(
            compareByDescending<Pair<Int, Int>> { it.first }
                .thenBy { entries[it.second].emoji.length }
                .thenBy { it.second },
        )
        return scored.asSequence().take(limit).map { entries[it.second] }.toList()
    }

    private fun scoreToken(d: Doc, t: String): Int {
        var best = 0
        for ((idx, p) in d.phrases.withIndex()) {
            val rank = minOf(idx, MAX_RANK_PENALTY)
            if (p == t) return EXACT - rank
            if (p.startsWith(t)) best = maxOf(best, PREFIX - rank)
        }
        if (best == 0) {
            for (w in d.words) {
                if (w == t) { best = WORD_EXACT; break }
                if (w.startsWith(t)) best = maxOf(best, WORD_PREFIX)
            }
        }
        if (best == 0 && t.length >= 2 && d.name.contains(t)) best = NAME_CONTAINS
        return maxOf(best, scoreEnglish(d, t))
    }

    private fun scoreEnglish(d: Doc, t: String): Int = when {
        d.english.firstOrNull() == t -> ENGLISH_NAME
        t in d.english -> ENGLISH_EXACT
        d.english.any { it.startsWith(t) } -> ENGLISH_PREFIX
        d.englishWords.any { it.startsWith(t) } -> ENGLISH_WORD_PREFIX
        else -> 0
    }

    companion object {
        private const val EXACT = 200
        private const val PREFIX = 160
        private const val WORD_EXACT = 120
        private const val WORD_PREFIX = 100
        private const val NAME_CONTAINS = 60
        // Each one below its French counterpart. The keywords are alphabetical: no rank among them.
        private const val ENGLISH_NAME = 164
        private const val ENGLISH_EXACT = 150
        private const val ENGLISH_PREFIX = 90
        private const val ENGLISH_WORD_PREFIX = 70
        /** Earlier keywords rank higher, by up to this many points. */
        private const val MAX_RANK_PENALTY = 15
        /** Bonus of the most popular emoji; must stay below EXACT - MAX_RANK_PENALTY - PREFIX. */
        private const val POPULARITY_MAX = 20


        /** Splits folded text into words on anything that is not a letter or digit (keeps '+', as in "+1"). */
        fun tokenize(folded: String): List<String> {
            val out = ArrayList<String>(4)
            val sb = StringBuilder()
            for (c in folded) {
                if (c.isLetterOrDigit() || c == '+') sb.append(c)
                else if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) }
            }
            if (sb.isNotEmpty()) out += sb.toString()
            return out
        }
    }
}
