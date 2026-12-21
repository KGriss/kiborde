package dev.kiborde.keyboard.layout

/**
 * Everything that determines which key set is shown.
 * @param showLanguageKey show the globe key (several layouts enabled).
 */
data class LayoutRequest(
    val layoutId: String,
    val mode: KeyboardMode = KeyboardMode.TEXT,
    /** Digits above the letters. The symbol pages and numpads then grow to the same height. */
    val numberRow: Boolean = false,
    val showLanguageKey: Boolean = false,
    val showEmojiKey: Boolean = true,
    /** Long press on the comma starts voice input (a small microphone is drawn on the key). */
    val voiceOnComma: Boolean = false,
)

/** Declarative definitions of every layout. Keyboards are immutable and cached. */
object KeyboardLayouts {

    const val DEFAULT_LAYOUT = "fr_azerty"
    private const val NUMBER_ROW_HEIGHT = 0.85f

    private class LetterLayout(
        val id: String,
        val languageTag: String,
        val displayName: String,
        val spaceLabel: String,
        val rows: List<String>,
        val popups: Map<Char, List<String>>,
        /** Extra keys appended to the third letter row (before backspace), e.g. the apostrophe. */
        val row3Extra: List<Key> = emptyList(),
        /** Extra keys appended to the second letter row. */
        val row2Extra: List<Key> = emptyList(),
        val specialKeyWidth: Float = 1.5f,
        /** Left/right padding of the second row, in key units (QWERTY half-key offset). */
        val row2Indent: Float = 0f,
    )

    private val apostropheKey = Key(
        KeyType.CHARACTER, "'", popup = Popups.APOSTROPHE, hint = "-",
    )

