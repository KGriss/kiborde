package dev.kiborde.feature.images

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kiborde.feature.browser.BrowserSession
import dev.kiborde.feature.browser.UrlResolver
import dev.kiborde.feature.net.ImageSender
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.SharedMedia
import dev.kiborde.panel.PanelHost
import dev.kiborde.panel.TextFieldEditor
import dev.kiborde.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ImageTab { SEARCH, FAVORITES, MINE }

/** State of the image panel, kept between its openings. Main thread only. */
class ImagesModel private constructor(private val appContext: Context, private val prefs: Prefs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val store = ImageStore.get(appContext)
    val session = BrowserSession.forImages(appContext)

    var tab by mutableStateOf(ImageTab.SEARCH)
    var query by mutableStateOf("")

    /** The keys type into the search field. */
    var editing by mutableStateOf(false)
        private set

    /** Image open in the page, offered for sending. */
    var picture: PagePicture? by mutableStateOf(null)
        private set

    /** Stored image whose actions are shown after a long press. */
    var selected: SavedImage? by mutableStateOf(null)

    /** An image is being downloaded for the app. */
    var sending by mutableStateOf(false)
        private set

    /** Recent searches, most recent first. */
    var recentSearches: List<String> by mutableStateOf(prefs.imageRecentSearches.split('\n').filter { it.isNotBlank() })
        private set

    private var lookup: Job? = null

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
            selected = null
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
        picture = null
        session.load(UrlResolver.search(query, prefs.imageSearchEngine))
        if (prefs.incognito) return
        recentSearches = (listOf(query) + recentSearches.filter { !it.equals(query, ignoreCase = true) }).take(MAX_RECENT_SEARCHES)
        prefs.imageRecentSearches = recentSearches.joinToString("\n")
    }

    fun clearRecentSearches() {
        recentSearches = emptyList()
        prefs.imageRecentSearches = ""
    }

    /** After a touch or a page change: looks for the image the page shows, which takes time to load. */
    fun lookForPicture() {
        lookup?.cancel()
        lookup = scope.launch {
            for (wait in LOOKUP_DELAYS_MS) {
                delay(wait)
                session.evaluate(PagePicture.SCRIPT) { picture = PagePicture.parse(it) }
            }
        }
    }

    /** Long press on any image of the page. */
    fun pick(url: String) {
        lookup?.cancel()
        picture = PagePicture(listOf(url))
    }

    fun dismissPicture() {
        lookup?.cancel()
        picture = null
    }

    // ------------------------------------------------------------------ actions

    fun send(host: PanelHost, picture: PagePicture) = send(host, picture.urls, picture.title, picture.link)

    fun send(host: PanelHost, image: SavedImage) = send(host, listOf(image.file.path), image.title, image.remoteUrl)

    /** Downloads the image and hands it to the app; tells the outcome through [host]. */
    private fun send(host: PanelHost, urls: List<String>, title: String, link: String?) {
        if (sending) return
        sending = true
        val input = host.inputSession
        scope.launch {
            try {
                reporting(host, "Envoi impossible.") {
                    withContext(Dispatchers.IO) { SharedMedia.cleanOld(appContext) }
                    val image = ImageSender.prepareFirst(appContext, urls)
                    if (host.inputSession != input) ImageSender.FIELD_CHANGED
                    else ImageSender.deliver(host, image, title.ifBlank { "Image" }, link)
                }
            } finally {
                sending = false
            }
        }
    }

    fun toggleFavorite(host: PanelHost, picture: PagePicture) {
        val known = store.favorites.value.any { it.id == picture.id }
        scope.launch {
            reporting(host, "Impossible d'ajouter aux favoris.") {
                if (known) store.remove(picture.id, favorite = true)
                else store.addFavorite(picture.id, picture.title, picture.urls, picture.link)
                if (known) "Retirée des favoris" else "Ajoutée aux favoris"
            }
        }
    }

    fun remove(host: PanelHost, image: SavedImage) {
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

        /** One after the other: the original replaces its reduced copy once downloaded. */
        private val LOOKUP_DELAYS_MS = longArrayOf(400, 600, 1000, 2000)

        private var instance: ImagesModel? = null

        fun get(host: PanelHost): ImagesModel =
            instance ?: ImagesModel(host.context.applicationContext, host.prefs).also { instance = it }
    }
}
