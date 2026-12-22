package dev.kiborde.ime

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Exploration tool, skipped unless KIBORDE_PROBE names a file: types each of its lines in a new
 * message and writes what the keyboard produced next to it (`<file>.out`).
 */
class TypingProbeTest {
    @Test
    fun probe() {
        val path = System.getenv("KIBORDE_PROBE")
        assumeTrue("KIBORDE_PROBE not set", !path.isNullOrBlank() && RealTyping.available)
        val typing = RealTyping()
        File("$path.out").printWriter().use { out ->
            for (line in File(path!!).readLines()) {
                if (line.isBlank() || line.startsWith("#")) { out.println(line); continue }
                val result = typing.message(line).replace("\n", "⏎")
                val changed = !result.trim().equals(line.trim(), ignoreCase = true)
                out.println(if (changed) "~ $line\n  $result" else "= $result")
            }
        }
    }
}
