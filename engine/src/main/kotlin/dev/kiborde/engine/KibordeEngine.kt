package dev.kiborde.engine

import dev.kiborde.engine.correction.AutocorrectPolicy
import dev.kiborde.engine.correction.CandidateList
import dev.kiborde.engine.correction.CorrectionParams
import dev.kiborde.engine.correction.Corrector
import dev.kiborde.engine.correction.Reviser
import dev.kiborde.engine.correction.LanguageSlot
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.emoji.EmojiData
import dev.kiborde.engine.emoji.EmojiSuggester
import dev.kiborde.engine.gesture.GestureDecoder
import dev.kiborde.engine.multilang.LanguageMixer
import dev.kiborde.engine.prediction.Predictor
import dev.kiborde.engine.shortcuts.Shortcuts
import dev.kiborde.engine.spatial.SpatialModel
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.spatial.TouchAdaptation
import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer
import dev.kiborde.engine.user.UserData
import dev.kiborde.engine.user.UserLexicon
import java.io.File
import kotlin.math.ln
import kotlin.math.min

/**
 * The Kiborde text engine: autocorrection, suggestions, completions and next-word prediction
 * for one or more languages (French first), with local learning.
 *
 * Usage from the IME (all calls on ONE background thread; the instance is not thread-safe):
 * ```
 * val fr = Dictionary.load(assets.open("dict/fr.kdict"))       // any thread
 * val emoji = EmojiData.parse(assets.open("emoji/emoji.tsv"))   // optional
 * val engine = KibordeEngine.create(listOf(fr), File(filesDir, "engine"), emoji, EngineConfig())
 * engine.setKeyboardGeometry(geometry)
 * val result = engine.suggest(SuggestionRequest(Tokenizer.previousTokens(textBeforeWord), typedWord))
 * ```
 * [create] reads the user files: call it on the background thread too.
 */
