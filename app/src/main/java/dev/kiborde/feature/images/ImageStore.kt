package dev.kiborde.feature.images

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dev.kiborde.feature.net.ImageDecoder
import dev.kiborde.feature.net.ImageSender
import dev.kiborde.feature.net.MimeTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** An image kept on the phone. [remoteUrl]: where it came from, null for those of the gallery. */
data class SavedImage(val id: String, val title: String, val file: File, val remoteUrl: String?, val isFavorite: Boolean)

/**
 * The user's image collections, stored in `filesDir/saved_media/` with an `index.json`:
 *  - favorites: images starred by the user (image copied locally so it works offline),
 *  - mine: images imported from the gallery.
 *
 * Observable through [favorites] / [mine]; all mutations are serialized by a mutex.
 */
class ImageStore private constructor(private val context: Context) {

    private val dir = File(context.filesDir, "saved_media")
    private val index = File(dir, "index.json")
    private val lock = Mutex()

    private val _favorites = MutableStateFlow<List<SavedImage>>(emptyList())
    private val _mine = MutableStateFlow<List<SavedImage>>(emptyList())
    val favorites: StateFlow<List<SavedImage>> = _favorites.asStateFlow()
    val mine: StateFlow<List<SavedImage>> = _mine.asStateFlow()

    @Volatile
    private var loaded = false

    private data class Entry(
        val id: String,
        val kind: String,
        val title: String,
        val file: String,
        val remoteUrl: String?,
    )

    private var entries: MutableList<Entry> = mutableListOf()

    suspend fun load() = lock.withLock { ensureLoaded() }

    private suspend fun ensureLoaded() {
        if (loaded) return
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val list = mutableListOf<Entry>()
            runCatching {
                if (index.isFile) {
                    val arr = JSONArray(index.readText())
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val e = Entry(
                            o.getString("id"), o.getString("kind"), o.optString("title"),
                            o.getString("file"),
                            if (o.isNull("remoteUrl")) null else o.optString("remoteUrl"),
                        )
                        if (File(dir, e.file).isFile) list += e
                    }
                }
            }
            entries = list
        }
        loaded = true
        publish()
    }

    private fun publish() {
        fun of(kind: String) = entries.filter { it.kind == kind }.asReversed()
            .map { SavedImage(it.id, it.title, File(dir, it.file), it.remoteUrl, isFavorite = kind == KIND_FAV) }
        _favorites.value = of(KIND_FAV)
        _mine.value = of(KIND_MINE)
    }

    private suspend fun persist() = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().put("id", e.id).put("kind", e.kind).put("title", e.title)
                    .put("file", e.file).put("remoteUrl", e.remoteUrl ?: JSONObject.NULL),
            )
        }
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(index)) index.writeText(arr.toString())
    }

    /** Stars the image found at [urls] (the best one first), and keeps a copy of it. */
    suspend fun addFavorite(id: String, title: String, urls: List<String>, remoteUrl: String?) {
        // Downloaded outside the lock: a slow server must not hold up the other collections.
        val shared = ImageSender.prepareFirst(context, urls)
        lock.withLock {
            ensureLoaded()
            if (entries.any { it.kind == KIND_FAV && it.id == id }) return@withLock // Tapped twice.
            val name = "fav_${System.currentTimeMillis()}.${shared.file.extension}"
            withContext(Dispatchers.IO) {
                shared.file.copyTo(File(dir, name), overwrite = true)
                shared.file.delete()
            }
            entries += Entry(id, KIND_FAV, title, name, remoteUrl)
            persist(); publish()
        }
    }

    /** Copies gallery images (content URIs) into saved_media. Returns how many were imported. */
    suspend fun importUris(uris: List<Uri>): Int = lock.withLock {
        ensureLoaded()
        var count = 0
        for (uri in uris) {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val stem = "mine_${System.currentTimeMillis()}_$count"
                    val copy = File(dir, "$stem.tmp")
                    val name = try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            copy.outputStream().use { input.copyTo(it) }
                        } ?: error("no stream")
                        store(copy, stem)
                    } finally {
                        copy.delete()
                    }
                    entries += Entry("mine:$name", KIND_MINE, "", name, null)
                    true
                }.getOrDefault(false)
            }
            if (ok) count++
        }
        if (count > 0) { persist(); publish() }
        count
    }

    /**
     * Moves [copy] to its final name, by its real type. Types that few apps accept (HEIC photos,
     * AVIF) become JPEG. Fails when the file is not an image.
     */
    private fun store(copy: File, stem: String): String {
        val header = ByteArray(16)
        copy.inputStream().use { it.read(header) }
        val mime = MimeTypes.sniff(header)
        val name = "$stem.${mime?.let(MimeTypes::toExtension) ?: "jpg"}"
        if (mime != null) {
            check(copy.renameTo(File(dir, name)))
        } else {
            val bitmap = ImageDecoder.decode(copy, MAX_CONVERTED_SIDE) ?: error("not an image")
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        }
        return name
    }

    /** Removes a favorite ([favorite]) or an imported image. */
    suspend fun remove(id: String, favorite: Boolean) = lock.withLock {
        ensureLoaded()
        val kind = if (favorite) KIND_FAV else KIND_MINE
        val e = entries.firstOrNull { it.kind == kind && it.id == id } ?: return@withLock
        withContext(Dispatchers.IO) { File(dir, e.file).delete() }
        entries.remove(e)
        persist(); publish()
    }

    companion object {
        private const val KIND_FAV = "fav"
        private const val KIND_MINE = "mine"
        private const val MAX_CONVERTED_SIDE = 2048

        @Volatile
        private var instance: ImageStore? = null

        fun get(context: Context): ImageStore =
            instance ?: synchronized(this) {
                instance ?: ImageStore(context.applicationContext).also { instance = it }
            }
    }
}
