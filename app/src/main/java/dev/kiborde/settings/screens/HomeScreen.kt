package dev.kiborde.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ImeStatus
import dev.kiborde.settings.SettingsRoute
import dev.kiborde.settings.rememberImeStatus
import dev.kiborde.settings.ui.KeyboardTestField
import dev.kiborde.settings.ui.NavRow
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage

@Composable
fun HomeScreen(prefs: Prefs, onOpen: (SettingsRoute) -> Unit) {
    val status = rememberImeStatus()
    SettingsPage(title = "Kiborde", onBack = null) {
        StatusCard(status)
        SectionHeader("Essayer")
        KeyboardTestField()
        SectionHeader("Réglages")
        SettingsRoute.sections.forEach { r ->
            NavRow(icon = r.icon!!, title = r.title, summary = r.summary, onClick = { onOpen(r) })
        }
    }
}

@Composable
private fun StatusCard(status: ImeStatus) {
    val context = LocalContext.current
    val ok = status.ready
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
            contentColor = if (ok) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(28.dp))
                Column {
                    Text(
                        if (ok) "Kiborde est votre clavier" else "Kiborde n'est pas encore prêt",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        when {
                            ok -> "Activé et sélectionné."
                            !status.enabled -> "Le clavier n'est pas activé dans les réglages Android."
                            else -> "Le clavier est activé mais n'est pas celui utilisé actuellement."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (!status.enabled) {
                Button(onClick = { ImeStatus.openEnableScreen(context) }) { Text("Activer Kiborde") }
            } else if (!status.selected) {
                Button(onClick = { ImeStatus.showPicker(context) }) { Text("Choisir Kiborde") }
            }
        }
    }
}
