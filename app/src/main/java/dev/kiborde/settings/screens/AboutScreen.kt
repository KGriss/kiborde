package dev.kiborde.settings.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kiborde.BuildConfig
import dev.kiborde.R
import dev.kiborde.settings.ui.NavRow
import dev.kiborde.settings.ui.SettingsPage

private const val GITHUB_URL = "https://github.com/KGriss/kiborde"
private const val GPL_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

@Composable
fun AboutScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    SettingsPage("À propos", onBack) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(painterResource(R.drawable.ic_about_logo), contentDescription = null, modifier = Modifier.size(88.dp))
            Text("Kiborde", style = MaterialTheme.typography.headlineMedium)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Un clavier libre et respectueux de votre vie privée, pensé pour le français.",
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            )
        }
        NavRow(Icons.Outlined.Gavel, "Licence GPL 3", "Le code de Kiborde est libre et le reste.", { uriHandler.openUri(GPL_URL) })
        NavRow(Icons.Outlined.Description, "Licences et sources de données", "Lexique, OpenSubtitles, Tatoeba, Leipzig, Unicode CLDR…", onOpenLicenses)
        NavRow(Icons.Outlined.Code, "Code source", "github.com/KGriss/kiborde", { uriHandler.openUri(GITHUB_URL) })
    }
}
