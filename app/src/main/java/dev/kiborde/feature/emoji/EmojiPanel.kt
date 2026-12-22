package dev.kiborde.feature.emoji

import android.graphics.Paint
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.EmojiObjects
import androidx.compose.material.icons.outlined.EmojiPeople
import androidx.compose.material.icons.outlined.EmojiSymbols
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kiborde.feature.common.PanelKeyButton
import dev.kiborde.feature.common.accentColor
import dev.kiborde.feature.common.backgroundColor
import dev.kiborde.feature.common.dividerColor
import dev.kiborde.feature.common.hintColor
import dev.kiborde.feature.common.keyColor
import dev.kiborde.feature.common.textColor
import dev.kiborde.feature.net.CaretText
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A page of the emoji pager: the recents, then one per [EmojiGroup]. */
private sealed interface EmojiPage {
    data object Recents : EmojiPage
    data class Group(val group: EmojiGroup) : EmojiPage
}

private val PAGES: List<EmojiPage> = listOf(EmojiPage.Recents) + EmojiGroup.entries.map { EmojiPage.Group(it) }

private fun EmojiPage.icon(): ImageVector = when (this) {
    EmojiPage.Recents -> Icons.Outlined.History
    is EmojiPage.Group -> when (group) {
        EmojiGroup.SMILEYS -> Icons.Outlined.EmojiEmotions
        EmojiGroup.PEOPLE -> Icons.Outlined.EmojiPeople
        EmojiGroup.ANIMALS -> Icons.Outlined.Pets
        EmojiGroup.FOOD -> Icons.Outlined.Restaurant
        EmojiGroup.TRAVEL -> Icons.Outlined.DirectionsCar
        EmojiGroup.ACTIVITIES -> Icons.Outlined.SportsSoccer
        EmojiGroup.OBJECTS -> Icons.Outlined.EmojiObjects
        EmojiGroup.SYMBOLS -> Icons.Outlined.EmojiSymbols
        EmojiGroup.FLAGS -> Icons.Outlined.Flag
    }
}

private fun EmojiPage.label(): String = when (this) {
    EmojiPage.Recents -> "Récents"
    is EmojiPage.Group -> group.label
}

/** Where a skin tone popup should appear. */
private class ToneTarget(val entry: EmojiEntry, val bounds: Rect)

/** Emoji keyboard panel: categories, recents, skin tones, French search. */
object EmojiPanel : KeyboardPanel {
    override val id = PanelId.EMOJI

    // The panel object is a singleton: state that must survive recomposition / mode switches lives here.
    private val searchEditor = EmojiSearchEditor()
    private var lastPage: Int? = null

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val repo = remember { EmojiRepository.get(host.context) }
        LaunchedEffect(repo) { repo.ensureLoaded() }
        val catalog by repo.catalog.collectAsState()
        val recents by repo.recents.collectAsState()
        var tone by remember { mutableStateOf(SkinTone.sanitize(host.prefs.skinTone)) }
        val toned by produceState<Map<String, String>>(emptyMap(), tone, catalog) {
            value = repo.tonedVariants(tone)
        }
        val theme = host.theme.value

