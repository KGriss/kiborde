package dev.kiborde.engine.gesture

import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionResult
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.dict.WordFlags
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.user.UserLexicon
import java.util.IdentityHashMap
import java.util.concurrent.FutureTask
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Gesture (glide) typing decoder, SHARK2-style:
 *
 * 1. the trace is resampled to N equidistant points;
 * 2. candidates come from per-keyboard indices bucketed by (first key, last key): only the words
 *    whose first / last keys are near the trace's end points are looked at, then cheap filters
 *    reject those whose ideal path length is incompatible with the trace length or whose keys
 *    the trace does not pass near (in order);
 * 3. each remaining word's ideal path (polyline through its key centres, resampled to N points)
 *    is compared to the trace: location distance (DTW), letter alignment (each key against its
 *    best trace point, in order) and shape distance (both paths normalised for position and
 *    scale), combined into a log-likelihood;
 * 4. the best candidates are rescored with the n-gram language model given the previous tokens
 *    (user history and blacklist included), and returned best first, cased per [CapsMode].
 *
 * Not thread-safe (reuses its buffers); indices are built lazily on the first gesture after a
 * geometry or dictionary change.
 */
internal class GestureDecoder(params: GestureParams = GestureParams()) {

    var params: GestureParams = params
        private set

    // ---- Caches (owner thread; a warm-up thread may complete the futures, see [prepareAsync]) ----
    private var keyboard: GestureKeyboard? = null
    private val vocabularies = IdentityHashMap<Dictionary, FutureTask<GestureVocabulary>>()
    /** Indices of the dictionaries for the layout [indexSignature]. */
    private val indices = IdentityHashMap<Dictionary, FutureTask<GestureIndex>>()
    private var indexSignature: String? = null
    private var userIndex: GestureIndex? = null
    private var userIndexOf: UserLexicon? = null
    private var userIndexSignature: String? = null

    // ---- Scratch buffers ----
    private var n = params.samplePoints
    private var rawX = FloatArray(256)
    private var rawY = FloatArray(256)
    private var tx = FloatArray(n); private var ty = FloatArray(n)
    private var sx = FloatArray(n); private var sy = FloatArray(n)
    private var px = FloatArray(n); private var py = FloatArray(n)
    private var qx = FloatArray(n); private var qy = FloatArray(n)
    private var row0 = FloatArray(n); private var row1 = FloatArray(n)
    private val kx = FloatArray(GestureKeyboard.MAX_KEYS)
    private val ky = FloatArray(GestureKeyboard.MAX_KEYS)
    /** Keys near the trace's first / last point: the candidates' possible first / last keys. */
    private var startKeys = IntArray(16)
    private var endKeys = IntArray(16)
    private var startCount = 0
    private var endCount = 0

    // ---- Survivors of the gesture stage ----
    private var cap = 1024
    private var candSource = IntArray(cap) // slot index, or -1 for the user lexicon
    private var candEntry = IntArray(cap) // vocabulary entry
    private var candGesture = FloatArray(cap)
    private var candTotal = FloatArray(cap)
    private var candWord = IntArray(cap) // chosen word id
    private var count = 0

    /** Statistics of the last [decode] (benchmarks and tests). */
    var lastExamined = 0; private set
    var lastScored = 0; private set

    fun updateParams(p: GestureParams) {
        val rebuild = p.dictionaryWords != params.dictionaryWords || p.successorsPerElision != params.successorsPerElision
        val rekey = p.yScale != params.yScale
        params = p
        if (rebuild) { vocabularies.clear(); indices.clear(); indexSignature = null; userIndexOf = null }
        if (rekey) keyboard = null
        if (p.samplePoints != n) {
            n = p.samplePoints
            tx = FloatArray(n); ty = FloatArray(n); sx = FloatArray(n); sy = FloatArray(n)
            px = FloatArray(n); py = FloatArray(n); qx = FloatArray(n); qy = FloatArray(n)
            row0 = FloatArray(n); row1 = FloatArray(n)
        }
    }

