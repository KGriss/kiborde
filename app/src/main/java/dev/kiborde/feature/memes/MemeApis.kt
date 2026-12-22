package dev.kiborde.feature.memes

import android.content.Context
import dev.kiborde.feature.net.Http
import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.fetchString
import dev.kiborde.feature.net.private
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** A list of meme templates fetched with one request, without key. Cached on disk for 6 hours. */
abstract class TemplateApi(
    context: Context,
    private val url: String,
    cacheName: String,
    private val parse: (String) -> List<Meme>,
) {
    private val client: OkHttpClient = Http.client(context)
    private val cacheFile = File(context.cacheDir, cacheName)

    suspend fun templates(forceRefresh: Boolean = false): List<Meme> {
        if (!forceRefresh) readCache(CACHE_MS)?.let { return it }
        return try {
            val body = client.fetchString(Request.Builder().url(url).build())
            val list = parse(body)
            withContext(Dispatchers.IO) { runCatching { cacheFile.writeText(body) } }
            list
        } catch (e: NetException) {
            // Stale cache is better than an error screen.
            readCache(Long.MAX_VALUE) ?: throw e
        }
    }

    private suspend fun readCache(maxAgeMs: Long): List<Meme>? = withContext(Dispatchers.IO) {
        if (!cacheFile.isFile || System.currentTimeMillis() - cacheFile.lastModified() >= maxAgeMs) return@withContext null
        runCatching { parse(cacheFile.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val CACHE_MS = 6L * 60 * 60 * 1000
    }
}

/** Imgflip: the 100 most used international templates (`GET /get_memes`). */
class ImgflipApi(context: Context) :
    TemplateApi(context, "https://api.imgflip.com/get_memes", "imgflip_memes.json", MemeParsers::parseImgflip)

/** Memegen (open source, memegen.link): some 250 templates, partly others than Imgflip's. */
class MemegenApi(context: Context) :
    TemplateApi(context, "https://api.memegen.link/templates", "memegen_templates.json", MemeParsers::parseMemegen)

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

    /**
     * Reddit search restricted to [subs]. Reddit often refuses anonymous clients: then this
     * returns an empty list quickly (no fallback proxy offers search).
     */
    suspend fun search(subs: List<String>, query: String): List<Meme> {
        val clean = subs.map { it.trim().removePrefix("r/").removePrefix("/r/") }
            .filter { it.matches(Regex("[A-Za-z0-9_]{2,21}")) }.distinct()
        if (clean.isEmpty() || query.isBlank() || System.currentTimeMillis() < directBlockedUntil.get()) return emptyList()
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://www.reddit.com/r/${clean.joinToString("+")}/search.json?q=$q&restrict_sr=on&sort=relevance&t=all&limit=50&raw_json=1"
        return try {
            MemeParsers.parseRedditListing(client.fetchString(redditRequest(url).newBuilder().private().build()))
        } catch (e: NetException) {
            if (e.kind == NetError.OFFLINE) throw e
            if (e.kind == NetError.BLOCKED || e.kind == NetError.BAD_RESPONSE) {
                directBlockedUntil.set(System.currentTimeMillis() + BLOCK_MS)
            }
            emptyList()
        }
    }

    private fun redditRequest(url: String) = Request.Builder().url(url)
        .header("Accept", "application/json")
        .build()

    private companion object {
        const val BLOCK_MS = 10L * 60 * 1000
    }
}

/**
 * Memes of Lemmy (federated Reddit alternative, open API without key): hot posts and search in a
 * few communities. The French one is searched with the query as typed, the English ones with its
 * translation.
 */
class LemmyApi(private val context: Context, private val client: OkHttpClient = Http.client(context)) {

    /** One community, read through the instance that hosts it. */
    data class Community(val instance: String, val name: String, val french: Boolean)

    /** Hot image posts of every community. */
    suspend fun hot(): List<Meme> = fromEach { c -> "post/list?community_name=${c.name}&sort=Hot&limit=40" }

    suspend fun search(frenchQuery: String, englishQuery: String?): List<Meme> = fromEach { c ->
        // English communities get the translation when there is one ("chat" must find cats,
        // not ChatGPT), the French one the query as typed.
        val q = java.net.URLEncoder.encode((if (c.french) frenchQuery else englishQuery ?: frenchQuery).trim(), "UTF-8")
        "search?q=$q&type_=Posts&community_name=${c.name}&sort=TopAll&listing_type=All&limit=40"
    }

    /** Requests [path] of every community in parallel; fails only when offline. */
    private suspend fun fromEach(path: (Community) -> String): List<Meme> = coroutineScope {
        val jobs = COMMUNITIES.map { c -> async { runCatching { fetch("https://${c.instance}/api/v3/${path(c)}") } } }
        val results = jobs.map { it.await() }
        val lists = results.mapNotNull { it.getOrNull() }
        if (lists.all { it.isEmpty() }) {
            results.mapNotNull { it.exceptionOrNull() }.let { errors ->
                errors.firstOrNull { it is CancellationException }?.let { throw it }
                errors.filterIsInstance<NetException>().firstOrNull { it.kind == NetError.OFFLINE }?.let { throw it }
            }
        }
        MemeParsers.interleave(lists)
    }

    private suspend fun fetch(url: String): List<Meme> =
        MemeParsers.parseLemmyPosts(client.fetchString(Request.Builder().url(url).private().header("Accept", "application/json").build()))

    companion object {
        val COMMUNITIES = listOf(
            Community("jlai.lu", "rance@jlai.lu", french = true),
            Community("lemmy.world", "memes@lemmy.world", french = false),
            Community("lemmy.world", "lemmyshitpost@lemmy.world", french = false),
            Community("lemmy.ml", "memes@lemmy.ml", french = false),
            Community("sopuli.xyz", "memes@sopuli.xyz", french = false),
            Community("lemmy.dbzer0.com", "memes@lemmy.dbzer0.com", french = false),
            Community("lemmy.world", "me_irl@lemmy.world", french = false),
            Community("lemmy.world", "funny@lemmy.world", french = false),
        )
    }
}
