package dev.kiborde.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.ExplainedRadioGroup
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.observed

private val Strengths = listOf(
    Triple("mild", "Douce", "Ne corrige que les fautes évidentes. Idéale si vous tapez souvent des noms propres, du jargon ou des mots rares."),
    Triple("normal", "Normale", "Équilibre entre confort et prudence. Recommandée pour la plupart des utilisateurs."),
    Triple("aggressive", "Agressive", "Corrige dès que le doute est faible, y compris les fautes de frappe importantes. Peut parfois changer un mot voulu : touchez retour arrière pour annuler."),
)

@Composable
fun TypingScreen(prefs: Prefs, onBack: () -> Unit) {
    val autocorrect = prefs::autocorrect.observed(prefs)
    val suggestions = prefs::showSuggestions.observed(prefs)

    SettingsPage("Saisie et correction", onBack) {
        SectionHeader("Autocorrection")
        BoolPrefRow(prefs, prefs::autocorrect, "Autocorrection", "Corrige automatiquement les fautes quand vous tapez une espace ou une ponctuation.")
        Column {
            ExplainedRadioGroup(
                options = Strengths,
                selected = prefs::autocorrectStrength.observed(prefs),
                onSelect = { prefs.autocorrectStrength = it },
                enabled = autocorrect,
            )
        }

        SectionHeader("Suggestions")
        BoolPrefRow(prefs, prefs::showSuggestions, "Barre de suggestions", "Propose des mots et des corrections pendant la frappe.")
        BoolPrefRow(prefs, prefs::nextWordPrediction, "Prédiction du mot suivant", "Propose le mot probable dès que vous avez fini le précédent.", enabled = suggestions)
        BoolPrefRow(prefs, prefs::emojiSuggestions, "Suggestions d'emoji", "Propose un emoji quand un mot correspond (ex. « content » → 😊).", enabled = suggestions)
        BoolPrefRow(prefs, prefs::autoSpaceAfterSuggestion, "Espace après une suggestion", "Ajoute une espace quand vous touchez une suggestion.", enabled = suggestions)

        SectionHeader("Saisie")
        BoolPrefRow(prefs, prefs::autoCapitalization, "Majuscule automatique", "Majuscule en début de phrase et après un point.")
        BoolPrefRow(
            prefs, prefs::autoSpaceAfterPunctuation, "Espace après la ponctuation",
            "Ajoute une espace après . , ! ? ; : — plusieurs signes à la suite restent collés (?!? ).",
        )
        BoolPrefRow(prefs, prefs::doubleSpacePeriod, "Point avec double espace", "Deux espaces de suite insèrent un point et une espace.")

        SectionHeader("Typographie française")
        BoolPrefRow(
            prefs, prefs::frenchPunctuationSpacing, "Espaces typographiques",
            "Insère une espace fine insécable avant ? ! ; : et à l'intérieur des « guillemets », comme le veut la typographie française. " +
                "Évite qu'un point d'interrogation se retrouve seul en début de ligne.",
        )
        BoolPrefRow(prefs, prefs::typographicApostrophe, "Apostrophe typographique", "Utilise ’ au lieu de ' pour les élisions (j’ai, l’été).")

        SectionHeader("Apprentissage")
        BoolPrefRow(prefs, prefs::learnWords, "Apprendre de ce que vous tapez", "Mémorise vos mots et vos habitudes, uniquement sur cet appareil.")
        BoolPrefRow(prefs, prefs::incognito, "Mode incognito", "Rien n'est appris ni mémorisé tant que ce mode est actif.")
        InfoCard(
            "L'apprentissage est automatiquement désactivé dans les champs de mot de passe.",
            icon = Icons.Outlined.Info,
        )
    }
}
