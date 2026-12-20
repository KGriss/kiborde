package dev.kiborde.keyboard.layout

/** What a key does when pressed. */
enum class KeyType {
    /** Produces [Key.output] (one char, or a short string such as ".com"). */
    CHARACTER,
    SHIFT,
    DELETE,

    /** Switches to the first symbols page. */
    SYMBOLS,

    /** Switches to the second symbols page. */
    SYMBOLS_MORE,

    /** Back to the letters. */
    ALPHA,

    /** Switches to the numeric pad. */
    NUMPAD,
    ENTER,
    SPACE,
    EMOJI,

    /** Next layout / next input method. */
    LANGUAGE,

    /** Invisible filler (takes room, does nothing). */
    SPACER,
}

/** Icons drawn by the key view (see dev.kiborde.keyboard.view.KeyIcons). */
enum class KeyIcon { SHIFT, DELETE, ENTER, EMOJI, LANGUAGE, SPACE, MIC }

/**
 * One key of a layout. Immutable and declarative: the view computes geometry from [width].
 *
 * @param label lower-case display label (the view upper-cases it when shifted, see [labelUpper]).
 * @param output text produced by a tap (CHARACTER keys).
 * @param popup long-press alternatives, most useful first (lower-case); the popup shows the key's
 *   own character in the middle, pre-selected, and these around it.
 * @param hint small text drawn in the key corner (e.g. the digit of the top row).
 * @param swipeRight text produced by sliding right from the key, without waiting for the long
 *   press ("." -> "?").
 * @param width relative width; a regular letter key is 1.
 * @param hintIcon small icon drawn above the label instead of a text hint (the comma's microphone).
 * @param accented drawn in the accent color, like the functional keys (punctuation of the bottom row).
 */
data class Key(
    val type: KeyType,
    val label: String,
    val output: String = label,
    val popup: List<String> = emptyList(),
    val hint: String? = null,
    val swipeRight: String? = null,
    val width: Float = 1f,
    val icon: KeyIcon? = null,
    val hintIcon: KeyIcon? = null,
    val accented: Boolean = false,
) {
    /** True for keys producing a single letter: they take part in words, shift and the spatial model. */
    val isLetter: Boolean = type == KeyType.CHARACTER && output.length == 1 && output[0].isLetter()

    /** True for keys that the view should draw with the "special key" background. */
    val isFunctional: Boolean = when (type) {
        KeyType.CHARACTER, KeyType.SPACE, KeyType.SPACER -> false
        else -> true
    }

    val labelUpper: String = upper(label)
    val outputUpper: String = upper(output)
    val popupUpper: List<String> = popup.map(::upper)

    companion object {
        /** Upper-cases letters only; keeps ß and multi-char strings (".com") sensible. */
        fun upper(s: String): String = when {
            s.length == 1 -> s[0].uppercaseChar().toString()
            s.all { it.isLetter() } -> s.uppercase()
            else -> s
        }
    }
}

data class KeyRow(val keys: List<Key>, val heightFactor: Float = 1f) {
    val totalWidth: Float = keys.sumOf { it.width.toDouble() }.toFloat()
}

/** Which family of key sets is shown. Chosen from the EditorInfo and by the user (?123...). */
enum class KeyboardMode { TEXT, EMAIL, URL, SYMBOLS, SYMBOLS_MORE, NUMBER, PHONE, DATETIME }

data class Keyboard(
    /** Layout id (fr_azerty...) for letter modes, or the mode name for symbol pages. */
    val layoutId: String,
    val mode: KeyboardMode,
    val rows: List<KeyRow>,
    /** BCP-47 tag of the layout language (fr-FR, en-US...). */
    val languageTag: String,
    /** Short language name drawn on the space bar. */
    val spaceLabel: String,
) {
    /** True for letter layouts (shift, gestures, auto-caps and the spatial model apply). */
    val isAlphabetic: Boolean get() = mode == KeyboardMode.TEXT || mode == KeyboardMode.EMAIL || mode == KeyboardMode.URL

    /** Width of the widest row, in key units: every row is laid out on that grid. */
    val widthUnits: Float = rows.maxOfOrNull { it.totalWidth } ?: 10f
    val totalHeightFactor: Float = rows.sumOf { it.heightFactor.toDouble() }.toFloat()
}
