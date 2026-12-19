package dev.kiborde.settings.data

import dev.kiborde.engine.EngineFiles
import java.io.File

/** Deletion of locally stored personal data. Pure file operations, no Android dependency. */
object PrivacyCleaner {

    /**
     * Deletes the files learned from typing ([EngineFiles.LEARNED]: word history, undone
     * corrections, tap positions) from `filesDir/engine/`. Returns the number of deleted files.
     * The personal dictionary, blacklist and shortcuts are intentionally kept: they are explicit
     * user data. The running keyboard must also be told (`Prefs.learnedDataVersion`).
     */
    fun clearLearnedData(filesDir: File): Int {
        val dir = UserDictionaryRepository.engineDir(filesDir)
        return EngineFiles.LEARNED.count { File(dir, it).delete() }
    }

    /** Deletes the clipboard history files (`filesDir/clipboard*`). Returns the number of deletions. */
    fun clearClipboardHistory(filesDir: File): Int =
        filesDir.listFiles { f -> f.name.startsWith("clipboard") }.orEmpty().count { it.deleteRecursively() }
}
