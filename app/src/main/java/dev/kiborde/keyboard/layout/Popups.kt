package dev.kiborde.keyboard.layout

/** Long-press alternatives, per language. Lists are in display order, most useful first. */
internal object Popups {

    /** French first: the accents used in French come before the others. */
    val FRENCH: Map<Char, List<String>> = mapOf(
        'e' to listOf("é", "è", "ê", "ë", "ē", "ę", "ė"),
        'a' to listOf("à", "â", "æ", "á", "ä", "ã", "å", "ā"),
        'c' to listOf("ç", "ć", "č"),
        'u' to listOf("ù", "û", "ü", "ú", "ū"),
        'i' to listOf("î", "ï", "í", "ì", "ī"),
        'o' to listOf("ô", "œ", "ö", "ó", "ò", "õ", "ø", "ō"),
        'y' to listOf("ÿ", "ý"),
        'n' to listOf("ñ", "ń"),
        's' to listOf("ß", "ś", "š"),
        'z' to listOf("ž", "ź", "ż"),
        'l' to listOf("ł"),
        'g' to listOf("ğ"),
        'd' to listOf("ð"),
        'r' to listOf("ř"),
        't' to listOf("þ"),
    )

    val GERMAN: Map<Char, List<String>> = FRENCH + mapOf(
        'a' to listOf("ä", "à", "â", "á", "æ", "ã", "å", "ā"),
        'o' to listOf("ö", "ô", "ó", "ò", "œ", "õ", "ø", "ō"),
        'u' to listOf("ü", "ù", "û", "ú", "ū"),
        's' to listOf("ß", "ś", "š"),
        'e' to listOf("é", "è", "ê", "ë", "ē", "ę", "ė"),
    )

    val ENGLISH: Map<Char, List<String>> = FRENCH

    /** Symbols and digits pages. */
    val SYMBOLS: Map<String, List<String>> = mapOf(
        "1" to listOf("¹", "½", "⅓", "¼", "⅛"),
        "2" to listOf("²", "⅔"),
        "3" to listOf("³", "¾", "⅜"),
        "4" to listOf("⁴"),
        "5" to listOf("⅝"),
        "7" to listOf("⅞"),
        "0" to listOf("°", "⁰", "∅", "ⁿ"),
        "#" to listOf("№"),
        "€" to listOf("$", "£", "¥", "¢", "₹", "₿"),
        "&" to listOf("§"),
        "-" to listOf("–", "—", "·", "_"),
        "+" to listOf("±"),
        "(" to listOf("[", "{", "<"),
        ")" to listOf("]", "}", ">"),
        "/" to listOf("\\", "÷"),
        "*" to listOf("†", "‡", "★"),
        "\"" to listOf("«", "»", "„", "“", "”"),
        "'" to listOf("’", "‘", "‚", "`"),
        "!" to listOf("¡"),
        "?" to listOf("¿", "‽"),
        "%" to listOf("‰"),
        "®" to listOf("™"),
        "•" to listOf("✓", "·", "◦"),
        "=" to listOf("≠", "≈", "≤", "≥"),
        "π" to listOf("Ω", "∞"),
        "«" to listOf("‹", "“"),
        "»" to listOf("›", "”"),
        "…" to listOf("–", "—"),
        "µ" to listOf("Δ", "∑"),
        "$" to listOf("€", "£", "¥", "¢"),
        "£" to listOf("€", "$", "¥"),
    )

    /** "?" first: right of the period, where sliding right (see Key.swipeRight) also gives it. */
    val PERIOD = listOf("?", "!", "…", ":", ";", "-", "«", "»", "\"", "(", ")", "/", "@", "#", "%", "&", "+")
    val COMMA = listOf(";", ":", "!", "?")

    /** Apostrophe key: the hyphen comes first (peut-être, est-ce...), right next to the apostrophe. */
    val APOSTROPHE = listOf("-", "’", "‘", "«", "»", "\"")

    val DOMAINS = listOf(".fr", ".org", ".net", ".eu", ".io", ".be")
    val EMAIL_AT = listOf("_", "-", "+", ".")
    val URL_SLASH = listOf(":", "-", "_", "?", "=", "&", "#")
}
