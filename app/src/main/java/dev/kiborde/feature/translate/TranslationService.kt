package dev.kiborde.feature.translate

import android.content.Context
import dev.kiborde.feature.net.Http
import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Picks the provider selected in the settings (`Prefs.translatorProvider`), falls back to the
 * others when it fails, splits long texts into provider-sized chunks and keeps an in-memory
 * cache so retyping or toggling languages does not burn the (small) free quotas.
 *
 * [providers] is a function so the providers always reflect the current settings
 * (LibreTranslate URL / key).
 */
class TranslationService(
    private val providers: () -> List<Translator>,
    private val selectedId: () -> String,
) {
    constructor(context: Context, prefs: Prefs) : this(
        providers = {
            val client = Http.client(context)
            listOf(
                MyMemoryTranslator(client),
                LingvaTranslator(client),
                LibreTranslator(client, prefs.libreTranslateUrl, prefs.libreTranslateApiKey),
            ).filter { it !is LibreTranslator || it.isUsable || prefs.translatorProvider == LibreTranslator.ID }
        },
        selectedId = { prefs.translatorProvider },
    )

    private data class Key(val provider: String, val source: String, val target: String, val text: String)

    private val cache = object : LinkedHashMap<Key, TranslationResult>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, TranslationResult>?) = size > 80
    }

    /**
     * Providers in the order they will be tried: the selected one first. LibreTranslate has no
     * substitute: whoever set up their own server does not want the text sent to a public service.
     */
    fun orderedProviders(): List<Translator> {
        val all = providers()
        val sel = selectedId()
        if (sel == LibreTranslator.ID) return all.filter { it.id == sel }
        return all.sortedBy { if (it.id == sel) 0 else 1 }
    }

    /**
     * Translates [text]. Throws [NetException] (French message) when every provider failed;
     * the error reported is the one of the first provider tried (the one the user chose),
     * unless it is a quota/blocked error and a later one is more informative.
     */
    suspend fun translate(text: String, source: String, target: String): TranslationResult {
        if (text.isBlank()) return TranslationResult("", null, "")
        if (source == target) return TranslationResult(text, null, "")
        var firstError: NetException? = null
        for (p in orderedProviders()) {
            try {
                return translateWith(p, text, source, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                if (firstError == null) firstError = e
                // Offline: trying other providers only wastes time and battery.
                if (e.kind == NetError.OFFLINE) throw e
            }
        }
        throw firstError ?: NetException(NetError.UNKNOWN, "Aucun service de traduction disponible.")
    }

    private suspend fun translateWith(p: Translator, text: String, source: String, target: String): TranslationResult {
        val key = Key(p.id, source, target, text)
        synchronized(cache) { cache[key] }?.let { return it }
        val chunks = TextTools.chunk(text, p.maxChars)
        val sb = StringBuilder()
        var detected: String? = null
        for (c in chunks) {
            currentCoroutineContext().ensureActive()
            sb.append(c.leading)
            if (c.body.isEmpty()) {
                sb.append(c.body)
            } else {
                val r = p.translate(c.body, source, target)
                sb.append(r.text.trim())
                if (detected == null) detected = r.detectedSource
            }
            sb.append(c.trailing)
        }
        val result = TranslationResult(sb.toString(), detected, p.id)
        synchronized(cache) { cache[key] = result }
        return result
    }
}