    private val LETTER_LAYOUTS: List<LetterLayout> = listOf(
        LetterLayout(
            id = "fr_azerty", languageTag = "fr-FR", displayName = "Français (AZERTY)", spaceLabel = "Français",
            rows = listOf("azertyuiop", "qsdfghjklm", "wxcvbn"), popups = Popups.FRENCH,
            row3Extra = listOf(apostropheKey),
        ),
        LetterLayout(
            id = "fr_qwerty", languageTag = "fr-FR", displayName = "Français (QWERTY)", spaceLabel = "Français",
            rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), popups = Popups.FRENCH,
            row2Extra = listOf(apostropheKey),
        ),
        LetterLayout(
            id = "fr_bepo", languageTag = "fr-FR", displayName = "Français (BÉPO)", spaceLabel = "Français",
            rows = listOf("bépoèvdljzw", "auiectsrnmç", "àyxkqghf"), popups = Popups.FRENCH,
            row3Extra = listOf(apostropheKey), specialKeyWidth = 1f,
        ),
        LetterLayout(
            id = "en_qwerty", languageTag = "en-US", displayName = "English (QWERTY)", spaceLabel = "English",
            rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), popups = Popups.ENGLISH, row2Indent = 0.5f,
        ),
        LetterLayout(
            id = "de_qwertz", languageTag = "de-DE", displayName = "Deutsch (QWERTZ)", spaceLabel = "Deutsch",
            rows = listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), popups = Popups.GERMAN, specialKeyWidth = 2f,
        ),
    )

    val LAYOUT_IDS: List<String> = LETTER_LAYOUTS.map { it.id }

    private fun letterLayout(id: String): LetterLayout =
        LETTER_LAYOUTS.firstOrNull { it.id == id } ?: LETTER_LAYOUTS.first()

    fun displayName(layoutId: String): String = letterLayout(layoutId).displayName
    fun languageTag(layoutId: String): String = letterLayout(layoutId).languageTag

    /** Language code ("fr", "en", "de") of a layout. */
    fun language(layoutId: String): String = languageTag(layoutId).substringBefore('-')

    private val cache = HashMap<LayoutRequest, Keyboard>()

    @Synchronized
    fun build(request: LayoutRequest): Keyboard = cache.getOrPut(request) { create(request) }

    private fun create(req: LayoutRequest): Keyboard {
        val letters = letterLayout(req.layoutId)
        val keyboard = when (req.mode) {
            KeyboardMode.TEXT, KeyboardMode.EMAIL, KeyboardMode.URL -> letterKeyboard(letters, req)
            KeyboardMode.SYMBOLS -> symbols1(letters, req)
            KeyboardMode.SYMBOLS_MORE -> symbols2(letters, req)
            KeyboardMode.NUMBER, KeyboardMode.PHONE, KeyboardMode.DATETIME -> numpad(letters, req.mode)
        }
        return if (req.numberRow && !keyboard.isAlphabetic) matchNumberRowHeight(keyboard) else keyboard
    }

    /**
     * Same height as the letters with their number row, so that the window does not resize when
     * switching pages. The bottom row keeps its size: 123 / ABC, space and Enter do not move.
     */
    private fun matchNumberRowHeight(kb: Keyboard): Keyboard {
        val upper = kb.rows.dropLast(1)
        val factor = 1f + NUMBER_ROW_HEIGHT / upper.size
        return kb.copy(rows = upper.map { it.copy(heightFactor = factor) } + kb.rows.last())
    }

    // ------------------------------------------------------------------------------------ letters

    private fun letterKeyboard(l: LetterLayout, req: LayoutRequest): Keyboard {
        val rows = ArrayList<KeyRow>()
        if (req.numberRow) rows += numberRow()
        // Row 1: digits as hints (and first popup item) when there is no number row.
        val row1 = l.rows[0].mapIndexed { i, c ->
            val digit = if (!req.numberRow && i < 10) ((i + 1) % 10).toString() else null
            letterKey(c, l.popups, digit)
        }
        rows += KeyRow(row1)
        val row2 = l.rows[1].map { letterKey(it, l.popups, null) } + l.row2Extra
        rows += KeyRow(withIndent(row2, l.row2Indent))
        val row3 = buildList {
            add(Key(KeyType.SHIFT, "", icon = KeyIcon.SHIFT, width = l.specialKeyWidth))
            l.rows[2].forEach { add(letterKey(it, l.popups, null)) }
            addAll(l.row3Extra)
            add(Key(KeyType.DELETE, "", icon = KeyIcon.DELETE, width = l.specialKeyWidth))
        }
        rows += KeyRow(row3)
        val units = rows.maxOf { it.totalWidth }
        rows += bottomRow(req, units, KeyType.SYMBOLS, "123")
        return Keyboard(l.id, req.mode, rows, l.languageTag, l.spaceLabel)
    }

    private fun withIndent(keys: List<Key>, indent: Float): List<Key> =
        if (indent <= 0f) keys
        else listOf(Key(KeyType.SPACER, "", width = indent)) + keys + Key(KeyType.SPACER, "", width = indent)

    private fun letterKey(c: Char, popups: Map<Char, List<String>>, digit: String?): Key {
        val accents = popups[c].orEmpty()
        val popup = if (digit != null) listOf(digit) + accents else accents
        return Key(KeyType.CHARACTER, c.toString(), popup = popup, hint = digit)
    }

    private fun numberRow(): KeyRow = KeyRow(
        "1234567890".map { d -> Key(KeyType.CHARACTER, d.toString(), popup = Popups.SYMBOLS[d.toString()].orEmpty()) },
        heightFactor = NUMBER_ROW_HEIGHT,
    )

    /** `123 [emoji] , [globe] space . ⏎` and its email / URL variants. */
    private fun bottomRow(req: LayoutRequest, units: Float, switchType: KeyType, switchLabel: String): KeyRow {
        val keys = ArrayList<Key>()
        // Narrower than Enter: the room goes to the space bar.
        keys += Key(switchType, switchLabel, width = 1.2f)
        val textLike = req.mode == KeyboardMode.TEXT || req.mode == KeyboardMode.SYMBOLS || req.mode == KeyboardMode.SYMBOLS_MORE
        if (switchType == KeyType.SYMBOLS && req.showEmojiKey && textLike) {
            keys += Key(KeyType.EMOJI, "", icon = KeyIcon.EMOJI, width = 0.9f)
        }
        keys += when (req.mode) {
            KeyboardMode.EMAIL -> Key(KeyType.CHARACTER, "@", popup = Popups.EMAIL_AT, accented = true)
            KeyboardMode.URL -> Key(KeyType.CHARACTER, "/", popup = Popups.URL_SLASH, accented = true)
            else -> if (req.voiceOnComma) {
                // No popup: the long press starts the dictation (see KibordeImeService.onLongPress).
                Key(KeyType.CHARACTER, ",", hintIcon = KeyIcon.MIC, accented = true)
            } else {
                Key(KeyType.CHARACTER, ",", popup = Popups.COMMA, accented = true)
            }
        }
        if (switchType == KeyType.ALPHA) keys += Key(KeyType.NUMPAD, "1234")
        if (req.showLanguageKey) keys += Key(KeyType.LANGUAGE, "", icon = KeyIcon.LANGUAGE)
        val trailing = ArrayList<Key>()
        trailing += when (req.mode) {
            KeyboardMode.EMAIL -> Key(KeyType.CHARACTER, ".", popup = listOf(".com") + Popups.DOMAINS, accented = true)
            KeyboardMode.URL -> Key(KeyType.CHARACTER, ".", popup = listOf(":", "-", "_"), accented = true)
            else -> Key(KeyType.CHARACTER, ".", popup = Popups.PERIOD, hint = ",!?", swipeRight = "?", accented = true)
        }
        trailing += Key(KeyType.ENTER, "", icon = KeyIcon.ENTER, width = 1.5f)
        val used = (keys + trailing).sumOf { it.width.toDouble() }.toFloat()
        val space = Key(KeyType.SPACE, " ", icon = KeyIcon.SPACE, width = (units - used).coerceAtLeast(2f))
        return KeyRow(keys + space + trailing)
    }

    // ------------------------------------------------------------------------------------ symbols

    private fun sym(s: String, width: Float = 1f) = Key(KeyType.CHARACTER, s, popup = Popups.SYMBOLS[s].orEmpty(), width = width)

    private fun symbolRow(chars: List<String>) = chars.map { sym(it) }

    private fun symbols1(l: LetterLayout, req: LayoutRequest): Keyboard {
        val rows = listOf(
            KeyRow(symbolRow("1 2 3 4 5 6 7 8 9 0".split(' '))),
            KeyRow(symbolRow("@ # € _ & - + ( ) /".split(' '))),
            KeyRow(
                listOf(Key(KeyType.SYMBOLS_MORE, "=\\<", width = 1.5f)) +
                    symbolRow(listOf("*", "\"", "'", ":", ";", "!", "?")) +
                    Key(KeyType.DELETE, "", icon = KeyIcon.DELETE, width = 1.5f),
            ),
        )
        val sub = req.copy(mode = KeyboardMode.SYMBOLS)
        return Keyboard("symbols", KeyboardMode.SYMBOLS, rows + bottomRow(sub, 10f, KeyType.ALPHA, "ABC"), l.languageTag, l.spaceLabel)
    }

    private fun symbols2(l: LetterLayout, req: LayoutRequest): Keyboard {
        val rows = listOf(
            KeyRow(symbolRow("~ ` | • √ π ÷ × § ¶".split(' '))),
            KeyRow(symbolRow("£ $ ¥ ¢ ^ ° = { } \\".split(' '))),
            KeyRow(
                listOf(Key(KeyType.SYMBOLS, "123", width = 1.5f)) +
                    symbolRow(listOf("%", "©", "®", "«", "»", "…", "µ")) +
                    Key(KeyType.DELETE, "", icon = KeyIcon.DELETE, width = 1.5f),
            ),
        )
        val sub = req.copy(mode = KeyboardMode.SYMBOLS_MORE)
        return Keyboard("symbols_more", KeyboardMode.SYMBOLS_MORE, rows + bottomRow(sub, 10f, KeyType.ALPHA, "ABC"), l.languageTag, l.spaceLabel)
    }

    // ------------------------------------------------------------------------------------ numpads

    private fun digit(d: String, hint: String? = null, popup: List<String> = emptyList()) =
        Key(KeyType.CHARACTER, d, popup = popup, hint = hint)

    private fun numpad(l: LetterLayout, mode: KeyboardMode): Keyboard {
        val delete = Key(KeyType.DELETE, "", icon = KeyIcon.DELETE)
        val space = Key(KeyType.SPACE, " ", icon = KeyIcon.SPACE)
        val enter = Key(KeyType.ENTER, "", icon = KeyIcon.ENTER)
        val symbols = Key(KeyType.SYMBOLS, "?123")
        val phone = mode == KeyboardMode.PHONE
        val h = { s: String -> if (phone) s else null }
        val rows = when (mode) {
            KeyboardMode.PHONE -> listOf(
                listOf(sym("-"), digit("1"), digit("2", h("ABC")), digit("3", h("DEF")), delete),
                listOf(sym("+"), digit("4", h("GHI")), digit("5", h("JKL")), digit("6", h("MNO")), space),
                listOf(Key(KeyType.CHARACTER, "(", popup = listOf("[")), digit("7", h("PQRS")), digit("8", h("TUV")), digit("9", h("WXYZ")), Key(KeyType.CHARACTER, ")", popup = listOf("]"))),
                listOf(symbols, Key(KeyType.CHARACTER, "*", popup = listOf(",", ";")), digit("0", popup = listOf("+")), Key(KeyType.CHARACTER, "#", popup = listOf(".")), enter),
            )
            KeyboardMode.DATETIME -> listOf(
                listOf(sym("-"), digit("1"), digit("2"), digit("3"), delete),
                listOf(sym("+"), digit("4"), digit("5"), digit("6"), space),
                listOf(sym("/"), digit("7"), digit("8"), digit("9"), sym(":")),
                listOf(symbols, sym(","), digit("0"), sym("."), enter),
            )
            else -> listOf(
                listOf(sym("-"), digit("1"), digit("2"), digit("3"), delete),
                listOf(sym("+"), digit("4"), digit("5"), digit("6"), space),
                listOf(sym(","), digit("7"), digit("8"), digit("9"), sym(".")),
                listOf(symbols, sym("*"), digit("0"), sym("="), enter),
            )
        }.map { KeyRow(it) }
        return Keyboard("numpad", mode, rows, l.languageTag, l.spaceLabel)
    }
}
