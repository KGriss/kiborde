package dev.kiborde.settings.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.ImeStatus
import dev.kiborde.settings.rememberImeStatus
import dev.kiborde.settings.ui.KeyboardTestField
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.observed

private const val STEP_COUNT = 4

/** Index of the first optional step; before it, progress is driven by the system state. */
private const val STEP_PREFERENCES = 2
private const val STEP_TRY = 3

/**
 * First-run wizard. Steps 1 and 2 advance automatically as soon as the system reports the keyboard
 * as enabled / selected; steps 3 and 4 are driven by the user.
 */
@Composable
fun OnboardingScreen(prefs: Prefs) {
    val context = LocalContext.current
    val status = rememberImeStatus()
    var manualStep by rememberSaveable { mutableIntStateOf(STEP_PREFERENCES) }
    val step = when {
        !status.enabled -> 0
        !status.selected -> 1
        else -> manualStep
    }

    SettingsPage(
        title = "Bienvenue",
        onBack = null,
        actions = {
            TextButton(onClick = { prefs.onboardingDone = true }) { Text("Passer") }
        },
    ) {
        StepProgress(step)
        AnimatedContent(targetState = step, label = "onboarding-step") { s ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when (s) {
                    0 -> StepPage(
                        icon = Icons.Filled.Keyboard,
                        title = "Activer Kiborde",
                        text = "Android doit d'abord savoir que Kiborde est un clavier autorisé. " +
                            "Dans la liste qui s'ouvre, activez « Kiborde », puis revenez ici.",
                    ) {
                        Button(onClick = { ImeStatus.openEnableScreen(context) }) { Text("Ouvrir les réglages") }
                    }
                    1 -> StepPage(
                        icon = Icons.Filled.TouchApp,
                        title = "Choisir Kiborde",
                        text = "Sélectionnez maintenant Kiborde comme clavier actuel dans la fenêtre qui va s'afficher.",
                    ) {
                        Button(onClick = { ImeStatus.showPicker(context) }) { Text("Choisir le clavier") }
                    }
                    2 -> PreferencesStep(prefs, onNext = { manualStep = STEP_TRY })
                    else -> StepPage(
                        icon = Icons.Filled.CheckCircle,
                        title = "Essayez !",
                        text = "Tout est prêt. Touchez le champ ci-dessous et tapez quelques phrases pour découvrir " +
                            "l'autocorrection, les suggestions et la saisie gestuelle.",
                    ) {
                        KeyboardTestField(Modifier.padding(horizontal = 0.dp))
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { manualStep = STEP_PREFERENCES }) { Text("Précédent") }
                            Button(onClick = { prefs.onboardingDone = true }) { Text("Terminer") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepProgress(step: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            repeat(STEP_COUNT) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                )
            }
        }
        Text(
            "Étape ${step + 1} sur $STEP_COUNT",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun StepPage(icon: ImageVector, title: String, text: String, actions: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        actions()
    }
}

@Composable
private fun PreferencesStep(prefs: Prefs, onNext: () -> Unit) {
    val context = LocalContext.current
    var micGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }
    val languages = prefs::languages.observed(prefs)
    val bilingual = "en" in languages.split(',')

    StepPage(
        icon = Icons.Filled.Translate,
        title = "Quelques réglages",
        text = "Facultatif : vous pourrez tout modifier plus tard dans l'application.",
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Langues de frappe", style = MaterialTheme.typography.titleSmall)
            LanguageOption("Français uniquement", !bilingual) { prefs.languages = "fr" }
            LanguageOption("Français + anglais", bilingual) { prefs.languages = "fr,en" }
            Spacer(Modifier.height(4.dp))
            Text("Dictée vocale", style = MaterialTheme.typography.titleSmall)
            if (micGranted) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Micro autorisé")
                }
            } else {
                OutlinedButton(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Autoriser le microphone")
                }
                Text(
                    "Uniquement utilisé quand vous touchez le micro du clavier.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Button(onClick = onNext) { Text("Continuer") }
    }
}

@Composable
private fun LanguageOption(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }
    }
}
