package dev.kiborde.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.ChoiceRow
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.StringChoicePrefRow
import dev.kiborde.settings.ui.TextFieldRow
import dev.kiborde.settings.ui.csv
import dev.kiborde.settings.ui.observed

private val Providers = listOf(
    "mymemory" to "MyMemory (par défaut, sans clé)",
    "libretranslate" to "LibreTranslate",
    "lingva" to "Lingva Translate",
)

private val Languages = listOf(
    "fr" to "Français", "en" to "Anglais", "es" to "Espagnol", "de" to "Allemand", "it" to "Italien",
    "pt" to "Portugais", "nl" to "Néerlandais", "ar" to "Arabe", "zh" to "Chinois", "ja" to "Japonais",
    "ko" to "Coréen", "ru" to "Russe", "tr" to "Turc", "pl" to "Polonais", "uk" to "Ukrainien",
    "sv" to "Suédois", "da" to "Danois", "fi" to "Finnois", "no" to "Norvégien", "cs" to "Tchèque",
    "hu" to "Hongrois", "ro" to "Roumain", "el" to "Grec", "he" to "Hébreu", "hi" to "Hindi",
    "vi" to "Vietnamien", "id" to "Indonésien", "ca" to "Catalan",
)

private val SearchEngines = listOf(
    "https://duckduckgo.com/?q=%s" to "DuckDuckGo",
    "https://www.google.com/search?q=%s" to "Google",
    "https://www.qwant.com/?q=%s" to "Qwant",
    "https://www.ecosia.org/search?q=%s" to "Ecosia",
    "https://www.startpage.com/do/search?q=%s" to "Startpage",
)
private const val CUSTOM_ENGINE = "custom"

@Composable
fun ExtrasScreen(prefs: Prefs, onBack: () -> Unit) {
    val provider = prefs::translatorProvider.observed(prefs)
    SettingsPage("Traducteur, mèmes et navigateur", onBack) {
        InfoCard("Ces fonctions utilisent Internet uniquement quand vous les ouvrez et lancez une action (traduire, chercher un mème, charger une page).")

        SectionHeader("Traducteur")
        StringChoicePrefRow(prefs, prefs::translatorProvider, "Fournisseur", Providers)
        if (provider == "libretranslate") {
            TextFieldRow(prefs, prefs::libreTranslateUrl, "Adresse du serveur LibreTranslate", placeholder = "https://libretranslate.com", keyboardType = KeyboardType.Uri)
            TextFieldRow(prefs, prefs::libreTranslateApiKey, "Clé d'API (facultative)", password = true)
        }
        StringChoicePrefRow(prefs, prefs::translatorSourceLang, "Langue source par défaut", Languages)
        StringChoicePrefRow(prefs, prefs::translatorTargetLang, "Langue cible par défaut", Languages)

        SectionHeader("Mini-navigateur")
        SearchEngineSection(prefs)

        SectionHeader("Banque de mèmes")
        InfoCard("Modèles : Imgflip et Memegen. Fil du jour et recherche : plusieurs communautés Lemmy, et les subreddits ci-dessous.")
        SubredditsSection(prefs)
    }
}

@Composable
private fun SearchEngineSection(prefs: Prefs) {
    val url = prefs::browserSearchEngine.observed(prefs)
    var customMode by rememberSaveable { mutableStateOf(false) }
    val isPreset = SearchEngines.any { it.first == url }
    val selected = if (customMode || !isPreset) CUSTOM_ENGINE else url
    ChoiceRow(
        "Moteur de recherche",
        SearchEngines + (CUSTOM_ENGINE to "Personnalisé"),
        selected,
        onSelect = {
            if (it == CUSTOM_ENGINE) customMode = true else { customMode = false; prefs.browserSearchEngine = it }
        },
    )
    if (selected == CUSTOM_ENGINE) {
        TextFieldRow(
            prefs, prefs::browserSearchEngine, "Adresse de recherche",
            placeholder = "https://exemple.org/?q=%s",
            supporting = if ("%s" in url) "%s sera remplacé par la recherche." else "L'adresse doit contenir %s à l'endroit de la recherche.",
            keyboardType = KeyboardType.Uri,
        )
    }
}

private val SubredditRegex = Regex("^[A-Za-z0-9_]{2,21}$")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubredditsSection(prefs: Prefs) {
    val subs = prefs::memeSubreddits.observed(prefs).csv()
    var input by rememberSaveable { mutableStateOf("") }
    fun save(list: List<String>) { prefs.memeSubreddits = list.joinToString(",") }
    fun add() {
        val name = input.trim().removePrefix("/").removePrefix("r/").trim()
        if (SubredditRegex.matches(name) && subs.none { it.equals(name, ignoreCase = true) }) {
            save(subs + name); input = ""
        }
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        subs.forEach { s ->
            InputChip(
                selected = false, onClick = { save(subs - s) },
                label = { Text("r/$s") },
                trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Retirer r/$s") },
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input, onValueChange = { input = it }, singleLine = true,
            label = { Text("Ajouter un subreddit") }, prefix = { Text("r/") },
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = ::add) { Icon(Icons.Filled.Add, contentDescription = "Ajouter") }
    }
    TextButton(onClick = { prefs.memeSubreddits = Prefs.DEFAULT_MEME_SUBREDDITS }, Modifier.padding(horizontal = 8.dp)) {
        Text("Rétablir la liste par défaut")
    }
}
