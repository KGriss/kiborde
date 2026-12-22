package dev.kiborde.feature.clipboard

/** One entry of the clipboard history. */
data class ClipItem(
    val id: Long,
    val text: String,
    /** Last time this text was copied (epoch millis). */
    val timestamp: Long,
    val pinned: Boolean = false,
)

/** Where the history is persisted (abstracted so the logic runs on the JVM). */
interface ClipStorage {
    fun load(): List<ClipItem>
    fun save(items: List<ClipItem>)
}

/** Live settings read for every clip (backed by Prefs on Android). */
interface ClipSettings {
    val historyEnabled: Boolean
    /** Unpinned items older than this are purged; <= 0 means never. */
    val retentionMinutes: Int
}

/**
 * Pure clipboard history logic: de-duplication, pinning, retention, size cap.
 * Not thread safe by itself; [ClipboardRepository] synchronizes access.
 *
 * Items are kept most recent first (by [ClipItem.timestamp]).
 */
class ClipboardStore(
    private val storage: ClipStorage,
    private val settings: ClipSettings,
    private val clock: () -> Long,
    private val maxUnpinned: Int = DEFAULT_MAX_UNPINNED,
    private val maxTextLength: Int = DEFAULT_MAX_TEXT_LENGTH,
) {
    private var items: List<ClipItem> = emptyList()
    private var nextId = 1L

    init {
        items = storage.load().sortedByDescending { it.timestamp }
        nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
        // Purge once at startup; persist only if something was removed.
        if (purge()) storage.save(items)
    }

    /** Snapshot, most recent first. Applies the retention purge first. */
    fun snapshot(): List<ClipItem> {
        if (purge()) storage.save(items)
        return items
    }

    /**
     * Records a copied text. Returns the stored item, or null when ignored (history off, blank,
     * sensitive, too long).
     */
    fun record(text: String, sensitive: Boolean = false): ClipItem? {
        if (!settings.historyEnabled || sensitive) return null
        if (text.isBlank() || text.length > maxTextLength) return null
        val now = clock()
        val existing = items.firstOrNull { it.text == text }
        val item = existing?.copy(timestamp = now) ?: ClipItem(nextId++, text, now, pinned = false)
        items = (listOf(item) + items.filter { it.text != text })
        trim()
        purge()
        storage.save(items)
        return item
    }

    fun setPinned(id: Long, pinned: Boolean) {
        if (items.none { it.id == id }) return
        items = items.map { if (it.id == id) it.copy(pinned = pinned) else it }
        trim()
        storage.save(items)
    }

    fun delete(id: Long) {
        if (items.none { it.id == id }) return
        items = items.filter { it.id != id }
        storage.save(items)
    }

    /** Removes every unpinned item. */
    fun clearUnpinned() {
        if (items.none { !it.pinned }) return
        items = items.filter { it.pinned }
        storage.save(items)
    }

    /** Removes everything, pinned items included. */
    fun clearAll() {
        items = emptyList()
        storage.save(items)
    }

    /** The latest copied item if it was copied at most [maxAgeMillis] ago. */
    fun recent(maxAgeMillis: Long): ClipItem? {
        val top = items.firstOrNull() ?: return null
        return top.takeIf { clock() - it.timestamp <= maxAgeMillis }
    }

    /** Drops unpinned items older than the retention. Returns true if the list changed. */
    private fun purge(): Boolean {
        val minutes = settings.retentionMinutes
        if (minutes <= 0) return false
        val limit = clock() - minutes * 60_000L
        val kept = items.filter { it.pinned || it.timestamp >= limit }
        if (kept.size == items.size) return false
        items = kept
        return true
    }

    /** Keeps the [maxUnpinned] most recent unpinned items (pinned are never dropped). */
    private fun trim() {
        var unpinned = 0
        items = items.filter { it.pinned || (++unpinned <= maxUnpinned) }
    }

    companion object {
        const val DEFAULT_MAX_UNPINNED = 50
        const val DEFAULT_MAX_TEXT_LENGTH = 20_000
    }
}

/** French relative age ("À l'instant", "il y a 5 min", "hier"...). */
fun relativeAge(now: Long, timestamp: Long): String {
    val minutes = ((now - timestamp).coerceAtLeast(0) / 60_000).toInt()
    return when {
        minutes < 1 -> "À l'instant"
        minutes < 60 -> "il y a $minutes min"
        minutes < 60 * 24 -> "il y a ${minutes / 60} h"
        minutes < 60 * 48 -> "hier"
        else -> "il y a ${minutes / (60 * 24)} j"
    }
}
