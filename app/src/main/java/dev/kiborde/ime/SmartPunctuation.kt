package dev.kiborde.ime

/**
 * Spacing rules around punctuation, as pure functions of the text (see [InputLogic] for when they
 * apply): never in passwords, codes, addresses and other fields without [FieldConfig.smartTyping].
 */
object SmartPunctuation {

    /** Marks that pull back the space added automatically before them ("mot ." -> "mot. "). */
    private const val ABSORB_AUTO_SPACE = ".,!?:;)]}»…"

    /** Marks followed by an automatic space when the user asked for it. */
    private const val AUTO_SPACE_AFTER = ".,!?:;…"

    /** Marks always stuck to the word before them. */
    private const val STUCK = ",."

    /** French: a space before these, except after another one of them. */
    private const val SPACED = "?!"
    private const val OPENING = "([{«¿¡"

    /** Ends of a smiley right after its eyes: ":)", ";/", ":-)", ":*"... */
    private const val SMILEY_MOUTHS = ")(/|\\*-[]<>$"
    private const val SMILEY_LETTERS = "DpPoOsSxXc"

    /** French: the space before these is meant ("Exemple : oui", "mot ;)"), even an automatic one. */
    private const val KEEPS_SPACE_IN_FRENCH = ":;"

    /** French typography (setting): narrow no-break space before these. */
    private const val NO_BREAK_SPACED = "?!;:"

    private val TOP_LEVEL_DOMAINS = setOf("com", "fr", "org", "net", "io", "eu", "be", "ch", "ca", "gouv", "info", "tv", "gg", "app", "dev")
    private val DOMAIN_ENDS = setOf("com", "fr", "org", "net", "io", "gouv")


    /** [previous]: what the automatic space follows ("::" stays whole). */
    fun absorbsAutoSpace(c: Char, previous: Char?, french: Boolean): Boolean =
        c in ABSORB_AUTO_SPACE && !(french && c in KEEPS_SPACE_IN_FRENCH && !isSmileyEyes(previous))

    fun wantsSpaceAfter(c: Char) = c in AUTO_SPACE_AFTER
    fun isStuckToWord(c: Char) = c in STUCK
    fun isSpacedInFrench(c: Char) = c in SPACED
    fun wantsNoBreakSpace(c: Char) = c in NO_BREAK_SPACED

    /** Eyes of a smiley: ":" or ";" (then an automatic space may have to go). */
    fun isSmileyEyes(c: Char?) = c == ':' || c == ';'
    fun isSmileyMouth(c: Char) = c in SMILEY_MOUTHS
    /** ":D", ":p": a smiley as long as no other letter follows ("Exemple: pomme"). */
    fun isSmileyLetter(c: Char) = c in SMILEY_LETTERS

    /** "Quoi ?!": a space goes before the first mark only, and never after an opening one. */
    fun needsSpaceBefore(previous: Char?): Boolean =
        previous != null && previous != '\n' && !TextHelpers.isSpace(previous) && previous !in SPACED && previous !in OPENING

    /**
     * "exemple. Com": the end of a web address, typed after an automatic space. Only those that are
     * not the start of a sentence ("Ca va", "Info", "Dev").
     */
    fun endsDomain(word: String) = word.lowercase() in DOMAIN_ENDS

    /**
     * [token] (the text glued to the cursor) is the beginning of a web or e-mail address, where
     * [mark] is not punctuation: "https" + ":", "www.exemple" + ".", "moi@exemple" + ".",
     * "exemple.fr/page" + "?".
     */
    fun isInsideAddress(token: String, mark: Char): Boolean {
        if (token.isEmpty()) return false
        val t = token.lowercase()
        return when {
            mark == ':' && (t == "http" || t == "https" || t == "mailto") -> true
            "://" in t || t == "www" || t.startsWith("www.") -> mark in ".:?;,!"
            '@' in t && t.first() != '@' -> mark in ".:"
            '/' in t && hasDomain(t.substringBefore('/')) -> true
            else -> false
        }
    }

    private fun hasDomain(host: String): Boolean = '.' in host && host.substringAfterLast('.') in TOP_LEVEL_DOMAINS
}
