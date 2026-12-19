package dev.kiborde.feature.emoji

import android.content.Context
import android.graphics.Paint
import dev.kiborde.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Immutable, ready-to-display emoji data (already filtered to what the device font can render). */
class EmojiCatalog(
    val all: List<EmojiEntry>,
    val modifierBases: Set<Int>,
) {
    val byGroup: Map<EmojiGroup, List<EmojiEntry>> = all.groupBy { it.group }
    val byEmoji: Map<String, EmojiEntry> = all.associateBy { it.emoji }
    val search: EmojiSearch by lazy(LazyThreadSafetyMode.PUBLICATION) { EmojiSearch(all) }
}

/** Most-recent-first list with de-duplication and a maximum size. */
object RecentList {
    fun push(list: List<String>, item: String, max: Int): List<String> =
        (listOf(item) + list.filter { it != item }).take(max)
}

/**
 * Loads `emoji.tsv` once (off the main thread), drops emoji the device cannot render, and keeps
 * the user's recent emoji. Access with [get].
 */
class EmojiRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val sp = Prefs.get(appContext).sp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _catalog = MutableStateFlow<EmojiCatalog?>(null)
    val catalog: StateFlow<EmojiCatalog?> = _catalog.asStateFlow()

    private val _recents = MutableStateFlow(readRecents())
    /** Recently used emoji (base form, without skin tone), most recent first. */
    val recents: StateFlow<List<String>> = _recents.asStateFlow()

    @Volatile private var loading = false
    private val tonedCache = ConcurrentHashMap<String, Map<String, String>>()

    /** Starts loading in the background (idempotent). Call it as early as possible. */
    fun ensureLoaded() {
        if (loading) return
        synchronized(this) {
            if (loading) return
            loading = true
        }
        scope.launch {
            val entries = withContext(Dispatchers.IO) {
                appContext.assets.open(ASSET_EMOJI).bufferedReader().useLines { EmojiTsv.parse(it) }
            }
            val bases = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.assets.open(ASSET_BASES).bufferedReader().useLines { EmojiTsv.parseModifierBases(it) }
                }.getOrDefault(emptySet())
            }
            val paint = Paint()
            val renderable = entries.filter { paint.hasGlyph(it.emoji) }
            _catalog.value = EmojiCatalog(renderable, bases)
        }
    }

    /**
     * Map base emoji -> emoji with [tone] applied, for every skin-tone-capable emoji whose toned
     * form the device can render (others are absent: show the default one).
     */
    suspend fun tonedVariants(tone: String): Map<String, String> {
        if (tone.isEmpty()) return emptyMap()
        tonedCache[tone]?.let { return it }
        val cat = catalog.value ?: return emptyMap()
        return withContext(Dispatchers.Default) {
            val paint = Paint()
            val out = HashMap<String, String>()
            for (e in cat.all) {
                if (!e.supportsSkinTone) continue
                val v = SkinTone.apply(e.emoji, tone, cat.modifierBases)
                if (v != e.emoji && paint.hasGlyph(v)) out[e.emoji] = v
            }
            tonedCache[tone] = out
            out
        }
    }

    fun addRecent(baseEmoji: String) {
        val updated = RecentList.push(_recents.value, baseEmoji, MAX_RECENTS)
        _recents.value = updated
        sp.edit().putString(KEY_RECENTS, updated.joinToString("\n")).apply()
    }

    private fun readRecents(): List<String> =
        sp.getString(KEY_RECENTS, "")!!.split('\n').filter { it.isNotEmpty() }.take(MAX_RECENTS)

    companion object {
        const val MAX_RECENTS = 40
        private const val KEY_RECENTS = "emoji_recents"
        private const val ASSET_EMOJI = "emoji/emoji.tsv"
        private const val ASSET_BASES = "emoji/modifier_bases.txt"

        @Volatile private var instance: EmojiRepository? = null

        fun get(context: Context): EmojiRepository =
            instance ?: synchronized(this) {
                instance ?: EmojiRepository(context).also { instance = it }
            }
    }
}
