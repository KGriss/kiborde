package dev.kiborde.feature.images

import android.content.Context
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.feature.net.Http
import dev.kiborde.feature.net.ImageSender
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.SharedMedia
import dev.kiborde.feature.net.fetchString
import dev.kiborde.feature.net.private
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.TextFieldEditor
import dev.kiborde.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Protocol
import okhttp3.Request
import java.util.Locale

enum class ImageTab { SEARCH, FAVORITES, MINE }

/**
 * An image shown in large before it is sent.
 *
 * @property sources where to get it, best first: addresses, or the path of a stored image.
 * @property link address to insert as text, null for an image of the gallery.
 * @property saved the stored image, null for a search result.
 * @property still copy to show until the image arrives.
 * @property isGif its [sources] are then all animated: a still copy is never sent in its place.
 */
data class ImagePreview(
    val id: String,
    val title: String,
    val detail: String,
    val sources: List<String>,
    val link: String?,
    val saved: SavedImage? = null,
    val still: String? = null,
    val isGif: Boolean = false,
) {
    constructor(image: FoundImage) : this(
        id = image.url,
        title = image.title,
        detail = listOfNotNull(
            image.site.ifEmpty { null },
            if (image.width > 0 && image.height > 0) "${image.width} × ${image.height}" else null,
        ).joinToString(" · "),
        // The copy of a GIF comes first: it is quicker, and there when the site of the original is not.
        sources = if (image.isGif) listOfNotNull(image.animated, image.url) else listOf(image.url, image.reduced),
        link = image.url,
        still = image.reduced,
        isGif = image.isGif,
    )

    /** The still copy alone, for a GIF that cannot be had. */
    fun asStill() = copy(sources = listOfNotNull(still), isGif = false)

    constructor(image: SavedImage) : this(
        id = image.id,
        title = image.title,
        detail = if (image.isFavorite) "Favori" else "Mes images",
        sources = listOf(image.file.path),
        link = image.remoteUrl,
        saved = image,
    )
}

