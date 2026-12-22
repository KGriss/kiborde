package dev.kiborde.engine.correction

import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.TypedWord
import dev.kiborde.engine.dict.WordFlags
import dev.kiborde.engine.lm.LmContext
import dev.kiborde.engine.spatial.SpatialModel
import dev.kiborde.engine.user.UserLexicon

/**
 * Generates and scores the candidates for a composing word (noisy channel):
 *
 *     score = lmWeight · ln P(candidate | context) + ln prior(language) − cost(typed | candidate)
 *
 * Candidates are full-word corrections (trie search), elided forms ("jai" → "j'ai"), prefix
 * completions, user-lexicon words and missing-space splits. Also analyses the literal typed
 * word (is it known, and how probable is it). Not thread-safe; reused between requests.
 */
internal class Corrector(private val params: CorrectionParams) {

    private val input = TypedInput(params.errors)
    private val searcher = TrieSearcher(params.errors)
    private val hits = SearchHits()
    private val scratchCtx = LmContext()
    private val rootOrder = IntArray(SearchHits.MAX_ROOTS)
    private val bestFirst = BestFirstWords()

    val candidates = CandidateList()

    /** Lower-case typed text of the last [run]. */
    val typedLower: String get() = input.text
    val typedLength: Int get() = input.length

    /** The literal typed word is a known word with a compatible case. */
    var literalKnown = false
        private set

    /** The literal is known up to case ("paris" while only "Paris" exists). */
    var literalKnownAnyCase = false
        private set

    /** The literal is a user-dictionary / learned word. */
    var literalIsUserWord = false
        private set

    /**
     * The literal is only known in languages that are not currently dominant (prior well below
     * the most likely language's): typed in French, "pour" stays French even if English has it.
     */
    var literalOnlySecondary = false
        private set

    /** Known in the main language, whatever language the last words were in. */
    var literalInMainLanguage = false
        private set

    /**
     * ln P of the typed word in the language that knows it best, whatever the context: the sentence
     * around it may be in another language.
     */
    var literalForeignLogProb = Float.NEGATIVE_INFINITY
        private set

    /** Best score of the literal as a known word (−∞ if unknown). */
    var literalScore = Float.NEGATIVE_INFINITY
        private set

    /**
     * Fills [candidates] for [typed]. Returns false when the word cannot be corrected (too long).
     */
    fun run(
        slots: List<LanguageSlot>,
        user: UserLexicon,
        typed: TypedWord,
        caps: CapsMode,
        spatial: SpatialModel,
        blockOffensive: Boolean,
        splitMissingSpace: Boolean,
    ): Boolean {
        candidates.clear()
        if (!input.set(typed, spatial)) return false
        val n = input.length
        val maxCost = minOf(params.maxCostCap, params.maxCostBase + params.maxCostPerChar * n)
        for (slot in slots) {
            hits.clear()
            searcher.search(slot.trie, input, hits, maxCost, params.maxCompletionPrefixCost, if (slot.supportsElisions) slot.dict.elisionIds else null)
            scoreWordHits(slot)
            expandCompletions(slot, blockOffensive)
        }
        if (user.size > 0) {
            hits.clear()
            searcher.search(user.trie, input, hits, maxCost, params.maxCompletionPrefixCost, null)
            scoreUserHits(user)
        }
        analyseLiteral(slots, user, typed.text, caps)
        if (splitMissingSpace && !literalKnown && !literalKnownAnyCase && n >= 4) addSplits(slots[0])
        return true
    }

    private fun scoreWordHits(slot: LanguageSlot) {
        val trie = slot.trie
        val vocab = slot.vocab
        val hw = params.historyWeight
        for (h in 0 until hits.wordCount) {
            val node = hits.wordNode[h]
            val e = hits.wordElision[h].toInt()
            val cost = hits.wordCost[h]
            var bestLm = Float.NEGATIVE_INFINITY
            var bestId = -1
            for (id in trie.wordLo[node] until trie.wordLo[node + 1]) {
                if (slot.isBlacklisted(id)) continue
                var lm = slot.logProb(id, e, hw)
                if (vocab.hasFlag(id, WordFlags.VULGAR)) lm -= params.vulgarPenalty
                if (lm > bestLm) { bestLm = lm; bestId = id }
            }
            if (bestId < 0) continue
            val lm = bestLm + slot.logPrior
            candidates.add(slot.source, bestId, e, -1, CandidateList.KIND_WORD, cost, lm, params.lmWeight * lm - cost)
        }
    }

