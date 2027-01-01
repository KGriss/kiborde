package dev.kiborde.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.csv
import dev.kiborde.settings.ui.observed

private data class ToolbarItem(val id: String, val label: String, val icon: ImageVector)

/** Items the toolbar can show: ids are [dev.kiborde.panel.PanelId] names, plus VOICE (an action). */
private val AllItems = listOf(
    ToolbarItem("EMOJI", "Emoji", Icons.Outlined.EmojiEmotions),
    ToolbarItem("CLIPBOARD", "Presse-papiers", Icons.Outlined.ContentPaste),
    ToolbarItem("TRANSLATE", "Traducteur", Icons.Outlined.Translate),
    ToolbarItem("IMAGES", "Recherche d'images", Icons.Outlined.ImageSearch),
    ToolbarItem("BROWSER", "Navigateur", Icons.Outlined.Language),
    ToolbarItem("TEXT_EDIT", "Édition de texte", Icons.Outlined.TextFields),
    ToolbarItem("KAOMOJI", "Kaomoji", Icons.Outlined.SentimentSatisfied),
    ToolbarItem("VOICE", "Dictée vocale", Icons.Outlined.Mic),
)

/** Pure list helpers, kept apart from the UI. */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices) return this
    return toMutableList().also { it.add(to, it.removeAt(from)) }
}

@Composable
fun ToolbarScreen(prefs: Prefs, onBack: () -> Unit) {
    val known = AllItems.map { it.id }.toSet()
    val enabled = prefs::toolbarItems.observed(prefs).csv().filter { it in known }.distinct()
    val available = AllItems.filter { it.id !in enabled }
    fun save(list: List<String>) { prefs.toolbarItems = list.joinToString(",") }

    SettingsPage("Barre d'outils", onBack) {
        InfoCard("La petite flèche à gauche des suggestions ouvre la barre d'outils. Choisissez ses raccourcis et leur ordre.")
        BoolPrefRow(prefs, prefs::voiceInput, "Dictée vocale", "Autorise la saisie par la voix (micro du clavier).")

        SectionHeader("Affichés")
        if (enabled.isEmpty()) {
            Text("Aucun raccourci.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        enabled.forEachIndexed { index, id ->
            val item = AllItems.first { it.id == id }
            ItemRow(item) {
                IconButton(onClick = { save(enabled.moved(index, index - 1)) }, enabled = index > 0) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Monter")
                }
                IconButton(onClick = { save(enabled.moved(index, index + 1)) }, enabled = index < enabled.lastIndex) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = "Descendre")
                }
                IconButton(onClick = { save(enabled - id) }) { Icon(Icons.Filled.Close, contentDescription = "Retirer") }
            }
        }

        if (available.isNotEmpty()) {
            SectionHeader("Disponibles")
            available.forEach { item ->
                ItemRow(item) {
                    IconButton(onClick = { save(enabled + item.id) }) { Icon(Icons.Filled.Add, contentDescription = "Ajouter") }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: ToolbarItem, actions: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Text(item.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        actions()
    }
}
