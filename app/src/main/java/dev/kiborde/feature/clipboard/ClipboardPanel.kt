package dev.kiborde.feature.clipboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.feature.common.PanelKeyButton
import dev.kiborde.feature.common.accentColor
import dev.kiborde.feature.common.backgroundColor
import dev.kiborde.feature.common.dividerColor
import dev.kiborde.feature.common.hintColor
import dev.kiborde.feature.common.keyColor
import dev.kiborde.feature.common.onAccentColor
import dev.kiborde.feature.common.specialKeyColor
import dev.kiborde.feature.common.textColor
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId

/** Clipboard history panel: tap to paste, long-press for pin / copy / delete. */
object ClipboardPanel : KeyboardPanel {
    override val id = PanelId.CLIPBOARD

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val repo = remember { ClipboardRepository.get(host.context) }
        LaunchedEffect(repo) {
            repo.start() // idempotent; the IME normally already started it
            repo.refresh()
        }
        val items by repo.items.collectAsState()
        val prefChanges by host.prefs.changes.collectAsState()
        val historyOn = remember(prefChanges) { host.prefs.clipboardHistory }
        var confirmClear by remember { mutableStateOf(false) }
        var expandedId by remember { mutableLongStateOf(-1L) }
        val theme = host.theme.value
        val now = remember(items) { System.currentTimeMillis() }

        val pinned = remember(items) { items.filter { it.pinned } }
        val recent = remember(items) { items.filter { !it.pinned } }

