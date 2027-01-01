package dev.kiborde.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.ui.graphics.vector.ImageVector

/** Screens of the settings application. Every screen is one level below [Home] (except [Licenses]). */
enum class SettingsRoute(
    val title: String,
    val summary: String = "",
    val icon: ImageVector? = null,
    val parent: SettingsRoute? = null,
) {
    Home("Kiborde"),
    Languages("Langues et dispositions", "AZERTY, BÉPO, QWERTY, langues, rangée de chiffres", Icons.Outlined.Language, Home),
    Typing("Saisie et correction", "Autocorrection, suggestions, typographie française", Icons.Outlined.Spellcheck, Home),
    Appearance("Apparence", "Thèmes, taille, mode une main", Icons.Outlined.Palette, Home),
    Feedback("Son et vibration", "Retour haptique, sons, appui long", Icons.Outlined.Vibration, Home),
    Gestures("Gestes", "Saisie gestuelle, curseur sur la barre d'espace", Icons.Outlined.Gesture, Home),
    Toolbar("Barre d'outils", "Choisir et ordonner les raccourcis", Icons.Outlined.ViewModule, Home),
    Clipboard("Presse-papiers", "Historique et durée de conservation", Icons.Outlined.ContentPaste, Home),
    Extras("Traducteur, images et navigateur", "Fournisseurs et moteur de recherche", Icons.Outlined.Translate, Home),
    Dictionary("Dictionnaire personnel", "Mots, liste noire et raccourcis de texte", Icons.AutoMirrored.Outlined.MenuBook, Home),
    Privacy("Confidentialité", "Données locales, mode incognito, effacement", Icons.Outlined.Lock, Home),
    Backup("Sauvegarde", "Exporter et importer vos réglages", Icons.Outlined.Backup, Home),
    About("À propos", "Version, licences, code source", Icons.Outlined.Info, Home),
    Licenses("Licences et sources de données", parent = About),
    ;

    companion object {
        /** Entries of the home screen, in order. */
        val sections = listOf(Languages, Typing, Appearance, Feedback, Gestures, Toolbar, Clipboard, Extras, Dictionary, Privacy, Backup, About)
    }
}