        CompositionLocalProvider(LocalContentColor provides theme.textColor) {
        Box(Modifier.fillMaxSize().background(theme.backgroundColor)) {
            val cat = catalog
            if (cat == null) {
                CircularProgressIndicator(
                    Modifier.align(Alignment.Center).size(28.dp),
                    color = theme.accentColor,
                    strokeWidth = 3.dp,
                )
            } else if (compact) {
                CompactSearch(host, repo, cat, recents, toned)
            } else {
                FullPanel(
                    host = host,
                    repo = repo,
                    catalog = cat,
                    recents = recents,
                    toned = toned,
                    tone = tone,
                    onToneChange = { t ->
                        host.prefs.skinTone = t
                        tone = t
                    },
                )
            }
        }
        }
    }

    // ------------------------------------------------------------------ full panel

    @Composable
    private fun FullPanel(
        host: PanelHost,
        repo: EmojiRepository,
        catalog: EmojiCatalog,
        recents: List<String>,
        toned: Map<String, String>,
        tone: String,
        onToneChange: (String) -> Unit,
    ) {
        val theme = host.theme.value
        val scope = rememberCoroutineScope()
        val pagerState = rememberPagerState(
            initialPage = lastPage ?: if (recents.isEmpty()) 1 else 0,
        ) { PAGES.size }
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }.collect { lastPage = it }
        }
        // Kept still while they are on screen: the next tap must find the emoji where it was.
        val shownRecents = remember(pagerState.currentPage) { repo.recents.value }
        var toneTarget by remember { mutableStateOf<ToneTarget?>(null) }
        var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        var containerWidth by remember { mutableStateOf(0) }

        val commit: (EmojiEntry) -> Unit = { entry ->
            host.commitText(toned[entry.emoji] ?: entry.emoji)
            repo.addRecent(entry.emoji)
        }

        Column(Modifier.fillMaxSize()) {
            CategoryTabs(
                host = host,
                selected = pagerState.currentPage,
                onSelect = { i -> scope.launch { pagerState.scrollToPage(i) } },
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned {
                        origin = it.positionInRoot()
                        containerWidth = it.size.width
                    },
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    key = { it },
                ) { index ->
                    val page = PAGES[index]
                    val items = remember(page, catalog, shownRecents) {
                        when (page) {
                            EmojiPage.Recents -> shownRecents.mapNotNull { catalog.byEmoji[it] }
                            is EmojiPage.Group -> catalog.byGroup[page.group].orEmpty()
                        }
                    }
                    if (items.isEmpty()) {
                        EmptyPage(
                            host,
                            if (page == EmojiPage.Recents) "Vos emoji récents apparaîtront ici" else "Aucun emoji disponible",
                        )
                    } else {
                        EmojiGrid(
                            host = host,
                            items = items,
                            toned = toned,
                            onTap = commit,
                            onLongPress = { entry, bounds ->
                                if (entry.supportsSkinTone) toneTarget = ToneTarget(entry, bounds)
                            },
                        )
                    }
                }
                toneTarget?.let { target ->
                    SkinTonePopup(
                        host = host,
                        target = target,
                        currentTone = tone,
                        modifiers = catalog.modifierBases,
                        origin = origin,
                        containerWidth = containerWidth,
                        onDismiss = { toneTarget = null },
                        onChoose = { t ->
                            toneTarget = null
                            onToneChange(t)
                            host.commitText(SkinTone.apply(target.entry.emoji, t, catalog.modifierBases))
                            repo.addRecent(target.entry.emoji)
                        },
                    )
                }
            }
            BottomBar(host) {
                searchEditor.clear()
                host.setInternalEditor(searchEditor)
            }
        }
    }

    @Composable
    private fun CategoryTabs(host: PanelHost, selected: Int, onSelect: (Int) -> Unit) {
        val theme = host.theme.value
        Row(Modifier.fillMaxWidth().height(40.dp)) {
            PAGES.forEachIndexed { i, page ->
                val active = i == selected
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = null,
                            indication = null,
                        ) { host.keyFeedback(); onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        page.icon(),
                        contentDescription = page.label(),
                        tint = if (active) theme.accentColor else theme.hintColor,
                        modifier = Modifier.size(22.dp),
                    )
                    if (active) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 6.dp)
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(theme.accentColor),
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(theme.dividerColor))
    }

    @Composable
    private fun BottomBar(host: PanelHost, onSearch: () -> Unit) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PanelKeyButton(
                host = host,
                description = "Revenir au clavier",
                onClick = { host.closePanel() },
                modifier = Modifier.width(64.dp).fillMaxHeight(),
            ) { fg -> Text("ABC", color = fg, fontSize = 15.sp) }
            PanelKeyButton(
                host = host,
                description = "Rechercher un emoji",
                onClick = onSearch,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                special = false,
            ) { fg ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, tint = theme.hintColor, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Rechercher un emoji", color = theme.hintColor, fontSize = 14.sp, maxLines = 1)
                }
            }
            PanelKeyButton(
                host = host,
                description = "Effacer",
                onClick = { host.deleteBackward() },
                modifier = Modifier.width(64.dp).fillMaxHeight(),
                repeat = true,
            ) { fg -> Icon(Icons.AutoMirrored.Outlined.Backspace, null, tint = fg, modifier = Modifier.size(22.dp)) }
        }
    }

    @Composable
    private fun EmptyPage(host: PanelHost, message: String) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                message,
                color = host.theme.value.hintColor,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }
    }

    // ------------------------------------------------------------------ grid & cells

    @Composable
    private fun EmojiGrid(
        host: PanelHost,
        items: List<EmojiEntry>,
        toned: Map<String, String>,
        onTap: (EmojiEntry) -> Unit,
        onLongPress: (EmojiEntry, Rect) -> Unit,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 34.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        ) {
            items(items, key = { it.emoji }, contentType = { "emoji" }) { entry ->
                EmojiCell(entry, toned[entry.emoji] ?: entry.emoji, onTap, onLongPress)
            }
        }
    }

    @Composable
    private fun EmojiCell(
        entry: EmojiEntry,
        display: String,
        onTap: (EmojiEntry) -> Unit,
        onLongPress: (EmojiEntry, Rect) -> Unit,
    ) {
        // Plain holder (not state): updating it on every scroll frame must not recompose the cell.
        val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
        val currentTap by rememberUpdatedState(onTap)
        val currentLongPress by rememberUpdatedState(onLongPress)
        Box(
            Modifier
                .height(36.dp)
                .fillMaxWidth()
                .onGloballyPositioned { coords[0] = it }
                .pointerInput(entry) {
                    detectTapGestures(
                        onTap = { currentTap(entry) },
                        onLongPress = {
                            coords[0]?.takeIf { c -> c.isAttached }?.let { c -> currentLongPress(entry, c.boundsInRoot()) }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(display, fontSize = 22.sp, maxLines = 1)
        }
    }

    // ------------------------------------------------------------------ skin tone popup

    @Composable
    private fun SkinTonePopup(
        host: PanelHost,
        target: ToneTarget,
        currentTone: String,
        modifiers: Set<Int>,
        origin: androidx.compose.ui.geometry.Offset,
        containerWidth: Int,
        onDismiss: () -> Unit,
        onChoose: (String) -> Unit,
    ) {
        val theme = host.theme.value
        val density = LocalDensity.current
        val options = remember(target) {
            val paint = Paint()
            (listOf("") + SkinTone.TONES).mapNotNull { t ->
                val e = SkinTone.apply(target.entry.emoji, t, modifiers)
                if (paint.hasGlyph(e)) t to e else null
            }
        }
        val cellPx = with(density) { 44.dp.toPx() }
        val popupW = cellPx * options.size + with(density) { 12.dp.toPx() }
        val popupH = cellPx + with(density) { 12.dp.toPx() }
        val gap = with(density) { 4.dp.toPx() }
        val centerX = target.bounds.center.x - origin.x
        val x = (centerX - popupW / 2).coerceIn(gap, (containerWidth - popupW - gap).coerceAtLeast(gap))
        var y = target.bounds.top - origin.y - popupH - gap
        if (y < 0f) y = target.bounds.bottom - origin.y + gap
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.25f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        ) {
            Row(
                Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .shadow(8.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(theme.popupBackground))
                    .padding(6.dp),
            ) {
                options.forEach { (t, emoji) ->
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (t == currentTone) Modifier.border(2.dp, theme.accentColor, RoundedCornerShape(10.dp))
                                else Modifier,
                            )
                            .clickable { host.keyFeedback(); onChoose(t) },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 26.sp, maxLines = 1) }
                }
            }
        }
    }

    // ------------------------------------------------------------------ compact (search) mode

    @Composable
    private fun CompactSearch(
        host: PanelHost,
        repo: EmojiRepository,
        catalog: EmojiCatalog,
        recents: List<String>,
        toned: Map<String, String>,
    ) {
        val theme = host.theme.value
        val query by searchEditor.text
        val results by produceState<List<EmojiEntry>>(emptyList(), query, catalog) {
            value = if (query.isBlank()) {
                emptyList()
            } else {
                withContext(Dispatchers.Default) { catalog.search.search(query, limit = 120) }
            }
        }
        val shown = if (query.isBlank()) recents.mapNotNull { catalog.byEmoji[it] }
            .ifEmpty { catalog.byGroup[EmojiGroup.SMILEYS].orEmpty().take(40) } else results

        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
            Row(
                Modifier.fillMaxWidth().height(44.dp).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val caret by rememberInfiniteTransition(label = "caret").animateFloat(
                    initialValue = 1f, targetValue = 0f,
                    animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "caretAlpha",
                )
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(theme.keyColor)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Search, null, tint = theme.hintColor, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(searchEditor.hint, color = theme.hintColor, fontSize = 15.sp, maxLines = 1)
                        }
                        CaretText(
                            query, searchEditor.cursor, theme.textColor, theme.accentColor.copy(alpha = caret), 16.sp,
                            singleLine = true, modifier = Modifier.fillMaxWidth(), onTap = searchEditor::moveCursorTo,
                        )
                    }
                }
                PanelKeyButton(
                    host = host,
                    description = "Fermer la recherche",
                    onClick = { host.setInternalEditor(null) },
                    modifier = Modifier.size(width = 44.dp, height = 36.dp),
                    cornerDp = 18,
                ) { fg -> Icon(Icons.Outlined.Close, null, tint = fg, modifier = Modifier.size(20.dp)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Aucun résultat pour « ${query.trim()} »",
                            color = theme.hintColor, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    LazyHorizontalGrid(
                        rows = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                    ) {
                        items(shown, key = { it.emoji }, contentType = { "emoji" }) { entry ->
                            val display = toned[entry.emoji] ?: entry.emoji
                            Box(
                                Modifier
                                    .width(38.dp)
                                    .fillMaxHeight()
                                    .clickable {
                                        host.keyFeedback()
                                        host.commitText(display)
                                        repo.addRecent(entry.emoji)
                                    },
                                contentAlignment = Alignment.Center,
                            ) { Text(display, fontSize = 22.sp, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}