/** State of the image panel, kept between its openings. Main thread only. */
class ImagesModel private constructor(private val appContext: Context, private val prefs: Prefs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val store = ImageStore.get(appContext)

    var tab by mutableStateOf(ImageTab.SEARCH)
    var query by mutableStateOf("")

    /** The keys type into the search field. */
    var editing by mutableStateOf(false)
        private set

    /** Search whose [results] are shown, null before the first one. */
    var search: ImageSearch? by mutableStateOf(null)
        private set
    var results: List<FoundImage> by mutableStateOf(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set

    /** Why the last request failed. */
    var error: String? by mutableStateOf(null)
        private set
    var filter by mutableStateOf(ImageFilter.ALL)
        private set

    /** Scroll position of the results, found again after a preview. */
    var grid by mutableStateOf(LazyStaggeredGridState())
        private set

    /** Image shown in large. */
    var preview: ImagePreview? by mutableStateOf(null)

    /** An image is being downloaded for the app. */
    var sending by mutableStateOf(false)
        private set

    /** Recent searches, most recent first. */
    var recentSearches: List<String> by mutableStateOf(prefs.imageRecentSearches.split('\n').filter { it.isNotBlank() })
        private set

    private var request: Job? = null

    init {
        scope.launch {
            store.load()
            withContext(Dispatchers.IO) {
                // Left by the meme bank, before v0.6.
                for (name in listOf("meme_templates", "imgflip_memes.json", "memegen_templates.json")) {
                    appContext.cacheDir.resolve(name).deleteRecursively()
                }
            }
        }
    }

    // ------------------------------------------------------------------ search

    inner class SearchEditor(private val host: PanelHost) : TextFieldEditor() {
        override var value: String by ::query
        override val hint = "Rechercher une image"
        override val compactPanel = false
        override fun onAction() {
            if (query.isBlank()) return
            search(query)
            stop()
        }

        fun start() {
            tab = ImageTab.SEARCH
            preview = null
            editing = true
            host.setInternalEditor(this)
        }

        fun stop() {
            if (!editing) return
            editing = false
            host.setInternalEditor(null)
        }
    }

    fun search(text: String) {
        query = text.trim()
        start()
        if (prefs.incognito) return
        recentSearches = (listOf(query) + recentSearches.filter { !it.equals(query, ignoreCase = true) }).take(MAX_RECENT_SEARCHES)
        prefs.imageRecentSearches = recentSearches.joinToString("\n")
    }

    fun filterBy(newFilter: ImageFilter) {
        if (newFilter == filter) return
        filter = newFilter
        // The query of the results: the one in the field may not have been sent.
        search?.let { start(it.query) }
    }

    private fun start(text: String = query) {
        request?.cancel()
        loading = false
        results = emptyList()
        grid = LazyStaggeredGridState()
        // Over HTTP/2, Bing answers this app with the same first images whatever the page and the filter,
        // often for the first word only. Over HTTP/1.1, the same request gets the right ones.
        val client = Http.client(appContext).newBuilder().protocols(listOf(Protocol.HTTP_1_1)).build()
        search = ImageSearch(text, filter, market()) { address ->
            client.fetchString(Request.Builder().url(address).private().build())
        }
        loadMore()
    }

    /** Asks for the following results, unless it is being done or there are none left. */
    fun loadMore() {
        val current = search ?: return
        if (loading || current.isComplete) return
        loading = true
        error = null
        request = scope.launch {
            try {
                // Reading a page of results takes a while on an old phone.
                val images = withContext(Dispatchers.Default) { current.more() }
                results = results + images
            } catch (e: CancellationException) {
                throw e // A new search took over: the state is now its own.
            } catch (e: NetException) {
                error = e.message
            } catch (e: Exception) {
                error = "La recherche a échoué."
            }
            loading = false
        }
    }

    fun clearRecentSearches() {
        recentSearches = emptyList()
        prefs.imageRecentSearches = ""
    }

    /** Language and country of the results. */
    private fun market(): String = Locale.getDefault().let { if (it.country.length == 2) "${it.language}-${it.country}" else "fr-FR" }

    // ------------------------------------------------------------------ actions

    /** Downloads the image and hands it to the app; tells the outcome through [host]. */
    fun send(host: PanelHost, image: ImagePreview) {
        if (sending) return
        sending = true
        val input = host.inputSession
        scope.launch {
            try {
                reporting(host, "Envoi impossible.") {
                    withContext(Dispatchers.IO) { SharedMedia.cleanOld(appContext) }
                    val shared = ImageSender.prepareFirst(appContext, image.sources)
                    if (host.inputSession != input) {
                        ImageSender.FIELD_CHANGED
                    } else {
                        val message = ImageSender.deliver(host, shared, image.title.ifBlank { "Image" }, image.link)
                        // Done: back to the images.
                        if (preview?.id == image.id) preview = null
                        message
                    }
                }
            } finally {
                sending = false
            }
        }
    }

    fun toggleFavorite(host: PanelHost, image: ImagePreview) {
        val known = store.favorites.value.any { it.id == image.id }
        scope.launch {
            reporting(host, "Impossible d'ajouter aux favoris.") {
                if (known) store.remove(image.id, favorite = true)
                else store.addFavorite(image.id, image.title, image.sources, image.link)
                if (known) "Retirée des favoris" else "Ajoutée aux favoris"
            }
        }
    }

    fun remove(host: PanelHost, image: SavedImage) {
        preview = null
        scope.launch {
            reporting(host, "Suppression impossible.") {
                store.remove(image.id, image.isFavorite)
                if (image.isFavorite) "Retirée des favoris" else "Image supprimée"
            }
        }
    }

    /** Runs [action] and shows the message it returns, or what went wrong. */
    private suspend fun reporting(host: PanelHost, failure: String, action: suspend () -> String?) {
        val message = try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NetException) {
            e.message ?: failure
        } catch (e: Exception) {
            failure
        }
        message?.let(host::showMessage)
    }

    companion object {
        private const val MAX_RECENT_SEARCHES = 8

        private var instance: ImagesModel? = null

        fun get(host: PanelHost): ImagesModel =
            instance ?: ImagesModel(host.context.applicationContext, host.prefs).also { instance = it }
    }
}
