package dev.kiborde.engine.correction

/**
 * Scored candidates of one request, in parallel primitive arrays (reused between requests).
 *
 * A candidate is a word of a source (a dictionary, or the user lexicon), optionally preceded
 * by an elision ("j'" + "ai"), or a two-word split ("je" + "suis") for a missing space.
 */
internal class CandidateList {
    var size = 0
        private set
    var source = ByteArray(INITIAL); private set
    var word = IntArray(INITIAL); private set
    /** Elision index (see `Dictionary.ELISIONS`), -1 for none. */
    var elision = ByteArray(INITIAL); private set
    /** Second word id for a missing-space split, -1 otherwise. */
    var second = IntArray(INITIAL); private set
    var kind = ByteArray(INITIAL); private set
    /** Error-model cost (nats). */
    var cost = FloatArray(INITIAL); private set
    /** ln P(candidate | context), including the user history and the language prior. */
    var lm = FloatArray(INITIAL); private set
    var score = FloatArray(INITIAL); private set

    fun clear() { size = 0 }

    fun add(source: Int, word: Int, elision: Int, second: Int, kind: Int, cost: Float, lm: Float, score: Float) {
        if (size == this.word.size) grow()
        val i = size++
        this.source[i] = source.toByte()
        this.word[i] = word
        this.elision[i] = elision.toByte()
        this.second[i] = second
        this.kind[i] = kind.toByte()
        this.cost[i] = cost
        this.lm[i] = lm
        this.score[i] = score
    }

    /** Indices of the [k] best candidates by score (descending), written into [out]; returns the count. */
    inline fun topIndices(k: Int, out: IntArray, filter: (Int) -> Boolean): Int {
        var n = 0
        for (i in 0 until size) {
            if (!filter(i)) continue
            val s = score[i]
            if (n == k && s <= score[out[n - 1]]) continue
            var p = if (n < k) n++ else n - 1
            while (p > 0 && score[out[p - 1]] < s) { out[p] = out[p - 1]; p-- }
            out[p] = i
        }
        return n
    }

    private fun grow() {
        val cap = word.size * 2
        source = source.copyOf(cap); word = word.copyOf(cap); elision = elision.copyOf(cap)
        second = second.copyOf(cap); kind = kind.copyOf(cap); cost = cost.copyOf(cap)
        lm = lm.copyOf(cap); score = score.copyOf(cap)
    }

    companion object {
        private const val INITIAL = 512

        /** Full word matching the typed word (correction or the literal itself). */
        const val KIND_WORD = 0

        /** Completion of the typed prefix. */
        const val KIND_COMPLETION = 1

        /** Next-word prediction. */
        const val KIND_PREDICTION = 2

        /** Source id of the user lexicon (dictionaries use their index). */
        const val SOURCE_USER = 100
    }
}
