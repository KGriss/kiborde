package dev.kiborde.settings.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.data.BackupManager
import dev.kiborde.settings.data.PrefType
import dev.kiborde.settings.data.UserDictionaryRepository
import dev.kiborde.settings.ui.InfoCard
import dev.kiborde.settings.ui.SectionHeader
import dev.kiborde.settings.ui.SettingsPage
import dev.kiborde.settings.ui.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BackupScreen(prefs: Prefs, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engineDir = remember { UserDictionaryRepository.engineDir(context.filesDir) }
    var includeHistory by rememberSaveable { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val withHistory = includeHistory
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri) ?: error("flux indisponible")
                    out.use { BackupManager.export(it, prefs.sp.all, engineDir, withHistory) }
                }
            }
            toast(if (result.isSuccess) "Sauvegarde enregistrée" else "Échec de l'export : ${result.exceptionOrNull()?.message}")
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: error("fichier illisible")
                    input.use { BackupManager.import(it, engineDir) }
                }
            }
            result.onSuccess { applyPrefs(prefs, it.prefs); toast("Sauvegarde restaurée") }
                .onFailure { toast(if (it is BackupManager.InvalidBackupException) it.message ?: "Fichier invalide" else "Échec de l'import : ${it.message}") }
        }
    }

    SettingsPage("Sauvegarde", onBack) {
        InfoCard(
            "La sauvegarde contient vos réglages, votre dictionnaire personnel, votre liste noire et vos raccourcis de texte, dans un fichier zip. " +
                "La clé d'API LibreTranslate n'est jamais exportée.",
            icon = Icons.Outlined.Info,
        )
        SectionHeader("Exporter")
        SwitchRow(
            "Inclure l'historique appris", includeHistory, { includeHistory = it },
            summary = "Vos habitudes de frappe apprises. Désactivé par défaut : ces données sont personnelles.",
        )
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { exporter.launch("kiborde-sauvegarde.zip") }, Modifier.fillMaxWidth()) { Text("Exporter une sauvegarde") }
        }
        SectionHeader("Importer")
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedButton(onClick = { confirmImport = true }, Modifier.fillMaxWidth()) { Text("Importer une sauvegarde") }
        }
    }

    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text("Importer une sauvegarde ?") },
            text = { Text("Vos réglages seront remplacés par ceux de la sauvegarde. Si elle contient un dictionnaire personnel, une liste noire ou des raccourcis, ils remplaceront aussi les vôtres.") },
            confirmButton = {
                TextButton(onClick = { confirmImport = false; importer.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Choisir le fichier") }
            },
            dismissButton = { TextButton(onClick = { confirmImport = false }) { Text("Annuler") } },
        )
    }
}

/**
 * Applies the imported values. Exportable keys absent from the backup are reset to their default
 * (removed), so that the result matches the backed-up configuration exactly. Bumps the dictionary
 * version since the user files may have been replaced.
 */
private fun applyPrefs(prefs: Prefs, imported: Map<String, Any>) {
    val editor = prefs.sp.edit()
    // The key belongs to the server it was typed for: never send it to the one of a received file.
    if (imported[Prefs.K.LIBRETRANSLATE_URL] != prefs.libreTranslateUrl) editor.remove(Prefs.K.LIBRETRANSLATE_API_KEY)
    for ((key, type) in BackupManager.SCHEMA) {
        val v = imported[key]
        when {
            v == null -> editor.remove(key)
            type == PrefType.BOOL -> editor.putBoolean(key, v as Boolean)
            type == PrefType.INT -> editor.putInt(key, v as Int)
            else -> editor.putString(key, v as String)
        }
    }
    editor.apply()
    prefs.userDictVersion = prefs.userDictVersion + 1
}
