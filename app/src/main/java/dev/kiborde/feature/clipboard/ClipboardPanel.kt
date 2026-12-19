package dev.kiborde.feature.clipboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId

/** Placeholder – to be implemented. */
object ClipboardPanel : KeyboardPanel {
    override val id = PanelId.CLIPBOARD

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("CLIPBOARD", color = Color(host.theme.value.keyText))
        }
    }
}
