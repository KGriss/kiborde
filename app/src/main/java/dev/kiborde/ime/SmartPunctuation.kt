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

    /** French typography (setting): narrow no-break space before these. */
    private const val NO_BREAK_SPACED = "?!;:"

    fun absorbsAutoSpace(c: Char) = c in ABSORB_AUTO_SPACE
    fun wantsSpaceAfter(c: Char) = c in AUTO_SPACE_AFTER
    fun isStuckToWord(c: Char) = c in STUCK
    fun isSpacedInFrench(c: Char) = c in SPACED
    fun wantsNoBreakSpace(c: Char) = c in NO_BREAK_SPACED

    /** "Quoi ?!": a space goes before the first mark only, and never after an opening one. */
    fun needsSpaceBefore(previous: Char?): Boolean =
        previous != null && previous != '\n' && !TextHelpers.isSpace(previous) && previous !in SPACED && previous !in OPENING
}
