package dev.kiborde.feature.images

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

/**
 * One result of the image search.
 *
 * @property thumbnail small copy for the grid.
 * @property reduced copy kept by the search engine: serves when the site of [url] refuses to give it.
 * @property width size of the original, 0 when unknown (so is [height]).
 * @property page address of the page the image is in.
 * @property animated copy of a GIF kept by the search engine, moving unlike [thumbnail] and [reduced].
 */
data class FoundImage(
    val url: String,
    val thumbnail: String,
    val reduced: String,
    val title: String,
    val width: Int,
    val height: Int,
    val page: String,
    val animated: String? = null,
) {
    val isGif: Boolean get() = animated != null || url.substringBefore('?').endsWith(".gif", ignoreCase = true)

    /** "example.org". */
    val site: String get() = runCatching { URI(page).host }.getOrNull().orEmpty().removePrefix("www.")
}

enum class ImageFilter(val label: String, internal val bing: String, internal val openverse: String) {
    ALL("Tout", "", ""),
    GIF("GIF", "animatedgif", "&extension=gif"),
    PHOTO("Photos", "photo", "&category=photograph"),
    DRAWING("Dessins", "clipart", "&category=illustration"),
    TRANSPARENT("Fond transparent", "transparent", "&extension=png"),
}

/** Results of one request. [next]: position to ask for to get the following ones, null at the end. */
data class ImagePage(val images: List<FoundImage>, val next: Int?)

/** A service that finds images; [start] is the first position, then those its pages give. */
internal interface ImageSource {
    val start: Int
    fun address(query: String, filter: ImageFilter, position: Int): String
    fun parse(body: String, position: Int): ImagePage
}

/**
 * The fragment of page with which bing.com extends its results. Not an official service: if it
 * changes, [parse] finds nothing and the search goes to [Openverse].
 */
internal class Bing(private val market: String) : ImageSource {
    override val start = 1

    override fun address(query: String, filter: ImageFilter, position: Int): String {
        val kind = if (filter.bing.isEmpty()) "" else "&qft=+filterui:photo-${filter.bing}"
        return "https://www.bing.com/images/async?q=${encode(query)}&first=$position&count=$COUNT&mkt=$market&adlt=moderate$kind"
    }

    override fun parse(body: String, position: Int): ImagePage {
        val found = RESULT.findAll(body).toList()
        val images = found.mapNotNull { runCatching { image(it.groupValues[1], it.groupValues[2]) }.getOrNull() }
        return ImagePage(images, if (found.isEmpty()) null else position + found.size)
    }

    private fun image(metadata: String, link: String): FoundImage? {
        val o = JSONObject(HtmlText.unescape(metadata))
        val url = secure(o.getString("murl"))
        val reduced = secure(o.getString("turl"))
        if (!url.startsWith("https://") || !reduced.startsWith("https://")) return null
        val details = HtmlText.unescape(link)
        return FoundImage(
            url = url,
            thumbnail = "$reduced&w=$THUMBNAIL_WIDTH",
            reduced = reduced,
            title = o.optString("t").filterNot { it in HIGHLIGHT }.trim(),
            width = WIDTH.find(details)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            height = HEIGHT.find(details)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            page = o.optString("purl"),
            animated = secure(o.optString("bmurl")).takeIf { it.startsWith("https://") },
        )
    }

    private companion object {
        const val COUNT = 35
        const val THUMBNAIL_WIDTH = 300

        /** Marks Bing puts around the words of the query. */
        val HIGHLIGHT = '\uE000'..'\uE001'
        val RESULT = Regex("""class="iusc"[^>]*? m="([^"]+)"[^>]*? href="([^"]+)"""")
        val WIDTH = Regex("""[?&]expw=(\d+)""")
        val HEIGHT = Regex("""[?&]exph=(\d+)""")
    }
}

/** openverse.org: official and without key, but only images under a free licence. */
internal object Openverse : ImageSource {
    override val start = 1

    override fun address(query: String, filter: ImageFilter, position: Int) =
        "https://api.openverse.org/v1/images/?q=${encode(query)}&page=$position&page_size=20${filter.openverse}"

    override fun parse(body: String, position: Int): ImagePage {
        val answer = runCatching { JSONObject(body) }.getOrNull() ?: throw NetException(NetError.BAD_RESPONSE)
        val results = answer.optJSONArray("results") ?: throw NetException(NetError.BAD_RESPONSE)
        val images = (0 until results.length()).mapNotNull { i ->
            val o = results.getJSONObject(i)
            val url = secure(o.optString("url"))
            val thumbnail = secure(o.optString("thumbnail"))
            if (!url.startsWith("https://") || !thumbnail.startsWith("https://")) return@mapNotNull null
            FoundImage(
                url, thumbnail, reduced = thumbnail, title = if (o.isNull("title")) "" else o.optString("title"),
                width = o.optInt("width"), height = o.optInt("height"), page = o.optString("foreign_landing_url"),
            )
        }
        return ImagePage(images, if (position < answer.optInt("page_count")) position + 1 else null)
    }
}

/**
 * The results of one query, page after page: Bing's, or Openverse's when Bing gives nothing for the
 * first page. [fetch] returns the text at an address, or throws a [NetException].
 */
class ImageSearch internal constructor(
    val query: String,
    val filter: ImageFilter,
    private val sources: List<ImageSource>,
    private val fetch: suspend (String) -> String,
) {
    constructor(query: String, filter: ImageFilter, market: String, fetch: suspend (String) -> String) :
        this(query, filter, listOf(Bing(market), Openverse), fetch)

    private var source: ImageSource? = null
    private var next: Int? = null
    private val known = HashSet<String>()

    var isComplete = false
        private set

    /** True when the results are those of the fallback source. */
    val isFallback: Boolean get() = source != null && source != sources.first()

    /** The following images, none of them given before; empty at the end. */
    suspend fun more(): List<FoundImage> {
        if (isComplete) return emptyList()
        val page = source?.let { load(it, next!!) } ?: firstPage()
        // Bing also gives a few still images for the GIF filter.
        val images = page.images.filter { (filter != ImageFilter.GIF || it.isGif) && known.add(it.url) }
        next = page.next
        // Past its last result, Bing gives the last ones again.
        isComplete = next == null || images.isEmpty()
        return images
    }

    private suspend fun firstPage(): ImagePage {
        var error: NetException? = null
        for (candidate in sources) {
            try {
                val page = load(candidate, candidate.start)
                if (page.images.isEmpty()) continue
                source = candidate
                return page
            } catch (e: NetException) {
                if (e.kind == NetError.OFFLINE) throw e
                if (error == null) error = e
            }
        }
        if (error != null) throw error
        return ImagePage(emptyList(), null)
    }

    private suspend fun load(source: ImageSource, position: Int) =
        source.parse(fetch(source.address(query, filter, position)), position)
}

/** Entities of HTML attributes. */
internal object HtmlText {
    private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|quot|amp|lt|gt|apos|nbsp);")

    fun unescape(text: String): String = ENTITY.replace(text) { m ->
        val name = m.groupValues[1]
        when {
            name.startsWith("#x") -> character(name.drop(2).toInt(16))
            name.startsWith("#") -> character(name.drop(1).toInt())
            else -> when (name) {
                "quot" -> "\""
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "apos" -> "'"
                else -> " "
            }
        }
    }

    private fun character(code: Int) = if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""
}

private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

/** The app refuses http; nearly all sites also answer in https. */
private fun secure(url: String) = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
