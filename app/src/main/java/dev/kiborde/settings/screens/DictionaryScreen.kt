package dev.kiborde.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kiborde.prefs.Prefs
import dev.kiborde.settings.data.Shortcut
import dev.kiborde.settings.data.UserDictionaryRepository
import dev.kiborde.settings.ui.SettingsPage
import java.text.Normalizer

private enum class DictTab(val label: String, val hint: String, val emptyText: String) {
    Words("Mots", "Mots que le clavier doit connaître : noms propres, jargon, argot…", "Aucun mot personnel. Les mots que vous tapez souvent sont aussi appris automatiquement."),
    Blacklist("Liste noire", "Mots jamais proposés ni utilisés pour corriger. Si vous en tapez un, seuls ses accents peuvent être corrigés (« ca » → « ça »).", "Aucun mot bloqué."),
    Shortcuts("Raccourcis", "Tapez l'abréviation puis une espace : le texte complet la remplace. Retour arrière pour annuler.", "Aucun raccourci. Exemple : « stp » → « s'il te plaît »."),
}

/** Edited entry: the existing value (for editing) or null (for adding). */
private data class Editing(val tab: DictTab, val shortcut: Shortcut? = null, val word: String? = null)

@Composable
fun DictionaryScreen(prefs: Prefs, onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember {
        UserDictionaryRepository(UserDictionaryRepository.engineDir(context.filesDir)) {
            // Tells the IME to reload the engine user files.
            prefs.userDictVersion = prefs.userDictVersion + 1
        }
    }
    var revision by remember { mutableIntStateOf(0) }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Editing?>(null) }
    val tab = DictTab.entries[tabIndex]

    val words = remember(revision) { repo.words() }
    val blacklist = remember(revision) { repo.blacklist() }
    val shortcuts = remember(revision) { repo.shortcuts() }

    fun matches(vararg texts: String) = query.isBlank() || texts.any { it.fold().contains(query.fold()) }

    SettingsPage("Dictionnaire personnel", onBack, scrollable = false) {
        PrimaryTabRow(selectedTabIndex = tabIndex) {
            DictTab.entries.forEachIndexed { i, t ->
                Tab(selected = i == tabIndex, onClick = { tabIndex = i; query = "" }, text = { Text(t.label) })
            }
        }
        Text(tab.hint, Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Rechercher") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Effacer la recherche") } },
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { editing = Editing(tab) }) { Icon(Icons.Filled.Add, contentDescription = "Ajouter", tint = MaterialTheme.colorScheme.primary) }
        }

        val shownWords = (if (tab == DictTab.Words) words else blacklist).filter { matches(it) }
        val shownShortcuts = shortcuts.filter { matches(it.abbreviation, it.expansion) }
        val isEmpty = if (tab == DictTab.Shortcuts) shortcuts.isEmpty() else (if (tab == DictTab.Words) words else blacklist).isEmpty()

        if (isEmpty) {
            Text(tab.emptyText, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                if (tab == DictTab.Shortcuts) {
                    items(shownShortcuts, key = { it.abbreviation }) { s ->
                        EntryRow(s.abbreviation, s.expansion, onEdit = { editing = Editing(tab, shortcut = s) },
                            onDelete = { repo.removeShortcut(s.abbreviation); revision++ })
                    }
                } else {
                    items(shownWords, key = { it }) { w ->
                        EntryRow(w, null, onEdit = { editing = Editing(tab, word = w) }, onDelete = {
                            if (tab == DictTab.Words) repo.removeWord(w) else repo.removeBlacklisted(w)
                            revision++
                        })
                    }
                }
            }
        }
    }

    editing?.let { e ->
        val isShortcut = e.tab == DictTab.Shortcuts
        EntryDialog(
            title = when {
                isShortcut -> if (e.shortcut == null) "Nouveau raccourci" else "Modifier le raccourci"
                else -> if (e.word == null) "Nouveau mot" else "Modifier le mot"
            },
            firstLabel = if (isShortcut) "Abréviation" else "Mot",
            secondLabel = if (isShortcut) "Texte complet" else null,
            firstInitial = e.shortcut?.abbreviation ?: e.word ?: "",
            secondInitial = e.shortcut?.expansion ?: "",
            onDismiss = { editing = null },
            onConfirm = { a, b ->
                val ok = when (e.tab) {
                    DictTab.Words -> if (e.word == null) repo.addWord(a) else repo.editWord(e.word, a)
                    DictTab.Blacklist -> if (e.word == null) repo.addBlacklisted(a) else repo.editBlacklisted(e.word, a)
                    DictTab.Shortcuts -> repo.putShortcut(a, b, replacing = e.shortcut?.abbreviation)
                }
                if (ok) { revision++; editing = null }
                ok
            },
        )
    }
}

/** Lower-case, accent-less form used for searching. */
private fun String.fold(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()

@Composable
private fun EntryRow(title: String, subtitle: String?, onEdit: () -> Unit, onDelete: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Modifier") }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Supprimer") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun EntryDialog(
    title: String,
    firstLabel: String,
    secondLabel: String?,
    firstInitial: String,
    secondInitial: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Boolean,
) {
    var first by remember { mutableStateOf(firstInitial) }
    var second by remember { mutableStateOf(secondInitial) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(first, { first = it; error = false }, label = { Text(firstLabel) }, singleLine = true, isError = error)
                if (secondLabel != null) {
                    OutlinedTextField(second, { second = it; error = false }, label = { Text(secondLabel) }, isError = error)
                }
                if (error) Text(
                    if (secondLabel != null) "Il faut un texte, et une abréviation en un mot qui commence par une lettre."
                    else "Entrée invalide ou déjà présente.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { error = !onConfirm(first, second) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
