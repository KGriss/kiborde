package dev.kiborde.engine.user

import dev.kiborde.engine.EngineFiles
import dev.kiborde.engine.spatial.TouchAdaptation
import java.io.File

/**
 * The user's files in the engine's data directory:
 *  - `user_words.txt`: personal dictionary, one word per line (editable by the settings screen);
 *  - `blacklist.txt`: words never suggested, one per line;
 *  - `shortcuts.tsv`: `abbreviation \t expansion`;
 *  - `learned_history.tsv`: private learned history ([LearnedHistory]);
 *  - `touch_offsets.tsv`: where the user taps each key ([TouchAdaptation]).
 */
internal class UserData(private val dir: File) {
    val history = LearnedHistory()
    val touch = TouchAdaptation()

    var userWords: Set<String> = emptySet()
        private set
    var blacklist: Set<String> = emptySet()
        private set
    var shortcuts: Map<String, String> = emptyMap()
        private set

    private var historyDirty = false
    /** lastModified of the learned files when last read or written (detects external changes). */
    private var historyStamp = 0L
    private var touchStamp = 0L

    private val userWordsFile get() = File(dir, USER_WORDS)
    private val blacklistFile get() = File(dir, BLACKLIST)
    private val shortcutsFile get() = File(dir, SHORTCUTS)
    private val historyFile get() = File(dir, HISTORY)
    private val touchFile get() = File(dir, TOUCH)

    /** Loads everything (missing files are empty). */
    fun load() {
        reloadEditableFiles()
        reloadLearnedFiles()
    }

    private fun reloadLearnedFiles() {
        runCatching { history.load(historyFile) }
        runCatching { touch.load(touchFile) }
        historyDirty = false
        historyStamp = historyFile.lastModified()
        touchStamp = touchFile.lastModified()
    }

    /**
     * Reloads the learned files if something else replaced them (a restored backup). Returns
     * true when they were reloaded.
     */
    fun reloadLearnedFilesIfChanged(): Boolean {
        if (historyFile.lastModified() == historyStamp && touchFile.lastModified() == touchStamp) return false
        reloadLearnedFiles()
        return true
    }

    /** Forgets everything learned from typing, in memory and on disk. */
    fun clearLearned() {
        history.clear()
        touch.clear()
        for (f in listOf(historyFile, touchFile)) f.delete()
        historyDirty = false
        historyStamp = 0L
        touchStamp = 0L
    }

    /** Reloads the files the settings screen may edit. */
    fun reloadEditableFiles() {
        userWords = AtomicFiles.readLines(userWordsFile).toCollection(LinkedHashSet())
        blacklist = AtomicFiles.readLines(blacklistFile).map { it.lowercase() }.toHashSet()
        shortcuts = AtomicFiles.readLines(shortcutsFile).mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0 || tab == line.length - 1) null else line.substring(0, tab).trim() to line.substring(tab + 1).trim()
        }.toMap()
    }

    fun addUserWord(word: String) {
        userWords = userWords + word
        if (word.lowercase() in blacklist) {
            blacklist = blacklist - word.lowercase()
            writeLines(blacklistFile, blacklist)
        }
        writeLines(userWordsFile, userWords)
    }

    fun blacklistWord(word: String) {
        blacklist = blacklist + word.lowercase()
        writeLines(blacklistFile, blacklist)
        val remaining = userWords.filterTo(LinkedHashSet()) { !it.equals(word, ignoreCase = true) }
        if (remaining.size != userWords.size) {
            userWords = remaining
            writeLines(userWordsFile, userWords)
        }
        history.forget(word)
        historyDirty = true
    }

    fun markHistoryDirty() { historyDirty = true }

    /** Persists the learned history if it changed. */
    fun flush() {
        if (touch.dirty) runCatching { touch.save(touchFile); touchStamp = touchFile.lastModified() }
        if (!historyDirty) return
        history.save(historyFile)
        historyStamp = historyFile.lastModified()
        historyDirty = false
    }

    private fun writeLines(file: File, lines: Collection<String>) =
        AtomicFiles.write(file) { w -> lines.forEach { w.write(it); w.write("\n") } }

    companion object {
        const val USER_WORDS = EngineFiles.USER_WORDS
        const val BLACKLIST = EngineFiles.BLACKLIST
        const val SHORTCUTS = EngineFiles.SHORTCUTS
        const val HISTORY = EngineFiles.HISTORY
        const val TOUCH = EngineFiles.TOUCH
    }
}
