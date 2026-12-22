package dev.kiborde.engine.user

import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import java.io.File

/**
 * What the user typed, learned locally: unigram, bigram and trigram counts (with exponential decay
 * and a size cap) and the words whose autocorrection the user reverted. The trigrams are the
 * user's short phrases: "tu fais quoi" -> "ce", then "quoi ce" -> "soir".
 *
 * Keys are lower-case; the most recent committed form of each word is kept for display.
 * Persisted as a small TSV file (see [save]); files written before the trigrams load as is.
 */
internal class LearnedHistory {

    private class Unigram(var form: String, var count: Float)

    private val unigrams = HashMap<String, Unigram>()
    /** Lower-case previous token -> (lower-case word -> count). */
    private val bigrams = HashMap<String, HashMap<String, Float>>()
    private var bigramEntries = 0
    /** Lower-case "previous2 previous1" ([pairKey]) -> (lower-case word -> count). */
    private val trigrams = HashMap<String, HashMap<String, Float>>()
    private var trigramEntries = 0
    /**
     * Lower-case typed word -> lower-case corrections the user undid. [ANY] means "never correct
     * this word" (legacy entries, or several different corrections undone).
     */
    private val reverted = HashMap<String, MutableSet<String>>()
    /** Same for corrections undone where nothing may be learned: never saved. */
    private val revertedThisSession = HashMap<String, MutableSet<String>>()
    private var commitsSinceDecay = 0

    /** Weight of each word of [reverted]: it fades like the rest, one slip must not disable a correction for ever. */
    private val revertWeight = HashMap<String, Float>()

    /** Total (decayed) unigram count. */
    var total = 0f
        private set

    fun count(word: String): Float = unigrams[CharFolding.lower(word)]?.count ?: 0f

    fun bigramCount(previous: String, word: String): Float =
        bigrams[CharFolding.lower(previous)]?.get(CharFolding.lower(word)) ?: 0f

    /** Words seen after [previous] (lower case) with their counts. */
    fun successors(previous: String): Map<String, Float> = bigrams[CharFolding.lower(previous)].orEmpty()

    /** Words seen after [previous2] [previous1] (lower case) with their counts. */
    fun successors(previous2: String, previous1: String): Map<String, Float> = trigrams[pairKey(previous2, previous1)].orEmpty()

    fun trigramCount(previous2: String, previous1: String, word: String): Float =
        trigrams[pairKey(previous2, previous1)]?.get(CharFolding.lower(word)) ?: 0f

    /** Display form of a learned word (lower-case key), or null. */
    fun formOf(lower: String): String? = unigrams[lower]?.form

    /** True when the user undid several corrections of [typed]: leave it alone entirely. */
    fun isReverted(typed: String): Boolean {
        val word = CharFolding.lower(typed)
        return reverted[word]?.contains(ANY) == true || revertedThisSession[word]?.contains(ANY) == true
    }

    /** True when the user already undid the autocorrection of [typed] into [correction]. */
    fun isRevertedPair(typed: String, correction: String): Boolean {
        val word = CharFolding.lower(typed)
        val target = key(correction)
        return listOfNotNull(reverted[word], revertedThisSession[word]).any { ANY in it || target in it }
    }

    /**
     * Records a committed [word] after [previous] (a token, `<s>`, or null when no context), itself
     * after [previous2] (a word or `<s>` / `<c>`; null when [previous] starts the context or is a
     * marker itself). Returns true when all the counts changed (periodic decay).
     */
    fun recordCommit(previous: String?, word: String, weight: Float = 1f, previous2: String? = null): Boolean {
        val lower = CharFolding.lower(word)
        val u = unigrams.getOrPut(lower) { Unigram(word, 0f) }
        if (showsItsForm(word, previous)) u.form = word
        u.count += weight
        total += weight
        if (previous != null) {
            val row = bigrams.getOrPut(CharFolding.lower(previous)) { HashMap(4) }
            if (row.put(lower, (row[lower] ?: 0f) + weight) == null) bigramEntries++
            if (previous2 != null) {
                val tri = trigrams.getOrPut(pairKey(previous2, previous)) { HashMap(2) }
                if (tri.put(lower, (tri[lower] ?: 0f) + weight) == null) trigramEntries++
            }
        }
        if (++commitsSinceDecay < DECAY_PERIOD) return false
        decay()
        return true
    }

