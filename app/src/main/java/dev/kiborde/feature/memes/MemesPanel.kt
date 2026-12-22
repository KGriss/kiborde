package dev.kiborde.feature.memes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.kiborde.feature.net.FakeTextField
import dev.kiborde.feature.net.Images
import dev.kiborde.feature.net.PanelButton
import dev.kiborde.feature.net.PanelChip
import dev.kiborde.feature.net.accentColor
import dev.kiborde.feature.net.hintColor
import dev.kiborde.feature.net.keyColor
import dev.kiborde.feature.net.textColor
import dev.kiborde.panel.KeyboardPanel
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.PanelId
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Meme bank: Imgflip and Memegen templates, hot Reddit and Lemmy memes (French and international), favorites, the
 * user's own images and a local meme creator. Tap a tile to send the image to the app
 * (InputConnection#commitContent, with link / clipboard fallbacks), long-press for more.
 *
 * Text fields (search, caption of the creator) are [dev.kiborde.panel.InternalEditor]s.
 */
object MemesPanel : KeyboardPanel {
    override val id = PanelId.MEMES

    private val ErrorColor = Color(0xFFE57373)

    /** A grid cell: a meme, or the "import" tile when [meme] is null. */
    private data class Cell(val meme: Meme?)

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val model = remember { MemesModel.get(host) }
        val editors = remember(host) { MemesEditors(model, host) }
        DisposableEffect(model) {
            onDispose {
                editors.release()
                // Reopening the panel starts from the grid, not from a stale long-press menu.
                model.overlay = null
                if (model.query.isBlank()) model.searchOpen = false
            }
        }

        val searching = model.query.isNotBlank()
        LaunchedEffect(model.tab) { model.ensureLoaded() }
        LaunchedEffect(searching) {
            if (searching) {
                model.ensureLoaded(MemeTab.TRENDING)
                model.ensureLoaded(MemeTab.FEED)
            }
        }
        // Web search once the user pauses typing (Enter searches at once).
        LaunchedEffect(model.query) {
            if (model.query.isNotBlank()) delay(MemesModel.SEARCH_DEBOUNCE_MS)
            model.searchRemote(model.query)
        }

        val theme = host.theme.value
        Box(Modifier.fillMaxSize().background(Color(theme.background))) {
            val creator = model.creator
            if (creator != null) {
                CreatorScreen(host, model, editors, creator, compact)
            } else {
                BrowseScreen(host, model, editors, compact)
            }
            model.overlay?.let { OverlayMenu(host, model, editors, it, compact) }
        }
    }

    // ================================================================== browsing

    private fun MemeTab.icon(): ImageVector = when (this) {
        MemeTab.TRENDING -> Icons.AutoMirrored.Filled.TrendingUp
        MemeTab.FEED -> Icons.Filled.Forum
        MemeTab.FAVORITES -> Icons.Filled.Favorite
        MemeTab.MINE -> Icons.Filled.PhotoLibrary
        MemeTab.CREATE -> Icons.Filled.Brush
    }

    @Composable
    private fun BrowseScreen(host: PanelHost, model: MemesModel, editors: MemesEditors, compact: Boolean) {
        val theme = host.theme.value
        val favorites by model.store.favorites.collectAsState()
        val mine by model.store.mine.collectAsState()
        val searching = model.query.isNotBlank()
        val searchShown = model.searchOpen || searching || compact

        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // One row only, so the images get the room: the tabs, or the search field.
            Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (searchShown) {
                    FakeTextField(
                        host = host,
                        text = model.query,
                        hint = "Rechercher un mème",
                        active = model.editing == EditTarget.SEARCH,
                        editor = editors.field(EditTarget.SEARCH),
                        maxLines = 1,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        leading = { Icon(Icons.Filled.Search, null, tint = theme.accentColor(), modifier = Modifier.size(18.dp)) },
                    ) { editors.activate(EditTarget.SEARCH) }
                    if (model.searchOpen || searching || model.editing == EditTarget.SEARCH) {
                        PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Fermer la recherche") {
                            model.query = ""
                            model.searchOpen = false
                            if (model.editing == EditTarget.SEARCH) editors.release()
                        }
                    }
                } else {
                    PanelButton(host, icon = Icons.Filled.Search, contentDescription = "Rechercher un mème", selected = true) {
                        model.searchOpen = true
                        editors.activate(EditTarget.SEARCH)
                    }
                    LazyRow(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(MemeTab.entries.toList()) { t ->
                            PanelChip(host, t.label, selected = model.tab == t, icon = t.icon()) {
                                model.tab = t
                            }
                        }
                    }
                    if (model.tab in setOf(MemeTab.TRENDING, MemeTab.FEED, MemeTab.CREATE)) {
                        PanelButton(host, icon = Icons.Filled.Refresh, contentDescription = "Actualiser") { model.refresh() }
                    }
                }
            }

            val status: Load<*>
            val cells: List<Cell>
            var emptyIcon: ImageVector = Icons.Filled.Image
            var emptyMessage = "Rien à afficher."
            if (searchShown && !searching) {
                SearchIdeas(host, model)
            }
            if (searching) {
                val results = model.searchResults(favorites, mine).filter { model.broken[it.id] != true }
                cells = results.map { Cell(it) }
                val remote = model.remote
                status = when {
                    results.isNotEmpty() -> Load.Ok(Unit)
                    model.remoteSearching -> Load.Loading
                    remote is Load.Failed -> remote
                    else -> Load.Ok(Unit)
                }
                emptyIcon = Icons.Filled.SearchOff
                emptyMessage = "Aucun mème trouvé pour « ${model.query.trim()} »." +
                    (model.englishQuery?.let { "\nRecherché aussi : « $it »." } ?: "")
                if (results.isNotEmpty() && model.remoteSearching) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = theme.accentColor(),
                        trackColor = Color.Transparent,
                    )
                }
            } else {
                when (model.tab) {
                    MemeTab.TRENDING -> {
                        status = model.trending
                        cells = ((model.trending as? Load.Ok)?.value ?: emptyList()).map { Cell(it) }
                    }
                    MemeTab.FEED -> {
                        status = model.feed
                        cells = ((model.feed as? Load.Ok)?.value ?: emptyList()).map { Cell(it) }
                        emptyIcon = Icons.Filled.Forum
                        emptyMessage = "Aucun mème image trouvé. Réessayez plus tard."
                    }
                    MemeTab.FAVORITES -> {
                        status = Load.Ok(Unit)
                        cells = favorites.map { Cell(it) }
                        emptyIcon = Icons.Filled.FavoriteBorder
                        emptyMessage = "Aucun favori pour l'instant.\nTouchez le cœur d'un mème pour le garder ici."
                    }
                    MemeTab.MINE -> {
                        status = Load.Ok(Unit)
                        cells = listOf(Cell(null)) + mine.map { Cell(it) }
                    }
                    MemeTab.CREATE -> {
                        status = if (mine.isNotEmpty()) Load.Ok(Unit) else model.trending
                        cells = listOf(Cell(null)) + mine.map { Cell(it) } +
                            ((model.trending as? Load.Ok)?.value ?: emptyList()).map { Cell(it) }
                    }
                }
            }

            if (!searching && model.tab == MemeTab.CREATE && !compact) {
                Text(
                    "Choisissez un modèle, puis écrivez votre texte.",
                    color = theme.hintColor(), fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    cells.isNotEmpty() && !(cells.size == 1 && cells[0].meme == null && status !is Load.Ok) ->
                        MemeGrid(host, model, editors, cells, favorites.map { it.id }.toSet(), compact)
                    status is Load.Loading || status is Load.Idle -> CenterBox {
                        CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 4.dp, color = theme.accentColor())
                    }
                    status is Load.Failed -> EmptyState(host, Icons.Filled.CloudOff, status.message) {
                        PanelButton(host, label = "Réessayer", icon = Icons.Filled.Refresh, primary = true) {
                            if (searching) model.searchRemote(model.query) else model.refresh()
                        }
                    }
                    else -> EmptyState(host, emptyIcon, emptyMessage)
                }
            }
        }
    }

    /** Under an empty search field: the recent searches, then a few ideas, as one-tap chips. */
    @Composable
    private fun SearchIdeas(host: PanelHost, model: MemesModel) {
        val recent = model.recentSearches
        val ideas = MemesModel.SEARCH_IDEAS.filter { idea -> recent.none { it.equals(idea, ignoreCase = true) } }
        LazyRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(recent, key = { "r:$it" }) { q ->
                PanelChip(host, q, selected = false, icon = Icons.Filled.History) { model.query = q }
            }
            items(ideas, key = { "i:$it" }) { q ->
                PanelChip(host, q, selected = false) { model.query = q }
            }
            if (recent.isNotEmpty()) {
                item(key = "clear") {
                    PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Effacer l'historique de recherche") { model.clearRecentSearches() }
                }
            }
        }
    }

    @Composable
    private fun CenterBox(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) { content() }
    }

    /** Big tonal icon in a soft circle, a message and an optional action. */
    @Composable
    private fun EmptyState(host: PanelHost, icon: ImageVector, message: String, action: (@Composable () -> Unit)? = null) {
        val theme = host.theme.value
        CenterBox {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(Color(theme.keyBackgroundPressed)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = theme.accentColor(), modifier = Modifier.size(28.dp))
                }
                Text(message, color = theme.hintColor(), fontSize = 13.sp, textAlign = TextAlign.Center)
                action?.invoke()
            }
        }
    }

    @Composable
    private fun MemeGrid(
        host: PanelHost,
        model: MemesModel,
        editors: MemesEditors,
        cells: List<Cell>,
        favoriteIds: Set<String>,
        compact: Boolean,
    ) {
        val onTap: (Meme) -> Unit = { meme ->
            if (model.tab == MemeTab.CREATE && model.query.isBlank()) {
                model.openCreator(meme)
                editors.activate(EditTarget.TOP)
            } else {
                model.send(host, meme)
            }
        }
        val tile: @Composable (Cell, Modifier) -> Unit = { cell, modifier ->
            val meme = cell.meme
            if (meme == null) {
                ImportTile(host, modifier)
            } else {
                MemeTile(
                    host, model, meme, favoriteIds.contains(meme.id), model.sendingId == meme.id, modifier,
                    onClick = { onTap(meme) },
                    onLongClick = { host.keyFeedback(); model.overlay = meme },
                    onToggleFavorite = if (meme.source == MemeSource.LOCAL) null else ({ model.toggleFavorite(host, meme) }),
                )
            }
        }
        if (compact) {
            LazyHorizontalGrid(
                rows = GridCells.Fixed(1),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(cells, key = { it.meme?.id ?: "import" }) { c -> tile(c, Modifier.fillMaxHeight().aspectRatio(1f)) }
            }
        } else {
            // Mosaic: every image keeps its proportions (known once its thumbnail is loaded).
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(104.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalItemSpacing = 6.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(cells, key = { it.meme?.id ?: "import" }) { c ->
                    val ratio = c.meme?.let { model.ratios[it.id] } ?: 1f
                    tile(c, Modifier.fillMaxWidth().aspectRatio(ratio))
                }
            }
        }
    }

    private fun Meme.thumbModel(): Any = if (isLocal) File(thumbUrl) else thumbUrl

    @Composable
    private fun MemeTile(
        host: PanelHost,
        model: MemesModel,
        meme: Meme,
        favorite: Boolean,
        sending: Boolean,
        modifier: Modifier,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        onToggleFavorite: (() -> Unit)?,
    ) {
        val theme = host.theme.value
        val ctx = LocalContext.current
        Box(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(theme.keyColor())
                .combinedClickable(onLongClick = onLongClick, onClick = { host.keyFeedback(); onClick() }),
        ) {
            AsyncImage(
                model = meme.thumbModel(),
                contentDescription = meme.title.ifBlank { "Mème" },
                imageLoader = Images.loader(ctx),
                contentScale = ContentScale.Crop,
                onSuccess = { st ->
                    val size = st.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f && model.ratios[meme.id] == null) {
                        model.ratios[meme.id] = (size.width / size.height).coerceIn(0.56f, 1.9f)
                    }
                },
                // Web results sometimes point to images that no longer load: drop their tile
                // rather than leaving an empty box in the mosaic.
                onError = { if (!meme.isLocal) model.broken[meme.id] = true },
                modifier = Modifier.fillMaxSize(),
            )
            if (onToggleFavorite != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .combinedClickable { host.keyFeedback(); onToggleFavorite() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (favorite) "Retirer des favoris" else "Ajouter aux favoris",
                        tint = if (favorite) Color(0xFFFF8A9A) else Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            if (meme.isGif) {
                Text(
                    "GIF", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                        .background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            if (sending) {
                Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp, color = Color.White)
                }
            }
        }
    }

    @Composable
    private fun ImportTile(host: PanelHost, modifier: Modifier) {
        val theme = host.theme.value
        Column(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(theme.keyBackgroundPressed))
                .combinedClickable { host.keyFeedback(); dev.kiborde.feature.memes.ImportImagesActivity.launch(host.context) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Filled.AddPhotoAlternate, "Importer des images", tint = theme.accentColor(), modifier = Modifier.size(30.dp))
            Text("Importer", color = theme.accentColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }

    // ================================================================== long-press menu

    @Composable
    private fun OverlayMenu(host: PanelHost, model: MemesModel, editors: MemesEditors, meme: Meme, compact: Boolean) {
        val theme = host.theme.value
        val ctx = LocalContext.current
        val favorites by model.store.favorites.collectAsState()
        val isFav = favorites.any { it.id == meme.id }
        Row(
            Modifier.fillMaxSize().background(Color(theme.background)).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.weight(1.1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(theme.keyColor()),
                contentAlignment = Alignment.Center,
            ) {
                // Full image (animated for GIFs) as a preview before sending.
                AsyncImage(
                    model = if (meme.isLocal) File(meme.fullUrl) else meme.fullUrl,
                    contentDescription = meme.title,
                    imageLoader = Images.loader(ctx),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meme.title.ifBlank { "Mème" }, color = theme.textColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Fermer") { model.overlay = null }
                }
                PanelButton(host, label = "Envoyer", icon = Icons.AutoMirrored.Filled.Send, primary = true, modifier = Modifier.fillMaxWidth()) {
                    model.overlay = null
                    model.send(host, meme)
                }
                PanelButton(host, label = "Créer un mème", icon = Icons.Filled.Brush, modifier = Modifier.fillMaxWidth()) {
                    model.openCreator(meme)
                    editors.activate(EditTarget.TOP)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (meme.source == MemeSource.LOCAL) {
                        // Nothing brings the image back: a second tap confirms.
                        var confirming by remember(meme.id) { mutableStateOf(false) }
                        PanelButton(
                            host, label = if (confirming) "Supprimer ?" else null, icon = Icons.Filled.DeleteOutline,
                            contentDescription = "Supprimer", selected = confirming, modifier = Modifier.weight(1f),
                        ) {
                            if (confirming) {
                                model.overlay = null
                                model.delete(host, meme)
                            } else {
                                confirming = true
                            }
                        }
                    } else {
                        PanelButton(
                            host,
                            icon = if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (isFav) "Retirer des favoris" else "Ajouter aux favoris",
                            selected = isFav,
                            modifier = Modifier.weight(1f),
                        ) { model.toggleFavorite(host, meme) }
                    }
                    meme.remoteUrl?.let { link ->
                        PanelButton(host, icon = Icons.Filled.Link, contentDescription = "Copier le lien", modifier = Modifier.weight(1f)) {
                            val cm = host.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Mème", link))
                            host.showMessage("Lien copié")
                        }
                    }
                }
            }
        }
    }

    // ================================================================== creator

    @Composable
    private fun CreatorScreen(host: PanelHost, model: MemesModel, editors: MemesEditors, st: CreatorState, compact: Boolean) {
        val theme = host.theme.value

        // Live preview, re-rendered shortly after each keystroke.
        LaunchedEffect(st, st.top, st.bottom, st.loading) {
            val base = st.previewBase
            if (st.loading || base == null) return@LaunchedEffect
            delay(60)
            val bmp = withContext(Dispatchers.Default) { MemeRenderer.render(base, st.top, st.bottom, maxSide = 480, minSide = 0) }
            st.preview = bmp.asImageBitmap()
        }

        Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(0.9f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(theme.keyColor()),
                contentAlignment = Alignment.Center,
            ) {
                val preview = st.preview
                when {
                    st.error != null -> Text(st.error!!, color = ErrorColor, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
                    preview != null -> Image(preview, "Aperçu du mème", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp, color = theme.accentColor())
                }
            }
            Column(Modifier.weight(1.1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FakeTextField(
                    host, st.top, "Texte du haut", model.editing == EditTarget.TOP,
                    Modifier.fillMaxWidth().weight(1f, fill = false), maxLines = if (compact) 1 else 2,
                    editor = editors.field(EditTarget.TOP),
                ) { editors.activate(EditTarget.TOP) }
                FakeTextField(
                    host, st.bottom, "Texte du bas", model.editing == EditTarget.BOTTOM,
                    Modifier.fillMaxWidth().weight(1f, fill = false), maxLines = if (compact) 1 else 2,
                    editor = editors.field(EditTarget.BOTTOM),
                ) { editors.activate(EditTarget.BOTTOM) }
                Box(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PanelButton(host, icon = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") {
                        editors.release()
                        model.closeCreator()
                    }
                    PanelButton(host, icon = Icons.Filled.Save, contentDescription = "Enregistrer dans Mes images", enabled = !st.loading && st.error == null && !st.busy) {
                        model.saveCreation(host)
                    }
                    PanelButton(
                        host, label = if (st.busy) "…" else "Envoyer", icon = Icons.AutoMirrored.Filled.Send, primary = true,
                        enabled = !st.loading && st.error == null && !st.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        editors.release()
                        model.sendCreation(host)
                    }
                }
            }
        }
    }
}