class KibordeEngine private constructor(
    private val dictionaries: List<Dictionary>,
    userDataDir: File,
    emojiData: EmojiData?,
    private var config: EngineConfig,
    private var params: CorrectionParams,
) : SuggestionEngine {

    private val userData = UserData(userDataDir).also { it.load() }
    private val emoji = EmojiSuggester(emojiData)
    private var shortcuts = Shortcuts(userData.shortcuts)
    private var spatial = SpatialModel(DEFAULT_GEOMETRY, params.errors)
    /** Last word sent to [suggest], with its touches: aligned with the next commit. */
    private var lastTyped: TypedWord? = null
    private var touchSamplesAtBuild = 0
    private var geometry = KeyboardGeometry.EMPTY
    private val corrector = Corrector(params)
    private val predictor = Predictor(params)
    private val policy = AutocorrectPolicy(params)
    private val reviser = Reviser(params.revision)
    private val mixer = LanguageMixer(params.languageEvidenceWeight, params.languageEvidenceDecay)
    private var slots: List<LanguageSlot> = emptyList()
    private var slotBySource: Array<LanguageSlot?> = emptyArray()
    private var userLexicon = UserLexicon.EMPTY

    private val order = IntArray(MAX_RANKED)
    private val textIndex = IntArray(MAX_RANKED)
    private val textValue = arrayOfNulls<String>(MAX_RANKED)
    private var textCount = 0
    private var activeCandidates: CandidateList = corrector.candidates

    init {
        require(dictionaries.isNotEmpty()) { "at least one dictionary is required" }
        applyConfig()
    }

    // Gesture typing: see dev.kiborde.engine.gesture.GestureDecoder.
    private val gestureDecoder = GestureDecoder().also { it.prepareAsync(dictionaries, DEFAULT_GEOMETRY) }

    override fun decodeGesture(request: GestureRequest): SuggestionResult {
        for (slot in slots) slot.neuralWeight = neuralWeight()
        return gestureDecoder.decode(request, if (geometry.keys.isEmpty()) DEFAULT_GEOMETRY else geometry, slots, userLexicon)
    }

    /** Weight of the neural model in this request's scores (0 when disabled). */
    private fun neuralWeight(): Float = if (config.neuralModel) params.neuralWeight else 0f

    /** Same for next-word predictions. */
    private fun predictionNeuralWeight(): Float = if (config.neuralModel) params.predictionNeuralWeight else 0f

    /** Applies new user settings (cheap: no dictionary reload). */
    fun updateConfig(config: EngineConfig) {
        this.config = config
        applyConfig()
    }

    /** Replaces the tuning parameters (benchmarks and experiments). */
    fun updateParams(params: CorrectionParams) {
        this.params = params
        corrector.updateParams(params)
        predictor.updateParams(params)
        policy.updateParams(params)
        reviser.updateParams(params.revision)
        mixer.setRates(params.languageEvidenceWeight, params.languageEvidenceDecay)
        rebuildSpatial()
        rebuildUserLexicon()
    }

    /** Languages actually used, primary first (enabled languages that have a dictionary). */
    val activeLanguages: List<String> get() = slots.map { it.dict.language }

    override fun setKeyboardGeometry(geometry: KeyboardGeometry) {
        this.geometry = geometry
        rebuildSpatial()
    }

    private val activeGeometry get() = if (geometry.keys.isEmpty()) DEFAULT_GEOMETRY else geometry

    private fun rebuildSpatial() {
        val adaptation = userData.touch.takeIf { config.touchAdaptation && config.learningEnabled }
        spatial = SpatialModel(activeGeometry, params.errors, adaptation)
        touchSamplesAtBuild = userData.touch.samples
    }

    /** Taps of an autocorrected word, learned once the next word shows it was not undone. */
    private var pendingTouches: Pair<TypedWord, String>? = null

    /**
     * Learns the user's tapping habits from a committed known word aligned letter by letter with
     * what was typed: each tap is a sample of where the user aims at the intended key. Words kept
     * as typed are learned at once; same-length autocorrections ("vonjour" -> "bonjour", whose
     * taps outside the intended key are the most telling) once the next word is committed.
     */
    private fun learnTouches(event: CommitEvent) {
        pendingTouches?.let { (typed, word) -> recordTouches(typed, word) }
        pendingTouches = null
        if (!config.touchAdaptation) return
        val typed = lastTyped ?: return
        lastTyped = null
        val word = event.committed
        if (typed.text != event.typed || word.length != typed.text.length || typed.touches.size != word.length) return
        if (!isKnownWord(word)) return
        var substitutions = 0
        for (i in word.indices) if (CharFolding.fold(word[i]) != CharFolding.fold(typed.text[i])) substitutions++
        when {
            substitutions == 0 -> recordTouches(typed, word)
            event.wasAutoCorrected && substitutions <= MAX_LEARNED_SUBSTITUTIONS && word.length >= MIN_CORRECTED_LEARN_LENGTH ->
                pendingTouches = typed to word
        }
    }

    private fun recordTouches(typed: TypedWord, word: String) {
        val g = activeGeometry
        val layout = TouchAdaptation.layoutId(g)
        val keys = touchKeys(g)
        for (i in word.indices) {
            val t = typed.touches[i]
            if (!t.isValid) continue
            val k = keys[CharFolding.fold(word[i])] ?: continue
            userData.touch.record(layout, k.char, (t.x - k.centerX) / g.mostCommonKeyWidth, (t.y - k.centerY) / g.mostCommonKeyHeight)
        }
        if (userData.touch.samples - touchSamplesAtBuild >= TOUCH_REBUILD_EVERY) rebuildSpatial()
    }

    private var touchKeysFor: KeyboardGeometry? = null
    private var touchKeysMap: Map<Char, KeyBox> = emptyMap()

    private fun touchKeys(g: KeyboardGeometry): Map<Char, KeyBox> {
        if (touchKeysFor !== g) {
            touchKeysMap = g.keys.associateBy { CharFolding.fold(it.char) }
            touchKeysFor = g
        }
        return touchKeysMap
    }

    override fun suggest(request: SuggestionRequest): SuggestionResult {
        // After a clause break the n-grams (trained without commas) help predict the next word
        // but not correct it (measured on the benchmark): correct without n-gram context there.
        // The neural model keeps the context across the break.
        val clauseStart = request.previousTokens.lastOrNull() == Tokenizer.CLAUSE_START
        val context = request.previousTokens
        val ngramContext = if (clauseStart && request.composing.text.isNotEmpty()) emptyList() else context
        val predicting = request.composing.text.isEmpty()
        for (slot in slots) {
            slot.logPrior = mixer.logPrior(slot.source)
            slot.neuralWeight = if (predicting) predictionNeuralWeight() else neuralWeight()
            slot.phraseShare = params.historyPhraseShare
            slot.setContext(context, ngramContext)
        }
        weighLanguagesByContext(ngramContext.lastOrNull())
        val typed = request.composing.text
        if (typed.isEmpty()) return predict(request)
        lastTyped = request.composing
        val elision = leadingElisionLength(typed)
        if (elision > 0) return suggestAfterElision(request, elision)
        val caps = effectiveCaps(typed, request.capsMode)
        val literalOnly = typed.any { !it.isLetter() && it != '\'' && it != '-' && it != '’' }
        if (literalOnly || !corrector.run(slots, userLexicon, request.composing, caps, spatial, config.blockOffensiveWords, config.splitMissingSpace)) {
            return SuggestionResult(listOf(Suggestion(typed, SuggestionKind.TYPED, 0f)), null, isKnownWord(typed))
        }
        val candidates = corrector.candidates
        activeCandidates = candidates
        textCount = 0
        val ranked = candidates.topIndices(MAX_RANKED, order) { true }
        val protected = AutocorrectPolicy.isProtected(typed, caps, ::isKnownWord) || userData.history.isReverted(typed) ||
            shortcuts.isShortcut(typed) || corrector.literalIsUserWord
        val sentenceStart = ngramContext.lastOrNull().let { it == null || it == Tokenizer.SENTENCE_START }
        val capitalizedName = !sentenceStart && typed[0].isUpperCase() && caps != CapsMode.ALL
        val ac = if (config.autocorrectEnabled && !protected) {
            policy.choose(corrector, order, ranked, ::textOf, config.autocorrectStrength, capitalizedName)
                .takeIf { it < 0 || !userData.history.isRevertedPair(typed, textOf(it)) } ?: -1
        } else -1

        val max = request.maxSuggestions.coerceAtLeast(1)
        val out = ArrayList<Suggestion>(max + MAX_EMOJI)
        val seen = HashSet<String>()
        val literalScore = if (corrector.literalKnown) corrector.literalScore else AutocorrectPolicy.unknownLogProb(params, typed.length)
        var autoCorrection: Suggestion? = null
        if (ac >= 0) {
            autoCorrection = Suggestion(applyCaps(textOf(ac), caps), SuggestionKind.CORRECTION, candidates.score[ac], fromHistory(ac))
            out += autoCorrection
            seen += CharFolding.lower(autoCorrection.text)
            out += Suggestion(typed, SuggestionKind.TYPED, literalScore)
            seen += CharFolding.lower(typed)
        } else if (corrector.literalKnown) {
            out += Suggestion(typed, SuggestionKind.TYPED, literalScore)
            seen += CharFolding.lower(typed)
        }
        shortcuts.expansion(typed)?.let { exp ->
            if (seen.add(CharFolding.lower(exp))) out += Suggestion(applyCaps(exp, caps), SuggestionKind.SHORTCUT, literalScore)
        }
        for (k in 0 until ranked) {
            if (out.size >= max) break
            val i = order[k]
            val text = applyCaps(textOf(i), caps)
            if (!seen.add(CharFolding.lower(text))) continue
            val kind = if (candidates.kind[i].toInt() == CandidateList.KIND_COMPLETION) SuggestionKind.COMPLETION else SuggestionKind.CORRECTION
            out += Suggestion(text, kind, candidates.score[i], fromHistory(i))
        }
        if (out.none { it.kind == SuggestionKind.TYPED }) {
            out.add(min(1, out.size), Suggestion(typed, SuggestionKind.TYPED, literalScore))
            while (out.size > max) out.removeAt(out.size - 1)
        }
        if (config.emojiSuggestions) {
            for (e in emoji.suggest(autoCorrection?.text ?: typed, MAX_EMOJI)) out += Suggestion(e, SuggestionKind.EMOJI, 0f)
        }
        return SuggestionResult(out, autoCorrection, corrector.literalKnown || corrector.literalKnownAnyCase)
    }

    /**
     * A composing word that starts with an elision typed with its apostrophe ("j'ai" resumed
     * from the text, or an IME that does not split): correct the rest with the elision as
     * context, and prefix the results with it.
     */
    private fun suggestAfterElision(request: SuggestionRequest, length: Int): SuggestionResult {
        val typed = request.composing.text
        val prefix = Tokenizer.normalizeApostrophes(typed.substring(0, length))
        val rest = TypedWord(typed.substring(length), request.composing.touches.subList(length, typed.length))
        val restCaps = if (request.capsMode == CapsMode.ALL) CapsMode.ALL else CapsMode.NONE
        val sub = suggest(request.copy(previousTokens = (request.previousTokens + prefix).takeLast(Tokenizer.MAX_CONTEXT), composing = rest, capsMode = restCaps))
        fun map(s: Suggestion) = when (s.kind) {
            SuggestionKind.EMOJI -> s
            SuggestionKind.TYPED -> s.copy(text = typed)
            else -> s.copy(text = prefix + s.text)
        }
        return SuggestionResult(sub.suggestions.map(::map), sub.autoCorrection?.let(::map), sub.typedWordIsValid)
    }

    /** Length of a leading elision with its apostrophe ("qu'" in "qu'il"), 0 if none. */
    private fun leadingElisionLength(typed: String): Int {
        val apostrophe = typed.indexOfFirst { it == '\'' || it == '’' }
        if (apostrophe <= 0 || apostrophe == typed.length - 1) return 0
        return if (Tokenizer.isElisionPrefix(typed.substring(0, apostrophe))) apostrophe + 1 else 0
    }

    private fun predict(request: SuggestionRequest): SuggestionResult {
        val last = request.previousTokens.lastOrNull()
        val out = ArrayList<Suggestion>(request.maxSuggestions + MAX_EMOJI)
        if (config.nextWordPrediction) {
            val previous = request.previousTokens
            val before = if (last == null || Tokenizer.isBoundary(last)) null else previous.getOrNull(previous.size - 2)
            predictor.run(slots, userLexicon, userData.history, last, config.blockOffensiveWords, before)
            val candidates = predictor.candidates
            activeCandidates = candidates
            textCount = 0
            val ranked = candidates.topIndices(MAX_RANKED, order) { true }
            val seen = HashSet<String>()
            var elisions = 0
            for (k in 0 until ranked) {
                if (out.size >= request.maxSuggestions) break
                val i = order[k]
                val text = applyCaps(textOf(i), request.capsMode)
                if (text.endsWith('\'')) elisions++
                if (seen.add(CharFolding.lower(text))) out += Suggestion(text, SuggestionKind.PREDICTION, candidates.score[i], fromHistory(i))
            }
            if (elisions > 0) completeElisions(request.previousTokens, out)
            if (config.learningEnabled && params.phraseMinCount > 0f) completePhrases(last, before, out)
        }
        if (config.emojiSuggestions && last != null && !Tokenizer.isBoundary(last)) {
            for (e in emoji.suggest(last, MAX_EMOJI)) out += Suggestion(e, SuggestionKind.EMOJI, 0f)
        }
        return if (out.isEmpty()) SuggestionResult.EMPTY else SuggestionResult(out, null, false)
    }

    /**
     * Replaces a predicted lone elision ("l'") by the elision plus its most likely successor
     * ("l'heure") when that successor is likely enough: one tap instead of two.
     */
    private fun completeElisions(previous: List<String>, out: MutableList<Suggestion>) {
        val context = ArrayList<String>(3)
        for (j in out.indices) {
            val s = out[j]
            if (!s.text.endsWith('\'')) continue
            context.clear()
            previous.lastOrNull()?.let { context += it }
            context += CharFolding.lower(s.text)
            // N-grams only here: with the neural model too, the merges and keystroke savings
            // measured the same (conversation benchmark) for one more LSTM step.
            for (slot in slots) { slot.neuralWeight = 0f; slot.setContext(context) }
            predictor.run(slots, userLexicon, userData.history, context.last(), config.blockOffensiveWords)
            activeCandidates = predictor.candidates
            textCount = 0
            val n = predictor.candidates.topIndices(4, order) { true }
            for (k in 0 until n) {
                if (predictor.candidates.score[order[k]] < params.elisionMergeMinLogProb) break
                val next = textOf(order[k])
                if (next.endsWith('\'') || !CharFolding.canFollowElision(next[0])) continue
                val merged = s.text + next
                if (out.none { it.text.equals(merged, ignoreCase = true) }) out[j] = s.copy(text = merged)
                break
            }
        }
    }

    /**
     * Extends a predicted word into the phrase the user always writes after it in this context
     * ("tu fais quoi" -> "ce soir"): the user's history must have the word after the last two
     * tokens, then each next word after the previous two, every time at least
     * [CorrectionParams.phraseMinCount] times and as [CorrectionParams.phraseMinShare] of what
     * followed. One tap then writes the whole phrase.
     */
    private fun completePhrases(last: String?, before: String?, out: MutableList<Suggestion>) {
        if (last == null || before == null) return
        val history = userData.history
        for (j in out.indices) {
            val s = out[j]
            if (s.kind != SuggestionKind.PREDICTION || s.text.endsWith('\'') || ' ' in s.text) continue
            val first = CharFolding.lower(s.text)
            if (!isPhraseStep(history.successors(before, last), first)) continue
            val words = ArrayList<String>(MAX_PHRASE_WORDS)
            words += s.text
            var p2: String = last
            var p1 = first
            while (words.size < MAX_PHRASE_WORDS) {
                val row = history.successors(p2, p1)
                val next = row.maxByOrNull { it.value }?.key ?: break
                if (next.endsWith('\'') || Tokenizer.isBoundary(next) || !isPhraseStep(row, next)) break
                words += history.formOf(next) ?: next
                p2 = p1
                p1 = next
            }
            if (words.size < 2) continue
            val phrase = words.joinToString(" ")
            if (out.none { it.text.equals(phrase, ignoreCase = true) }) out[j] = s.copy(text = phrase, fromUserHistory = false)
        }
    }

    private fun isPhraseStep(row: Map<String, Float>, word: String): Boolean {
        val c = row[word] ?: return false
        return c >= params.phraseMinCount && c >= params.phraseMinShare * row.values.sum()
    }

    override fun onWordCommitted(event: CommitEvent) {
        val tokens = Tokenizer.segments(event.committed).flatten().filter { it != Tokenizer.SENTENCE_START }
        if (tokens.isEmpty()) return
        observeLanguage(event.previousTokens, tokens.last())
        if (!config.learningEnabled || !event.learningAllowed) { lastTyped = null; return }
        learnTouches(event)
        if (event.committed.any { it.isDigit() || it == '@' || it == '/' }) return
        val context = event.previousTokens
        var previous = context.lastOrNull()
        var previous2 = if (previous == null || Tokenizer.isBoundary(previous)) null else context.getOrNull(context.size - 2)
        var lexiconChanged = false
        val history = userData.history
        for (token in tokens) {
            if (token.length > MAX_LEARNED_LENGTH) return
            val before = history.count(token)
            history.recordCommit(previous, token, previous2 = previous2)
            for (slot in slots) slot.recordCommit(previous, token, 1f, previous2)
            if (before < LEARN_THRESHOLD && history.count(token) >= LEARN_THRESHOLD && !inDictionaries(token)) lexiconChanged = true
            previous2 = previous
            previous = token
        }
        userData.markHistoryDirty()
        if (lexiconChanged) rebuildUserLexicon()
    }

    override fun onAutocorrectReverted(typed: String, corrected: String) {
        pendingTouches = null
        val history = userData.history
        // Only the refusal is recorded here: the restored word is learned when the IME reports
        // its commit, so that one use is not counted twice.
        history.recordRevert(typed, corrected)
        userData.markHistoryDirty()
    }

    override fun addUserWord(word: String) {
        val w = word.trim()
        if (w.isEmpty()) return
        userData.addUserWord(w)
        rebuildBlacklists()
        rebuildUserLexicon()
    }

    override fun blacklistWord(word: String) {
        val w = word.trim()
        if (w.isEmpty()) return
        userData.blacklistWord(w)
        rebuildBlacklists()
        for (slot in slots) slot.rebuildHistory(userData.history)
        rebuildUserLexicon()
    }

    override fun isKnownWord(word: String): Boolean {
        val lower = CharFolding.lower(Tokenizer.normalizeApostrophes(word))
        return inDictionaries(lower) || userLexicon.find(lower) >= 0
    }

    override fun flush() = userData.flush()

    override fun reloadUserFiles() {
        userData.reloadEditableFiles()
        shortcuts = Shortcuts(userData.shortcuts)
        if (userData.reloadLearnedFilesIfChanged()) onLearnedDataReplaced()
        rebuildBlacklists()
        rebuildUserLexicon()
    }

    override fun reviseWord(request: RevisionRequest): Revision? {
        if (!config.autocorrectEnabled || !config.revisePreviousWord) return null
        val word = request.word
        if (word.isEmpty() || !word.all { it.isLetter() || it == '-' }) return null
        val lower = CharFolding.lower(word)
        if (lower in userData.blacklist || (userLexicon.find(lower) >= 0 && !inDictionaries(lower))) return null
        val slot = slots.firstOrNull() ?: return null
        val dict = slot.dict
        val prev = request.previousTokens
        val v = dict.tokenId(prev.lastOrNull())
        val u = if (v >= 0 && !Tokenizer.isBoundary(prev.lastOrNull())) dict.tokenId(prev.getOrNull(prev.size - 2)) else -1
        // Following words only: a boundary marker is not a word to score. Without any word, the
        // word ends its sentence or clause: the grammar classifier alone takes that look.
        val words = request.nextTokens.filter { !Tokenizer.isBoundary(it) }
        val first = request.nextTokens.firstOrNull()
        val next = if (words.isEmpty() && first != null && Tokenizer.isBoundary(first)) listOf(first) else words
        val n1 = dict.tokenId(next.getOrNull(0))
        val n2 = if (n1 >= 0) dict.tokenId(next.getOrNull(1)) else -1
        val r = reviser.revise(
            dict, word, u, v, n1, n2,
            blocked = { c -> c in userData.blacklist || userData.history.isRevertedPair(word, c) },
            previousTokens = prev.takeLast(Tokenizer.MAX_CONTEXT),
            nextWords = next,
        ) ?: return null
        val text = when {
            word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() } -> r.text.uppercase()
            word[0].isUpperCase() -> CharFolding.capitalizeFirst(r.text)
            else -> r.text
        }
        return Revision(text, r.margin)
    }

    override fun clearLearnedData() {
        userData.clearLearned()
        onLearnedDataReplaced()
        rebuildUserLexicon()
    }

    private fun onLearnedDataReplaced() {
        lastTyped = null
        pendingTouches = null
        for (slot in slots) slot.rebuildHistory(userData.history)
        rebuildSpatial()
    }

    // ---- Internals -------------------------------------------------------------------------------

    private fun applyConfig() {
        val chosen = config.languages.mapNotNull { lc -> dictionaries.firstOrNull { it.language == lc.code }?.let { it to lc.weight } }
            .distinctBy { it.first.language }
            .ifEmpty { listOf(dictionaries[0] to 1f) }
        slots = chosen.mapIndexed { i, (d, _) -> LanguageSlot(d, i) }
        slotBySource = Array(slots.size) { slots[it] }
        mixer.configure(FloatArray(chosen.size) { chosen[it].second.coerceAtLeast(0.01f) })
        for (slot in slots) slot.rebuildHistory(userData.history)
        rebuildBlacklists()
        rebuildUserLexicon()
        rebuildSpatial()
    }

    private fun rebuildBlacklists() {
        for (slot in slots) slot.rebuildBlacklist(userData.blacklist)
    }

    private fun inDictionaries(word: String): Boolean {
        val lower = CharFolding.lower(word)
        return slots.any { it.dict.contains(lower) }
    }

    /** Personal dictionary + learned words that no enabled dictionary knows. */
    private fun rebuildUserLexicon() {
        val blacklist = userData.blacklist
        val entries = ArrayList<UserLexicon.Entry>()
        for (w in userData.userWords) {
            if (CharFolding.lower(w) !in blacklist) entries += UserLexicon.Entry(w, params.userWordLogProb, true)
        }
        for ((form, count) in userData.history.frequentForms(LEARN_THRESHOLD)) {
            val lower = CharFolding.lower(form)
            if (lower in blacklist || inDictionaries(lower) || !form.all { it.isLetter() || it == '\'' || it == '-' }) continue
            entries += UserLexicon.Entry(form, params.userWordLogProb - 1f + min(2f, 0.5f * ln(count)), false)
        }
        userLexicon = UserLexicon.build(entries)
    }

    /**
     * Multilingual: the languages that explain the previous word badly (rare or unknown there)
     * lose prior for this request, so that their model's fallback to its most frequent words does
     * not outrank the language being written. The mixer does the same over the committed words.
     */
    private fun weighLanguagesByContext(previous: String?) {
        if (slots.size < 2 || params.contextLanguageWeight == 0f || previous == null || Tokenizer.isBoundary(previous)) return
        var best = Float.NEGATIVE_INFINITY
        val ll = FloatArray(slots.size) { k ->
            val slot = slots[k]
            val v = if (slot.lastToken >= 0) slot.lm.unigramLogProb(slot.lastToken) else AutocorrectPolicy.unknownLogProb(params, previous.length)
            if (v > best) best = v
            v
        }
        for (k in slots.indices) slots[k].logPrior += params.contextLanguageWeight * (ll[k] - best).coerceAtLeast(-MAX_CONTEXT_LANGUAGE_EVIDENCE)
    }

    /** Feeds the multilingual priors with the committed word's likelihood in each language. */
    private fun observeLanguage(previous: List<String>, word: String) {
        if (slots.size < 2) return
        val ll = FloatArray(slots.size) { k ->
            val slot = slots[k]
            slot.neuralWeight = 0f // n-grams are enough to tell languages apart
            slot.setContext(previous)
            val id = slot.dict.tokenId(word)
            if (id < 0) AutocorrectPolicy.unknownLogProb(params, word.length) else slot.lm.logProb(slot.ctx, id)
        }
        mixer.observe(ll)
    }

    private fun effectiveCaps(typed: String, caps: CapsMode): CapsMode = when {
        caps == CapsMode.ALL -> CapsMode.ALL
        typed.length >= 2 && typed.any { it.isLetter() } && typed.none { it.isLowerCase() } -> CapsMode.ALL
        caps == CapsMode.FIRST_LETTER || typed[0].isUpperCase() -> CapsMode.FIRST_LETTER
        else -> CapsMode.NONE
    }

    private fun applyCaps(text: String, caps: CapsMode): String = when (caps) {
        CapsMode.NONE -> text
        CapsMode.FIRST_LETTER -> CharFolding.capitalizeFirst(text)
        CapsMode.ALL -> text.uppercase()
    }

    /** Canonical text of candidate [i] of the active list (cached for the request). */
    private fun textOf(i: Int): String {
        for (k in 0 until textCount) if (textIndex[k] == i) return textValue[k]!!
        val c = activeCandidates
        val source = c.source[i].toInt()
        val text = if (source == CandidateList.SOURCE_USER) {
            userLexicon.text(c.word[i])
        } else {
            val slot = slotBySource[source]!!
            val vocab = slot.vocab
            val e = c.elision[i].toInt()
            val second = c.second[i]
            buildString {
                if (e >= 0) append(vocab.text(slot.dict.elisionIds[e]))
                append(vocab.text(c.word[i]))
                if (second >= 0) append(' ').append(vocab.text(second))
            }
        }
        if (textCount < MAX_RANKED) {
            textIndex[textCount] = i
            textValue[textCount] = text
            textCount++
        }
        return text
    }

    private fun fromHistory(i: Int): Boolean {
        val c = activeCandidates
        val source = c.source[i].toInt()
        return source == CandidateList.SOURCE_USER || slotBySource[source]!!.inHistory(c.word[i])
    }

    companion object {
        private val DEFAULT_GEOMETRY = StandardLayouts.azertyPhone()
        private const val MAX_RANKED = 40
        private const val MAX_EMOJI = 2
        /** Cap of [weighLanguagesByContext]'s evidence (ln units, before its weight). */
        private const val MAX_CONTEXT_LANGUAGE_EVIDENCE = 8f
        /** Words of a phrase suggestion (the predicted word included). */
        private const val MAX_PHRASE_WORDS = 3
        private const val MAX_LEARNED_LENGTH = 40

        /** Count (with decay) from which a word typed by the user becomes known. */
        private const val LEARN_THRESHOLD = 1.5f
        /** Taps learned between two rebuilds of the spatial model. */
        private const val TOUCH_REBUILD_EVERY = 30
        /** Autocorrections learned from: at most this many replaced letters... */
        private const val MAX_LEARNED_SUBSTITUTIONS = 1
        /** ...in a word at least this long (short words are too ambiguous). */
        private const val MIN_CORRECTED_LEARN_LENGTH = 4

        /**
         * Creates an engine over the loaded [dictionaries] (one per language). User files live
         * in [userDataDir] (created if needed). Performs file I/O: call it off the UI thread.
         */
        fun create(
            dictionaries: List<Dictionary>,
            userDataDir: File,
            emojiData: EmojiData? = null,
            config: EngineConfig = EngineConfig(),
            params: CorrectionParams = CorrectionParams(),
        ): KibordeEngine = KibordeEngine(dictionaries, userDataDir, emojiData, config, params)
    }
}
