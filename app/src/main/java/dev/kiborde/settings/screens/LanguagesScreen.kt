package dev.kiborde.settings.screens

import androidx.compose.runtime.Composable
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.ExplainedRadioGroup
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.SwitchRow
import dev.kiborde.settings.ui.csv
import dev.kiborde.settings.ui.observed

private val Layouts = listOf(
    Triple("fr_azerty", "AZERTY", "La disposition française classique."),
    Triple("fr_bepo", "BÉPO", "Disposition ergonomique française : accents et ponctuation directement accessibles."),
    Triple("fr_qwerty", "QWERTY (français)", "Lettres QWERTY avec accès aux accents français en appui long."),
    Triple("en_qwerty", "QWERTY (anglais)", "La disposition anglo-saxonne."),
    Triple("de_qwertz", "QWERTZ (allemand)", "Disposition allemande, avec ä ö ü ß."),
)

@Composable
fun LanguagesScreen(prefs: Prefs, onBack: () -> Unit) {
    val layout = prefs::layout.observed(prefs)
    val languages = prefs::languages.observed(prefs).csv()

    SettingsPage("Langues et dispositions", onBack) {
        SectionHeader("Disposition des touches")
        ExplainedRadioGroup(Layouts, layout, { prefs.layout = it })
        BoolPrefRow(
            prefs, prefs::numberRow, "Rangée de chiffres",
            "Affiche en permanence les chiffres 1 à 0 au-dessus des lettres.",
        )

        SectionHeader("Langues de frappe")
        InfoCard(
            "La frappe multilingue permet de mélanger plusieurs langues dans le même texte : " +
                "les suggestions et la correction utilisent les dictionnaires de toutes les langues cochées.",
        )
        fun toggle(code: String, on: Boolean) {
            val next = (if (on) (languages + code).distinct() else languages - code)
            if (next.isNotEmpty()) prefs.languages = listOf("fr", "en").filter { it in next }.joinToString(",")
        }
        SwitchRow("Français", "fr" in languages, { toggle("fr", it) }, summary = "Dictionnaire principal, optimisé pour le français.", enabled = !("fr" in languages && languages.size == 1))
        SwitchRow("Anglais", "en" in languages, { toggle("en", it) }, summary = "Pour écrire en anglais sans changer de clavier.", enabled = !("en" in languages && languages.size == 1))
    }
}
