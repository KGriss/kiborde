package dev.kiborde.feature.memes

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.translate.parseJsonObject
import dev.kiborde.feature.translate.str
import java.text.Normalizer

enum class MemeSource { IMGFLIP, MEMEGEN, REDDIT, LEMMY, FAVORITE, LOCAL }

/**
 * One image of the meme bank.
 *
 * @property thumbUrl what the grid displays (http(s) URL, or an absolute file path for stored images)
 * @property fullUrl what is sent (http(s) URL, or an absolute file path for stored images)
 * @property remoteUrl original web address when the image came from the web (used as the
 *   text fallback for editors that do not accept images); null for gallery imports.
 */
data class Meme(
    val id: String,
    val title: String,
    val thumbUrl: String,
    val fullUrl: String,
    val source: MemeSource,
    val remoteUrl: String? = null,
    val boxCount: Int = 2,
) {
    val isLocal: Boolean get() = !fullUrl.startsWith("http://") && !fullUrl.startsWith("https://")
    val isGif: Boolean get() = fullUrl.substringBefore('?').endsWith(".gif", ignoreCase = true)
}

/** Parsers for the web sources of memes (pure functions, unit tested). */
object MemeParsers {

    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp")
    private val directHosts = setOf("i.redd.it", "i.imgur.com")

    /** True for direct image links on hosts we trust to serve a raw image (i.redd.it, i.imgur.com). */
    fun isDirectImage(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val u = url.trim()
        if (!u.startsWith("https://") && !u.startsWith("http://")) return false
        val host = u.substringAfter("://").substringBefore('/').lowercase()
        if (host !in directHosts) return false
        val ext = u.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        return ext in imageExt
    }

    /** `"https://i.redd.it/abc123.png?x=1"` -> `"abc123"` */
    fun fileStem(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringBeforeLast('.')

    /** `https://api.imgflip.com/get_memes` */
    fun parseImgflip(body: String): List<Meme> {
        val o = parseJsonObject(body)
        if (!o.optBoolean("success", false)) {
            throw NetException(NetError.SERVER, o.str("error_message") ?: "Imgflip est indisponible.")
        }
        val arr = o.optJSONObject("data")?.optJSONArray("memes") ?: return emptyList()
        val out = ArrayList<Meme>(arr.length())
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val url = m.str("url") ?: continue
            val id = m.str("id") ?: continue
            out += Meme(
                id = "imgflip:$id",
                title = m.str("name").orEmpty(),
                thumbUrl = url,
                fullUrl = url,
                source = MemeSource.IMGFLIP,
                remoteUrl = url,
                boxCount = m.optInt("box_count", 2),
            )
        }
        return out
    }

