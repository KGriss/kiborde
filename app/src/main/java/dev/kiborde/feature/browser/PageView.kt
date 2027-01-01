package dev.kiborde.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.kiborde.feature.net.PanelButton
import dev.kiborde.feature.net.accentColor
import dev.kiborde.panel.PanelHost

private val ErrorColor = Color(0xFFE57373)

/** The web page of [session], or why it could not be loaded. */
@Composable
internal fun PageView(host: PanelHost, session: BrowserSession) {
    val theme = host.theme.value
    val dark = theme.isDark
    key(session.generation) {
        AndroidView(factory = { session.obtain(dark) }, modifier = Modifier.fillMaxSize())
    }
    session.error?.let { msg ->
        Column(
            Modifier.fillMaxSize().background(Color(theme.background)).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(msg, color = ErrorColor, fontSize = 13.sp, textAlign = TextAlign.Center)
            Box(Modifier.height(8.dp))
            PanelButton(host, label = "Réessayer", icon = Icons.Filled.Refresh) { session.reload() }
        }
    }
}

/** Thin loading bar; keeps its height when nothing loads. */
@Composable
internal fun PageProgress(host: PanelHost, session: BrowserSession) {
    if (session.loading && session.progress < 100) {
        LinearProgressIndicator(
            progress = { session.progress / 100f },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = host.theme.value.accentColor(),
            trackColor = Color.Transparent,
        )
    } else {
        Box(Modifier.height(2.dp))
    }
}
