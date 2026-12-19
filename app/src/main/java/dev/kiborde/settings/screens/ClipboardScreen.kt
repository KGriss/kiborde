package dev.kiborde.settings.screens

import androidx.compose.runtime.Composable
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.IntChoicePrefRow
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.observed

/** Retention choices in minutes. "Toujours" is stored as [Int.MAX_VALUE] (never purged). */
private val Retentions = listOf(
    60 to "1 heure",
    60 * 24 to "1 jour",
    60 * 24 * 7 to "1 semaine",
    Int.MAX_VALUE to "Toujours",
)

@Composable
fun ClipboardScreen(prefs: Prefs, onBack: () -> Unit) {
    val history = prefs::clipboardHistory.observed(prefs)
    SettingsPage("Presse-papiers", onBack) {
        SectionHeader("Historique")
        BoolPrefRow(prefs, prefs::clipboardHistory, "Historique du presse-papiers", "Garde les textes copiés pour les recoller depuis le clavier.")
        IntChoicePrefRow(prefs, prefs::clipboardRetentionMinutes, "Durée de conservation", Retentions, enabled = history)
        InfoCard("Les éléments épinglés ne sont jamais supprimés automatiquement.")

        SectionHeader("Suggestion")
        BoolPrefRow(prefs, prefs::clipboardSuggestion, "Proposer le texte copié", "Affiche une pastille dans la barre de suggestions juste après une copie.")
    }
}
