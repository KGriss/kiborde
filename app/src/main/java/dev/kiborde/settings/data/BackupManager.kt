package dev.kiborde.settings.data

import dev.kiborde.engine.EngineFiles
import dev.kiborde.prefs.Prefs.K
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Value kinds of the preferences that can be backed up. */
enum class PrefType { BOOL, INT, STRING }

/**
 * Backup / restore of the user configuration as a zip archive:
 *
 * - `prefs.json`: the exportable preferences (see [SCHEMA]),
 * - `engine/user_words.txt`, `engine/blacklist.txt`, `engine/shortcuts.tsv`: the user files,
 * - `engine/` learned files ([EngineFiles.LEARNED]) only when [export] is called with `includeHistory = true`.
 *
 * Deliberately excluded from [SCHEMA]: onboarding state, the dictionary version counter and the
 * LibreTranslate API key (a secret that should not travel in a shareable file).
 */
object BackupManager {

    const val PREFS_ENTRY = "prefs.json"
    const val FORMAT_VERSION = 1
    private const val ENGINE_PREFIX = "engine/"

    val SCHEMA: Map<String, PrefType> = linkedMapOf(
        K.LAYOUT to PrefType.STRING, K.LANGUAGES to PrefType.STRING, K.NUMBER_ROW to PrefType.BOOL,
        K.KEY_HEIGHT_PERCENT to PrefType.INT, K.ONE_HANDED_MODE to PrefType.STRING, K.BOTTOM_PADDING_DP to PrefType.INT,
        K.HIDE_SYSTEM_BAR to PrefType.BOOL,
        K.THEME to PrefType.STRING, K.KEY_BORDERS to PrefType.BOOL, K.SHOW_KEY_HINTS to PrefType.BOOL,
        K.KEY_POPUP_PREVIEW to PrefType.BOOL, K.KEY_LABEL_SCALE_PERCENT to PrefType.INT,
        K.VIBRATE_ON_KEYPRESS to PrefType.BOOL, K.VIBRATION_MS to PrefType.INT, K.SOUND_ON_KEYPRESS to PrefType.BOOL,
        K.SOUND_VOLUME to PrefType.INT, K.LONG_PRESS_DELAY_MS to PrefType.INT,
        K.AUTO_CAPITALIZATION to PrefType.BOOL, K.DOUBLE_SPACE_PERIOD to PrefType.BOOL, K.AUTOCORRECT to PrefType.BOOL,
        K.AUTOCORRECT_STRENGTH to PrefType.STRING, K.SHOW_SUGGESTIONS to PrefType.BOOL,
        K.NEXT_WORD_PREDICTION to PrefType.BOOL, K.EMOJI_SUGGESTIONS to PrefType.BOOL, K.LEARN_WORDS to PrefType.BOOL,
        K.AUTO_SPACE_AFTER_SUGGESTION to PrefType.BOOL, K.FRENCH_PUNCTUATION_SPACING to PrefType.BOOL, K.AUTO_SPACE_AFTER_PUNCTUATION to PrefType.BOOL,
        K.TYPOGRAPHIC_APOSTROPHE to PrefType.BOOL, K.INCOGNITO to PrefType.BOOL,
        K.GESTURE_TYPING to PrefType.BOOL, K.GESTURE_TRAIL to PrefType.BOOL, K.SPACE_SWIPE_CURSOR to PrefType.BOOL,
        K.BACKSPACE_SWIPE_DELETE to PrefType.BOOL,
        K.CLIPBOARD_HISTORY to PrefType.BOOL, K.CLIPBOARD_RETENTION_MINUTES to PrefType.INT,
        K.CLIPBOARD_SUGGESTION to PrefType.BOOL,
        K.TOOLBAR_ITEMS to PrefType.STRING, K.VOICE_INPUT to PrefType.BOOL, K.TRANSLATOR_PROVIDER to PrefType.STRING,
        K.TRANSLATOR_SOURCE_LANG to PrefType.STRING, K.TRANSLATOR_TARGET_LANG to PrefType.STRING,
        K.LIBRETRANSLATE_URL to PrefType.STRING, K.BROWSER_SEARCH_ENGINE to PrefType.STRING,
        K.GIFS_ON_MOBILE_DATA to PrefType.BOOL,
        K.SKIN_TONE to PrefType.STRING,
    )

