package dev.kiborde.feature.textedit

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.HighlightAlt
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowRight
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.feature.common.PanelKeyButton
import dev.kiborde.feature.common.backgroundColor
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId

/**
 * Text editing panel (like Gboard's): arrows with auto-repeat, selection mode, word jump,
 * start / end of line, select all, copy / cut / paste, undo / redo, delete.
 */
object TextEditPanel : KeyboardPanel {
    override val id = PanelId.TEXT_EDIT

    /** True while "Sélectionner" is on: movement keys extend the selection (Shift). */
    private var selecting by mutableStateOf(false)

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        DisposableEffect(Unit) { onDispose { selecting = false } }
        val shift = if (selecting) KeyEvent.META_SHIFT_ON else 0
        val gap = 6.dp
        Column(
            Modifier.fillMaxSize().background(host.theme.value.backgroundColor).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Left: navigation cross
                Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        EditKey(host, "Mot", Icons.Outlined.KeyboardDoubleArrowLeft, repeat = true) {
                            host.sendKey(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON or shift)
                        }
                        EditKey(host, "Haut", Icons.Outlined.ArrowUpward, repeat = true, special = false) {
                            host.sendKey(KeyEvent.KEYCODE_DPAD_UP, shift)
                        }
                        EditKey(host, "Mot", Icons.Outlined.KeyboardDoubleArrowRight, repeat = true) {
                            host.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_CTRL_ON or shift)
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        EditKey(host, "Gauche", Icons.Outlined.ChevronLeft, repeat = true, special = false) {
                            host.sendKey(KeyEvent.KEYCODE_DPAD_LEFT, shift)
                        }
                        EditKey(host, "Sélection", Icons.Outlined.HighlightAlt, active = selecting) {
                            selecting = !selecting
                        }
                        EditKey(host, "Droite", Icons.Outlined.ChevronRight, repeat = true, special = false) {
                            host.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT, shift)
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        EditKey(host, "Début", Icons.Outlined.FirstPage) {
                            host.sendKey(KeyEvent.KEYCODE_MOVE_HOME, shift)
                        }
                        EditKey(host, "Bas", Icons.Outlined.ArrowDownward, repeat = true, special = false) {
                            host.sendKey(KeyEvent.KEYCODE_DPAD_DOWN, shift)
                        }
                        EditKey(host, "Fin", Icons.Outlined.LastPage) {
                            host.sendKey(KeyEvent.KEYCODE_MOVE_END, shift)
                        }
                    }
                }
                // Right: clipboard & history actions
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        EditKey(host, "Tout", Icons.Outlined.SelectAll) {
                            host.performContextMenuAction(android.R.id.selectAll)
                        }
                        EditKey(host, "Copier", Icons.Outlined.ContentCopy) {
                            host.performContextMenuAction(android.R.id.copy)
                            selecting = false
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        EditKey(host, "Couper", Icons.Outlined.ContentCut) {
                            host.performContextMenuAction(android.R.id.cut)
                            selecting = false
                        }
                        EditKey(host, "Coller", Icons.Outlined.ContentPaste) {
                            host.performContextMenuAction(android.R.id.paste)
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        EditKey(host, "Annuler", Icons.Outlined.Undo) {
                            host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
                        }
                        EditKey(host, "Rétablir", Icons.Outlined.Redo) {
                            host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
                        }
                    }
                }
            }
            // Bottom row: back to letters, backspace, forward delete
            Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                PanelKeyButton(
                    host = host,
                    description = "Revenir au clavier",
                    onClick = { host.closePanel() },
                    modifier = Modifier.width(72.dp).fillMaxHeight(),
                ) { fg -> Text("ABC", color = fg, fontSize = 15.sp) }
                EditKey(host, "Retour arrière", Icons.AutoMirrored.Outlined.Backspace, repeat = true, labelBeside = true) {
                    host.deleteBackward()
                }
                EditKey(host, "Suppr", Icons.AutoMirrored.Outlined.Backspace, repeat = true, labelBeside = true, mirrorIcon = true) {
                    host.sendKey(KeyEvent.KEYCODE_FORWARD_DEL)
                }
            }
        }
    }

    @Composable
    private fun RowScope.EditKey(
        host: PanelHost,
        label: String,
        icon: ImageVector,
        repeat: Boolean = false,
        special: Boolean = true,
        active: Boolean = false,
        labelBeside: Boolean = false,
        mirrorIcon: Boolean = false,
        onClick: () -> Unit,
    ) {
        PanelKeyButton(
            host = host,
            description = label,
            onClick = onClick,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            repeat = repeat,
            special = special,
            active = active,
        ) { fg ->
            val iconMod = Modifier.size(22.dp).graphicsLayer { if (mirrorIcon) scaleX = -1f }
            if (labelBeside) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!mirrorIcon) Icon(icon, null, tint = fg, modifier = iconMod)
                    Text(label, color = fg, fontSize = 12.sp, maxLines = 1)
                    if (mirrorIcon) Icon(icon, null, tint = fg, modifier = iconMod)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(icon, null, tint = fg, modifier = iconMod)
                    Text(
                        label, color = fg, fontSize = 11.sp, maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        }
    }
}