    /** False for a capital that only comes from its place ("Soir de match"), or from shouting. */
    private fun showsItsForm(word: String, previous: String?): Boolean {
        val lower = CharFolding.lower(word)
        if (word == lower) return true
        if (word.length > 1 && word == word.uppercase()) return false
        val startsSentence = previous == null || previous == Tokenizer.SENTENCE_START
        return !(startsSentence && word == CharFolding.capitalizeFirst(lower))
    }

    /** The user undid the correction of [typed]; remembered after this session if [keep]. */
    fun recordRevert(typed: String, corrected: String, keep: Boolean = true) {
        val set = (if (keep) reverted else revertedThisSession).getOrPut(CharFolding.lower(typed)) { HashSet(2) }
        if (ANY !in set) {
            set += key(corrected)
            if (set.size >= REVERTS_TO_PROTECT) { set.clear(); set += ANY }
        }
        val word = CharFolding.lower(typed)
        if (set === reverted[word]) revertWeight[word] = (revertWeight[word] ?: 0f) + 1f
    }

    /** Undone corrections fade: see [MIN_REVERT]. */
    private fun fadeReverts() {
        for (typed in reverted.keys) revertWeight[typed] = (revertWeight[typed] ?: 1f) * DECAY
        reverted.keys.removeAll { revertWeight.getValue(it) < MIN_REVERT }
        revertWeight.keys.retainAll(reverted.keys)
    }

    /** Forgets [word] entirely (blacklisted by the user). */
    fun forget(word: String) {
        val lower = CharFolding.lower(word)
        unigrams.remove(lower)?.let { total -= it.count }
        bigrams.remove(lower)
        bigrams.values.forEach { it.remove(lower) }
        bigramEntries = bigrams.values.sumOf { it.size }
        trigrams.keys.removeAll { k -> k.split(PAIR).any { it == lower } }
        trigrams.values.forEach { it.remove(lower) }
        trigrams.values.removeAll { it.isEmpty() }
        trigramEntries = trigrams.values.sumOf { it.size }
        reverted -= lower
        revertedThisSession -= lower
    }

    /** Display forms of the words used at least [minCount] times. */
    fun frequentForms(minCount: Float): List<Pair<String, Float>> =
        unigrams.values.filter { it.count >= minCount }.map { it.form to it.count }

    /** Calls [action] with every bigram (lower-case previous token and word). */
    fun forEachBigram(action: (previous: String, word: String, count: Float) -> Unit) {
        for ((prev, row) in bigrams) for ((w, c) in row) action(prev, w, c)
    }

    /** Calls [action] with every trigram (lower-case previous tokens and word). */
    fun forEachTrigram(action: (previous2: String, previous1: String, word: String, count: Float) -> Unit) {
        for ((key, row) in trigrams) {
            val sep = key.indexOf(PAIR)
            val p2 = key.substring(0, sep)
            val p1 = key.substring(sep + 1)
            for ((w, c) in row) action(p2, p1, w, c)
        }
    }

    /** Calls [action] with every unigram (display form). */
    fun forEachUnigram(action: (form: String, count: Float) -> Unit) {
        for (u in unigrams.values) action(u.form, u.count)
    }

    private fun decay() {
        fadeReverts()
        commitsSinceDecay = 0
        unigrams.values.forEach { it.count *= DECAY }
        unigrams.values.removeAll { it.count < MIN_COUNT }
        for (row in bigrams.values) {
            row.replaceAll { _, c -> c * DECAY }
            row.values.removeAll { it < MIN_COUNT }
        }
        bigrams.values.removeAll { it.isEmpty() }
        total = unigrams.values.sumOf { it.count.toDouble() }.toFloat()
        if (unigrams.size > MAX_UNIGRAMS) {
            val keep = unigrams.entries.sortedByDescending { it.value.count }.take(MAX_UNIGRAMS).map { it.key }.toHashSet()
            unigrams.keys.retainAll(keep)
            total = unigrams.values.sumOf { it.count.toDouble() }.toFloat()
        }
        bigramEntries = bigrams.values.sumOf { it.size }
        if (bigramEntries > MAX_BIGRAMS) {
            val threshold = bigrams.values.flatMap { it.values }.sortedDescending()[MAX_BIGRAMS]
            for (row in bigrams.values) row.values.removeAll { it <= threshold }
            bigrams.values.removeAll { it.isEmpty() }
            bigramEntries = bigrams.values.sumOf { it.size }
        }
        for (row in trigrams.values) {
            row.replaceAll { _, c -> c * DECAY }
            row.values.removeAll { it < MIN_COUNT }
        }
        trigrams.values.removeAll { it.isEmpty() }
        trigramEntries = trigrams.values.sumOf { it.size }
        if (trigramEntries > MAX_TRIGRAMS) {
            val threshold = trigrams.values.flatMap { it.values }.sortedDescending()[MAX_TRIGRAMS]
            for (row in trigrams.values) row.values.removeAll { it <= threshold }
            trigrams.values.removeAll { it.isEmpty() }
            trigramEntries = trigrams.values.sumOf { it.size }
        }
    }

