package dev.kiborde.feature.translate

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.panel.TextFieldEditor
import dev.kiborde.panel.PanelHost
import dev.kiborde.prefs.Prefs

/** What the result area shows. */
sealed interface TranslateUiState {
    data object Idle : TranslateUiState
    data object Loading : TranslateUiState
    data class Done(val result: TranslationResult, val input: String, val source: String, val target: String) : TranslateUiState
    data class Failed(val message: String) : TranslateUiState
}

/**
 * Request created by "Traduire le champ": remembers where the translation must go back to.
 * [prefix] / [suffix] surround the translated part (non empty only when the user had a
 * selection), [original] is the complete field content to restore on undo, and tells which field
 * it was read from: the translation must not replace the text of another one.
 */
data class ReplaceRequest(
    val sourceText: String,
    val prefix: String,
    val suffix: String,
    val original: FieldText,
)

/** The [text] of one of the app's fields, which only makes sense in that field ([session]). */
data class FieldText(val text: String, val session: Int)

/** State of the translator panel; survives the panel being closed and reopened. */
class TranslateModel(context: Context, prefs: Prefs) {
    val service = TranslationService(context.applicationContext, prefs)

    var input by mutableStateOf("")
    var source by mutableStateOf(prefs.translatorSourceLang)
    var target by mutableStateOf(prefs.translatorTargetLang)
    var ui: TranslateUiState by mutableStateOf(TranslateUiState.Idle)

    /** True when the next translation must start immediately (no debounce). */
    var immediate by mutableStateOf(false)
    /** Incremented by "Réessayer" to restart the live translation with unchanged inputs. */
    var retryTick by mutableIntStateOf(0)
    var pendingReplace: ReplaceRequest? by mutableStateOf(null)

    /** Content to restore after a replacement, until the user does something else. */
    var undo: FieldText? by mutableStateOf(null)

    /** True while [TranslateEditor] is the host's internal editor. */
    var editorActive by mutableStateOf(false)

    /** The result shown, unless the text or a language changed since. */
    val currentResult: TranslateUiState.Done?
        get() = (ui as? TranslateUiState.Done)?.takeIf { it.input == input && it.source == source && it.target == target }

    fun setLanguages(src: String, tgt: String, prefs: Prefs) {
        source = src
        target = tgt
        prefs.translatorSourceLang = src
        prefs.translatorTargetLang = tgt
    }

    /** Swaps the languages (and the texts when a result is available). */
    fun swap(prefs: Prefs) {
        val done = ui as? TranslateUiState.Done
        val newSource = target
        val newTarget = if (source == Language.AUTO) {
            done?.result?.detectedSource?.takeIf { Languages.isValidTarget(it) } ?: if (target == "fr") "en" else "fr"
        } else {
            source
        }
        val oldResult = done?.result?.text
        setLanguages(newSource, newTarget, prefs)
        if (!oldResult.isNullOrBlank()) {
            input = oldResult
            immediate = true
        }
        pendingReplace = null
    }

    companion object {
        @Volatile
        private var instance: TranslateModel? = null

        fun get(host: PanelHost): TranslateModel =
            instance ?: synchronized(this) {
                instance ?: TranslateModel(host.context, host.prefs).also { instance = it }
            }
    }
}

/** The translator's text field: keystrokes of the keyboard end up in [TranslateModel.input]. */
class TranslateEditor(
    private val model: TranslateModel,
    private val host: PanelHost,
) : TextFieldEditor() {
    override var value: String
        get() = model.input
        set(v) {
            if (v == model.input) return // Only the caret moved.
            model.input = v
            model.undo = null
        }
    override val hint: String = "Texte à traduire"

    /** Enter: translate immediately and give the keys back to the app. */
    override fun onAction() {
        model.immediate = true
        model.retryTick++
        model.editorActive = false
        host.setInternalEditor(null)
    }
}