    /** `https://api.memegen.link/templates` */
    fun parseMemegen(body: String): List<Meme> {
        val arr = try {
            org.json.JSONArray(body)
        } catch (e: org.json.JSONException) {
            throw NetException(NetError.BAD_RESPONSE, "Réponse inattendue de Memegen.")
        }
        val out = ArrayList<Meme>(arr.length())
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val id = t.str("id") ?: continue
            val url = t.str("blank") ?: continue
            out += Meme(
                id = "memegen:$id",
                title = t.str("name").orEmpty(),
                thumbUrl = "$url?width=300",
                fullUrl = url,
                source = MemeSource.MEMEGEN,
                remoteUrl = url,
                boxCount = t.optInt("lines", 2),
            )
        }
        return out
    }

    /** Keeps the first template of each name (the same meme often exists in several banks). */
    fun distinctTemplates(templates: List<Meme>): List<Meme> =
        templates.distinctBy { m -> tokens(m.title).joinToString("").ifEmpty { m.id } }

    /** `https://www.reddit.com/r/<sub>/hot.json?raw_json=1` (and old.reddit.com / api.reddit.com variants). */
    fun parseRedditListing(body: String): List<Meme> {
        val o = parseJsonObject(body)
        val children = o.optJSONObject("data")?.optJSONArray("children")
            ?: throw NetException(NetError.BAD_RESPONSE, "Réponse inattendue de Reddit.")
        val out = ArrayList<Meme>()
        for (i in 0 until children.length()) {
            val d = children.optJSONObject(i)?.optJSONObject("data") ?: continue
            if (d.optBoolean("over_18") || d.optBoolean("spoiler") || d.optBoolean("is_video") ||
                d.optBoolean("stickied") || d.optBoolean("is_gallery")
            ) continue
            val url = (d.str("url_overridden_by_dest") ?: d.str("url"))?.let(::unescape)
            if (!isDirectImage(url)) continue
            url!!
            var thumb = url
            val resolutions = d.optJSONObject("preview")?.optJSONArray("images")
                ?.optJSONObject(0)?.optJSONArray("resolutions")
            if (resolutions != null && resolutions.length() > 0) {
                var best: String? = null
                for (j in 0 until resolutions.length()) {
                    val r = resolutions.optJSONObject(j) ?: continue
                    best = r.str("url")?.let(::unescape) ?: best
                    if (r.optInt("width") >= 300) break
                }
                if (best != null) thumb = best
            }
            out += Meme(
                id = "r:" + fileStem(url),
                title = unescape(d.str("title").orEmpty()),
                thumbUrl = thumb,
                fullUrl = url,
                source = MemeSource.REDDIT,
                remoteUrl = url,
            )
        }
        return out
    }

    /** `https://meme-api.com/gimme/<sub>/<count>`: a public JSON proxy of Reddit's image posts. */
    fun parseMemeApi(body: String): List<Meme> {
        val o = parseJsonObject(body)
        val msg = o.str("message")
        if (msg != null && !o.has("memes") && !o.has("url")) {
            throw NetException(NetError.BAD_RESPONSE, "Aucun mème trouvé pour ce subreddit.")
        }
        val items = o.optJSONArray("memes")
        val list = ArrayList<org.json.JSONObject>()
        if (items != null) {
            for (i in 0 until items.length()) items.optJSONObject(i)?.let(list::add)
        } else if (o.has("url")) {
            list += o
        }
        val out = ArrayList<Meme>()
        for (m in list) {
            if (m.optBoolean("nsfw") || m.optBoolean("spoiler")) continue
            val url = m.str("url")?.let(::unescape)
            if (!isDirectImage(url)) continue
            url!!
            val previews = m.optJSONArray("preview")
            // preview is ordered by increasing width (108, 216, 320, 640...): take ~320 px.
            val thumb = previews?.let { p ->
                val idx = minOf(2, p.length() - 1)
                if (idx >= 0) p.optString(idx).takeIf { it.isNotBlank() }?.let(::unescape) else null
            } ?: url
            out += Meme(
                id = "r:" + fileStem(url),
                title = unescape(m.str("title").orEmpty()),
                thumbUrl = thumb,
                fullUrl = url,
                source = MemeSource.REDDIT,
                remoteUrl = url,
            )
        }
        return out
    }

    private fun unescape(s: String) = s.replace("&amp;", "&")

    // ------------------------------------------------------------------ search

    /** Lowercase, accent-less form used for search. */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    /** True when every word of [query] appears in [title] (accent and case insensitive). */
    fun matches(title: String, query: String): Boolean {
        val words = fold(query).split(' ', '\t').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val t = fold(title)
        return words.all { t.contains(it) }
    }

    /** Round-robin merge of several lists, dropping duplicate ids and images (cross-posts). */
    fun interleave(lists: List<List<Meme>>): List<Meme> {
        val seen = HashSet<String>()
        val images = HashSet<String>()
        val out = ArrayList<Meme>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) {
            val m = l.getOrNull(i) ?: continue
            if (seen.add(m.id) && images.add(m.fullUrl)) out += m
        }
        return out
    }

    /**
     * Lemmy `GET /api/v3/search?type_=Posts` and `/api/v3/post/list`: image posts only (any host: Lemmy instances serve
     * their own pictures), NSFW and removed posts dropped.
     */
    fun parseLemmyPosts(body: String): List<Meme> {
        val o = parseJsonObject(body)
        val posts = o.optJSONArray("posts") ?: throw NetException(NetError.BAD_RESPONSE, "Réponse inattendue de Lemmy.")
        val out = ArrayList<Meme>(posts.length())
        for (i in 0 until posts.length()) {
            val pv = posts.optJSONObject(i) ?: continue
            val post = pv.optJSONObject("post") ?: continue
            if (post.optBoolean("nsfw", false) || post.optBoolean("removed", false) || post.optBoolean("deleted", false)) continue
            val url = post.str("url")?.trim() ?: continue
            if (!url.startsWith("https://")) continue
            val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
            if (ext !in imageExt) continue
            val apId = post.str("ap_id") ?: url
            out += Meme(
                id = "lemmy:$apId",
                title = post.str("name").orEmpty().trim(),
                thumbUrl = smallLemmyImage(post.str("thumbnail_url") ?: url),
                fullUrl = url,
                source = MemeSource.LEMMY,
                remoteUrl = url,
            )
        }
        return out
    }

    /** Lemmy's image server resizes on demand: a tile does not need a photo of several megabytes. */
    fun smallLemmyImage(url: String): String =
        if ("/pictrs/image/" in url && '?' !in url) "$url?format=webp&thumbnail=320" else url

    /**
     * Search score of [title] for the query words [terms] (each term is a whole query, e.g. the
     * French query and its English translation): 0 = no match. Word-prefix matches count more
     * than matches inside a word ("chat" finds "chaton" before "achat").
     */
    fun score(title: String, terms: List<String>): Int {
        val words = tokens(title)
        if (words.isEmpty()) return 0
        var best = 0
        for (term in terms) {
            val q = tokens(term)
            if (q.isEmpty()) continue
            var total = 0
            for (w in q) {
                val s = when {
                    words.any { it == w } -> 3
                    words.any { it.startsWith(w) } -> 2
                    w.length >= 4 && words.any { it.contains(w) } -> 1
                    else -> 0
                }
                if (s == 0) { total = 0; break }
                total += s
            }
            best = maxOf(best, total)
        }
        return best
    }

    /** Folded words of [s] (letters and digits only). */
    fun tokens(s: String): List<String> = fold(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
}
