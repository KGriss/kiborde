package dev.kiborde.engine.dict

/**
 * Immutable character trie over lower-case word forms, stored in primitive arrays (no per-node
 * object).
 *
 * Layout: nodes are numbered in pre-order with children sorted by char, and word ids are
 * numbered in the same order (= lexicographic order of the lower-case forms). Hence:
 *  - the subtree of node `i` is the node range `[i, nodeEnd[i])`; its first child is `i + 1`
 *    and the next sibling of a child `c` is `nodeEnd[c]`;
 *  - the words whose lower-case form is exactly the path of `i` are `[wordLo[i], wordLo[i + 1])`
 *    (several ids share one node when they differ only by case, e.g. "pierre" / "Pierre");
 *  - all words below `i` (prefix completions) are the contiguous id range
 *    `[wordLo[i], wordLo[nodeEnd[i]])`. N-gram rows are sorted by word id, so "successors of a
 *    context starting with a prefix" is a binary search away.
 *
 * Node 0 is the root (empty prefix). [nodeMaxProb] holds, per node, the highest quantised
 * unigram code in the subtree (codes are monotonic in probability), for best-first completion.
 */
class CharTrie internal constructor(
    internal val nodeChar: CharArray,
    internal val nodeEnd: IntArray,
    /** Size nodeCount + 1; the last entry is the word count. */
    internal val wordLo: IntArray,
    internal val nodeMaxProb: ByteArray,
) {
    val nodeCount: Int get() = nodeChar.size
    val wordCount: Int get() = wordLo[nodeChar.size]

    /** Node whose path is [form] (already lower-case), or -1. */
    fun find(form: CharSequence): Int {
        var node = 0
        for (k in 0 until form.length) {
            node = child(node, form[k])
            if (node < 0) return -1
        }
        return node
    }

    /** Child of [node] labelled [c], or -1. */
    fun child(node: Int, c: Char): Int {
        var ch = node + 1
        val end = nodeEnd[node]
        while (ch < end) {
            val label = nodeChar[ch]
            if (label == c) return ch
            if (label > c) return -1
            ch = nodeEnd[ch]
        }
        return -1
    }

    /** First word id of [node] (its own words, then its subtree). */
    fun firstWord(node: Int): Int = wordLo[node]

    /** Number of words whose lower-case form is exactly the path of [node]. */
    fun ownWordCount(node: Int): Int = wordLo[node + 1] - wordLo[node]

    /** Exclusive end of the word ids of [node]'s subtree. */
    fun subtreeWordEnd(node: Int): Int = wordLo[nodeEnd[node]]

    fun hasChildren(node: Int): Boolean = nodeEnd[node] > node + 1

    /** Reconstructs the lower-case path of [node] (slow: debugging and tests only). */
    internal fun pathOf(node: Int): String {
        val sb = StringBuilder()
        var cur = 0
        while (cur != node) {
            var ch = cur + 1
            while (nodeEnd[ch] <= node) ch = nodeEnd[ch]
            sb.append(nodeChar[ch])
            cur = ch
        }
        return sb.toString()
    }

    companion object {
        /**
         * Builds a trie from lower-case [forms] sorted in ascending char order (duplicates
         * allowed and consecutive). Word `k` gets id `k`. [probCodes] gives the quantised unigram
         * code of each word (used for [nodeMaxProb]).
         */
        fun build(forms: List<String>, probCodes: ByteArray): CharTrie {
            require(probCodes.size >= forms.size)
            var cap = maxOf(16, forms.size * 3)
            var chars = CharArray(cap)
            var ends = IntArray(cap)
            var lo = IntArray(cap)
            var n = 1 // root
            lo[0] = 0
            val stack = IntArray(MAX_DEPTH + 1) // stack[d] = node at depth d of the current path
            var depth = 0
            var prev = ""
            for ((id, form) in forms.withIndex()) {
                require(form.length <= MAX_DEPTH) { "word too long: $form" }
                require(id == 0 || prev <= form) { "forms must be sorted: '$prev' > '$form'" }
                var lcp = 0
                val max = minOf(prev.length, form.length, depth)
                while (lcp < max && prev[lcp] == form[lcp]) lcp++
                while (depth > lcp) { ends[stack[depth]] = n; depth-- }
                while (depth < form.length) {
                    if (n == cap) {
                        cap = cap * 3 / 2
                        chars = chars.copyOf(cap); ends = ends.copyOf(cap); lo = lo.copyOf(cap)
                    }
                    chars[n] = form[depth]
                    lo[n] = id
                    depth++
                    stack[depth] = n
                    n++
                }
                prev = form
            }
            while (depth > 0) { ends[stack[depth]] = n; depth-- }
            ends[0] = n
            val wordLo = lo.copyOf(n + 1)
            wordLo[n] = forms.size
            val trie = CharTrie(chars.copyOf(n), ends.copyOf(n), wordLo, ByteArray(n))
            trie.computeMaxProb(probCodes)
            return trie
        }

        /** Longest supported word (in chars). */
        const val MAX_DEPTH = 48
    }

    private fun computeMaxProb(probCodes: ByteArray) {
        for (i in nodeCount - 1 downTo 0) {
            var m = -1
            for (w in wordLo[i] until wordLo[i + 1]) m = maxOf(m, probCodes[w].toInt() and 0xFF)
            var ch = i + 1
            while (ch < nodeEnd[i]) {
                m = maxOf(m, nodeMaxProb[ch].toInt() and 0xFF)
                ch = nodeEnd[ch]
            }
            nodeMaxProb[i] = maxOf(m, 0).toByte()
        }
    }
}
