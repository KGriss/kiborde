package dev.kiborde.feature.memes

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.translate.parseJsonObject
import dev.kiborde.feature.translate.str
import java.text.Normalizer

enum class MemeSource { IMGFLIP, REDDIT, FAVORITE, LOCAL }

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

/** Parsers for the three web sources of memes (pure functions, unit tested). */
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

    /** Round-robin merge of several lists, dropping duplicate ids. */
    fun interleave(lists: List<List<Meme>>): List<Meme> {
        val seen = HashSet<String>()
        val out = ArrayList<Meme>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) {
            val m = l.getOrNull(i) ?: continue
            if (seen.add(m.id)) out += m
        }
        return out
    }
}
