package dev.kiborde.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.kiborde.engine.CapsMode
import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.StubEngine
import dev.kiborde.engine.Suggestion
import dev.kiborde.engine.SuggestionEngine
import dev.kiborde.engine.SuggestionKind
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.SuggestionResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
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
class EngineManager(private val appContext: Context) : SuggestionBackend {

    private val main = Handler(Looper.getMainLooper())
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kiborde-engine").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY + 1
        }
    }

    /** Accessed only from the engine thread. */
    private var engine: SuggestionEngine? = null
    @Volatile private var config = EngineConfig()
    @Volatile var isLoaded = false
        private set

    private val pendingSuggest = AtomicReference<Pair<SuggestionRequest, (SuggestionResult) -> Unit>?>(null)

    init {
        executor.execute {
            val start = SystemClock.elapsedRealtime()
            engine = try {
                createEngine(appContext)
            } catch (t: Throwable) {
                Log.e(TAG, "Engine creation failed, falling back to StubEngine", t)
                StubEngine()
            }
            isLoaded = true
            Log.i(TAG, "Engine ready in ${SystemClock.elapsedRealtime() - start} ms")
        }
    }

    private inline fun onEngine(crossinline block: (SuggestionEngine) -> Unit) {
        executor.execute {
            val e = engine ?: return@execute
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
        executor.execute {
            val (req, cb) = pendingSuggest.getAndSet(null) ?: return@execute
            val result = computeSuggestions(req)
            main.post { cb(result) }
        }
    }

    override fun suggestNow(request: SuggestionRequest, timeoutMs: Long): SuggestionResult? = try {
        executor.submit<SuggestionResult> { computeSuggestions(request) }.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (t: Throwable) {
        Log.w(TAG, "suggestNow timed out / failed: $t")
        null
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
            if (s.kind == SuggestionKind.EMOJI) return s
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
        executor.execute {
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

    override fun setGeometry(geometry: KeyboardGeometry) = onEngine { it.setKeyboardGeometry(geometry) }

    override fun onWordCommitted(event: CommitEvent) {
        val learning = config.learning
        onEngine { it.onWordCommitted(if (learning) event else event.copy(learningAllowed = false)) }
    }

    override fun onAutocorrectReverted(typed: String, corrected: String) = onEngine { it.onAutocorrectReverted(typed, corrected) }
    override fun blacklistWord(word: String) = onEngine { it.blacklistWord(word) }
    override fun addUserWord(word: String) = onEngine { it.addUserWord(word) }

    override fun setConfig(config: EngineConfig) {
        this.config = config
        // TODO(integration): map EngineConfig (autocorrectStrength, languages, nextWordPrediction...)
        //  to the real engine's own configuration type here, on the engine thread.
    }

    override fun flush() = onEngine { it.flush() }

    fun shutdown() {
        flush()
        executor.shutdown()
    }

    companion object {
        private const val TAG = "KibordeEngine"

        /**
         * THE engine factory. Runs on the engine thread (may load dictionaries from assets).
         * TODO(integration): replace StubEngine() by the real KibordeEngine, e.g.
         *  `KibordeEngine.load(context.assets, languages)`.
         */
        fun createEngine(context: Context): SuggestionEngine = StubEngine()
    }
}
