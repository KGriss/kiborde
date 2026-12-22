package dev.kiborde.ime

import android.content.Context
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.Revision
import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.AutocorrectStrength
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.neural.GrammarModel
import dev.kiborde.engine.neural.NeuralLanguageModel
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.LanguageConfig
import dev.kiborde.engine.StubEngine
import dev.kiborde.engine.emoji.EmojiData
import java.io.File
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionEngine
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.SuggestionResult
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Owns the text engine and its dedicated thread. The ONLY place that creates the engine.
 *
 * The engine is not thread-safe: every call runs on [executor] (single thread). Results are
 * posted back to the main thread. Suggestion requests are coalesced: if the user types faster
 * than the engine answers, only the latest pending request is computed.
 */
class EngineManager(private val appContext: Context, @Volatile private var config: EngineConfig) : SuggestionBackend {

    private val main = Handler(Looper.getMainLooper())
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kiborde-engine").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY + 1
        }
    }

    /** Accessed only from the engine thread. */
    private var engine: SuggestionEngine? = null

    /** Languages whose dictionaries are loaded in [engine]. Engine thread only. */
    private var loadedLanguages: List<String> = emptyList()

    /** False while the dictionaries are being read: nothing to wait for on the main thread. */
    @Volatile private var isLoaded = false

    /** Last geometry sent, replayed when the engine is recreated. Engine thread only. */
    private var geometry: KeyboardGeometry? = null

    private val pendingSuggest = AtomicReference<Pair<SuggestionRequest, (SuggestionResult) -> Unit>?>(null)

    init {
        executor.execute { recreateEngine() }
    }

    /** (Re)creates the engine for the languages of the current [config]. Engine thread only. */
    private fun recreateEngine() {
        isLoaded = false
        val start = SystemClock.elapsedRealtime()
        val c = config
        engine?.flush()
        engine = try {
            createEngine(appContext, c)
        } catch (t: Throwable) {
            Log.e(TAG, "Engine creation failed, falling back to StubEngine", t)
            StubEngine()
        }
        loadedLanguages = c.languages
        geometry?.let { engine?.setKeyboardGeometry(it) }
        isLoaded = true
        Log.i(TAG, "Engine ready for ${c.languages} in ${SystemClock.elapsedRealtime() - start} ms")
    }

    /** Runs [task] on the engine thread; dropped once the service is destroyed ([shutdown]). */
    private fun post(task: () -> Unit) {
        try {
            executor.execute(task)
        } catch (_: RejectedExecutionException) {
            Log.i(TAG, "Engine stopped: call dropped")
        }
    }

    private inline fun onEngine(crossinline block: (SuggestionEngine) -> Unit) {
        post {
            val e = engine ?: return@post
            try {
                block(e)
            } catch (t: Throwable) {
                Log.e(TAG, "Engine call failed", t)
            }
        }
    }

    override fun suggest(request: SuggestionRequest, callback: (SuggestionResult) -> Unit) {
        val previous = pendingSuggest.getAndSet(request to callback)
        if (previous != null) return // A drain is already scheduled; it will pick the latest request.
        post {
            val (req, cb) = pendingSuggest.getAndSet(null) ?: return@post
            val result = computeSuggestions(req)
            main.post { cb(result) }
        }
    }

    override fun suggestNow(request: SuggestionRequest, timeoutMs: Long): SuggestionResult? =
        await(timeoutMs) { computeSuggestions(request) }

    override fun reviseNow(request: RevisionRequest, timeoutMs: Long): Revision? =
        await(timeoutMs) { engine?.reviseWord(request) }

    /** Result of [task], or null if it does not come in time (then it is not computed at all). */
    private fun <T> await(timeoutMs: Long, task: () -> T?): T? {
        if (!isLoaded) return null
        return try {
            val answer = executor.submit(Callable(task))
            try {
                answer.get(timeoutMs, TimeUnit.MILLISECONDS)
            } finally {
                answer.cancel(false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "No answer in time: $e")
            null
        }
    }

    private fun computeSuggestions(request: SuggestionRequest): SuggestionResult {
        val e = engine ?: return SuggestionResult.EMPTY
        return try {
            applyCasing(filter(e.suggest(request)), request.capsMode)
        } catch (t: Throwable) {
            Log.e(TAG, "suggest failed", t)
            SuggestionResult.EMPTY
        }
    }

    /**
     * Safety net: the contract says suggestions come already cased, but the IME guarantees it
     * (idempotent for a compliant engine).
     */
    private fun applyCasing(result: SuggestionResult, caps: CapsMode): SuggestionResult {
        if (caps == CapsMode.NONE) return result
        fun fix(s: Suggestion): Suggestion {
            if (s.kind == SuggestionKind.EMOJI || s.kind == SuggestionKind.SHORTCUT) return s
            val t = when (caps) {
                CapsMode.ALL -> s.text.uppercase(Locale.ROOT).let { if (it.length == s.text.length) it else s.text }
                else -> s.text.replaceFirstChar { if (it.isLowerCase()) it.titlecaseChar() else it }
            }
            return if (t == s.text) s else s.copy(text = t)
        }
        return result.copy(suggestions = result.suggestions.map(::fix), autoCorrection = result.autoCorrection?.let(::fix))
    }

    /** Applies the settings that the engine contract does not carry. */
    private fun filter(result: SuggestionResult): SuggestionResult {
        val c = config
        if (c.emojiSuggestions) return result
        val ac = result.autoCorrection?.takeIf { it.kind != SuggestionKind.EMOJI }
        return result.copy(suggestions = result.suggestions.filter { it.kind != SuggestionKind.EMOJI }, autoCorrection = ac)
    }

    override fun decodeGesture(request: GestureRequest, callback: (SuggestionResult) -> Unit) {
        post {
            val e = engine
            val result = try {
                e?.decodeGesture(request)?.let(::filter) ?: SuggestionResult.EMPTY
            } catch (t: Throwable) {
                Log.e(TAG, "decodeGesture failed", t)
                SuggestionResult.EMPTY
            }
            main.post { callback(result) }
        }
    }

    override fun setGeometry(geometry: KeyboardGeometry) = onEngine {
        this.geometry = geometry
        it.setKeyboardGeometry(geometry)
    }

    override fun onWordCommitted(event: CommitEvent) {
        val learning = config.learning
        onEngine { it.onWordCommitted(if (learning) event else event.copy(learningAllowed = false)) }
    }

    override fun onAutocorrectReverted(typed: String, corrected: String, learningAllowed: Boolean) {
        val keep = learningAllowed && config.learning
        onEngine { it.onAutocorrectReverted(typed, corrected, keep) }
    }

    override fun blacklistWord(word: String) = onEngine { it.blacklistWord(word) }

    override fun setConfig(config: EngineConfig) {
        if (config == this.config) return
        this.config = config
        post {
            val current = engine ?: return@post // The initial creation will use this config.
            // In another order, the same dictionaries serve again.
            if (config.languages.toSet() != loadedLanguages.toSet()) {
                recreateEngine() // Dictionaries are loaded per language: reload (< 100 ms per language).
            } else {
                (current as? KibordeEngine)?.updateConfig(config.toEngineConfig())
            }
        }
    }

    override fun reloadUserFiles() = onEngine { it.reloadUserFiles() }

    override fun clearLearnedData() = onEngine { it.clearLearnedData() }

    override fun flush() = onEngine { it.flush() }

    /** Saves what was learned and stops: every later call does nothing. */
    fun shutdown() {
        flush()
        executor.shutdown()
        main.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val TAG = "KibordeEngine"

        /** Directory of the user's dictionary files, shared with the settings screens. */
        fun userDataDir(context: Context) = File(context.filesDir, "engine")

        /**
         * THE engine factory. Runs on the engine thread: loads the dictionaries of the enabled
         * languages from the assets (`dict/<lang>.kdict`) and the emoji keywords.
         */
        fun createEngine(context: Context, config: EngineConfig): SuggestionEngine {
            val dictionaries = config.languages.mapNotNull { lang ->
                runCatching { context.assets.open("dict/$lang.kdict").use { Dictionary.load(it) } }
                    .onFailure { Log.w(TAG, "No dictionary for '$lang'", it) }
                    .getOrNull()
                    ?.also { dict -> attachNeuralModel(context, lang, dict) }
            }
            if (dictionaries.isEmpty()) return StubEngine()
            val paint = Paint()
            val emoji = runCatching { context.assets.open("emoji/emoji.tsv").use { EmojiData.parse(it, paint::hasGlyph) } }
                .onFailure { Log.w(TAG, "Emoji keywords unavailable", it) }
                .getOrNull()
            return KibordeEngine.create(dictionaries, userDataDir(context), emoji, config.toEngineConfig())
        }

        /** Attaches `dict/<lang>.knlm` (neural language model) when the language has one. */
        private fun attachNeuralModel(context: Context, lang: String, dict: Dictionary) {
            val asset = "dict/$lang.knlm"
            if (context.assets.list("dict")?.contains("$lang.knlm") != true) return
            runCatching {
                // Stored uncompressed (noCompress), so its exact length is known.
                val length = runCatching { context.assets.openFd(asset).use { it.length } }.getOrDefault(-1L)
                context.assets.open(asset).use { dict.attachNeuralModel(NeuralLanguageModel.load(it, length)) }
            }
                .onFailure { Log.w(TAG, "Neural model $asset unusable", it) }
                .onSuccess { attachGrammarModel(context, lang, dict) }
        }

        /** Attaches `dict/<lang>.kgrc` (grammar classifier, needs the neural model) when present. */
        private fun attachGrammarModel(context: Context, lang: String, dict: Dictionary) {
            if (context.assets.list("dict")?.contains("$lang.kgrc") != true) return
            runCatching { context.assets.open("dict/$lang.kgrc").use { dict.attachGrammarModel(GrammarModel.load(it)) } }
                .onFailure { Log.w(TAG, "Grammar model dict/$lang.kgrc unusable", it) }
        }

        /** Maps the IME settings to the engine configuration (primary language first). */
        fun EngineConfig.toEngineConfig() = dev.kiborde.engine.EngineConfig(
            autocorrectStrength = when (autocorrectStrength) {
                "mild" -> AutocorrectStrength.MILD
                "aggressive" -> AutocorrectStrength.AGGRESSIVE
                else -> AutocorrectStrength.NORMAL
            },
            nextWordPrediction = nextWordPrediction,
            emojiSuggestions = emojiSuggestions,
            learningEnabled = learning,
            languages = languages.mapIndexed { i, code -> LanguageConfig(code, if (i == 0) 1f else 0.5f) },
            gestureTyping = gestureTyping,
        )
    }
}
