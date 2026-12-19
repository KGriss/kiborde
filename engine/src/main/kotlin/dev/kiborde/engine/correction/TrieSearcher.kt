package dev.kiborde.engine.correction

import dev.kiborde.engine.dict.CharTrie
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.text.CharFolding

/**
 * Error-tolerant trie search: depth-first traversal carrying one row of a weighted
 * Damerau-Levenshtein matrix per depth (word prefix × typed chars), with branch-and-bound
 * pruning on the row minimum.
 *
 * Produces into [SearchHits]:
 *  - word hits: nodes whose full path aligns with the whole typed word within `maxCost`;
 *  - completion roots: nodes whose path aligns with the whole typed word within `maxRootCost`
 *    (the typed word is a — possibly fuzzy — prefix of the words below).
 *
 * Elided candidates ("jai" → "j'ai") are searched by first consuming an elision prefix
 * ("j'") and then traversing the trie from its root with that row as the initial row.
 */
internal class TrieSearcher(private val params: ErrorModelParams) {

    private val rows = Array(MAX_ROWS) { FloatArray(TypedInput.MAX_LENGTH + 1) }
    private val path = CharArray(MAX_ROWS)
    private val bestPrefix = FloatArray(MAX_ROWS)

    private lateinit var trie: CharTrie
    private lateinit var input: TypedInput
    private lateinit var hits: SearchHits
    private var n = 0
    private var maxCost = 0f
    private var maxRootCost = 0f
    private var elision = -1
    private var baseDepth = 0

    /**
     * Searches [trie] for [input]. When [elisionIds] is given, also searches elided candidates
     * for the elisions whose id is >= 0 (index = position in [Dictionary.ELISIONS]).
     */
    fun search(trie: CharTrie, input: TypedInput, hits: SearchHits, maxCost: Float, maxRootCost: Float, elisionIds: IntArray?) {
        this.trie = trie
        this.input = input
        this.hits = hits
        this.n = input.length
        this.maxCost = maxCost
        this.maxRootCost = maxRootCost
        val row0 = rows[0]
        row0[0] = 0f
        for (j in 1..n) row0[j] = row0[j - 1] + input.insertCost[j - 1]

        elision = -1
        baseDepth = 0
        visit(0, 0)

        if (elisionIds == null) return
        for (k in Dictionary.ELISIONS.indices) {
            if (elisionIds[k] < 0) continue
            val e = Dictionary.ELISIONS[k]
            var min = 0f
            for (i in e.indices) {
                min = computeRow(i, e[i])
                path[i] = e[i]
                if (min > maxCost) break
            }
            if (min > maxCost) continue
            min = computeRow(e.length, '\'')
            path[e.length] = '\''
            if (min > maxCost) continue
            elision = k
            baseDepth = e.length + 1
            visit(0, baseDepth)
        }
    }

    private fun visit(node: Int, d: Int) {
        val row = rows[d]
        val endCost = row[n]
        val t = trie
        if (d > baseDepth && endCost <= maxCost && t.ownWordCount(node) > 0) hits.addWord(node, elision, endCost)
        val parentBest = if (d == baseDepth) Float.MAX_VALUE else bestPrefix[d - 1]
        if (d > baseDepth && endCost <= maxRootCost && endCost < parentBest && t.hasChildren(node)) {
            hits.addRoot(node, elision, endCost)
        }
        bestPrefix[d] = minOf(parentBest, endCost)
        if (d + 1 >= MAX_ROWS) return
        val nodeEnd = t.nodeEnd
        val nodeChar = t.nodeChar
        var c = node + 1
        val end = nodeEnd[node]
        while (c < end) {
            val ch = nodeChar[c]
            if (d == baseDepth && elision >= 0 && !CharFolding.canFollowElision(ch)) {
                c = nodeEnd[c]
                continue
            }
            if (computeRow(d, ch) <= maxCost) {
                path[d] = ch
                visit(c, d + 1)
            }
            c = nodeEnd[c]
        }
    }

    /** Fills `rows[d + 1]` for the word char [ch] at depth [d]; returns the row minimum. */
    private fun computeRow(d: Int, ch: Char): Float {
        val prev = rows[d]
        val cur = rows[d + 1]
        val inp = input
        val parent = if (d > 0) path[d - 1] else '\u0000'
        val omit = when {
            ch == '\'' -> params.apostropheOmitted
            ch == '-' -> params.hyphenOmitted
            ch == parent -> params.doubleOmission
            else -> params.omission
        }
        val ligature = ch == 'œ' || ch == 'æ'
        val ligFirst = if (ch == 'œ') 'o' else 'a'
        val prev2 = if (d > 0) rows[d - 1] else prev
        var first = prev[0] + omit
        cur[0] = first
        var min = first
        for (j in 1..n) {
            var best = prev[j - 1] + inp.substitution(j - 1, ch)
            val del = prev[j] + omit
            if (del < best) best = del
            val ins = first + inp.insertCost[j - 1]
            if (ins < best) best = ins
            if (j >= 2 && d > 0 && parent != ch && inp.looseMatch(j - 1, parent) && inp.looseMatch(j - 2, ch)) {
                val tr = prev2[j - 2] + params.transposition
                if (tr < best) best = tr
            }
            if (ligature && j >= 2 && inp.chars[j - 2] == ligFirst && inp.chars[j - 1] == 'e') {
                val dg = prev[j - 2] + params.digraph
                if (dg < best) best = dg
            }
            cur[j] = best
            first = best
            if (best < min) min = best
        }
        return min
    }

    private companion object {
        /** Longest word + longest elision ("quoiqu'") + 1. */
        const val MAX_ROWS = CharTrie.MAX_DEPTH + 8
    }
}

/** Output buffers of [TrieSearcher] (reused between requests). */
internal class SearchHits {
    var wordCount = 0
        private set
    var wordNode = IntArray(256)
        private set
    var wordElision = ByteArray(256)
        private set
    var wordCost = FloatArray(256)
        private set

    var rootCount = 0
        private set
    val rootNode = IntArray(MAX_ROOTS)
    val rootElision = ByteArray(MAX_ROOTS)
    val rootCost = FloatArray(MAX_ROOTS)

    fun clear() {
        wordCount = 0
        rootCount = 0
    }

    internal fun addWord(node: Int, elision: Int, cost: Float) {
        if (wordCount == wordNode.size) {
            val cap = wordCount * 2
            wordNode = wordNode.copyOf(cap)
            wordElision = wordElision.copyOf(cap)
            wordCost = wordCost.copyOf(cap)
        }
        wordNode[wordCount] = node
        wordElision[wordCount] = elision.toByte()
        wordCost[wordCount] = cost
        wordCount++
    }

    /** Keeps the [MAX_ROOTS] cheapest roots. */
    internal fun addRoot(node: Int, elision: Int, cost: Float) {
        var slot = rootCount
        if (rootCount == MAX_ROOTS) {
            var worst = 0
            for (i in 1 until MAX_ROOTS) if (rootCost[i] > rootCost[worst]) worst = i
            if (rootCost[worst] <= cost) return
            slot = worst
        } else {
            rootCount++
        }
        rootNode[slot] = node
        rootElision[slot] = elision.toByte()
        rootCost[slot] = cost
    }

    companion object {
        const val MAX_ROOTS = 24
    }
}
