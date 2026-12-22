package dev.kiborde.feature.memes

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.kiborde.feature.net.Http
import dev.kiborde.feature.net.ImageSender
import dev.kiborde.feature.net.OnlineData
import dev.kiborde.feature.net.SharedImage
import dev.kiborde.feature.net.SharedMedia
import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.translate.TranslationService
import dev.kiborde.feature.net.downloadTo
import dev.kiborde.panel.TextFieldEditor
import dev.kiborde.panel.PanelHost
import dev.kiborde.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

enum class MemeTab(val label: String) {
    TRENDING("Tendances"),
    FEED("Fil du jour"),
    FAVORITES("Favoris"),
    MINE("Mes images"),
    CREATE("Créer"),
}

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** Which text field the keyboard currently types into. */
enum class EditTarget { SEARCH, TOP, BOTTOM }

/** State of the meme creator screen. */
class CreatorState(val template: Meme) {
    var top by mutableStateOf("")
    var bottom by mutableStateOf("")
    var loading by mutableStateOf(true)
    var error: String? by mutableStateOf(null)
    var preview: ImageBitmap? by mutableStateOf(null)
    var busy by mutableStateOf(false)

    /** Downscaled template used for the live preview. */
    var previewBase: Bitmap? = null

    /** Template at export resolution (<= 1080 px). */
    var full: Bitmap? = null

    /** Drops the images. Not recycled: a preview may be drawing them on another thread right now. */
    fun release() {
        preview = null
        previewBase = null
        full = null
    }
}

/**
 * State of the meme panel. Kept alive between panel openings (tabs, loaded lists, search) and
 * owning the coroutines that load the web sources, so a slow request finishes even if the user
 * switches panel and the result is waiting when they come back.
 */
