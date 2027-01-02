package dev.kiborde.feature.images

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import dev.kiborde.feature.net.FakeTextField
import dev.kiborde.feature.net.Http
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

/**
 * Image search: a grid of results drawn by the keyboard. Touching an image shows it in large, and it
 * is sent from there. Also the images kept from earlier, and those imported from the gallery.
 */
object ImagesPanel : KeyboardPanel {
    override val id = PanelId.IMAGES
    override val aboveKeys = true
    override val hidesIdleKeys = true

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val model = remember { ImagesModel.get(host) }
        val editor = remember(host) { model.SearchEditor(host) }
        DisposableEffect(model) {
            if (model.search == null && model.tab == ImageTab.SEARCH) editor.start()
            onDispose {
                editor.stop()
                model.preview = null
            }
        }

        Column(Modifier.fillMaxSize().background(Color(host.theme.value.background))) {
            model.preview?.let {
                Preview(host, model, it)
                return@Column
            }
            TopRow(host, model, editor)
            if (model.editing && model.recentSearches.isNotEmpty()) RecentSearches(host, model, editor)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (model.tab) {
                    ImageTab.SEARCH -> SearchResults(host, model)
                    ImageTab.FAVORITES -> SavedImages(host, model, favorites = true)
                    ImageTab.MINE -> SavedImages(host, model, favorites = false)
                }
            }
        }
    }

    @Composable
    private fun TopRow(host: PanelHost, model: ImagesModel, editor: ImagesModel.SearchEditor) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FakeTextField(
                host = host,
                text = model.query,
                hint = editor.hint,
                active = model.editing,
                maxLines = 1,
                editor = editor,
                modifier = Modifier.weight(1f),
                leading = { Icon(Icons.Filled.Search, null, tint = theme.hintColor(), modifier = Modifier.size(16.dp)) },
            ) { editor.start() }
            if (model.editing) {
                if (model.query.isNotEmpty()) {
                    PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Effacer la recherche") { model.query = "" }
                }
                PanelButton(host, icon = Icons.Filled.Search, contentDescription = "Rechercher", primary = true) { editor.onAction() }
            }
            TabButton(host, model, editor, ImageTab.FAVORITES, "Favoris")
            TabButton(host, model, editor, ImageTab.MINE, "Mes images")
            PanelButton(host, icon = Icons.Filled.KeyboardArrowDown, contentDescription = "Fermer les images") { host.closePanel() }
        }
    }

    /** Opens [tab], or goes back to the search when it is open. */
    @Composable
    private fun TabButton(host: PanelHost, model: ImagesModel, editor: ImagesModel.SearchEditor, tab: ImageTab, label: String) {
        val open = model.tab == tab
        PanelButton(
            host,
            icon = if (tab == ImageTab.FAVORITES) Icons.Filled.Favorite else Icons.Filled.PhotoLibrary,
            contentDescription = label,
            selected = open,
        ) {
            editor.stop()
            model.preview = null
            model.tab = if (open) ImageTab.SEARCH else tab
        }
    }

    @Composable
    private fun RecentSearches(host: PanelHost, model: ImagesModel, editor: ImagesModel.SearchEditor) {
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(model.recentSearches) { q ->
                PanelChip(host, q, selected = false, icon = Icons.Filled.History) {
                    model.query = q
                    editor.onAction()
                }
            }
            item {
                PanelButton(host, icon = Icons.Filled.DeleteOutline, contentDescription = "Effacer l'historique de recherche") { model.clearRecentSearches() }
            }
        }
    }

    // ================================================================== search

    @Composable
    private fun SearchResults(host: PanelHost, model: ImagesModel) {
        val search = model.search
        if (search == null) {
            Hint(host, "Tapez votre recherche, puis touchez une image pour la voir en grand.")
            return
        }
        Column {
            if (!model.editing) Filters(host, model)
            when {
                model.results.isNotEmpty() -> ResultGrid(host, model, search)
                model.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(host) }
                model.error != null -> Failure(host, model, Modifier.fillMaxSize())
                else -> Hint(host, "Aucune image pour « ${search.query} ».")
            }
        }
    }

    @Composable
    private fun Filters(host: PanelHost, model: ImagesModel) {
        LazyRow(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            contentPadding = PaddingValues(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(ImageFilter.entries) { filter ->
                PanelChip(host, filter.label, selected = filter == model.filter) { model.filterBy(filter) }
            }
        }
    }

    @Composable
    private fun ResultGrid(host: PanelHost, model: ImagesModel, search: ImageSearch) {
        val grid = model.grid
        // A screen of GIFs weighs some 20 MB: on mobile data, they only move in the grid if asked to.
        val animate = remember(search) { host.prefs.gifsOnMobileData || !Http.isMetered(host.context) }
        // The next results are asked for before the end is in sight.
        LaunchedEffect(grid, search) {
            snapshotFlow {
                val last = grid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: 0
                // An error waits for the user: no endless retries.
                !model.loading && model.error == null && last >= model.results.size - PRELOAD
            }.collect { if (it) model.loadMore() }
        }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(104.dp),
            state = grid,
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalItemSpacing = 6.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (search.isFallback) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Text("Bing ne répond pas : images libres d'Openverse.", color = host.theme.value.hintColor(), fontSize = 12.sp)
                }
            }
            items(model.results, key = { it.url }) { image ->
                val ratio = if (image.width > 0 && image.height > 0) image.width.toFloat() / image.height else 1f
                Box {
                    Tile(host, image.thumbnail, image.title, ratio.coerceIn(MIN_RATIO, MAX_RATIO)) { model.preview = ImagePreview(image) }
                    if (image.isGif) {
                        if (animate) MovingCopy(host, image, Modifier.matchParentSize())
                        GifBadge(Modifier.align(Alignment.BottomStart))
                    }
                }
            }
            if (model.loading) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { Spinner(host) }
                }
            } else if (model.error != null) {
                item(span = StaggeredGridItemSpan.FullLine) { Failure(host, model, Modifier.fillMaxWidth()) }
            }
        }
    }

    @Composable
    private fun Tile(host: PanelHost, model: Any, title: String, ratio: Float, onClick: () -> Unit) {
        AsyncImage(
            model = imageRequest(host, model),
            contentDescription = title.ifBlank { "Image" },
            imageLoader = Images.loader(host.context),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(12.dp))
                .background(host.theme.value.keyColor())
                .clickable { host.keyFeedback(); onClick() },
        )
    }

    /** Covers the still thumbnail of a GIF once loaded. */
    @Composable
    private fun MovingCopy(host: PanelHost, image: FoundImage, modifier: Modifier) {
        // Not for the tiles that only pass by.
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(SETTLE_MS); settled = true }
        if (!settled) return
        AsyncImage(
            model = imageRequest(host, image.animated ?: image.url),
            contentDescription = null,
            imageLoader = Images.loader(host.context),
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(12.dp)),
        )
    }

    @Composable
    private fun GifBadge(modifier: Modifier) {
        Text(
            "GIF", color = Color.White, fontSize = 10.sp,
            modifier = modifier.padding(6.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp),
        )
    }

    /** In incognito, nothing of what was looked at stays on the disk. */
    private fun imageRequest(host: PanelHost, data: Any): ImageRequest = ImageRequest.Builder(host.context)
        .data(data)
        .diskCachePolicy(if (host.prefs.incognito) CachePolicy.DISABLED else CachePolicy.ENABLED)
        .build()

    @Composable
    private fun Spinner(host: PanelHost) {
        CircularProgressIndicator(Modifier.size(28.dp), color = host.theme.value.accentColor(), strokeWidth = 3.dp)
    }

    @Composable
    private fun Failure(host: PanelHost, model: ImagesModel, modifier: Modifier) {
        Column(
            modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Text(model.error.orEmpty(), color = host.theme.value.hintColor(), fontSize = 13.sp, textAlign = TextAlign.Center)
            PanelButton(host, label = "Réessayer", icon = Icons.Filled.Refresh) { model.loadMore() }
        }
    }

    // ================================================================== preview

    /** The image in large, and what can be done with it. */
    @Composable
    private fun Preview(host: PanelHost, model: ImagesModel, image: ImagePreview) {
        val theme = host.theme.value
        var complete by remember(image) { mutableStateOf(false) }
        var source by remember(image) { mutableIntStateOf(0) }
        val missing = image.isGif && source >= image.sources.size
        // What the buttons act on: a GIF that no site gives can only be sent still, and the button says so.
        val available = if (missing) image.asStill() else image
        Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PanelButton(host, icon = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour aux images") { model.preview = null }
                Column(Modifier.weight(1f)) {
                    if (image.title.isNotBlank()) {
                        Text(image.title, color = theme.textColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(image.detail, color = theme.hintColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(theme.keyColor()),
                contentAlignment = Alignment.Center,
            ) {
                // The reduced copy is there at once; the image covers it when it arrives, from the first source that has it.
                if (!complete) image.still?.let { LargeImage(host, it, null) }
                image.sources.getOrNull(source)?.let {
                    LargeImage(host, image.saved?.file ?: it, image.title.ifBlank { "Image" }, onFailed = { source++ }) { complete = true }
                }
                if (image.isGif && !complete) GifStatus(missing, Modifier.align(Alignment.BottomCenter))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (image.saved == null) FavoriteButton(host, model, available) else DeleteButton(host, model, image.saved)
                image.link?.let { link ->
                    PanelButton(host, icon = Icons.Filled.Link, contentDescription = "Insérer le lien") { host.commitText(link) }
                }
                PanelButton(
                    host, label = if (model.sending) "Envoi…" else if (missing) "Envoyer l'image fixe" else "Envoyer", icon = Icons.AutoMirrored.Filled.Send,
                    primary = true, enabled = !model.sending, modifier = Modifier.weight(1f),
                ) { model.send(host, available) }
            }
        }
    }

    @Composable
    private fun LargeImage(host: PanelHost, data: Any, description: String?, onFailed: () -> Unit = {}, onLoaded: () -> Unit = {}) {
        AsyncImage(
            model = imageRequest(host, data),
            contentDescription = description,
            imageLoader = Images.loader(host.context),
            contentScale = ContentScale.Fit,
            onSuccess = { onLoaded() },
            onError = { onFailed() },
            modifier = Modifier.fillMaxSize(),
        )
    }

    /** Without it, the still copy would pass for a GIF that does not move. */
    @Composable
    private fun GifStatus(missing: Boolean, modifier: Modifier) {
        Row(
            modifier.padding(10.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!missing) CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            Text(if (missing) "Le site ne donne pas ce GIF." else "Chargement du GIF…", color = Color.White, fontSize = 12.sp)
        }
    }

    @Composable
    private fun FavoriteButton(host: PanelHost, model: ImagesModel, image: ImagePreview) {
        val favorites by model.store.favorites.collectAsState()
        val starred = favorites.any { it.id == image.id }
        PanelButton(
            host,
            icon = if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (starred) "Retirer des favoris" else "Ajouter aux favoris",
            selected = starred,
        ) { model.toggleFavorite(host, image) }
    }

    /** Nothing brings the image back: a second tap confirms. */
    @Composable
    private fun DeleteButton(host: PanelHost, model: ImagesModel, image: SavedImage) {
        var confirming by remember(image) { mutableStateOf(false) }
        PanelButton(
            host, label = if (confirming) "Supprimer ?" else null, icon = Icons.Filled.DeleteOutline,
            contentDescription = "Supprimer", selected = confirming,
        ) { if (confirming) model.remove(host, image) else confirming = true }
    }

    // ================================================================== stored images

    @Composable
    private fun SavedImages(host: PanelHost, model: ImagesModel, favorites: Boolean) {
        val images by (if (favorites) model.store.favorites else model.store.mine).collectAsState()
        if (favorites && images.isEmpty()) {
            Hint(host, "Aucun favori pour l'instant.\nTouchez une image trouvée, puis son cœur.")
            return
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (!favorites) item { ImportTile(host) }
            items(images, key = { it.id }) { image ->
                Tile(host, image.file, image.title, ratio = 1f) { model.preview = ImagePreview(image) }
            }
        }
    }

    @Composable
    private fun ImportTile(host: PanelHost) {
        val theme = host.theme.value
        Column(
            Modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(theme.keyBackgroundPressed))
                .clickable { host.keyFeedback(); ImportImagesActivity.launch(host.context) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Filled.AddPhotoAlternate, null, tint = theme.accentColor(), modifier = Modifier.size(30.dp))
            Text("Importer", color = theme.accentColor(), fontSize = 12.sp)
        }
    }

    @Composable
    private fun Hint(host: PanelHost, message: String) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text(message, color = host.theme.value.hintColor(), fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
    /** Results left below the screen when the next ones are asked for. */
    private const val PRELOAD = 12

    /** Time a GIF stays in sight before its moving copy is asked for. */
    private const val SETTLE_MS = 400L

    /** A panorama or a long strip is cropped: it would fill the grid alone. */
    private const val MIN_RATIO = 0.5f
    private const val MAX_RATIO = 2f
}
