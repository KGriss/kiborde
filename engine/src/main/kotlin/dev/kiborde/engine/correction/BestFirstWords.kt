package dev.kiborde.engine.correction

import dev.kiborde.engine.dict.WordFlags

/**
 * Enumerates the words of a trie subtree by decreasing unigram probability, using a max-heap
 * keyed by the subtree maxima ([dev.kiborde.engine.dict.CharTrie.nodeMaxProb]). Reusable,
 * allocation-free.
 */
internal class BestFirstWords {
    private val heap = LongArray(CAPACITY)
    private var size = 0

    /**
     * Calls [emit] with up to [count] word ids below [root] (best first), skipping blacklisted
     * and — if [blockOffensive] — vulgar words.
     */
    inline fun forEach(slot: LanguageSlot, root: Int, count: Int, blockOffensive: Boolean, emit: (Int) -> Unit) {
        val trie = slot.trie
        val uni = slot.lm.uniCode
        reset()
        push(trie.nodeMaxProb[root].toInt() and 0xFF, root, false)
        var emitted = 0
        var pops = 0
        while (!isEmpty() && emitted < count && pops < MAX_POPS) {
            val top = pop()
            pops++
            val value = (top and 0xFFFFFFFFL).toInt()
            if ((top ushr 32) and 1L == 1L) {
                if (!slot.isBlacklisted(value) && !(blockOffensive && slot.vocab.hasFlag(value, WordFlags.VULGAR))) {
                    emit(value)
                    emitted++
                }
                continue
            }
            for (w in trie.wordLo[value] until trie.wordLo[value + 1]) push(uni[w].toInt() and 0xFF, w, true)
            var c = value + 1
            val end = trie.nodeEnd[value]
            while (c < end) {
                push(trie.nodeMaxProb[c].toInt() and 0xFF, c, false)
                c = trie.nodeEnd[c]
            }
        }
    }

    @PublishedApi
    internal fun reset() { size = 0 }

    @PublishedApi
    internal fun isEmpty() = size == 0

    /** Words win ties against nodes of the same priority (they are final). */
    @PublishedApi
    internal fun push(priority: Int, value: Int, isWord: Boolean) {
        if (size == CAPACITY) return
        val entry = (priority.toLong() shl 33) or ((if (isWord) 1L else 0L) shl 32) or value.toLong()
        var i = size++
        while (i > 0) {
            val parent = (i - 1) ushr 1
            if (heap[parent] >= entry) break
            heap[i] = heap[parent]
            i = parent
        }
        heap[i] = entry
    }

    @PublishedApi
    internal fun pop(): Long {
        val top = heap[0]
        val last = heap[--size]
        var i = 0
        while (true) {
            val l = 2 * i + 1
            if (l >= size) break
            val r = l + 1
            val child = if (r < size && heap[r] > heap[l]) r else l
            if (heap[child] <= last) break
            heap[i] = heap[child]
            i = child
        }
        if (size > 0) heap[i] = last
        return top
    }

    @PublishedApi
    internal companion object {
        const val CAPACITY = 1024
        const val MAX_POPS = 128
    }
}
