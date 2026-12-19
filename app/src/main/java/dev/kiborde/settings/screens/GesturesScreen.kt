package dev.kiborde.settings.screens

import androidx.compose.runtime.Composable
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.observed

@Composable
fun GesturesScreen(prefs: Prefs, onBack: () -> Unit) {
    val gesture = prefs::gestureTyping.observed(prefs)
    SettingsPage("Gestes", onBack) {
        SectionHeader("Saisie gestuelle")
        BoolPrefRow(prefs, prefs::gestureTyping, "Saisie gestuelle", "Glissez le doigt de lettre en lettre pour écrire un mot sans lever le doigt.")
        BoolPrefRow(prefs, prefs::gestureTrail, "Afficher la trace", "Dessine le tracé du doigt pendant le geste.", enabled = gesture)

        SectionHeader("Raccourcis de frappe")
        BoolPrefRow(prefs, prefs::spaceSwipeCursor, "Curseur sur la barre d'espace", "Glissez horizontalement sur la barre d'espace pour déplacer le curseur.")
        BoolPrefRow(prefs, prefs::backspaceSwipeDelete, "Effacement par glissement", "Glissez vers la gauche sur la touche retour arrière pour effacer plusieurs mots d'un coup.")
    }
}
