package dev.kiborde.settings.data

import java.io.File

/** Deletion of locally stored personal data. Pure file operations, no Android dependency. */
object PrivacyCleaner {

    /**
     * Deletes every file in `filesDir/engine/` whose name starts with `history` (learned
     * unigrams / bigrams). Returns the number of deleted files. The personal dictionary,
     * blacklist and shortcuts are intentionally kept: they are explicit user data.
     */
    fun clearLearnedData(filesDir: File): Int =
        UserDictionaryRepository.engineDir(filesDir).listFiles { f -> f.name.startsWith("history") }
            .orEmpty().count { it.deleteRecursively() }

    /** Deletes the clipboard history files (`filesDir/clipboard*`). Returns the number of deletions. */
    fun clearClipboardHistory(filesDir: File): Int =
        filesDir.listFiles { f -> f.name.startsWith("clipboard") }.orEmpty().count { it.deleteRecursively() }
}
