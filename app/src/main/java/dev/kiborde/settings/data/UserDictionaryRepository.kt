package dev.kiborde.settings.data

import dev.kiborde.engine.EngineFiles
import java.io.File
import java.text.Collator
import java.util.Locale

/** A text expansion: typing [abbreviation] proposes [expansion]. */
data class Shortcut(val abbreviation: String, val expansion: String)

/**
 * Reads and writes the user files the suggestion engine loads from `filesDir/engine/`:
 *
 * - `user_words.txt`: one word per line (personal dictionary),
 * - `blacklist.txt`: one word per line (never suggested),
 * - `shortcuts.tsv`: `abbr<TAB>expansion` per line.
 *
 * All files are UTF-8 and written atomically. [onChanged] is invoked after every successful
 * write so that the caller can notify the IME (bump of the `user_dict_version` preference).
 * Items are exposed sorted alphabetically (French collation, accent- and case-insensitive).
 */
class UserDictionaryRepository(
    private val engineDir: File,
    private val onChanged: () -> Unit = {},
) {
    private val wordsFile get() = File(engineDir, WORDS_FILE)
    private val blacklistFile get() = File(engineDir, BLACKLIST_FILE)
    private val shortcutsFile get() = File(engineDir, SHORTCUTS_FILE)

    private val collator: Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.SECONDARY }

    // ------------------------------------------------------------------ words

    fun words(): List<String> = readWordList(wordsFile)

    /** Adds [word] (trimmed). Returns false if it is invalid or already present. */
    fun addWord(word: String): Boolean {
        // A word cannot be both known and refused: the last choice wins.
        readWordList(blacklistFile).filter { sameWord(it, word) }.forEach(::removeBlacklisted)
        return addTo(wordsFile, word)
    }

    fun removeWord(word: String) = removeFrom(wordsFile, word)

    /** Replaces [old] by [new]. Returns false if [new] is invalid or collides with another entry. */
    fun editWord(old: String, new: String): Boolean {
        if (!editIn(wordsFile, old, new)) return false
        readWordList(blacklistFile).filter { sameWord(it, new) }.forEach(::removeBlacklisted)
        return true
    }

    // ------------------------------------------------------------------ blacklist

    fun blacklist(): List<String> = readWordList(blacklistFile)

    fun addBlacklisted(word: String): Boolean {
        if (sanitize(word).isEmpty() || readWordList(blacklistFile).any { sameWord(it, word) }) return false
        words().filter { sameWord(it, word) }.forEach(::removeWord)
        return addTo(blacklistFile, word)
    }

    fun removeBlacklisted(word: String) = removeFrom(blacklistFile, word)

    fun editBlacklisted(old: String, new: String): Boolean {
        if (!editIn(blacklistFile, old, new)) return false
        words().filter { sameWord(it, new) }.forEach(::removeWord)
        return true
    }

    // ------------------------------------------------------------------ shortcuts

    fun shortcuts(): List<Shortcut> = readShortcuts().sortedWith { a, b -> collator.compare(a.abbreviation, b.abbreviation) }

    /** Adds or replaces the shortcut with the same abbreviation. Returns false if invalid. */
    fun putShortcut(abbreviation: String, expansion: String, replacing: String? = null): Boolean {
        val abbr = sanitize(abbreviation)
        val exp = sanitize(expansion)
        if (abbr.isEmpty() || exp.isEmpty() || !isTypeable(abbr)) return false
        // The engine ignores the case of abbreviations: so must the list.
        val list = readShortcuts().filterNot { sameWord(it.abbreviation, abbr) || it.abbreviation == replacing }
        writeShortcuts(list + Shortcut(abbr, exp))
        return true
    }

    fun removeShortcut(abbreviation: String) {
        writeShortcuts(readShortcuts().filterNot { it.abbreviation == abbreviation })
    }

    // ------------------------------------------------------------------ internals

    /** The keyboard reads an abbreviation as one word: a letter, then letters, digits, - or '. */
    private fun isTypeable(abbr: String) = abbr[0].isLetter() && abbr.all { it.isLetterOrDigit() || it in "-'’" }

    private fun sameWord(a: String, b: String): Boolean = wordKey(a) == wordKey(b)
    private fun wordKey(s: String) = sanitize(s).replace('’', '\'').lowercase()

    private fun readWordList(file: File): List<String> =
        AtomicFiles.readLines(file).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .sortedWith { a, b -> collator.compare(a, b).let { if (it != 0) it else a.compareTo(b) } }

    private fun addTo(file: File, word: String): Boolean {
        val w = sanitize(word)
        if (w.isEmpty()) return false
        val list = readWordList(file)
        if (w in list) return false
        writeWordList(file, list + w)
        return true
    }

    private fun removeFrom(file: File, word: String) {
        val list = readWordList(file)
        if (word in list) writeWordList(file, list - word)
    }

    private fun editIn(file: File, old: String, new: String): Boolean {
        val w = sanitize(new)
        if (w.isEmpty()) return false
        val list = readWordList(file)
        if (w != old && w in list) return false
        writeWordList(file, list.filterNot { it == old } + w)
        return true
    }

    private fun writeWordList(file: File, words: List<String>) {
        val sorted = words.distinct().sortedWith { a, b -> collator.compare(a, b).let { if (it != 0) it else a.compareTo(b) } }
        AtomicFiles.writeText(file, sorted.joinToString("\n", postfix = if (sorted.isEmpty()) "" else "\n"))
        onChanged()
    }

    private fun readShortcuts(): List<Shortcut> =
        AtomicFiles.readLines(shortcutsFile).mapNotNull { line ->
            val i = line.indexOf('\t')
            if (i <= 0) return@mapNotNull null
            val abbr = line.substring(0, i).trim()
            val exp = line.substring(i + 1).trim()
            if (abbr.isEmpty() || exp.isEmpty()) null else Shortcut(abbr, exp)
        }.distinctBy { it.abbreviation }

    private fun writeShortcuts(list: List<Shortcut>) {
        val sorted = list.sortedWith { a, b -> collator.compare(a.abbreviation, b.abbreviation) }
        AtomicFiles.writeText(
            shortcutsFile,
            sorted.joinToString("\n", postfix = if (sorted.isEmpty()) "" else "\n") { "${it.abbreviation}\t${it.expansion}" },
        )
        onChanged()
    }

    /** Trims and neutralises characters that would corrupt the line-based file formats. */
    private fun sanitize(s: String): String = s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim()

    companion object {
        const val ENGINE_DIR = "engine"
        const val WORDS_FILE = EngineFiles.USER_WORDS
        const val BLACKLIST_FILE = EngineFiles.BLACKLIST
        const val SHORTCUTS_FILE = EngineFiles.SHORTCUTS

        fun engineDir(filesDir: File) = File(filesDir, ENGINE_DIR)
    }
}
