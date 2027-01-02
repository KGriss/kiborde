package dev.kiborde.settings.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import dev.kiborde.feature.translate.Languages
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.ChoiceRow
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.StringChoicePrefRow
import dev.kiborde.settings.ui.TextFieldRow
import dev.kiborde.settings.ui.observed

private val Providers = listOf(
    "mymemory" to "MyMemory (par défaut, sans clé)",
    "libretranslate" to "LibreTranslate",
    "lingva" to "Lingva Translate",
)

private val TargetLanguages = Languages.all.map { it.code to it.name }
private val SourceLanguages = listOf(Languages.AUTO.code to Languages.AUTO.name) + TargetLanguages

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
    SettingsPage("Traducteur, images et navigateur", onBack) {
        InfoCard("Ces fonctions utilisent Internet uniquement quand vous les ouvrez et lancez une action (traduire, chercher une image, charger une page).")

        SectionHeader("Traducteur")
        StringChoicePrefRow(prefs, prefs::translatorProvider, "Fournisseur", Providers)
        InfoCard(
            if (provider == "libretranslate") "Vos textes ne sont envoyés qu'à ce serveur."
            else "MyMemory et Lingva sont des services publics gratuits. Si l'un ne répond pas, le texte est envoyé à l'autre.",
        )
        if (provider == "libretranslate") {
            TextFieldRow(prefs, prefs::libreTranslateUrl, "Adresse du serveur LibreTranslate", placeholder = "https://libretranslate.com", keyboardType = KeyboardType.Uri)
            TextFieldRow(prefs, prefs::libreTranslateApiKey, "Clé d'API (facultative)", password = true)
        }
        StringChoicePrefRow(prefs, prefs::translatorSourceLang, "Langue source par défaut", SourceLanguages)
        StringChoicePrefRow(prefs, prefs::translatorTargetLang, "Langue cible par défaut", TargetLanguages)

        SectionHeader("Mini-navigateur")
        SearchEngineSection(prefs)

        SectionHeader("Recherche d'images")
        InfoCard("Les images viennent de Bing, ou d'Openverse (images libres) quand Bing ne répond pas. Touchez une image pour la voir en grand, puis « Envoyer ».")
        BoolPrefRow(
            prefs, prefs::gifsOnMobileData, "Animer les GIF en données mobiles",
            "Dans la grille de résultats. Un écran de GIF pèse environ 20 Mo. En Wi-Fi, ils sont toujours animés.",
        )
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
