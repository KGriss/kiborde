package dev.kiborde.engine.user

import java.io.File
import java.io.FileOutputStream
import java.io.Writer

/** Crash-safe file writes: write a temporary file, fsync it, then rename it over the target. */
internal object AtomicFiles {

    fun write(file: File, block: (Writer) -> Unit) {
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { fos ->
            val writer = fos.writer(Charsets.UTF_8).buffered()
            block(writer)
            writer.flush()
            fos.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            // Some file systems refuse to rename over an existing file.
            file.delete()
            check(tmp.renameTo(file)) { "cannot replace $file" }
        }
    }

    /** Non-empty, non-comment lines of [file] (empty if it does not exist). */
    fun readLines(file: File): List<String> =
        if (!file.exists()) emptyList()
        else file.readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
}