    private fun scoreUserHits(user: UserLexicon) {
        val trie = user.trie
        for (h in 0 until hits.wordCount) {
            val id = trie.firstWord(hits.wordNode[h])
            val cost = hits.wordCost[h]
            val lm = user.logProb(id)
            candidates.add(CandidateList.SOURCE_USER, id, -1, -1, CandidateList.KIND_WORD, cost, lm, params.lmWeight * lm - cost)
        }
        // Prefix completions of user words (best-first is pointless: lexicons are small).
        for (r in 0 until hits.rootCount) {
            val node = hits.rootNode[r]
            val cost = hits.rootCost[r] + params.completionPenalty
            for (id in trie.firstWord(node) until trie.subtreeWordEnd(node).coerceAtMost(trie.firstWord(node) + 8)) {
                val lm = user.logProb(id)
                candidates.add(CandidateList.SOURCE_USER, id, -1, -1, CandidateList.KIND_COMPLETION, cost, lm, params.lmWeight * lm - cost)
            }
        }
    }

    private fun expandCompletions(slot: LanguageSlot, blockOffensive: Boolean) {
        val roots = hits.rootCount
        if (roots == 0) return
        for (i in 0 until roots) rootOrder[i] = i
        // Insertion sort by cost (at most MAX_ROOTS entries).
        for (i in 1 until roots) {
            val r = rootOrder[i]
            var j = i - 1
            while (j >= 0 && hits.rootCost[rootOrder[j]] > hits.rootCost[r]) { rootOrder[j + 1] = rootOrder[j]; j-- }
            rootOrder[j + 1] = r
        }
        val trie = slot.trie
        val vocab = slot.vocab
        val hw = params.historyWeight
        for (k in 0 until minOf(roots, params.completionRoots)) {
            val r = rootOrder[k]
            val node = hits.rootNode[r]
            val e = hits.rootElision[r].toInt()
            val penalty = hits.rootCost[r] + params.completionPenalty
            val from = trie.firstWord(node)
            val to = trie.subtreeWordEnd(node)
            val elisionPart = if (e < 0) 0f else slot.dict.elisionIds[e].let { eid -> slot.mixed(eid, slot.lm.logProb(slot.ctx, eid)) }
            val ctx = if (e < 0) slot.ctx else slot.elisionContext(e)
            // Context successors with this prefix: the most relevant completions.
            slot.lm.forEachStoredSuccessor(ctx, from, to, MAX_SUCCESSORS_PER_ROW) { w, lp ->
                if (!slot.isBlacklisted(w) && !(blockOffensive && vocab.hasFlag(w, WordFlags.VULGAR))) {
                    var lm = if (e < 0) slot.mixed(w, lp) else elisionPart + lp
                    if (slot.inHistory(w)) lm = slot.logProb(w, e, hw)
                    lm += slot.logPrior
                    candidates.add(slot.source, w, e, -1, CandidateList.KIND_COMPLETION, penalty, lm, params.lmWeight * lm - penalty)
                }
            }
            // Most frequent words with this prefix (context-free), best-first on the trie.
            bestFirst.forEach(slot, node, params.completionsPerRoot, blockOffensive) { w ->
                val lm = slot.logProb(w, e, hw) + slot.logPrior
                candidates.add(slot.source, w, e, -1, CandidateList.KIND_COMPLETION, penalty, lm, params.lmWeight * lm - penalty)
            }
        }
    }

