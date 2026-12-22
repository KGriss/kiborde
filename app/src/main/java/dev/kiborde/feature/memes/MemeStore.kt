package dev.kiborde.feature.memes

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dev.kiborde.feature.net.ImageSender
import dev.kiborde.feature.net.MimeTypes
import dev.kiborde.feature.net.SharedImage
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

/**
 * Persistent meme collections stored in `filesDir/saved_media/` with an `index.json`:
 *  - favorites: memes starred by the user (image copied locally so it works offline),
 *  - mine: images imported from the gallery.
 *
 * Observable through [favorites] / [mine]; all mutations are serialized by a mutex.
 */
class MemeStore private constructor(private val context: Context) {

    private val dir = File(context.filesDir, "saved_media")
    private val index = File(dir, "index.json")
    private val lock = Mutex()

    private val _favorites = MutableStateFlow<List<Meme>>(emptyList())
    private val _mine = MutableStateFlow<List<Meme>>(emptyList())
    val favorites: StateFlow<List<Meme>> = _favorites.asStateFlow()
    val mine: StateFlow<List<Meme>> = _mine.asStateFlow()

    @Volatile
    private var loaded = false

    private data class Entry(
        val id: String,
        val kind: String,
        val title: String,
        val file: String,
        val remoteUrl: String?,
        val boxCount: Int,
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
                            o.optInt("boxCount", 2),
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
        fun toMeme(e: Entry, src: MemeSource): Meme {
            val path = File(dir, e.file).path
            return Meme(e.id, e.title, path, path, src, e.remoteUrl, e.boxCount)
        }
        _favorites.value = entries.filter { it.kind == KIND_FAV }.asReversed().map { toMeme(it, MemeSource.FAVORITE) }
        _mine.value = entries.filter { it.kind == KIND_MINE }.asReversed().map { toMeme(it, MemeSource.LOCAL) }
    }

    private suspend fun persist() = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().put("id", e.id).put("kind", e.kind).put("title", e.title)
                    .put("file", e.file).put("remoteUrl", e.remoteUrl ?: JSONObject.NULL).put("boxCount", e.boxCount),
            )
        }
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(index)) index.writeText(arr.toString())
    }

    fun isFavorite(id: String): Boolean = _favorites.value.any { it.id == id }

    /** Stars [meme] (downloads/copies its image into saved_media) or removes the star. Returns the new state. */
    suspend fun toggleFavorite(meme: Meme): Boolean {
        if (removeFavorite(meme.id)) return false
        // Downloaded outside the lock: a slow server must not hold up the other collections.
        val shared = ImageSender.prepareFrom(context, meme.fullUrl)
        lock.withLock { addFavorite(meme, shared) }
        return true
    }

    private suspend fun removeFavorite(id: String): Boolean = lock.withLock {
        ensureLoaded()
        val existing = entries.firstOrNull { it.kind == KIND_FAV && it.id == id } ?: return@withLock false
        withContext(Dispatchers.IO) { File(dir, existing.file).delete() }
        entries.remove(existing)
        persist(); publish()
        true
    }

    private suspend fun addFavorite(meme: Meme, shared: SharedImage) {
        if (entries.any { it.kind == KIND_FAV && it.id == meme.id }) return // Tapped twice.
        val name = "fav_${System.currentTimeMillis()}.${shared.file.extension}"
        withContext(Dispatchers.IO) {
            shared.file.copyTo(File(dir, name), overwrite = true)
            shared.file.delete()
        }
        entries += Entry(meme.id, KIND_FAV, meme.title, name, meme.remoteUrl, meme.boxCount)
        persist(); publish()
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
                    entries += Entry("mine:$name", KIND_MINE, "", name, null, 2)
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
            val bitmap = MemeRenderer.decode(copy, MAX_CONVERTED_SIDE) ?: error("not an image")
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        }
        return name
    }

    /** Removes an imported image. */
    suspend fun deleteMine(id: String) = lock.withLock {
        ensureLoaded()
        val e = entries.firstOrNull { it.kind == KIND_MINE && it.id == id } ?: return@withLock
        withContext(Dispatchers.IO) { File(dir, e.file).delete() }
        entries.remove(e)
        persist(); publish()
    }

    /** Saves a freshly generated meme PNG into "Mes images" (kept for later reuse). */
    suspend fun addGenerated(png: File, title: String): Meme = lock.withLock {
        ensureLoaded()
        val name = "mine_${System.currentTimeMillis()}_gen.png"
        withContext(Dispatchers.IO) { png.copyTo(File(dir, name), overwrite = true) }
        val e = Entry("mine:$name", KIND_MINE, title, name, null, 2)
        entries += e
        persist(); publish()
        _mine.value.first { it.id == e.id }
    }

    companion object {
        private const val KIND_FAV = "fav"
        private const val KIND_MINE = "mine"
        private const val MAX_CONVERTED_SIDE = 2048

        @Volatile
        private var instance: MemeStore? = null

        fun get(context: Context): MemeStore =
            instance ?: synchronized(this) {
                instance ?: MemeStore(context.applicationContext).also { instance = it }
            }
    }
}