        Column(Modifier.fillMaxSize().background(theme.backgroundColor)) {
            if (confirmClear) {
                ConfirmBar(
                    host = host,
                    count = recent.size,
                    onCancel = { confirmClear = false },
                    onConfirm = {
                        repo.clearUnpinned()
                        confirmClear = false
                    },
                )
            } else {
                TopBar(
                    host = host,
                    historyOn = historyOn,
                    canClear = recent.isNotEmpty(),
                    onToggleHistory = { host.prefs.clipboardHistory = !historyOn },
                    onClear = { confirmClear = true },
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(theme.dividerColor))

            if (items.isEmpty()) {
                EmptyState(host, historyOn) { host.prefs.clipboardHistory = true }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!historyOn) {
                        item(key = "paused", contentType = "banner") { PausedBanner(host) { host.prefs.clipboardHistory = true } }
                    }
                    if (pinned.isNotEmpty()) {
                        item(key = "h-pinned", contentType = "header") { SectionHeader(host, "Épinglés") }
                        items(pinned, key = { it.id }, contentType = { "clip" }) { clip ->
                            ClipRow(host, repo, clip, now, expandedId == clip.id) { expandedId = if (expandedId == clip.id) -1L else clip.id }
                        }
                    }
                    if (recent.isNotEmpty()) {
                        item(key = "h-recent", contentType = "header") { SectionHeader(host, "Récents") }
                        items(recent, key = { it.id }, contentType = { "clip" }) { clip ->
                            ClipRow(host, repo, clip, now, expandedId == clip.id) { expandedId = if (expandedId == clip.id) -1L else clip.id }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TopBar(
        host: PanelHost,
        historyOn: Boolean,
        canClear: Boolean,
        onToggleHistory: () -> Unit,
        onClear: () -> Unit,
    ) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PanelKeyButton(
                host = host,
                description = "Revenir au clavier",
                onClick = { host.closePanel() },
                modifier = Modifier.width(54.dp).fillMaxHeight(),
            ) { fg -> Text("ABC", color = fg, fontSize = 14.sp) }
            Text(
                "Presse-papiers",
                color = theme.textColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            PanelKeyButton(
                host = host,
                description = if (historyOn) "Mettre l'historique en pause" else "Reprendre l'historique",
                onClick = onToggleHistory,
                modifier = Modifier.size(40.dp, 38.dp),
                active = !historyOn,
            ) { fg ->
                Icon(
                    if (historyOn) Icons.Outlined.PauseCircle else Icons.Outlined.PlayCircle,
                    null, tint = fg, modifier = Modifier.size(22.dp),
                )
            }
            if (canClear) {
                PanelKeyButton(
                    host = host,
                    description = "Tout effacer",
                    onClick = onClear,
                    modifier = Modifier.size(40.dp, 38.dp),
                ) { fg -> Icon(Icons.Outlined.DeleteSweep, null, tint = fg, modifier = Modifier.size(22.dp)) }
            }
            PanelKeyButton(
                host = host,
                description = "Effacer",
                onClick = { host.deleteBackward() },
                modifier = Modifier.size(46.dp, 38.dp),
                repeat = true,
            ) { fg -> Icon(Icons.AutoMirrored.Outlined.Backspace, null, tint = fg, modifier = Modifier.size(20.dp)) }
        }
    }

    @Composable
    private fun ConfirmBar(host: PanelHost, count: Int, onCancel: () -> Unit, onConfirm: () -> Unit) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (count == 1) "Effacer 1 élément non épinglé ?" else "Effacer $count éléments non épinglés ?",
                color = theme.textColor, fontSize = 14.sp, maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            PanelKeyButton(
                host = host, description = "Annuler", onClick = onCancel,
                modifier = Modifier.width(78.dp).fillMaxHeight(),
            ) { fg -> Text("Annuler", color = fg, fontSize = 14.sp) }
            PanelKeyButton(
                host = host, description = "Confirmer l'effacement", onClick = onConfirm,
                modifier = Modifier.width(78.dp).fillMaxHeight(), accent = true,
            ) { fg -> Text("Effacer", color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }

    @Composable
    private fun SectionHeader(host: PanelHost, title: String) {
        Text(
            title.uppercase(),
            color = host.theme.value.hintColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
        )
    }

    @Composable
    private fun PausedBanner(host: PanelHost, onResume: () -> Unit) {
        val theme = host.theme.value
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(theme.specialKeyColor)
                .clickable(onClick = onResume)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Historique en pause", color = theme.textColor, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("Reprendre", color = theme.accentColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }

    @Composable
    private fun EmptyState(host: PanelHost, historyOn: Boolean, onResume: () -> Unit) {
        val theme = host.theme.value
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.ContentPaste, null, tint = theme.hintColor, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            if (historyOn) {
                Text("Rien à coller pour l'instant", color = theme.textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Copiez un texte dans n'importe quelle application : il apparaîtra ici. " +
                        "Épinglez un élément pour le garder ; les autres sont supprimés automatiquement.",
                    color = theme.hintColor, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 16.sp,
                )
            } else {
                Text("L'historique est en pause", color = theme.textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Les textes copiés ne sont pas enregistrés.",
                    color = theme.hintColor, fontSize = 12.sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                PanelKeyButton(
                    host = host, description = "Reprendre l'historique", onClick = onResume,
                    modifier = Modifier.size(130.dp, 36.dp), accent = true,
                ) { fg -> Text("Reprendre", color = fg, fontSize = 14.sp) }
            }
        }
    }

    @Composable
    private fun ClipRow(
        host: PanelHost,
        repo: ClipboardRepository,
        clip: ClipItem,
        now: Long,
        expanded: Boolean,
        onToggleExpanded: () -> Unit,
    ) {
        val theme = host.theme.value
        val currentToggle by rememberUpdatedState(onToggleExpanded)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(theme.keyColor),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(clip.id) {
                        detectTapGestures(
                            onTap = {
                                host.keyFeedback()
                                host.commitText(clip.text)
                            },
                            onLongPress = {
                                host.keyFeedback()
                                currentToggle()
                            },
                        )
                    }
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        clip.text.trim(),
                        color = theme.textColor,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        relativeAge(now, clip.timestamp),
                        color = theme.hintColor,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            host.keyFeedback()
                            repo.setPinned(clip.id, !clip.pinned)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.PushPin,
                        contentDescription = if (clip.pinned) "Désépingler" else "Épingler",
                        tint = if (clip.pinned) theme.accentColor else theme.hintColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (expanded) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ActionChip(host, Icons.Outlined.PushPin, if (clip.pinned) "Désépingler" else "Épingler", Modifier.weight(1f)) {
                        repo.setPinned(clip.id, !clip.pinned); onToggleExpanded()
                    }
                    ActionChip(host, Icons.Outlined.ContentCopy, "Copier", Modifier.weight(1f)) {
                        repo.copyToClipboard(clip.text)
                        host.showMessage("Copié dans le presse-papiers")
                        onToggleExpanded()
                    }
                    ActionChip(host, Icons.Outlined.Delete, "Supprimer", Modifier.weight(1f)) { repo.delete(clip.id) }
                }
            }
        }
    }

    @Composable
    private fun ActionChip(
        host: PanelHost,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        label: String,
        modifier: Modifier,
        onClick: () -> Unit,
    ) {
        PanelKeyButton(
            host = host,
            description = label,
            onClick = onClick,
            modifier = modifier.height(34.dp),
            cornerDp = 17,
        ) { fg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, color = fg, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
