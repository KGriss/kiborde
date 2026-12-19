package dev.kiborde.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import dev.kiborde.keyboard.layout.KeyboardMode

/** What the Enter key does (and which icon it shows). */
enum class EnterAction(val imeAction: Int) {
    NEWLINE(EditorInfo.IME_ACTION_NONE),
    SEND(EditorInfo.IME_ACTION_SEND),
    SEARCH(EditorInfo.IME_ACTION_SEARCH),
    GO(EditorInfo.IME_ACTION_GO),
    NEXT(EditorInfo.IME_ACTION_NEXT),
    PREVIOUS(EditorInfo.IME_ACTION_PREVIOUS),
    DONE(EditorInfo.IME_ACTION_DONE),

    /** Single-line field without explicit action: send a KEYCODE_ENTER key event. */
    ENTER_KEY(EditorInfo.IME_ACTION_UNSPECIFIED),
}

/**
 * Everything the input logic needs to know about the focused text field, derived from its
 * [EditorInfo]. Pure data so that it can be built in JVM tests.
 */
data class FieldConfig(
    val keyboardMode: KeyboardMode = KeyboardMode.TEXT,
    /** TYPE_NULL fields (terminals, some games): no InputConnection text, send raw key events. */
    val isRawKeys: Boolean = false,
    val isPassword: Boolean = false,
    /** The suggestion strip may show engine suggestions. */
    val suggestionsAllowed: Boolean = true,
    /** A separator may replace the typed word by the engine's autocorrection. */
    val autocorrectAllowed: Boolean = true,
    /** The engine may learn from what is typed here. */
    val learningAllowed: Boolean = true,
    /** Gesture typing makes sense (letters in a text field). */
    val gestureAllowed: Boolean = true,
    /** InputType TYPE_TEXT_FLAG_CAP_* bits that apply (0 = no auto-caps). */
    val capsFlags: Int = 0,
    val enterAction: EnterAction = EnterAction.NEWLINE,
    val multiLine: Boolean = false,
    val initialSelStart: Int = -1,
    val initialSelEnd: Int = -1,
    val packageName: String = "",
) {
    companion object {
        val DEFAULT = FieldConfig(capsFlags = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)

        /** Builds the config from raw EditorInfo values (kept separate from EditorInfo for tests). */
        fun from(
            inputType: Int,
            imeOptions: Int,
            initialSelStart: Int = -1,
            initialSelEnd: Int = -1,
            packageName: String = "",
        ): FieldConfig {
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val flags = inputType and InputType.TYPE_MASK_FLAGS
            val noLearning = (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
            val enter = enterActionOf(imeOptions, multiLine = (flags and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 && cls == InputType.TYPE_CLASS_TEXT)
            val base = FieldConfig(
                enterAction = enter,
                initialSelStart = initialSelStart,
                initialSelEnd = initialSelEnd,
                packageName = packageName,
            )
            if (inputType == InputType.TYPE_NULL) {
                return base.copy(
                    isRawKeys = true, suggestionsAllowed = false, autocorrectAllowed = false,
                    learningAllowed = false, gestureAllowed = false, capsFlags = 0,
                    enterAction = if (enter == EnterAction.NEWLINE) EnterAction.ENTER_KEY else enter,
                )
            }
            return when (cls) {
                InputType.TYPE_CLASS_NUMBER -> base.copy(
                    keyboardMode = KeyboardMode.NUMBER,
                    isPassword = variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                    suggestionsAllowed = false, autocorrectAllowed = false, learningAllowed = false,
                    gestureAllowed = false,
                )
                InputType.TYPE_CLASS_PHONE -> base.copy(
                    keyboardMode = KeyboardMode.PHONE, suggestionsAllowed = false, autocorrectAllowed = false,
                    learningAllowed = false, gestureAllowed = false,
                )
                InputType.TYPE_CLASS_DATETIME -> base.copy(
                    keyboardMode = KeyboardMode.DATETIME, suggestionsAllowed = false, autocorrectAllowed = false,
                    learningAllowed = false, gestureAllowed = false,
                )
                else -> textConfig(base, variation, flags, imeOptions, noLearning)
            }
        }

        private fun textConfig(base: FieldConfig, variation: Int, flags: Int, imeOptions: Int, noLearning: Boolean): FieldConfig {
            val password = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            val email = variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            val uri = variation == InputType.TYPE_TEXT_VARIATION_URI
            val noSuggestions = (flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
            val personName = variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            val filter = variation == InputType.TYPE_TEXT_VARIATION_FILTER
            val multiLine = (flags and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 ||
                (flags and InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE) != 0
            val mode = when {
                email -> KeyboardMode.EMAIL
                uri -> KeyboardMode.URL
                else -> KeyboardMode.TEXT
            }
            val technical = password || email || uri
            val suggestions = !technical && !noSuggestions
            return base.copy(
                keyboardMode = mode,
                isPassword = password,
                suggestionsAllowed = suggestions,
                autocorrectAllowed = suggestions && !personName && !filter,
                learningAllowed = !technical && !noLearning,
                gestureAllowed = !password && !email && !uri,
                capsFlags = if (technical) 0 else capsFlagsOf(flags, variation, imeOptions),
                multiLine = multiLine,
            )
        }

        /**
         * Caps flags declared by the field. Plain text fields that declare nothing (many apps
         * forget the flag) get sentence capitalisation, except search-like fields.
         */
        private fun capsFlagsOf(flags: Int, variation: Int, imeOptions: Int): Int {
            val declared = flags and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            if (declared != 0) return declared
            if (variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME) return InputType.TYPE_TEXT_FLAG_CAP_WORDS
            val action = imeOptions and EditorInfo.IME_MASK_ACTION
            val proseVariation = variation == InputType.TYPE_TEXT_VARIATION_NORMAL ||
                variation == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE ||
                variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT
            val searchLike = action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_GO ||
                variation == InputType.TYPE_TEXT_VARIATION_FILTER
            return if (proseVariation && !searchLike) InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else 0
        }

        private fun enterActionOf(imeOptions: Int, multiLine: Boolean): EnterAction {
            if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return EnterAction.NEWLINE
            return when (imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_SEND -> EnterAction.SEND
                EditorInfo.IME_ACTION_SEARCH -> EnterAction.SEARCH
                EditorInfo.IME_ACTION_GO -> EnterAction.GO
                EditorInfo.IME_ACTION_NEXT -> EnterAction.NEXT
                EditorInfo.IME_ACTION_PREVIOUS -> EnterAction.PREVIOUS
                EditorInfo.IME_ACTION_DONE -> if (multiLine) EnterAction.NEWLINE else EnterAction.DONE
                else -> if (multiLine) EnterAction.NEWLINE else EnterAction.ENTER_KEY
            }
        }

        fun from(info: EditorInfo?): FieldConfig =
            if (info == null) DEFAULT
            else from(info.inputType, info.imeOptions, info.initialSelStart, info.initialSelEnd, info.packageName.orEmpty())
    }
}
