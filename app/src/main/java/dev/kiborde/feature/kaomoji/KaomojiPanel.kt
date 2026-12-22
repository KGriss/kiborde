package dev.kiborde.feature.kaomoji

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.feature.common.PanelKeyButton
import dev.kiborde.feature.common.RecentList
import dev.kiborde.feature.common.accentColor
import dev.kiborde.feature.common.backgroundColor
import dev.kiborde.feature.common.dividerColor
import dev.kiborde.feature.common.hintColor
import dev.kiborde.feature.common.keyColor
import dev.kiborde.feature.common.keyPressedColor
import dev.kiborde.feature.common.onAccentColor
import dev.kiborde.feature.common.specialKeyColor
import dev.kiborde.feature.common.textColor
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId
import kotlinx.coroutines.flow.MutableStateFlow

/** Kaomoji / ASCII emoticons panel: category chips, tap to insert, recents. */
object KaomojiPanel : KeyboardPanel {
    override val id = PanelId.KAOMOJI

    private const val KEY_RECENTS = "kaomoji_recents"
    private const val MAX_RECENTS = 24
    private const val RECENTS_TAB = 0

    private var recents: MutableStateFlow<List<String>>? = null
    private var selectedTab = mutableIntStateOf(-1)

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val sp = host.prefs.sp
        val recentFlow = recents ?: MutableStateFlow(
            sp.getString(KEY_RECENTS, "")!!.split('\n').filter { it.isNotEmpty() },
        ).also { recents = it }
        val recentItems by recentFlow.collectAsState()
        val theme = host.theme.value
        // Tab 0 = recents, then the categories. Default: recents if any, else the classics.
        if (selectedTab.intValue < 0) selectedTab.intValue = if (recentItems.isEmpty()) 1 else RECENTS_TAB
        val tab = selectedTab.intValue
        val tabs = remember { listOf("Récents") + KaomojiData.categories.map { it.label } }

        val onPick: (String) -> Unit = pick@{ k ->
            host.keyFeedback()
            host.commitText(k)
            if (host.prefs.incognito) return@pick
            val updated = RecentList.push(recentFlow.value, k, MAX_RECENTS)
            recentFlow.value = updated
            sp.edit().putString(KEY_RECENTS, updated.joinToString("\n")).apply()
        }

        Column(Modifier.fillMaxSize().background(theme.backgroundColor)) {
            LazyRow(
                Modifier.fillMaxWidth().height(42.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(tabs, key = { _, t -> t }) { i, label ->
                    val active = i == tab
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) theme.accentColor else theme.specialKeyColor)
                            .clickable { host.keyFeedback(); selectedTab.intValue = i }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (active) theme.onAccentColor else theme.textColor,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(theme.dividerColor))

            val items = if (tab == RECENTS_TAB) recentItems else KaomojiData.categories[tab - 1].items
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (items.isEmpty()) {
                    Text(
                        "Les kaomoji que vous utilisez apparaîtront ici",
                        color = theme.hintColor, fontSize = 14.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                } else {
                    // A category holds < 60 short chips: a scrollable FlowRow is cheap and lays chips out by width.
                    FlowRow(
                        Modifier.fillMaxSize().verticalScroll(key(tab) { rememberScrollState() }).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (k in items) {
                            Box(
                                Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(theme.keyColor)
                                    .clickable { onPick(k) }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(k, color = theme.textColor, fontSize = 16.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PanelKeyButton(
                    host = host, description = "Revenir au clavier", onClick = { host.closePanel() },
                    modifier = Modifier.width(64.dp).fillMaxHeight(),
                ) { fg -> Text("ABC", color = fg, fontSize = 15.sp) }
                Box(Modifier.weight(1f))
                PanelKeyButton(
                    host = host, description = "Effacer", onClick = { host.deleteBackward() },
                    modifier = Modifier.width(64.dp).fillMaxHeight(), repeat = true,
                ) { fg -> Icon(Icons.AutoMirrored.Outlined.Backspace, null, tint = fg, modifier = Modifier.size(22.dp)) }
            }
        }
    }
}