    /**
     * Starts building, on a low-priority background thread, the gesture vocabularies of
     * [dictionaries] and their indices for [geometry]'s layout, so that the first gesture does not
     * pay for it (a decode that needs them earlier waits for, or takes over, the build).
     * Dictionaries are immutable, hence safe to read from that thread.
     */
    fun prepareAsync(dictionaries: List<Dictionary>, geometry: KeyboardGeometry) {
        if (geometry.keys.isEmpty()) return
        val kb = keyboardFor(geometry)
        val tasks = ArrayList<FutureTask<*>>()
        for (d in dictionaries) {
            if (d !in vocabularies) tasks += vocabularyTask(d)
            if (d !in indices) tasks += indexTask(kb, d)
        }
        if (tasks.isEmpty()) return
        Thread({ for (t in tasks) t.run() }, "kiborde-gesture-warmup").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    /** Builds the indices for [geometry] now (otherwise done on the first gesture). */
    fun prepare(geometry: KeyboardGeometry, slots: List<LanguageSlot>, user: UserLexicon) {
        val kb = keyboardFor(geometry)
        for (slot in slots) indexFor(kb, slot.dict)
        userIndexFor(kb, user)
    }

    fun decode(request: GestureRequest, geometry: KeyboardGeometry, slots: List<LanguageSlot>, user: UserLexicon): SuggestionResult {
        count = 0
        lastExamined = 0
        lastScored = 0
        if (geometry.keys.isEmpty()) return SuggestionResult.EMPTY
        val kb = keyboardFor(geometry)
        val traceLength = prepareTrace(request, kb)
        if (traceLength < 0f) return SuggestionResult.EMPTY
        collectKeys(kb, tx[0], ty[0], params.startRadius, true)
        collectKeys(kb, tx[n - 1], ty[n - 1], params.endRadius, false)

        var bestGesture = Float.NEGATIVE_INFINITY
        for ((s, slot) in slots.withIndex()) {
            bestGesture = scan(kb, indexFor(kb, slot.dict), s, traceLength, bestGesture)
        }
        userIndexFor(kb, user)?.let { bestGesture = scan(kb, it, -1, traceLength, bestGesture) }
        if (count == 0) return SuggestionResult.EMPTY

        // Language model on the gesture survivors.
        for (slot in slots) slot.setContext(request.previousTokens)
        val p = params
        val floor = bestGesture - p.gestureMargin
        for (i in 0 until count) {
            if (candGesture[i] < floor) { candTotal[i] = Float.NEGATIVE_INFINITY; continue }
            val src = candSource[i]
            val lm: Float
            if (src < 0) {
                val id = userIndex!!.vocabulary.ref[candEntry[i]]
                candWord[i] = id
                lm = user.logProb(id)
            } else {
                val slot = slots[src]
                val vocab = vocabularyFor(slot.dict)
                val node = vocab.ref[candEntry[i]]
                val e = vocab.elision[candEntry[i]].toInt()
                var best = Float.NEGATIVE_INFINITY
                var bestId = -1
                val trie = slot.trie
                for (id in trie.wordLo[node] until trie.wordLo[node + 1]) {
                    if (slot.isBlacklisted(id) || slot.vocab.hasFlag(id, WordFlags.ELISION)) continue
                    var l = slot.logProb(id, e, p.historyWeight)
                    if (slot.vocab.hasFlag(id, WordFlags.VULGAR)) l -= p.vulgarPenalty
                    if (l > best) { best = l; bestId = id }
                }
                if (bestId < 0 || (e >= 0 && slot.isBlacklisted(slot.dict.elisionIds[e]))) {
                    candTotal[i] = Float.NEGATIVE_INFINITY; continue
                }
                candWord[i] = bestId
                lm = best + slot.logPrior
            }
            candTotal[i] = candGesture[i] + p.lmWeight * lm
        }
        return buildResult(request, slots, user)
    }

    // ---- Stages ----------------------------------------------------------------------------------

    /** Fills [tx]/[ty] (resampled trace) and [sx]/[sy] (its normalised shape). Returns its length, or -1. */
    private fun prepareTrace(request: GestureRequest, kb: GestureKeyboard): Float {
        val pts = request.points
        if (rawX.size < pts.size) { rawX = FloatArray(pts.size); rawY = FloatArray(pts.size) }
        var m = 0
        val u = kb.unit
        val ys = kb.yScale
        for (pt in pts) {
            if (!pt.isValid) continue
            val x = pt.x / u
            val y = pt.y / u * ys
            if (m > 0 && x == rawX[m - 1] && y == rawY[m - 1]) continue
            rawX[m] = x; rawY[m] = y; m++
        }
        if (m == 0) return -1f
        val length = PathMath.resample(rawX, rawY, m, n, tx, ty)
        PathMath.normaliseShape(tx, ty, n, sx, sy)
        return length
    }

    private fun collectKeys(kb: GestureKeyboard, x: Float, y: Float, radius: Float, start: Boolean) {
        var out = if (start) startKeys else endKeys
        if (out.size < kb.keyCount) {
            out = IntArray(kb.keyCount)
            if (start) startKeys = out else endKeys = out
        }
        val r2 = radius * radius
        var c = 0
        for (k in 0 until kb.keyCount) {
            if (PathMath.sq(kb.cx[k] - x, kb.cy[k] - y) <= r2) out[c++] = k
        }
        if (c == 0) out[c++] = kb.nearestKey(x, y)
        if (start) startCount = c else endCount = c
    }

    /** Scores the entries of [index] compatible with the trace; returns the updated best gesture score. */
    private fun scan(kb: GestureKeyboard, index: GestureIndex, source: Int, traceLength: Float, bestIn: Float): Float {
        val p = params
        val pass2 = p.passRadius * p.passRadius
        val band = max(1, (p.dtwBand * n).roundToInt())
        var best = bestIn
        val seq = index.seq
        for (a in 0 until startCount) {
            for (b in 0 until endCount) {
                val bucket = index.bucket(startKeys[a], endKeys[b])
                for (k in index.bucketStart[bucket] until index.bucketStart[bucket + 1]) {
                    lastExamined++
                    val off = index.seqStart[k]
                    val len = index.seqLen[k].toInt()
                    val ideal = kb.pathLength(seq, off, len)
                    if (traceLength < p.minLengthRatio * ideal - p.lengthSlack || traceLength > p.maxLengthRatio * ideal + p.lengthSlack) continue
                    if (!PathMath.passesThrough(seq, off, len, kb.cx, kb.cy, tx, ty, n, pass2)) continue
                    val bound = best - p.gestureMargin
                    val g = gestureScore(kb, seq, off, len, band, bound)
                    lastScored++
                    if (g < bound) continue
                    add(source, index.entry[k], g)
                    if (g > best) best = g
                }
            }
        }
        return best
    }

    /** Gesture log-likelihood of the ideal path `seq[off, off + len)`; may return any value < [bound] early. */
    private fun gestureScore(kb: GestureKeyboard, seq: ByteArray, off: Int, len: Int, band: Int, bound: Float): Float {
        val p = params
        // Letter alignment first (cheap, often decisive).
        val budget = if (bound == Float.NEGATIVE_INFINITY) Float.MAX_VALUE else -bound
        val letters = PathMath.letterAlignment(seq, off, len, kb.cx, kb.cy, tx, ty, n, row0, row1,
            if (budget == Float.MAX_VALUE) Float.MAX_VALUE else budget / p.letterWeight)
        if (letters == Float.POSITIVE_INFINITY) return Float.NEGATIVE_INFINITY
        var cost = p.letterWeight * letters
        if (cost > budget) return Float.NEGATIVE_INFINITY
        for (i in 0 until len) {
            val key = seq[off + i].toInt()
            kx[i] = kb.cx[key]; ky[i] = kb.cy[key]
        }
        PathMath.resample(kx, ky, len, n, px, py)
        PathMath.normaliseShape(px, py, n, qx, qy)
        cost += p.shapeWeight * PathMath.proportionalDistance(sx, sy, qx, qy, n)
        if (cost > budget) return Float.NEGATIVE_INFINITY
        val remaining = if (budget == Float.MAX_VALUE) Float.MAX_VALUE else (budget - cost) / p.locationWeight
        val loc = PathMath.dtw(tx, ty, px, py, n, band, row0, row1, remaining)
        if (loc == Float.POSITIVE_INFINITY) return Float.NEGATIVE_INFINITY
        cost += p.locationWeight * loc
        return -cost
    }

    private fun add(source: Int, entry: Int, g: Float) {
        if (count == cap) {
            cap *= 2
            candSource = candSource.copyOf(cap); candEntry = candEntry.copyOf(cap)
            candGesture = candGesture.copyOf(cap); candTotal = candTotal.copyOf(cap); candWord = candWord.copyOf(cap)
        }
        candSource[count] = source
        candEntry[count] = entry
        candGesture[count] = g
        count++
    }

    private fun buildResult(request: GestureRequest, slots: List<LanguageSlot>, user: UserLexicon): SuggestionResult {
        val max = request.maxSuggestions.coerceAtLeast(1)
        val out = ArrayList<Suggestion>(max)
        val seen = HashSet<String>()
        // Selection of the best candidates by total score (count is small: repeated max scans).
        val taken = BooleanArray(count)
        while (out.size < max) {
            var bi = -1
            var bs = Float.NEGATIVE_INFINITY
            for (i in 0 until count) if (!taken[i] && candTotal[i] > bs) { bs = candTotal[i]; bi = i }
            if (bi < 0) break
            taken[bi] = true
            val text = textOf(bi, slots, user)
            if (!seen.add(CharFolding.lower(text))) continue
            val fromHistory = candSource[bi] < 0 || slots[candSource[bi]].inHistory(candWord[bi])
            out += Suggestion(applyCaps(text, request.capsMode), SuggestionKind.CORRECTION, bs, fromHistory)
        }
        return if (out.isEmpty()) SuggestionResult.EMPTY else SuggestionResult(out, null, true)
    }

    private fun textOf(i: Int, slots: List<LanguageSlot>, user: UserLexicon): String {
        val src = candSource[i]
        if (src < 0) return user.text(candWord[i])
        val slot = slots[src]
        val e = vocabularyFor(slot.dict).elision[candEntry[i]].toInt()
        val word = slot.vocab.text(candWord[i])
        return if (e < 0) word else slot.vocab.text(slot.dict.elisionIds[e]) + word
    }

    private fun applyCaps(text: String, caps: CapsMode): String = when (caps) {
        CapsMode.NONE -> text
        CapsMode.FIRST_LETTER -> CharFolding.capitalizeFirst(text)
        CapsMode.ALL -> text.uppercase()
    }

    // ---- Caches ----------------------------------------------------------------------------------

    private fun keyboardFor(geometry: KeyboardGeometry): GestureKeyboard {
        val current = keyboard
        if (current != null && (current.geometry === geometry || current.geometry == geometry)) return current
        val kb = GestureKeyboard(geometry, params.yScale)
        keyboard = kb
        if (kb.signature != indexSignature) {
            indices.clear()
            indexSignature = kb.signature
        }
        return kb
    }

    private fun vocabularyTask(dict: Dictionary): FutureTask<GestureVocabulary> {
        val p = params
        return vocabularies.getOrPut(dict) { FutureTask { GestureVocabulary.of(dict, p.dictionaryWords, p.successorsPerElision) } }
    }

    private fun indexTask(kb: GestureKeyboard, dict: Dictionary): FutureTask<GestureIndex> {
        val vocab = vocabularyTask(dict)
        return indices.getOrPut(dict) { FutureTask { GestureIndex.build(kb, vocab.await()) } }
    }

    private fun vocabularyFor(dict: Dictionary): GestureVocabulary = vocabularyTask(dict).await()

    private fun indexFor(kb: GestureKeyboard, dict: Dictionary): GestureIndex = indexTask(kb, dict).await()

    private fun userIndexFor(kb: GestureKeyboard, user: UserLexicon): GestureIndex? {
        if (user.size == 0) return null
        if (userIndexOf !== user || userIndexSignature != kb.signature) {
            userIndex = GestureIndex.build(kb, GestureVocabulary.of(user))
            userIndexOf = user
            userIndexSignature = kb.signature
        }
        return userIndex
    }

    /** Runs the task here if nobody started it yet, otherwise waits for it. */
    private fun <T> FutureTask<T>.await(): T {
        run()
        return get()
    }
}
