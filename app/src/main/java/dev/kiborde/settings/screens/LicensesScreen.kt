package dev.kiborde.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kiborde.R
import dev.kiborde.settings.ui.SettingsPage

/** One line of the (very small subset of) Markdown used by `res/raw/licenses.md`. */
internal sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
}

/** Parses `#`/`##` headings, `- ` bullets and paragraphs; blank lines are separators. */
internal fun parseMarkdown(source: String): List<MdBlock> = source.lines().mapNotNull { raw ->
    val line = raw.trimEnd()
    when {
        line.isBlank() -> null
        line.startsWith("## ") -> MdBlock.Heading(2, line.removePrefix("## "))
        line.startsWith("# ") -> MdBlock.Heading(1, line.removePrefix("# "))
        line.startsWith("- ") -> MdBlock.Bullet(line.removePrefix("- "))
        else -> MdBlock.Paragraph(line)
    }
}

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val blocks = remember {
        parseMarkdown(context.resources.openRawResource(R.raw.licenses).bufferedReader(Charsets.UTF_8).use { it.readText() })
    }
    SettingsPage("Licences et sources de données", onBack) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            blocks.forEach { b ->
                when (b) {
                    is MdBlock.Heading -> Text(
                        b.text,
                        style = if (b.level == 1) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                        color = if (b.level == 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = if (b.level == 1) 20.dp else 12.dp, bottom = 4.dp),
                    )
                    is MdBlock.Bullet -> Text("•  ${b.text}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                    is MdBlock.Paragraph -> Text(b.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
    }
}
