package dev.kiborde.prefs

import android.content.Context
import android.content.SharedPreferences
import dev.kiborde.feature.images.ImageEngines
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Typed access to every user setting of Kiborde.
 *
 * SharedPreferences is used (rather than DataStore) because the IME needs cheap synchronous
 * reads on the UI thread on every key press. Observers can collect [changes], which emits the
 * key of every modified preference.
 *
 * Keep ALL keys here so that features never collide on key names.
 */
class Prefs private constructor(context: Context) {

    val sp: SharedPreferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _changes = MutableStateFlow(0L to "")

    /** Emits (counter, key) for each change; the counter makes consecutive identical keys distinct. */
    val changes: StateFlow<Pair<Long, String>> = _changes.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> notifyChanged(key ?: "") }

    /**
     * Emits a change right away. Every setter calls it itself instead of relying only on the
     * SharedPreferences listener: on some devices (seen on EMUI / Android 10) that callback is
     * delayed or dropped, which left the settings screens showing stale values until reopened.
     */
    fun notifyChanged(key: String) {
        if (key in HISTORIES) return
        synchronized(_changes) { _changes.value = (_changes.value.first + 1) to key }
    }

    init {
        if (OBSOLETE.any(sp::contains)) sp.edit().apply { OBSOLETE.forEach(::remove) }.apply()
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    // ---------------------------------------------------------------- Layout & languages
    /** Layout id, see dev.kiborde.keyboard layouts (fr_azerty, fr_qwerty, fr_bepo, en_qwerty, de_qwertz...). */
    var layout by StringPref(K.LAYOUT, "fr_azerty")
    /**
     * Comma separated layout ids the globe key cycles through (empty = only [layout]).
     * The globe key is shown when more than one layout is enabled.
     */
    var enabledLayouts by StringPref(K.ENABLED_LAYOUTS, "")
    /** Comma separated language codes used simultaneously by the engine (multilingual typing). */
    var languages by StringPref(K.LANGUAGES, "fr,en")
    var numberRow by BoolPref(K.NUMBER_ROW, true)
    /** Keyboard height, percentage of the default height (70..140). */
    var keyHeightPercent by IntPref(K.KEY_HEIGHT_PERCENT, 100)
    /** "off", "left" or "right". */
    var oneHandedMode by StringPref(K.ONE_HANDED_MODE, "off")
    var bottomPaddingDp by IntPref(K.BOTTOM_PADDING_DP, 0)
    /** Hides the bar (close, switch keyboard) Android 15+ draws under the keys with gesture navigation. */
    var hideSystemBar by BoolPref(K.HIDE_SYSTEM_BAR, true)

    // ---------------------------------------------------------------- Appearance
    /** "system", "light", "dark", "black", "dynamic" (Material You) or another preset id. */
    var theme by StringPref(K.THEME, "system")
    /** Draws a rounded background behind every key. Off (default): the flat, borderless style. */
    var keyBorders by BoolPref(K.KEY_BORDERS, false)
    var showKeyHints by BoolPref(K.SHOW_KEY_HINTS, true)
    var keyPopupPreview by BoolPref(K.KEY_POPUP_PREVIEW, true)
    var keyLabelScalePercent by IntPref(K.KEY_LABEL_SCALE_PERCENT, 100)

    // ---------------------------------------------------------------- Feedback
    var vibrateOnKeypress by BoolPref(K.VIBRATE_ON_KEYPRESS, true)
    /** Vibration duration in ms, -1 = system default haptic. */
    var vibrationMs by IntPref(K.VIBRATION_MS, -1)
    var soundOnKeypress by BoolPref(K.SOUND_ON_KEYPRESS, false)
    /** 0..100. */
    var soundVolume by IntPref(K.SOUND_VOLUME, 30)
    var longPressDelayMs by IntPref(K.LONG_PRESS_DELAY_MS, 300)

    // ---------------------------------------------------------------- Typing / correction
    var autoCapitalization by BoolPref(K.AUTO_CAPITALIZATION, true)
    var doubleSpacePeriod by BoolPref(K.DOUBLE_SPACE_PERIOD, true)
    var autocorrect by BoolPref(K.AUTOCORRECT, true)
    /** "mild", "normal" or "aggressive". */
    var autocorrectStrength by StringPref(K.AUTOCORRECT_STRENGTH, "normal")
    var showSuggestions by BoolPref(K.SHOW_SUGGESTIONS, true)
    var nextWordPrediction by BoolPref(K.NEXT_WORD_PREDICTION, true)
    var emojiSuggestions by BoolPref(K.EMOJI_SUGGESTIONS, true)
    var learnWords by BoolPref(K.LEARN_WORDS, true)
    var autoSpaceAfterSuggestion by BoolPref(K.AUTO_SPACE_AFTER_SUGGESTION, true)
    /** French typography: (narrow) no-break space before ? ! : ; and inside « ». */
    var frenchPunctuationSpacing by BoolPref(K.FRENCH_PUNCTUATION_SPACING, false)
    var autoSpaceAfterPunctuation by BoolPref(K.AUTO_SPACE_AFTER_PUNCTUATION, true)
    /** Use ’ instead of ' when inserting elisions (j’ai). */
    var typographicApostrophe by BoolPref(K.TYPOGRAPHIC_APOSTROPHE, false)
    var incognito by BoolPref(K.INCOGNITO, false)

    // ---------------------------------------------------------------- Gestures
    var gestureTyping by BoolPref(K.GESTURE_TYPING, true)
    var gestureTrail by BoolPref(K.GESTURE_TRAIL, true)
    var spaceSwipeCursor by BoolPref(K.SPACE_SWIPE_CURSOR, true)
    var backspaceSwipeDelete by BoolPref(K.BACKSPACE_SWIPE_DELETE, true)

    // ---------------------------------------------------------------- Clipboard
    var clipboardHistory by BoolPref(K.CLIPBOARD_HISTORY, true)
    /** Non-pinned entries older than this are purged. */
    var clipboardRetentionMinutes by IntPref(K.CLIPBOARD_RETENTION_MINUTES, 60 * 24)
    var clipboardSuggestion by BoolPref(K.CLIPBOARD_SUGGESTION, true)

    // ---------------------------------------------------------------- Toolbar & extras
    /** Comma separated ordered list of toolbar items (PanelId names + actions). */
    var toolbarItems: String
        // Before v0.6 the image search was a meme bank; old backups still say so.
        get() = storedToolbarItems.replace("MEMES", "IMAGES")
        set(value) { storedToolbarItems = value }
    private var storedToolbarItems by StringPref(K.TOOLBAR_ITEMS, "EMOJI,CLIPBOARD,TRANSLATE,IMAGES,BROWSER,TEXT_EDIT,VOICE")
    var voiceInput by BoolPref(K.VOICE_INPUT, true)
    /** "mymemory", "libretranslate" or "lingva". */
    var translatorProvider by StringPref(K.TRANSLATOR_PROVIDER, "mymemory")
    var translatorSourceLang by StringPref(K.TRANSLATOR_SOURCE_LANG, "fr")
    var translatorTargetLang by StringPref(K.TRANSLATOR_TARGET_LANG, "en")
    var libreTranslateUrl by StringPref(K.LIBRETRANSLATE_URL, "https://libretranslate.com")
    var libreTranslateApiKey by StringPref(K.LIBRETRANSLATE_API_KEY, "")
    var browserSearchEngine by StringPref(K.BROWSER_SEARCH_ENGINE, "https://duckduckgo.com/?q=%s")
    /** Address of the results page of the image search, with %s for the query. */
    var imageSearchEngine by StringPref(K.IMAGE_SEARCH_ENGINE, ImageEngines.DEFAULT)

    /** Last image searches, most recent first, separated by newlines. */
    var imageRecentSearches by StringPref(K.IMAGE_RECENT_SEARCHES, "")
    var skinTone by StringPref(K.SKIN_TONE, "")
    var onboardingDone by BoolPref(K.ONBOARDING_DONE, false)
    /**
     * Bumped by the settings app each time the user dictionary files (user_words.txt, blacklist.txt,
     * shortcuts.tsv) or the learned history change on disk. The IME observes [changes] for
     * [K.USER_DICT_VERSION] and calls `engine.reloadUserFiles()`.
     */
    var userDictVersion by IntPref(K.USER_DICT_VERSION, 0)
    /**
     * Bumped when the user clears the learned data: the IME then makes the engine forget what it
     * holds in memory too (the files alone are not enough, the engine would write them back).
     */
    var learnedDataVersion by IntPref(K.LEARNED_DATA_VERSION, 0)

    object K {
        const val LAYOUT = "layout"
        const val ENABLED_LAYOUTS = "enabled_layouts"
        const val LANGUAGES = "languages"
        const val NUMBER_ROW = "number_row"
        const val KEY_HEIGHT_PERCENT = "key_height_percent"
        const val ONE_HANDED_MODE = "one_handed_mode"
        const val BOTTOM_PADDING_DP = "bottom_padding_dp"
        const val HIDE_SYSTEM_BAR = "hide_system_bar"
        const val THEME = "theme"
        const val KEY_BORDERS = "key_borders"
        const val SHOW_KEY_HINTS = "show_key_hints"
        const val KEY_POPUP_PREVIEW = "key_popup_preview"
        const val KEY_LABEL_SCALE_PERCENT = "key_label_scale_percent"
        const val VIBRATE_ON_KEYPRESS = "vibrate_on_keypress"
        const val VIBRATION_MS = "vibration_ms"
        const val SOUND_ON_KEYPRESS = "sound_on_keypress"
        const val SOUND_VOLUME = "sound_volume"
        const val LONG_PRESS_DELAY_MS = "long_press_delay_ms"
        const val AUTO_CAPITALIZATION = "auto_capitalization"
        const val DOUBLE_SPACE_PERIOD = "double_space_period"
        const val AUTOCORRECT = "autocorrect"
        const val AUTOCORRECT_STRENGTH = "autocorrect_strength"
        const val SHOW_SUGGESTIONS = "show_suggestions"
        const val NEXT_WORD_PREDICTION = "next_word_prediction"
        const val EMOJI_SUGGESTIONS = "emoji_suggestions"
        const val LEARN_WORDS = "learn_words"
        const val AUTO_SPACE_AFTER_SUGGESTION = "auto_space_after_suggestion"
        const val FRENCH_PUNCTUATION_SPACING = "french_punctuation_spacing"
        const val AUTO_SPACE_AFTER_PUNCTUATION = "auto_space_after_punctuation"
        const val TYPOGRAPHIC_APOSTROPHE = "typographic_apostrophe"
        const val INCOGNITO = "incognito"
        const val GESTURE_TYPING = "gesture_typing"
        const val GESTURE_TRAIL = "gesture_trail"
        const val SPACE_SWIPE_CURSOR = "space_swipe_cursor"
        const val BACKSPACE_SWIPE_DELETE = "backspace_swipe_delete"
        const val CLIPBOARD_HISTORY = "clipboard_history"
        const val CLIPBOARD_RETENTION_MINUTES = "clipboard_retention_minutes"
        const val CLIPBOARD_SUGGESTION = "clipboard_suggestion"
        const val TOOLBAR_ITEMS = "toolbar_items"
        const val VOICE_INPUT = "voice_input"
        const val TRANSLATOR_PROVIDER = "translator_provider"
        const val TRANSLATOR_SOURCE_LANG = "translator_source_lang"
        const val TRANSLATOR_TARGET_LANG = "translator_target_lang"
        const val LIBRETRANSLATE_URL = "libretranslate_url"
        const val LIBRETRANSLATE_API_KEY = "libretranslate_api_key"
        const val BROWSER_SEARCH_ENGINE = "browser_search_engine"
        const val IMAGE_SEARCH_ENGINE = "image_search_engine"
        const val IMAGE_RECENT_SEARCHES = "image_recent_searches"
        const val SKIN_TONE = "skin_tone"
        const val ONBOARDING_DONE = "onboarding_done"
        const val USER_DICT_VERSION = "user_dict_version"
        const val LEARNED_DATA_VERSION = "learned_data_version"
    }

    private inner class BoolPref(private val key: String, private val def: Boolean) {
        operator fun getValue(thisRef: Any?, property: Any?): Boolean = sp.getBoolean(key, def)
        operator fun setValue(thisRef: Any?, property: Any?, value: Boolean) {
            sp.edit().putBoolean(key, value).apply()
            notifyChanged(key)
        }
    }

    private inner class IntPref(private val key: String, private val def: Int) {
        operator fun getValue(thisRef: Any?, property: Any?): Int = sp.getInt(key, def)
        operator fun setValue(thisRef: Any?, property: Any?, value: Int) {
            sp.edit().putInt(key, value).apply()
            notifyChanged(key)
        }
    }

    private inner class StringPref(private val key: String, private val def: String) {
        operator fun getValue(thisRef: Any?, property: Any?): String = sp.getString(key, def) ?: def
        operator fun setValue(thisRef: Any?, property: Any?, value: String) {
            sp.edit().putString(key, value).apply()
            notifyChanged(key)
        }
    }

    companion object {
        const val FILE_NAME = "kiborde_prefs"

        /** Stored here too, but not settings: nobody has to rebuild the keyboard for them. */
        private val HISTORIES = setOf("emoji_recents", "kaomoji_recents", K.IMAGE_RECENT_SEARCHES)
        /** Settings of the meme bank, removed in v0.6. */
        private val OBSOLETE = listOf("meme_subreddits", "meme_recent_searches")

        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context.applicationContext).also { instance = it }
            }
    }
}
