package dev.kiborde.engine.gesture

import dev.kiborde.engine.dict.CharTrie
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.dict.WordFlags
import dev.kiborde.engine.user.UserLexicon

/**
 * The words a gesture can produce for one source (a dictionary or the user lexicon), as lower-case
 * forms with a reference: a trie node for a dictionary (all case variants of a form share one
 * path; the best one is picked at decode time), a word id for the user lexicon. Elided
 * combinations ("j'" + "ai" → "j'ai") are separate entries with their elision index.
 *
 * Independent of the keyboard geometry (see [GestureIndex] for the per-geometry part).
 */
internal class GestureVocabulary private constructor(
    val size: Int,
    val ref: IntArray,
    /** Elision index (see `Dictionary.ELISIONS`), -1 for none. */
    val elision: ByteArray,
    private val formStart: IntArray,
    private val chars: CharArray,
) {
    fun form(i: Int): CharSequence = java.nio.CharBuffer.wrap(chars, formStart[i], formStart[i + 1] - formStart[i])

    private class Builder {
        val ref = ArrayList<Int>()
        val elision = ArrayList<Byte>()
        val starts = ArrayList<Int>().apply { add(0) }
        val sb = StringBuilder()

        fun add(r: Int, e: Int, form: CharSequence) {
            ref += r; elision += e.toByte(); sb.append(form); starts += sb.length
        }

        fun build() = GestureVocabulary(
            ref.size, ref.toIntArray(), elision.toByteArray(), starts.toIntArray(), sb.toString().toCharArray(),
        )
    }

    companion object {
        /**
         * The [maxWords] most frequent forms of [dict] (elided forms such as "j'" excluded), plus,
         * for each elision, its [maxPerElision] most probable stored successors among those forms
         * ("l'" + "homme"...).
         */
        fun of(dict: Dictionary, maxWords: Int, maxPerElision: Int): GestureVocabulary {
            val trie = dict.trie
            val vocab = dict.vocab
            val uni = dict.lm.uniCode
            val n = trie.nodeCount
            // Best unigram code of each node's own (non-elision) words, -1 if none.
            val nodeCode = IntArray(n) { -1 }
            val histogram = IntArray(256)
            for (node in 1 until n) {
                var best = -1
                for (id in trie.wordLo[node] until trie.wordLo[node + 1]) {
                    if (vocab.hasFlag(id, WordFlags.ELISION)) continue
                    val c = uni[id].toInt() and 0xFF
                    if (c > best) best = c
                }
                if (best >= 0) { nodeCode[node] = best; histogram[best]++ }
            }
            // Lowest code that keeps at most maxWords nodes (ties at the threshold included while they fit).
            var threshold = 256
            var kept = 0
            while (threshold > 0 && kept + histogram[threshold - 1] <= maxWords) { threshold--; kept += histogram[threshold] }
            val partial = if (threshold > 0) maxWords - kept else 0 // extra nodes taken from code threshold-1

            val b = Builder()
            val selected = ArrayList<Int>() // selected nodes, in pre-order = word-id order
            val stack = IntArray(CharTrie.MAX_DEPTH + 1)
            val path = CharArray(CharTrie.MAX_DEPTH)
            var depth = 0
            var extra = partial
            val forms = HashMap<Int, String>()
            for (node in 1 until n) {
                while (depth > 0 && trie.nodeEnd[stack[depth - 1]] <= node) depth--
                stack[depth] = node
                path[depth] = trie.nodeChar[node]
                depth++
                val c = nodeCode[node]
                if (c < 0) continue
                val take = c >= threshold || (c == threshold - 1 && extra > 0).also { if (it) extra-- }
                if (!take) continue
                val form = String(path, 0, depth)
                selected += node
                forms[node] = form
                b.add(node, -1, form)
            }
            // Elided combinations: successors of each elision stored in the bigram model.
            val lm = dict.lm
            val selLo = IntArray(selected.size) { trie.wordLo[selected[it]] }
            val selHi = IntArray(selected.size) { trie.wordLo[selected[it] + 1] }
            for ((e, eid) in dict.elisionIds.withIndex()) {
                if (eid < 0) continue
                val from = lm.biStart[eid]
                val to = lm.biStart[eid + 1]
                val succ = ArrayList<Long>(to - from)
                for (i in from until to) {
                    val w = lm.biWord[i]
                    if (w >= lm.wordCount) continue
                    // Sort key: quantised probability code (higher first), then index.
                    succ += ((255L - (lm.biProb[i].toLong() and 0xFF)) shl 32) or i.toLong()
                }
                // Codes are monotonic in probability within a codebook: sort by code.
                val ranked = succ.sorted()
                val seen = HashSet<Int>()
                val prefix = Dictionary.ELISIONS[e] + "'"
                for (key in ranked) {
                    if (seen.size >= maxPerElision) break
                    val w = lm.biWord[(key and 0xFFFFFFFFL).toInt()]
                    var k = selLo.binarySearch(w)
                    if (k < 0) k = -k - 2
                    if (k < 0 || w >= selHi[k]) continue
                    val node = selected[k]
                    if (!seen.add(node)) continue
                    val form = forms[node]!!
                    if (form.isEmpty() || !dev.kiborde.engine.text.CharFolding.canFollowElision(form[0])) continue
                    b.add(node, e, prefix + form)
                }
            }
            return b.build()
        }

        /** All words of the user lexicon (refs are user word ids). */
        fun of(user: UserLexicon): GestureVocabulary {
            val b = Builder()
            for (id in 0 until user.size) {
                val form = dev.kiborde.engine.text.CharFolding.lower(user.text(id))
                b.add(id, -1, form)
            }
            return b.build()
        }
    }
}
