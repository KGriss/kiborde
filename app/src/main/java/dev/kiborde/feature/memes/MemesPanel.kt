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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
 * Meme bank: Imgflip templates, hot Reddit memes (French and international), favorites, the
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
        DisposableEffect(model) { onDispose { editors.release() } }

        val searching = model.query.isNotBlank()
        LaunchedEffect(model.tab) { model.ensureLoaded() }
        LaunchedEffect(searching) {
            if (searching) {
                model.ensureLoaded(MemeTab.TRENDING)
                model.ensureLoaded(MemeTab.REDDIT)
            }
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

    @Composable
    private fun BrowseScreen(host: PanelHost, model: MemesModel, editors: MemesEditors, compact: Boolean) {
        val theme = host.theme.value
        val favorites by model.store.favorites.collectAsState()
        val mine by model.store.mine.collectAsState()
        val searching = model.query.isNotBlank()

        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FakeTextField(
                    host = host,
                    text = model.query,
                    hint = "Rechercher un mème",
                    active = model.editing == EditTarget.SEARCH,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                    leading = { Icon(Icons.Filled.Search, null, tint = theme.hintColor(), modifier = Modifier.size(18.dp)) },
                    trailing = {
                        if (model.query.isNotEmpty()) {
                            Icon(
                                Icons.Filled.Close, "Effacer", tint = theme.hintColor(),
                                modifier = Modifier.size(20.dp).combinedClickable { host.keyFeedback(); model.query = "" },
                            )
                        }
                    },
                ) { editors.activate(EditTarget.SEARCH) }
                if (!searching && model.tab in setOf(MemeTab.TRENDING, MemeTab.REDDIT, MemeTab.CREATE)) {
                    PanelButton(host, icon = Icons.Filled.Refresh, contentDescription = "Actualiser") { model.refresh() }
                }
            }

            if (!compact) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MemeTab.entries.toList()) { t ->
                        PanelChip(host, t.label, selected = !searching && model.tab == t) {
                            model.query = ""
                            model.tab = t
                            if (model.editing == EditTarget.SEARCH) editors.release()
                        }
                    }
                }
            }

            val status: Load<*>
            val cells: List<Cell>
            var emptyMessage = "Rien à afficher."
            if (searching) {
                val results = model.searchResults(favorites, mine)
                cells = results.map { Cell(it) }
                status = if (results.isEmpty() && (model.trending is Load.Loading || model.reddit is Load.Loading)) Load.Loading else Load.Ok(Unit)
                emptyMessage = "Aucun mème trouvé pour « ${model.query.trim()} »."
            } else {
                when (model.tab) {
                    MemeTab.TRENDING -> {
                        status = model.trending
                        cells = ((model.trending as? Load.Ok)?.value ?: emptyList()).map { Cell(it) }
                    }
                    MemeTab.REDDIT -> {
                        status = model.reddit
                        cells = ((model.reddit as? Load.Ok)?.value ?: emptyList()).map { Cell(it) }
                        emptyMessage = "Aucun mème image trouvé. Vérifiez les subreddits dans les réglages."
                    }
                    MemeTab.FAVORITES -> {
                        status = Load.Ok(Unit)
                        cells = favorites.map { Cell(it) }
                        emptyMessage = "Aucun favori. Appui long sur un mème, puis « Ajouter aux favoris »."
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

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    cells.isNotEmpty() && !(cells.size == 1 && cells[0].meme == null && status !is Load.Ok) ->
                        MemeGrid(host, model, editors, cells, favorites.map { it.id }.toSet(), compact)
                    status is Load.Loading || status is Load.Idle -> CenterBox {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = theme.accentColor())
                    }
                    status is Load.Failed -> CenterBox {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(status.message, color = ErrorColor, fontSize = 13.sp, textAlign = TextAlign.Center)
                            PanelButton(host, label = "Réessayer", icon = Icons.Filled.Refresh) { model.refresh() }
                        }
                    }
                    else -> CenterBox {
                        Text(emptyMessage, color = theme.hintColor(), fontSize = 13.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }

    @Composable
    private fun CenterBox(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) { content() }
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
                MemeTile(host, meme, favoriteIds.contains(meme.id), model.sendingId == meme.id, modifier,
                    onClick = { onTap(meme) }, onLongClick = { host.keyFeedback(); model.overlay = meme })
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
            LazyVerticalGrid(
                columns = GridCells.Adaptive(84.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(cells, key = { it.meme?.id ?: "import" }) { c -> tile(c, Modifier.fillMaxWidth().aspectRatio(1f)) }
            }
        }
    }

    private fun Meme.thumbModel(): Any = if (isLocal) File(thumbUrl) else thumbUrl

    @Composable
    private fun MemeTile(
        host: PanelHost,
        meme: Meme,
        favorite: Boolean,
        sending: Boolean,
        modifier: Modifier,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
    ) {
        val theme = host.theme.value
        val ctx = LocalContext.current
        Box(
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(theme.keyColor())
                .combinedClickable(onLongClick = onLongClick, onClick = { host.keyFeedback(); onClick() }),
        ) {
            AsyncImage(
                model = meme.thumbModel(),
                contentDescription = meme.title.ifBlank { "Mème" },
                imageLoader = Images.loader(ctx),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (favorite) {
                Icon(
                    Icons.Filled.Star, null, tint = Color(0xFFFFC107),
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(16.dp),
                )
            }
            if (meme.isGif) {
                Text(
                    "GIF", color = Color.White, fontSize = 9.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(3.dp)
                        .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                )
            }
            if (sending) {
                Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.White)
                }
            }
        }
    }

    @Composable
    private fun ImportTile(host: PanelHost, modifier: Modifier) {
        val theme = host.theme.value
        Column(
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(theme.accentColor().copy(alpha = 0.18f))
                .combinedClickable { host.keyFeedback(); dev.kiborde.feature.memes.ImportImagesActivity.launch(host.context) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.AddPhotoAlternate, "Importer des images", tint = theme.accentColor(), modifier = Modifier.size(28.dp))
            Text("Importer", color = theme.accentColor(), fontSize = 11.sp)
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
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(theme.keyColor()),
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
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (meme.title.isNotBlank() && !compact) {
                    Text(meme.title, color = theme.textColor(), fontSize = 12.sp, maxLines = 3)
                }
                PanelButton(host, label = "Envoyer", icon = Icons.Filled.Send, primary = true, modifier = Modifier.fillMaxWidth()) {
                    model.overlay = null
                    model.send(host, meme)
                }
                PanelButton(host, label = "Créer un mème", icon = Icons.Filled.Edit, modifier = Modifier.fillMaxWidth()) {
                    model.openCreator(meme)
                    editors.activate(EditTarget.TOP)
                }
                if (meme.source == MemeSource.LOCAL) {
                    PanelButton(host, label = "Supprimer", icon = Icons.Filled.DeleteOutline, modifier = Modifier.fillMaxWidth()) {
                        model.overlay = null
                        model.delete(host, meme)
                    }
                } else {
                    PanelButton(
                        host,
                        label = if (isFav) "Retirer des favoris" else "Ajouter aux favoris",
                        icon = if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) { model.toggleFavorite(host, meme) }
                }
                meme.remoteUrl?.let { link ->
                    PanelButton(host, label = "Copier le lien", icon = Icons.Filled.ContentCopy, modifier = Modifier.fillMaxWidth()) {
                        val cm = host.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Mème", link))
                        host.showMessage("Lien copié")
                    }
                }
                PanelButton(host, label = "Fermer", icon = Icons.Filled.Close, modifier = Modifier.fillMaxWidth()) {
                    model.overlay = null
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
                Modifier.weight(0.9f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(theme.keyColor()),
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
                ) { editors.activate(EditTarget.TOP) }
                FakeTextField(
                    host, st.bottom, "Texte du bas", model.editing == EditTarget.BOTTOM,
                    Modifier.fillMaxWidth().weight(1f, fill = false), maxLines = if (compact) 1 else 2,
                ) { editors.activate(EditTarget.BOTTOM) }
                Box(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PanelButton(host, icon = Icons.Filled.ArrowBack, contentDescription = "Retour") {
                        editors.release()
                        model.closeCreator()
                    }
                    PanelButton(host, icon = Icons.Filled.Save, contentDescription = "Enregistrer dans Mes images", enabled = !st.loading && st.error == null && !st.busy) {
                        model.saveCreation(host)
                    }
                    PanelButton(
                        host, label = if (st.busy) "…" else "Envoyer", icon = Icons.Filled.Send, primary = true,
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
