package dev.kiborde.settings.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Small file helpers shared by the settings repositories. */
internal object AtomicFiles {

    /** Writes [text] as UTF-8 to a temporary sibling then atomically renames it over [target]. */
    fun writeText(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Lines of [file] (UTF-8), or an empty list if it does not exist. */
    fun readLines(file: File): List<String> =
        if (file.isFile) file.readLines(Charsets.UTF_8) else emptyList()
}