    private val USER_FILES = listOf(
        UserDictionaryRepository.WORDS_FILE,
        UserDictionaryRepository.BLACKLIST_FILE,
        UserDictionaryRepository.SHORTCUTS_FILE,
    )

    /** What [import] found in an archive. [prefs] only holds keys that are in [SCHEMA] with the right type. */
    data class ImportResult(val prefs: Map<String, Any>, val restoredFiles: List<String>)

    class InvalidBackupException(message: String) : Exception(message)

    /**
     * Writes the archive to [out] (not closed). [prefValues] is usually `SharedPreferences.getAll()`;
     * entries outside [SCHEMA] or of the wrong type are ignored.
     */
    fun export(out: OutputStream, prefValues: Map<String, *>, engineDir: File, includeHistory: Boolean) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(PREFS_ENTRY))
        zip.write(prefsToJson(prefValues).toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        val files = USER_FILES.map { File(engineDir, it) } +
            if (includeHistory) EngineFiles.LEARNED.map { File(engineDir, it) } else emptyList()
        for (f in files.filter { it.isFile }) {
            zip.putNextEntry(ZipEntry(ENGINE_PREFIX + f.name))
            f.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    fun prefsToJson(prefValues: Map<String, *>): String {
        val json = JSONObject()
        json.put("format", FORMAT_VERSION)
        val prefs = JSONObject()
        for ((key, type) in SCHEMA) {
            val v = prefValues[key] ?: continue
            val ok = when (type) {
                PrefType.BOOL -> v is Boolean
                PrefType.INT -> v is Int
                PrefType.STRING -> v is String
            }
            if (ok) prefs.put(key, v)
        }
        json.put("prefs", prefs)
        return json.toString(2)
    }

    /**
     * Reads an archive from [input] and restores its user files into [engineDir]. Preferences are NOT
     * applied here: the caller applies [ImportResult.prefs] (keys of [SCHEMA] missing from the result
     * should be reset to their default).
     */
    fun import(input: InputStream, engineDir: File): ImportResult {
        var prefs: Map<String, Any>? = null
        val files = mutableMapOf<String, ByteArray>()
        val zip = ZipInputStream(input)
        var count = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            if (++count > MAX_ENTRIES) throw InvalidBackupException("Ce fichier n'est pas une sauvegarde de Kiborde")
            if (entry.isDirectory) continue
            val name = entry.name
            val bytes = zip.readBytesLimited(MAX_ENTRY_BYTES)
            when {
                name == PREFS_ENTRY -> prefs = jsonToPrefs(String(bytes, Charsets.UTF_8))
                name.startsWith(ENGINE_PREFIX) -> {
                    val fileName = name.removePrefix(ENGINE_PREFIX)
                    // Whitelist: no sub-directories, no path traversal.
                    if (fileName in USER_FILES || fileName in EngineFiles.LEARNED) {
                        files[fileName] = bytes
                    }
                }
            }
        }
        if (prefs == null) throw InvalidBackupException("Archive invalide : $PREFS_ENTRY introuvable")
        engineDir.mkdirs()
        for ((name, bytes) in files) {
            val target = File(engineDir, name)
            val tmp = File(engineDir, "$name.tmp")
            tmp.writeBytes(bytes)
            java.nio.file.Files.move(
                tmp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        }
        return ImportResult(prefs, files.keys.sorted())
    }

    fun jsonToPrefs(text: String): Map<String, Any> {
        val root = try {
            JSONObject(text)
        } catch (e: org.json.JSONException) {
            throw InvalidBackupException("Fichier de réglages illisible")
        }
        val obj = root.optJSONObject("prefs") ?: throw InvalidBackupException("Fichier de réglages illisible")
        val result = linkedMapOf<String, Any>()
        for ((key, type) in SCHEMA) {
            if (!obj.has(key)) continue
            val v = obj.get(key)
            when (type) {
                PrefType.BOOL -> if (v is Boolean) result[key] = v
                PrefType.INT -> if (v is Int) result[key] = v
                PrefType.STRING -> if (v is String) result[key] = v
            }
        }
        return result
    }

    private const val MAX_ENTRIES = 50
    private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024

    private fun ZipInputStream.readBytesLimited(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > limit) throw InvalidBackupException("Archive trop volumineuse")
        }
        return out.toByteArray()
    }
}
