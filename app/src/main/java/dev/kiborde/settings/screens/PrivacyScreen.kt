package dev.kiborde.settings.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kiborde.feature.clipboard.ClipboardRepository
import dev.kiborde.prefs.Prefs
import dev.kiborde.feature.net.OnlineData
import dev.kiborde.settings.data.PrivacyCleaner
import dev.kiborde.settings.ui.BoolPrefRow
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import kotlinx.coroutines.launch

private enum class Wipe { Online, Learned, Clipboard }

@Composable
fun PrivacyScreen(prefs: Prefs, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<Wipe?>(null) }

    SettingsPage("Confidentialité", onBack) {
        SectionHeader("Ce qui reste sur votre appareil")
        InfoCard(
            "Tout ce que vous tapez est traité localement : correction, suggestions et apprentissage ne quittent jamais votre téléphone. " +
                "Kiborde n'envoie aucune statistique et ne contient aucun pisteur.",
            icon = Icons.Outlined.CloudOff,
        )
        InfoCard(
            "Internet ne sert qu'au traducteur, à la recherche d'images et au mini-navigateur, quand vous les ouvrez. " +
                "Le texte à traduire part vers le service de traduction. Une recherche d'images est envoyée au moteur choisi, Google par défaut, " +
                "qui peut déposer des cookies comme dans un navigateur.",
            icon = Icons.Outlined.Language,
        )
        InfoCard(
            "La dictée utilise la reconnaissance vocale de votre téléphone, souvent celle de Google : " +
                "selon ses réglages, elle peut envoyer votre voix sur Internet.",
            icon = Icons.Outlined.Mic,
        )

        SectionHeader("Apprentissage")
        BoolPrefRow(prefs, prefs::incognito, "Mode incognito", "Tant que ce mode est actif, rien n'est retenu : ni mots, ni textes copiés, ni emoji récents, ni recherches d'images. Les champs de mot de passe ne sont jamais appris.")

        SectionHeader("Effacer")
        ActionRow("Effacer les données de navigation", "Cookies et pages du mini-navigateur et de la recherche d'images, images téléchargées. Vos images favorites sont conservées.") { confirm = Wipe.Online }
        ActionRow("Effacer les données apprises", "Supprime l'historique des mots et des enchaînements appris. Votre dictionnaire personnel est conservé.") { confirm = Wipe.Learned }
        ActionRow("Effacer l'historique du presse-papiers", "Supprime tous les éléments mémorisés, y compris épinglés.") { confirm = Wipe.Clipboard }
    }

    if (confirm == Wipe.Online) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Effacer les données de navigation ?") },
            text = { Text("Vous serez déconnecté des sites ouverts dans le mini-navigateur.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        OnlineData.clear(context)
                        Toast.makeText(context, "Données de navigation effacées", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Effacer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler") } },
        )
    }

    confirm?.takeIf { it != Wipe.Online }?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == Wipe.Learned) "Effacer les données apprises ?" else "Effacer le presse-papiers ?") },
            text = { Text("Cette action est définitive et ne peut pas être annulée.") },
            confirmButton = {
                TextButton(onClick = {
                    val message = when (what) {
                        Wipe.Online -> return@TextButton
                        Wipe.Learned -> {
                            PrivacyCleaner.clearLearnedData(context.filesDir)
                            // Also clears what the running keyboard holds in memory.
                            prefs.learnedDataVersion = prefs.learnedDataVersion + 1
                            "Données apprises effacées"
                        }
                        Wipe.Clipboard -> {
                            // Not the file alone: the running keyboard would write it back.
                            ClipboardRepository.get(context).clearAll()
                            "Presse-papiers effacé"
                        }
                    }
                    confirm = null
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }) { Text("Effacer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun ActionRow(title: String, summary: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