    private fun analyseLiteral(slots: List<LanguageSlot>, user: UserLexicon, typed: String, caps: CapsMode) {
        literalKnown = false
        literalKnownAnyCase = false
        literalIsUserWord = false
        literalOnlySecondary = false
        literalInMainLanguage = false
        literalForeignLogProb = Float.NEGATIVE_INFINITY
        literalScore = Float.NEGATIVE_INFINITY
        val lower = input.text
        var knownInDominant = false
        var maxPrior = Float.NEGATIVE_INFINITY
        for (slot in slots) maxPrior = maxOf(maxPrior, slot.logPrior)
        for (slot in slots) {
            val node = slot.trie.find(lower)
            if (node < 0 || slot.trie.ownWordCount(node) == 0) continue
            for (id in slot.trie.wordLo[node] until slot.trie.wordLo[node + 1]) {
                if (slot.isBlacklisted(id)) continue
                literalKnownAnyCase = true
                if (!caseCompatible(slot, id, typed, caps)) continue
                literalKnown = true
                if (slot.logPrior >= maxPrior - DOMINANT_PRIOR_GAP) knownInDominant = true
                if (slot === slots[0]) literalInMainLanguage = true
                literalForeignLogProb = maxOf(literalForeignLogProb, slot.lm.unigramLogProb(id))
                val s = params.lmWeight * (slot.logProb(id, -1, params.historyWeight) + slot.logPrior)
                if (s > literalScore) literalScore = s
            }
        }
        literalOnlySecondary = literalKnown && !knownInDominant
        val uid = user.find(lower)
        if (uid >= 0) {
            literalKnown = true
            literalIsUserWord = !user.isBuiltIn(uid)
            literalOnlySecondary = false
            literalScore = maxOf(literalScore, params.lmWeight * user.logProb(uid))
        }
    }

    /**
     * A lower-case dictionary form is compatible with any typed case; a capitalised one
     * ("Paris") needs a typed capital; other forms ("SNCF", "iPhone") need the exact case
     * (or caps lock for an all-caps form).
     */
    private fun caseCompatible(slot: LanguageSlot, id: Int, typed: String, caps: CapsMode): Boolean {
        val f = slot.vocab.flags(id)
        if (f and (WordFlags.CAP_FIRST or WordFlags.CASE_EXCEPTION) == 0) return true
        val firstUpper = typed.isNotEmpty() && typed[0].isUpperCase() || caps != CapsMode.NONE
        if (f and WordFlags.CAP_FIRST != 0) return firstUpper
        val form = slot.vocab.text(id)
        return form == typed || (caps == CapsMode.ALL && form == form.uppercase())
    }

    /** Missing space: "jesuis" -> "je suis" when both halves are known words. */
    private fun addSplits(slot: LanguageSlot) {
        val lower = input.text
        val n = lower.length
        val cost = params.missingSpaceCost
        for (k in 2..n - 2) {
            val left = bestForm(slot, lower, 0, k) ?: continue
            val right = bestForm(slot, lower, k, n) ?: continue
            slot.lm.setContext(scratchCtx, slot.lastToken, left)
            val lm = slot.lm.logProb(slot.ctx, left) + slot.lm.logProb(scratchCtx, right) + slot.logPrior
            candidates.add(slot.source, left, -1, right, CandidateList.KIND_WORD, cost, lm, params.lmWeight * lm - cost)
        }
    }

    /** Most frequent word whose lower-case form is `s[from, to)`, or null. */
    private fun bestForm(slot: LanguageSlot, s: String, from: Int, to: Int): Int? {
        val trie = slot.trie
        var node = 0
        for (i in from until to) {
            node = trie.child(node, s[i])
            if (node < 0) return null
        }
        var best = -1
        var bestCode = -1
        for (id in trie.wordLo[node] until trie.wordLo[node + 1]) {
            if (slot.isBlacklisted(id) || slot.vocab.hasFlag(id, WordFlags.ELISION)) continue
            val code = slot.lm.uniCode[id].toInt() and 0xFF
            if (code > bestCode) { bestCode = code; best = id }
        }
        return if (best >= 0) best else null
    }

    private companion object {
        const val MAX_SUCCESSORS_PER_ROW = 400
        /** A language within this ln-prior of the most likely one counts as dominant (ln 3). */
        const val DOMINANT_PRIOR_GAP = 1.1f
    }
}
