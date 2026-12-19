package dev.kiborde.feature.memes

import android.content.Context
import dev.kiborde.feature.net.Http
import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.fetchString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Imgflip: international meme templates (`GET /get_memes`, no key). Cached on disk for 6 hours. */
class ImgflipApi(private val context: Context, private val client: OkHttpClient = Http.client(context)) {
    private val cacheFile = File(context.cacheDir, "imgflip_memes.json")

    suspend fun templates(forceRefresh: Boolean = false): List<Meme> {
        if (!forceRefresh) {
            val cached = withContext(Dispatchers.IO) {
                if (cacheFile.isFile && System.currentTimeMillis() - cacheFile.lastModified() < CACHE_MS) {
                    runCatching { MemeParsers.parseImgflip(cacheFile.readText()) }.getOrNull()
                } else {
                    null
                }
            }
            if (!cached.isNullOrEmpty()) return cached
        }
        return try {
            val body = client.fetchString(Request.Builder().url("https://api.imgflip.com/get_memes").build())
            val list = MemeParsers.parseImgflip(body)
            withContext(Dispatchers.IO) { runCatching { cacheFile.writeText(body) } }
            list
        } catch (e: NetException) {
            // Stale cache is better than an error screen.
            val stale = withContext(Dispatchers.IO) {
                if (cacheFile.isFile) runCatching { MemeParsers.parseImgflip(cacheFile.readText()) }.getOrNull() else null
            }
            if (!stale.isNullOrEmpty()) stale else throw e
        }
    }

    private companion object {
        const val CACHE_MS = 6L * 60 * 60 * 1000
    }
}

/**
 * Hot image posts from subreddits. Reddit blocks many anonymous clients (HTTP 403 — verified
 * from a datacenter IP, 2026-12), so every subreddit goes through a fallback chain:
 *
 *  1. `www.reddit.com/r/<sub>/hot.json`
 *  2. `old.reddit.com/r/<sub>/hot.json`
 *  3. `meme-api.com/gimme/<sub>/50` (public JSON proxy of Reddit image posts; works without key)
 *
 * After both direct endpoints refused us, the direct ones are skipped for [BLOCK_MS] so the
 * next refresh does not pay two failed round trips per subreddit.
 */
class RedditApi(
    private val context: Context,
    private val client: OkHttpClient = Http.client(context),
    private val hotUrl: (host: String, sub: String) -> String = { host, sub ->
        "https://$host/r/$sub/hot.json?limit=50&raw_json=1"
    },
) {
    private val directBlockedUntil = AtomicLong(0)

    /** Loads [subs] in parallel and merges them. Throws only when no subreddit produced anything. */
    suspend fun hot(subs: List<String>): List<Meme> = coroutineScope {
        val clean = subs.map { it.trim().removePrefix("r/").removePrefix("/r/") }
            .filter { it.matches(Regex("[A-Za-z0-9_]{2,21}")) }.distinct()
        if (clean.isEmpty()) throw NetException(NetError.BAD_RESPONSE, "Aucun subreddit valide dans les réglages.")
        val results = clean.map { sub -> async { runCatching { loadSub(sub) } } }.map { it.await() }
        val lists = results.mapNotNull { it.getOrNull() }
        val merged = MemeParsers.interleave(lists)
        if (merged.isNotEmpty()) return@coroutineScope merged
        // Nothing at all: surface the most meaningful error.
        val errors = results.mapNotNull { it.exceptionOrNull() }
        errors.firstOrNull { it is CancellationException }?.let { throw it }
        val net = errors.filterIsInstance<NetException>()
        throw net.firstOrNull { it.kind == NetError.OFFLINE }
            ?: net.firstOrNull()
            ?: NetException(NetError.BAD_RESPONSE, "Aucun mème trouvé.")
    }

    private suspend fun loadSub(sub: String): List<Meme> {
        var lastError: NetException? = null
        if (System.currentTimeMillis() >= directBlockedUntil.get()) {
            for (host in listOf("www.reddit.com", "old.reddit.com")) {
                try {
                    val body = client.fetchString(redditRequest(hotUrl(host, sub)))
                    val list = MemeParsers.parseRedditListing(body)
                    if (list.isNotEmpty()) return list
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NetException) {
                    if (e.kind == NetError.OFFLINE) throw e
                    lastError = e
                }
            }
            if (lastError?.kind == NetError.BLOCKED || lastError?.kind == NetError.BAD_RESPONSE) {
                directBlockedUntil.set(System.currentTimeMillis() + BLOCK_MS)
            }
        }
        return try {
            val body = client.fetchString(Request.Builder().url("https://meme-api.com/gimme/$sub/50").build())
            MemeParsers.parseMemeApi(body)
        } catch (e: NetException) {
            if (e.kind == NetError.BLOCKED && lastError != null) {
                throw NetException(NetError.BLOCKED, "Reddit refuse l'accès anonyme et le service de secours est indisponible.")
            }
            throw e
        }
    }

    private fun redditRequest(url: String) = Request.Builder().url(url)
        .header("Accept", "application/json")
        .build()

    private companion object {
        const val BLOCK_MS = 10L * 60 * 1000
    }
}