    fun clear() {
        reset()
        revertedThisSession.clear()
    }

    private fun reset() {
        unigrams.clear()
        bigrams.clear()
        trigrams.clear()
        reverted.clear()
        revertWeight.clear()
        total = 0f
        bigramEntries = 0
        trigramEntries = 0
        commitsSinceDecay = 0
    }

    /** Writes the history atomically. */
    fun save(file: File) = AtomicFiles.write(file) { w ->
        w.write("$HEADER\n")
        w.write("d\t$commitsSinceDecay\n")
        for (u in unigrams.values) w.write("u\t${u.form}\t${u.count}\n")
        for ((prev, row) in bigrams) for ((word, c) in row) w.write("b\t$prev\t$word\t$c\n")
        forEachTrigram { p2, p1, word, c -> w.write("t\t$p2\t$p1\t$word\t$c\n") }
        for ((typed, set) in reverted) for (c in set) {
            w.write(if (c == ANY) "r\t$typed\n" else "r\t$typed\t$c\n")
        }
        for (typed in reverted.keys) w.write("w\t$typed\t${revertWeight[typed] ?: 1f}\n")
    }

    /** Replaces the content with [file]'s (ignored if missing or unreadable). */
    fun load(file: File) {
        reset()
        val lines = AtomicFiles.readLines(file)
        if (lines.isNotEmpty()) {
            for (line in lines) {
                val f = line.split('\t')
                when {
                    f[0] == "u" && f.size == 3 -> f[2].toFloatOrNull()?.let { c ->
                        unigrams[CharFolding.lower(f[1])] = Unigram(f[1], c); total += c
                    }
                    f[0] == "b" && f.size == 4 -> f[3].toFloatOrNull()?.let { c ->
                        bigrams.getOrPut(CharFolding.lower(f[1])) { HashMap(4) }[CharFolding.lower(f[2])] = c
                        bigramEntries++
                    }
                    f[0] == "t" && f.size == 5 -> f[4].toFloatOrNull()?.let { c ->
                        trigrams.getOrPut(pairKey(f[1], f[2])) { HashMap(2) }[CharFolding.lower(f[3])] = c
                        trigramEntries++
                    }
                    f[0] == "d" && f.size == 2 -> commitsSinceDecay = f[1].toIntOrNull()?.coerceAtLeast(0) ?: 0
                    f[0] == "r" && f.size == 2 -> reverted.getOrPut(f[1]) { HashSet(2) } += ANY
                    f[0] == "r" && f.size == 3 -> reverted.getOrPut(f[1]) { HashSet(2) } += f[2]
                    f[0] == "w" && f.size == 3 -> f[2].toFloatOrNull()?.let { c -> revertWeight[f[1]] = c }
                }
            }
        }
    }

    companion object {
        private const val HEADER = "#kiborde-history\t1"
        private const val ANY = "*"
        /** Distinct corrections of one word undone before it is never corrected again. */
        private const val REVERTS_TO_PROTECT = 2

        private fun key(correction: String) = CharFolding.lower(correction).replace('’', '\'')

        /** Separator of the two context tokens of a trigram key (never in a token). */
        private const val PAIR = '\u0001'
        private fun pairKey(previous2: String, previous1: String) = CharFolding.lower(previous2) + PAIR + CharFolding.lower(previous1)
        private const val DECAY_PERIOD = 500
        private const val DECAY = 0.97f

        /** An undone correction is forgotten below this weight: one undo lasts about 11 500 words, two 23 000. */
        private const val MIN_REVERT = 0.5f
        private const val MIN_COUNT = 0.1f
        private const val MAX_UNIGRAMS = 15_000
        private const val MAX_BIGRAMS = 40_000
        private const val MAX_TRIGRAMS = 40_000
    }
}
