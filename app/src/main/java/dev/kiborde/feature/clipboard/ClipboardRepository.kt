package dev.kiborde.feature.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import dev.kiborde.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** JSON file storage with atomic replacement (write temp file, then rename). */
class JsonFileClipStorage(private val file: File) : ClipStorage {
    override fun load(): List<ClipItem> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val text = o.optString("text", "")
                if (text.isEmpty()) null
                else ClipItem(o.optLong("id", i + 1L), text, o.optLong("ts", 0L), o.optBoolean("pinned", false))
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    @Synchronized
    override fun save(items: List<ClipItem>) {
        try {
            val arr = JSONArray()
            for (it in items) {
                arr.put(JSONObject().put("id", it.id).put("text", it.text).put("ts", it.timestamp).put("pinned", it.pinned))
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: Exception) {
            // Persistence is best effort: the in-memory history stays valid.
        }
    }
}

/**
 * Clipboard history singleton. The IME service must call [start] in `onCreate` and [stop] in
 * `onDestroy` (an IME may read the clipboard while it is the active input method).
 *
 * Set [suppressRecording] to true while the current field is a password / sensitive field.
 */
class ClipboardRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = Prefs.get(appContext)
    private val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private val settings = object : ClipSettings {
        override val historyEnabled get() = prefs.clipboardHistory && !prefs.incognito
        override val retentionMinutes get() = prefs.clipboardRetentionMinutes
    }

    // Saves go through one background writer; the latest snapshot wins.
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveRequests = Channel<List<ClipItem>>(Channel.CONFLATED)
    private val fileStorage = JsonFileClipStorage(File(appContext.filesDir, "clipboard_history.json"))

    private val store = ClipboardStore(
        storage = object : ClipStorage {
            override fun load() = fileStorage.load()
            override fun save(items: List<ClipItem>) {
                saveRequests.trySend(items)
            }
        },
        settings = settings,
        clock = System::currentTimeMillis,
    )

    private val _items = MutableStateFlow(store.snapshot())
    /** History, most recent first (pinned items are flagged, the UI groups them). */
    val items: StateFlow<List<ClipItem>> = _items.asStateFlow()

    /** Set by the IME while the focused field is a password / sensitive field. */
    @Volatile
    var suppressRecording: Boolean = false

    private var started = false
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { onPrimaryClipChanged() }

    init {
        ioScope.launch { for (snapshot in saveRequests) fileStorage.save(snapshot) }
    }

    /** Registers the clipboard listener (idempotent). */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        clipboard.addPrimaryClipChangedListener(listener)
        publish()
    }

    @Synchronized
    fun stop() {
        if (!started) return
        started = false
        clipboard.removePrimaryClipChangedListener(listener)
    }

    /** Drops what is older than the retention time (nothing else does until the next copy). */
    fun refresh() = publish()

    /** The latest copied text if copied at most [maxAgeMillis] ago (for the "paste" suggestion chip). */
    @Synchronized
    fun recentClip(maxAgeMillis: Long): ClipItem? =
        if (suppressRecording || !settings.historyEnabled) null else store.recent(maxAgeMillis)

    @Synchronized
    fun setPinned(id: Long, pinned: Boolean) {
        store.setPinned(id, pinned); publish()
    }

    @Synchronized
    fun delete(id: Long) {
        store.delete(id); publish()
    }

    @Synchronized
    fun clearUnpinned() {
        store.clearUnpinned(); publish()
    }

    /** Forgets the whole history, pinned items included, in memory and on disk. */
    @Synchronized
    fun clearAll() {
        store.clearAll(); publish()
    }

    /** Puts [text] back on the system clipboard (it is then moved to the top of the history). */
    fun copyToClipboard(text: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText("Kiborde", text))
    }

    @Synchronized
    private fun publish() {
        _items.value = store.snapshot()
    }

    private fun onPrimaryClipChanged() {
        if (suppressRecording) return
        val clip = try {
            clipboard.primaryClip
        } catch (_: SecurityException) {
            null
        } ?: return
        val desc = clip.description
        if (clip.itemCount == 0 || !(desc.hasMimeType("text/*"))) return
        // ClipDescription.EXTRA_IS_SENSITIVE (API 33+); the raw key also works on older versions.
        val sensitive = desc.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true
        val text = try {
            clip.getItemAt(0).text?.toString()
        } catch (_: Exception) {
            null
        } ?: return
        synchronized(this) {
            store.record(text, sensitive)
            publish()
        }
    }

    companion object {
        private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

        @Volatile private var instance: ClipboardRepository? = null

        fun get(context: Context): ClipboardRepository =
            instance ?: synchronized(this) {
                instance ?: ClipboardRepository(context).also { instance = it }
            }
    }
}
