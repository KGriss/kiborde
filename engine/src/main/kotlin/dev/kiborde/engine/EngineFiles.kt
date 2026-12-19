package dev.kiborde.engine

/** Names of the files the engine keeps in its user-data directory. */
object EngineFiles {
    /** Personal dictionary, one word per line (editable by the settings screen). */
    const val USER_WORDS = "user_words.txt"
    /** Words never suggested, one per line. */
    const val BLACKLIST = "blacklist.txt"
    /** `abbreviation \t expansion` lines. */
    const val SHORTCUTS = "shortcuts.tsv"
    /** Learned words and word pairs, undone corrections. */
    const val HISTORY = "learned_history.tsv"
    /** Where the user taps each key. */
    const val TOUCH = "touch_offsets.tsv"

    /** Files written by the user (kept when learned data is cleared). */
    val EDITABLE = listOf(USER_WORDS, BLACKLIST, SHORTCUTS)
    /** Files learned from typing (cleared by "clear learned data", optional in backups). */
    val LEARNED = listOf(HISTORY, TOUCH)
}
