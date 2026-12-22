package dev.kiborde.engine.correction

import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.spatial.SpatialModel
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer

/**
 * The typed word prepared for the edit-distance search: lower-cased / folded chars and the
 * per-position cost tables of the error model. Reused between requests (no allocation once
 * warmed up).
 */
internal class TypedInput(private val params: ErrorModelParams) {
    var length = 0
        private set

    /** Lower-case typed chars. */
    val chars = CharArray(MAX_LENGTH)

    /** Folded (unaccented) typed chars. */
    val folded = CharArray(MAX_LENGTH)

    /** Cost of treating typed char i as an extra (inserted) char. */
    val insertCost = FloatArray(MAX_LENGTH)

    private var subCost = FloatArray(0)
    private var keys = 0
    private lateinit var spatial: SpatialModel

    /** Lower-case typed text (normalised apostrophes). */
    var text: String = ""
        private set

    /** Returns false if the word is too long to be searched. */
    fun set(word: TypedWord, spatialModel: SpatialModel): Boolean {
        val raw = Tokenizer.normalizeApostrophes(word.text)
        text = CharFolding.lower(raw)
        length = raw.length
        if (length > MAX_LENGTH) return false
        spatial = spatialModel
        keys = spatialModel.keys
        if (subCost.size < MAX_LENGTH * keys) subCost = FloatArray(MAX_LENGTH * keys)
        for (i in 0 until length) {
            val c = text[i]
            chars[i] = c
            folded[i] = CharFolding.fold(c)
            spatialModel.fillCosts(c, word.touches[i], subCost, i * keys)
        }
        // An extra char is likely a double hit (repeat) or a slip onto a key touching its
        // neighbours; an extra char far from both is less likely.
        for (i in 0 until length) {
            insertCost[i] = when {
                i > 0 && folded[i] == folded[i - 1] -> params.repeatInsertion
                (i > 0 && spatialModel.areAdjacent(folded[i], folded[i - 1])) ||
                    (i + 1 < length && spatialModel.areAdjacent(folded[i], folded[i + 1])) -> params.insertion
                else -> params.farInsertion
            }
        }
        return true
    }

    /** Cost of typing char [i] when the word has [c] (lower case) at that place. */
    fun substitution(i: Int, c: Char): Float {
        val t = chars[i]
        if (c == t) return 0f
        val f = CharFolding.fold(c)
        val tf = folded[i]
        if (f == tf) {
            return when {
                t == tf -> params.accentOmitted // typed "e", word has "é"
                c == f -> params.accentAdded // typed "é", word has "e"
                else -> params.accentWrong // typed "é", word has "è"
            }
        }
        val k = spatial.keyIndex(f)
        val cost = if (k >= 0) subCost[i * keys + k] else params.genericSubstitution
        return when {
            c == 'œ' || c == 'æ' -> cost + params.ligatureAsOneLetter // "cour" is not "cœur"
            c != f -> {
                // The accented letter has its own key on some layouts: a slip next to it is one mistake.
                val own = spatial.ownKey(c)
                val direct = if (own >= 0) subCost[i * keys + own] else Float.MAX_VALUE
                minOf(direct, cost + params.accentOmitted)
            }
            else -> cost
        }
    }

    /** True if typed char [i] matches [c] up to accents (for transpositions). */
    fun looseMatch(i: Int, c: Char): Boolean = folded[i] == CharFolding.fold(c)

    companion object {
        /** Longest typed word that is corrected (longer ones are kept as-is). */
        const val MAX_LENGTH = 40
    }
}