class MemesModel(private val appContext: Context, private val prefs: Prefs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val store = MemeStore.get(appContext)
    private val imgflipApi = ImgflipApi(appContext)
    private val redditApi = RedditApi(appContext)
    private val memegenApi = MemegenApi(appContext)
    private val lemmyApi = LemmyApi(appContext)
    private val translator by lazy { TranslationService(appContext, prefs) }

    var tab by mutableStateOf(MemeTab.TRENDING)
    var trending: Load<List<Meme>> by mutableStateOf(Load.Idle)
    var feed: Load<List<Meme>> by mutableStateOf(Load.Idle)
    private var feedLoadedAt = 0L
    private var feedSubs = ""

    var query by mutableStateOf("")
    var editing: EditTarget? by mutableStateOf(null)

    /** The search field replaces the tab row (opened by the search button). */
    var searchOpen by mutableStateOf(false)

    /** Web search results for [remoteQuery] (Lemmy, and Reddit when it lets us in). */
    var remote: Load<List<Meme>> by mutableStateOf(Load.Idle)
        private set
    private var remoteQuery = ""

    /** English translation of the query (most memes are titled in English), when it differs. */
    var englishQuery: String? by mutableStateOf(null)
        private set
    private var searchJob: Job? = null

    /** Recent searches, most recent first. */
    var recentSearches: List<String> by mutableStateOf(prefs.memeRecentSearches.split('\n').filter { it.isNotBlank() })
        private set

    /**
     * Width / height of the thumbnails already loaded, by meme id: the mosaic grid gives each tile
     * its image's proportions (kept here so that scrolling back does not re-measure).
     */
    val ratios = mutableStateMapOf<String, Float>()

    /** Web images that failed to load, by meme id: their tiles are hidden. */
    val broken = mutableStateMapOf<String, Boolean>()

    /** Meme whose long-press menu is open. */
    var overlay: Meme? by mutableStateOf(null)

    /** Id of the meme being downloaded / sent (shows a spinner on its tile). */
    var sendingId: String? by mutableStateOf(null)
    var creator: CreatorState? by mutableStateOf(null)

    private var trendingJob: Job? = null
    private var feedJob: Job? = null

    init {
        scope.launch { store.load() }
    }

    // ------------------------------------------------------------------ loading

    fun ensureLoaded(forTab: MemeTab = tab) {
        when (forTab) {
            MemeTab.TRENDING, MemeTab.CREATE -> if (trending is Load.Idle || trending is Load.Failed) loadTrending(false)
            MemeTab.FEED -> {
                val stale = System.currentTimeMillis() - feedLoadedAt > FEED_TTL_MS || feedSubs != prefs.memeSubreddits
                if (feed is Load.Idle || feed is Load.Failed || (stale && feed !is Load.Loading)) loadFeed()
            }
            else -> Unit
        }
    }

    fun refresh() {
        broken.clear()
        when (tab) {
            MemeTab.TRENDING, MemeTab.CREATE -> loadTrending(true)
            MemeTab.FEED -> loadFeed()
            else -> Unit
        }
    }

    fun loadTrending(force: Boolean) {
        trendingJob?.cancel()
        if (trending !is Load.Ok) trending = Load.Loading
        trendingJob = scope.launch {
            trending = try {
                Load.Ok(loadTemplates(force))
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                Load.Failed(e.message ?: "Erreur réseau.")
            } catch (e: Exception) {
                Load.Failed("Erreur inattendue.")
            }
        }
    }

    /** Imgflip's popular templates, then Memegen's others. One failing source is not an error. */
    private suspend fun loadTemplates(force: Boolean): List<Meme> = coroutineScope {
        val sources = listOf(
            async { runCatching { imgflipApi.templates(force) } },
            async { runCatching { memegenApi.templates(force) } },
        ).map { it.await() }
        mergeSources(sources) { MemeParsers.distinctTemplates(it.flatten()) }
    }

    /** Hot memes of the user's subreddits and of the Lemmy communities, alternating. */
    private suspend fun loadHot(subs: List<String>): List<Meme> = coroutineScope {
        val sources = listOf(
            async { runCatching { redditApi.hot(subs) } },
            async { runCatching { lemmyApi.hot() } },
        ).map { it.await() }
        mergeSources(sources, MemeParsers::interleave)
    }

    /** Merges the sources that answered; throws the first error when none has anything. */
    private fun mergeSources(sources: List<Result<List<Meme>>>, merge: (List<List<Meme>>) -> List<Meme>): List<Meme> {
        sources.firstNotNullOfOrNull { it.exceptionOrNull() as? CancellationException }?.let { throw it }
        val merged = merge(sources.mapNotNull { it.getOrNull() })
        if (merged.isEmpty()) sources.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        return merged
    }

    fun loadFeed() {
        feedJob?.cancel()
        if (feed !is Load.Ok) feed = Load.Loading
        val subsPref = prefs.memeSubreddits
        feedJob = scope.launch {
            feed = try {
                val list = loadHot(subsPref.split(',', ';', ' '))
                feedLoadedAt = System.currentTimeMillis()
                feedSubs = subsPref
                Load.Ok(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                Load.Failed(e.message ?: "Erreur réseau.")
            } catch (e: Exception) {
                Load.Failed("Erreur inattendue.")
            }
        }
    }

    // ------------------------------------------------------------------ search

    /**
     * Results for [query]: the known memes (favorites, own images, templates, feed) whose
     * title matches the query or its English translation, best matches first, then the web
     * results.
     */
    fun searchResults(favorites: List<Meme>, mine: List<Meme>): List<Meme> {
        val terms = listOfNotNull(query, englishQuery)
        val local = ArrayList<Meme>()
        local += favorites
        local += mine
        (trending as? Load.Ok)?.value?.let(local::addAll)
        (feed as? Load.Ok)?.value?.let(local::addAll)
        val seen = HashSet<String>()
        val scored = local.mapNotNull { m -> MemeParsers.score(m.title, terms).takeIf { it > 0 }?.let { m to it } }
            .sortedByDescending { it.second }
            .map { it.first }
            .filter { seen.add(it.id) }
        val web = if (remoteQuery == query.trim()) (remote as? Load.Ok)?.value.orEmpty().filter { seen.add(it.id) } else emptyList()
        return scored + web
    }

    /** True while the web search for the current query is running (or about to). */
    val remoteSearching: Boolean
        get() = query.trim().length >= MIN_REMOTE_QUERY && (remoteQuery != query.trim() || remote is Load.Loading)

    /**
     * Searches the web for [q] (called by the panel once the user paused typing). The query is
     * also translated to English, because most meme titles are in English.
     */
    fun searchRemote(q: String) {
        val query = q.trim()
        if (query.length < MIN_REMOTE_QUERY) {
            searchJob?.cancel()
            remoteQuery = ""
            remote = Load.Idle
            englishQuery = null
            return
        }
        if (query == remoteQuery && (remote is Load.Ok || remote is Load.Loading)) return
        searchJob?.cancel()
        broken.clear()
        remoteQuery = query
        remote = Load.Loading
        englishQuery = null
        searchJob = scope.launch {
            val english = try {
                withTimeoutOrNull(TRANSLATE_TIMEOUT_MS) { translator.translate(query, "fr", "en").text.trim() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }?.takeIf { it.isNotBlank() && !it.equals(query, ignoreCase = true) }
            englishQuery = english
            val subs = prefs.memeSubreddits.split(',', ';', ' ')
            val (lemmy, reddit) = coroutineScope {
                val a = async { runCatching { lemmyApi.search(query, english) } }
                val b = async { runCatching { redditApi.search(subs, english ?: query) } }
                a.await() to b.await()
            }
            (lemmy.exceptionOrNull() as? CancellationException)?.let { throw it }
            val lists = listOfNotNull(reddit.getOrNull(), lemmy.getOrNull())
            val merged = MemeParsers.interleave(lists)
            remote = if (merged.isEmpty() && lemmy.isFailure) {
                val e = lemmy.exceptionOrNull()
                Load.Failed(if (e is NetException && e.kind == NetError.OFFLINE) "Pas de connexion Internet." else "La recherche en ligne a échoué.")
            } else {
                Load.Ok(merged)
            }
            if (merged.isNotEmpty()) rememberSearch(query)
        }
    }

    private fun rememberSearch(query: String) {
        if (prefs.incognito) return
        val list = (listOf(query) + recentSearches.filter { !it.equals(query, ignoreCase = true) }).take(MAX_RECENT_SEARCHES)
        recentSearches = list
        prefs.memeRecentSearches = list.joinToString("\n")
    }

    fun clearRecentSearches() {
        recentSearches = emptyList()
        prefs.memeRecentSearches = ""
    }

    // ------------------------------------------------------------------ sending

    /** Downloads [meme] and hands it to the app; shows the outcome through [host]. */
    fun send(host: PanelHost, meme: Meme) {
        if (sendingId != null) return
        sendingId = meme.id
        val session = host.inputSession
        scope.launch {
            try {
                withContext(Dispatchers.IO) { SharedMedia.cleanOld(appContext) }
                val image = ImageSender.prepareFrom(appContext, meme.fullUrl)
                if (host.inputSession != session) {
                    host.showMessage(ImageSender.FIELD_CHANGED)
                    return@launch
                }
                val msg = ImageSender.deliver(host, image, meme.title.ifBlank { "Mème" }, meme.remoteUrl)
                if (msg != null) host.showMessage(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                host.showMessage(e.message ?: "Téléchargement impossible.")
            } catch (e: Exception) {
                host.showMessage("Envoi impossible.")
            } finally {
                sendingId = null
            }
        }
    }

    fun toggleFavorite(host: PanelHost, meme: Meme) {
        scope.launch {
            try {
                val nowFav = store.toggleFavorite(meme)
                host.showMessage(if (nowFav) "Ajouté aux favoris" else "Retiré des favoris")
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                host.showMessage(e.message ?: "Impossible d'ajouter aux favoris.")
            } catch (e: Exception) {
                host.showMessage("Impossible d'ajouter aux favoris.")
            }
        }
    }

    fun delete(host: PanelHost, meme: Meme) {
        scope.launch {
            store.deleteMine(meme.id)
            host.showMessage("Image supprimée")
        }
    }

    // ------------------------------------------------------------------ creator

    fun openCreator(meme: Meme) {
        creator?.release()
        val st = CreatorState(meme)
        creator = st
        overlay = null
        scope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) { loadTemplate(meme) }
                if (creator !== st) { bmp.recycle(); return@launch }
                st.full = bmp
                st.previewBase = withContext(Dispatchers.Default) {
                    val s = PREVIEW_SIDE.toFloat() / maxOf(bmp.width, bmp.height)
                    if (s >= 1f) bmp.copy(Bitmap.Config.ARGB_8888, false)
                    else Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
                }
                st.loading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                st.error = e.message ?: "Image indisponible."
                st.loading = false
            } catch (e: Exception) {
                st.error = "Impossible d'ouvrir cette image."
                st.loading = false
            }
        }
    }

    fun closeCreator() {
        creator?.release()
        creator = null
    }

    private suspend fun loadTemplate(meme: Meme): Bitmap {
        val file: File = if (meme.isLocal) {
            File(meme.fullUrl)
        } else {
            val dir = File(appContext.cacheDir, OnlineData.MEME_TEMPLATES).also { it.mkdirs() }
            val ext = meme.fullUrl.substringBefore('?').substringAfterLast('.', "jpg").take(4)
            val f = File(dir, "${meme.id.hashCode().toUInt()}.$ext")
            if (!f.isFile || f.length() == 0L) {
                Http.client(appContext).downloadTo(Request.Builder().url(meme.fullUrl).build(), f, 15L * 1024 * 1024)
            }
            // keep the template cache small
            dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(40)?.forEach { it.delete() }
            f
        }
        return MemeRenderer.decode(file, EXPORT_SIDE)
            ?: throw NetException(dev.kiborde.feature.net.NetError.BAD_RESPONSE, "Image illisible.")
    }

    /** Renders the final PNG (export resolution) into cache/shared_media. */
    suspend fun renderFinal(st: CreatorState): SharedImage? = withContext(Dispatchers.Default) {
        val base = st.full ?: return@withContext null
        val out = MemeRenderer.render(base, st.top, st.bottom)
        val file = SharedMedia.newFile(appContext, "png")
        withContext(Dispatchers.IO) {
            file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        out.recycle()
        SharedImage(file, "image/png")
    }

    fun sendCreation(host: PanelHost) {
        val st = creator ?: return
        if (st.busy || st.full == null) return
        st.busy = true
        val session = host.inputSession
        scope.launch {
            try {
                withContext(Dispatchers.IO) { SharedMedia.cleanOld(appContext) }
                val img = renderFinal(st) ?: return@launch
                if (host.inputSession != session) {
                    host.showMessage(ImageSender.FIELD_CHANGED)
                    return@launch
                }
                val desc = listOf(st.top, st.bottom).filter { it.isNotBlank() }.joinToString(" / ").ifBlank { "Mème" }
                ImageSender.deliver(host, img, desc, null)?.let(host::showMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                host.showMessage("Création impossible.")
            } finally {
                st.busy = false
            }
        }
    }

    fun saveCreation(host: PanelHost) {
        val st = creator ?: return
        if (st.busy || st.full == null) return
        st.busy = true
        scope.launch {
            try {
                val img = renderFinal(st) ?: return@launch
                val title = listOf(st.top, st.bottom).filter { it.isNotBlank() }.joinToString(" ")
                store.addGenerated(img.file, title)
                img.file.delete()
                host.showMessage("Enregistré dans « Mes images »")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                host.showMessage("Enregistrement impossible.")
            } finally {
                st.busy = false
            }
        }
    }

    companion object {
        private const val FEED_TTL_MS = 10L * 60 * 1000
        private const val MIN_REMOTE_QUERY = 2
        private const val TRANSLATE_TIMEOUT_MS = 2500L
        private const val MAX_RECENT_SEARCHES = 8

        /** Debounce before the web search starts while typing. */
        const val SEARCH_DEBOUNCE_MS = 450L

        /** Ideas shown under an empty search field. */
        val SEARCH_IDEAS = listOf("chat", "chien", "lundi", "travail", "fatigué", "drôle", "réaction", "bonne nuit", "école", "argent")
        private const val PREVIEW_SIDE = 480
        private const val EXPORT_SIDE = 1080

        @Volatile
        private var instance: MemesModel? = null

        fun get(host: PanelHost): MemesModel =
            instance ?: synchronized(this) {
                instance ?: MemesModel(host.context.applicationContext, host.prefs).also { instance = it }
            }
    }
}

/**
 * The three text fields of the meme panel (search, top caption, bottom caption) as
 * [TextFieldEditor]s. Enter on the top caption moves to the bottom one, Enter elsewhere gives
 * the keys back to the app.
 */
class MemesEditors(private val model: MemesModel, private val host: PanelHost) {

    inner class Field(private val target: EditTarget) : TextFieldEditor() {
        override var value: String
            get() = when (target) {
                EditTarget.SEARCH -> model.query
                EditTarget.TOP -> model.creator?.top.orEmpty()
                EditTarget.BOTTOM -> model.creator?.bottom.orEmpty()
            }
            set(v) {
                when (target) {
                    EditTarget.SEARCH -> model.query = v
                    EditTarget.TOP -> model.creator?.top = v
                    EditTarget.BOTTOM -> model.creator?.bottom = v
                }
            }

        override val hint: String = when (target) {
            EditTarget.SEARCH -> "Rechercher un mème"
            EditTarget.TOP -> "Texte du haut"
            EditTarget.BOTTOM -> "Texte du bas"
        }

        override fun onAction() {
            if (target == EditTarget.SEARCH) model.searchRemote(model.query)
            if (target == EditTarget.TOP && model.creator != null) activate(EditTarget.BOTTOM) else release()
        }
    }

    private val fields = EditTarget.entries.associateWith { Field(it) }

    fun field(target: EditTarget): Field = fields.getValue(target)

    fun activate(target: EditTarget) {
        model.overlay = null
        model.editing = target
        host.setInternalEditor(fields.getValue(target))
    }

    fun release() {
        if (model.editing != null) {
            model.editing = null
            host.setInternalEditor(null)
        }
    }
}
