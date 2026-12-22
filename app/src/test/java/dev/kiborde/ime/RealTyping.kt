package dev.kiborde.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import dev.kiborde.engine.AutocorrectStrength
import dev.kiborde.engine.CommitEvent
import dev.kiborde.engine.GestureRequest
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.KibordeEngine
import dev.kiborde.engine.LanguageConfig
import dev.kiborde.engine.Revision
import dev.kiborde.engine.RevisionRequest
import dev.kiborde.engine.SuggestionRequest
import dev.kiborde.engine.SuggestionResult
import dev.kiborde.engine.TouchPoint
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.neural.GrammarModel
import dev.kiborde.engine.neural.NeuralLanguageModel
import dev.kiborde.engine.spatial.StandardLayouts
import dev.kiborde.engine.text.CharFolding
import java.io.File
import java.nio.file.Files

/**
 * The input logic on top of the real engine and dictionaries, in a [FakeEditor]: types whole
 * messages key by key, as the user's phone would (French + English, automatic capitals).
 */
class RealTyping(
    strength: AutocorrectStrength = AutocorrectStrength.AGGRESSIVE,
    learning: Boolean = false,
    private val typing: TypingSettings = TypingSettings(autoSpaceAfterPunctuation = true, learning = learning),
) {
    private val engine = KibordeEngine.create(
        listOf(FRENCH!!, ENGLISH!!),
        Files.createTempDirectory("kiborde-typing").toFile(),
        null,
        dev.kiborde.engine.EngineConfig(
            autocorrectStrength = strength,
            learningEnabled = learning,
            languages = listOf(LanguageConfig("fr", 1f), LanguageConfig("en", 0.5f)),
        ),
    ).also { it.setKeyboardGeometry(GEOMETRY) }

    private var now = 1_000_000L
    val editor = FakeEditor()
    val logic = InputLogic(editor, Backend(engine)) { now }.also { logic ->
        editor.onUpdate = { s, e, cs, ce -> logic.onUpdateSelection(s, e, cs, ce) }
    }

    /** Starts an empty message field. */
    fun newMessage() {
        editor.setTextExternally("")
        logic.settings = typing
        logic.setInitialSelection(0, 0)
        logic.startInput(MESSAGE_FIELD)
        editor.flushUpdates()
    }

    /**
     * Types [keys] one by one, tapping the middle of each key: `<` is backspace, `⏎` enter; a
     * lower-case letter is capitalised when the keyboard shows capitals.
     */
    fun type(keys: String): String {
        for (c in keys) {
            now += 130
            when {
                c == '<' -> logic.onDelete()
                c == '⏎' -> logic.onEnter()
                c.isLetter() -> {
                    val cased = if (logic.shift.state.isUpper) c.uppercaseChar() else c
                    logic.onCharacter(cased.toString(), TOUCHES[CharFolding.lower(c)] ?: TouchPoint.NONE)
                }
                else -> logic.onCharacter(c.toString())
            }
            editor.flushUpdates()
        }
        return editor.toString()
    }

    /** The text of a new message after typing [keys]. */
    fun message(keys: String): String {
        newMessage()
        return type(keys)
    }

    private class Backend(private val engine: KibordeEngine) : SuggestionBackend {
        override fun suggest(request: SuggestionRequest, callback: (SuggestionResult) -> Unit) = callback(engine.suggest(request))
        override fun suggestNow(request: SuggestionRequest, timeoutMs: Long) = engine.suggest(request)
        override fun reviseNow(request: RevisionRequest, timeoutMs: Long): Revision? = engine.reviseWord(request)
        override fun decodeGesture(request: GestureRequest, callback: (SuggestionResult) -> Unit) = callback(SuggestionResult.EMPTY)
        override fun setGeometry(geometry: KeyboardGeometry) = Unit
        override fun onWordCommitted(event: CommitEvent) = engine.onWordCommitted(event)
        override fun onAutocorrectReverted(typed: String, corrected: String, learningAllowed: Boolean) =
            engine.onAutocorrectReverted(typed, corrected, learningAllowed)
        override fun blacklistWord(word: String) = engine.blacklistWord(word)
        override fun setConfig(config: EngineConfig) = Unit
        override fun flush() = Unit
    }

    companion object {
        private val GEOMETRY = StandardLayouts.azertyPhone()
        private val TOUCHES = GEOMETRY.keys.associate { it.char to TouchPoint(it.centerX, it.centerY) }
        private val MESSAGE_FIELD = FieldConfig.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
        )

        private fun asset(name: String): File? =
            listOf("src/main/assets/dict/$name", "app/src/main/assets/dict/$name").map(::File).firstOrNull { it.exists() }

        private val FRENCH: Dictionary? by lazy {
            asset("fr.kdict")?.let { Dictionary.load(it) }?.also { fr ->
                asset("fr.knlm")?.let { f -> f.inputStream().use { fr.attachNeuralModel(NeuralLanguageModel.load(it, f.length())) } }
                asset("fr.kgrc")?.let { f -> f.inputStream().use { fr.attachGrammarModel(GrammarModel.load(it)) } }
            }
        }
        private val ENGLISH: Dictionary? by lazy { asset("en.kdict")?.let { Dictionary.load(it) } }

        /** False when the dictionaries have not been generated. */
        val available: Boolean get() = FRENCH != null && ENGLISH != null
    }
}
