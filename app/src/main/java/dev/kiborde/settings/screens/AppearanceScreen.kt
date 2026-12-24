package dev.kiborde.settings.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.IntSliderPrefRow
import dev.kiborde.settings.ui.MiniKeyboard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.StringChoicePrefRow
import dev.kiborde.settings.ui.observed
import dev.kiborde.theme.KeyboardTheme

/** Theme ids understood by [KeyboardTheme.resolve], with their display names. */
private val ThemeNames = listOf(
    "system" to "Système",
    "light" to "Clair",
    "dark" to "Sombre",
    "black" to "Noir (AMOLED)",
    "dynamic" to "Material You",
    "ocean" to "Océan",
    "forest" to "Forêt",
    "lavender" to "Lavande",
    "sand" to "Sable",
    "contrast" to "Contraste élevé",
)

@Composable
fun AppearanceScreen(prefs: Prefs, onBack: () -> Unit) {
    val themeId = prefs::theme.observed(prefs)
    val borders = prefs::keyBorders.observed(prefs)
    val hints = prefs::showKeyHints.observed(prefs)
    val height = prefs::keyHeightPercent.observed(prefs)
    val labelScale = prefs::keyLabelScalePercent.observed(prefs)
    val numberRow = prefs::numberRow.observed(prefs)
    val context = LocalContext.current
    val night = isSystemInDarkTheme()

    SettingsPage("Apparence", onBack) {
        SectionHeader("Aperçu")
        Card(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            val theme = remember(themeId, night) { KeyboardTheme.resolve(context, themeId) }
            MiniKeyboard(
                theme, Modifier.padding(8.dp),
                keyBorders = borders, showHints = hints,
                labelScale = labelScale / 100f, heightScale = height / 100f, numberRow = numberRow,
            )
        }

        SectionHeader("Thème")
        ThemeGrid(prefs, themeId, night, borders)

        SectionHeader("Touches")
        BoolPrefRow(prefs, prefs::keyBorders, "Fond des touches", summary = "Dessine un pavé arrondi derrière chaque touche. Désactivé : style épuré, touches posées sur le fond.")
        BoolPrefRow(prefs, prefs::showKeyHints, "Indications sur les touches", "Petit caractère en coin : ce que donne l'appui long.")
        BoolPrefRow(prefs, prefs::keyPopupPreview, "Aperçu de la touche pressée", "Bulle agrandie au-dessus de la touche.")
        IntSliderPrefRow(prefs, prefs::keyLabelScalePercent, "Taille des caractères", 80..130, { "$it %" }, step = 5)

        SectionHeader("Taille et position")
        IntSliderPrefRow(prefs, prefs::keyHeightPercent, "Hauteur du clavier", 70..140, { "$it %" }, step = 5)
        StringChoicePrefRow(
            prefs, prefs::oneHandedMode, "Mode une main",
            listOf("off" to "Désactivé", "left" to "Main gauche", "right" to "Main droite"),
            summary = null,
        )
        IntSliderPrefRow(
            prefs, prefs::bottomPaddingDp, "Marge en bas", 0..48, { "$it dp" },
            summary = "Surélève le clavier, utile avec les barres de navigation par gestes.", step = 2,
        )
        // Android 13 and 14 draw this bar too, but ignore the request to hide it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            BoolPrefRow(
                prefs, prefs::hideSystemBar, "Masquer la barre sous le clavier",
                "Barre d'Android avec une flèche et un globe (navigation par gestes). Pour changer de clavier : appui long sur espace.",
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeGrid(prefs: Prefs, selectedId: String, night: Boolean, borders: Boolean) {
    val context = LocalContext.current
    val available = ThemeNames.filter { it.first != "dynamic" || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        maxItemsInEachRow = 2,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        available.forEach { (id, name) ->
            val selected = id == selectedId
            val theme = remember(id, night) { KeyboardTheme.resolve(context, id) }
            Card(
                Modifier
                    .weight(1f)
                    .selectable(selected = selected, role = Role.RadioButton) { prefs.theme = id },
                border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniKeyboard(theme, compact = true, keyBorders = borders, showHints = false)
                    Text(
                        name, style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        // Keeps the last card at half width when the count is odd.
        if (available.size % 2 == 1) Column(Modifier.weight(1f)) {}
    }
}
