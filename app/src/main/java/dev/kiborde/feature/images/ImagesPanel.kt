package dev.kiborde.feature.images

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.kiborde.feature.browser.PageProgress
import dev.kiborde.feature.browser.PageView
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

/**
 * Image search: the results page of the user's engine (Google Images by default), above the keys.
 * Opening an image there offers to send it to the app. Also the images kept from earlier, and those
 * imported from the gallery.
 */
object ImagesPanel : KeyboardPanel {
    override val id = PanelId.IMAGES
    override val aboveKeys = true
    override val hidesIdleKeys = true

    @Composable
    override fun Content(host: PanelHost, compact: Boolean) {
        val model = remember { ImagesModel.get(host) }
        val editor = remember(host) { model.SearchEditor(host) }
        val session = model.session
        DisposableEffect(model) {
            session.onMessage = host::showMessage
            session.onTouchEnd = model::lookForPicture
            // The search box of the page: ours does the same, and the keys reach it.
            session.onFieldFocus = { focused ->
                if (focused) {
                    session.leaveField()
                    editor.start()
                }
            }
            if (model.query.isBlank() && model.tab == ImageTab.SEARCH) editor.start()
            onDispose {
                editor.stop()
                session.onMessage = {}
                session.onTouchEnd = {}
                session.onFieldFocus = {}
                model.selected = null
                session.detach()
            }
        }
        // Back to the results, or on to another page: the image is no longer there.
        LaunchedEffect(session.url, session.loading) { if (model.picture != null) model.lookForPicture() }
        LaunchedEffect(session.target) {
            session.target?.let { if (it.isImage) model.pick(it.url) }
            session.target = null
        }

        Column(Modifier.fillMaxSize().background(Color(host.theme.value.background))) {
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
        val session = model.session
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!model.editing && model.tab == ImageTab.SEARCH && session.canGoBack) {
                PanelButton(host, icon = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Page précédente") {
                    model.dismissPicture()
                    session.goBack()
                }
            }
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
            model.selected = null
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
        if (model.session.isBlank) {
            Hint(host, "Tapez votre recherche, puis touchez une image pour l'envoyer.")
            return
        }
        Column {
            PageProgress(host, model.session)
            Box(Modifier.weight(1f)) { PageView(host, model.session) }
            model.picture?.let { picture ->
                val favorites by model.store.favorites.collectAsState()
                ActionBar(host, model, picture.urls.last(), picture.title, picture.link, onSend = { model.send(host, picture) }, onClose = model::dismissPicture) {
                    val starred = favorites.any { it.id == picture.id }
                    PanelButton(
                        host,
                        icon = if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (starred) "Retirer des favoris" else "Ajouter aux favoris",
                        selected = starred,
                    ) { model.toggleFavorite(host, picture) }
                }
            }
        }
    }

    /** What can be done with an image; [extra] is the button that depends on where it is. */
    @Composable
    private fun ActionBar(
        host: PanelHost,
        model: ImagesModel,
        thumbnail: Any,
        title: String,
        link: String?,
        onSend: () -> Unit,
        onClose: () -> Unit,
        extra: @Composable () -> Unit,
    ) {
        val theme = host.theme.value
        Row(
            Modifier.fillMaxWidth().background(Color(theme.background)).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = thumbnail,
                contentDescription = null,
                imageLoader = Images.loader(host.context),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(theme.keyColor()),
            )
            Text(
                title, color = theme.textColor(), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            extra()
            if (link != null) {
                PanelButton(host, icon = Icons.Filled.Link, contentDescription = "Insérer le lien") { host.commitText(link) }
            }
            PanelButton(
                host, label = if (model.sending) "Envoi…" else "Envoyer", icon = Icons.AutoMirrored.Filled.Send,
                primary = true, enabled = !model.sending, onClick = onSend,
            )
            PanelButton(host, icon = Icons.Filled.Close, contentDescription = "Fermer", onClick = onClose)
        }
    }

    // ================================================================== stored images

    @Composable
    private fun SavedImages(host: PanelHost, model: ImagesModel, favorites: Boolean) {
        val images by (if (favorites) model.store.favorites else model.store.mine).collectAsState()
        if (favorites && images.isEmpty()) {
            Hint(host, "Aucun favori pour l'instant.\nOuvrez une image trouvée, puis touchez son cœur.")
            return
        }
        Column {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(96.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            ) {
                if (!favorites) item { ImportTile(host) }
                items(images, key = { it.id }) { image ->
                    AsyncImage(
                        model = image.file,
                        contentDescription = image.title.ifBlank { "Image" },
                        imageLoader = Images.loader(host.context),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(host.theme.value.keyColor())
                            .combinedClickable(
                                onLongClick = { host.keyFeedback(); model.selected = image },
                                onClick = { host.keyFeedback(); model.send(host, image) },
                            ),
                    )
                }
            }
            model.selected?.let { image ->
                ActionBar(host, model, image.file, image.title, image.remoteUrl, onSend = { model.send(host, image) }, onClose = { model.selected = null }) {
                    // Nothing brings the image back: a second tap confirms.
                    var confirming by remember(image.id) { mutableStateOf(false) }
                    PanelButton(
                        host, label = if (confirming) "Supprimer ?" else null, icon = Icons.Filled.DeleteOutline,
                        contentDescription = "Supprimer", selected = confirming,
                    ) {
                        if (confirming) {
                            model.selected = null
                            model.remove(host, image)
                        } else {
                            confirming = true
                        }
                    }
                }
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
                .combinedClickable { host.keyFeedback(); ImportImagesActivity.launch(host.context) },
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
}
