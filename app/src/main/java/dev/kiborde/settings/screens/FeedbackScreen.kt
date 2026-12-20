package dev.kiborde.settings.screens

import androidx.compose.runtime.Composable
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.IntSliderPrefRow
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.SliderRow
import dev.kiborde.settings.ui.SwitchRow
import dev.kiborde.settings.ui.observed

private const val DEFAULT_CUSTOM_VIBRATION_MS = 20

@Composable
fun FeedbackScreen(prefs: Prefs, onBack: () -> Unit) {
    val vibrate = prefs::vibrateOnKeypress.observed(prefs)
    val vibrationMs = prefs::vibrationMs.observed(prefs)
    val sound = prefs::soundOnKeypress.observed(prefs)
    val system = vibrationMs < 0

    SettingsPage("Son et vibration", onBack) {
        SectionHeader("Vibration")
        BoolPrefRow(prefs, prefs::vibrateOnKeypress, "Vibration à chaque touche")
        SwitchRow(
            "Intensité du système", system,
            { prefs.vibrationMs = if (it) -1 else DEFAULT_CUSTOM_VIBRATION_MS },
            summary = "Utilise le retour haptique réglé dans Android.", enabled = vibrate,
        )
        SliderRow(
            "Durée de la vibration", if (system) DEFAULT_CUSTOM_VIBRATION_MS else vibrationMs, 5..60,
            { prefs.vibrationMs = it }, { "$it ms" }, step = 1, enabled = vibrate && !system,
        )

        SectionHeader("Son")
        BoolPrefRow(prefs, prefs::soundOnKeypress, "Son à chaque touche")
        IntSliderPrefRow(prefs, prefs::soundVolume, "Volume", 0..100, { "$it %" }, step = 5, enabled = sound)

        SectionHeader("Appui long")
        IntSliderPrefRow(
            prefs, prefs::longPressDelayMs, "Délai de l'appui long", 0..600, { "$it ms" },
            summary = "Temps avant d'afficher les accents et caractères alternatifs. À 0 ms, le menu s'ouvre dès l'appui, " +
                "centré sur la lettre : relâcher tape la lettre. Les touches à action (espace, virgule…) gardent 300 ms minimum.",
            step = 25,
        )
    }
}
