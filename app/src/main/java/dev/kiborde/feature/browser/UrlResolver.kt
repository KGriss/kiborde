package dev.kiborde.feature.browser

import java.net.URLEncoder

/** Turns what the user typed in the address bar into a URL or a search (pure, unit tested). */
object UrlResolver {

    private val hostLike = Regex("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*\\.[A-Za-z]{2,}(:\\d{1,5})?([/?#].*)?$")
    private val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?([/?#].*)?$")
    private val localhost = Regex("^localhost(:\\d{1,5})?([/?#].*)?$", RegexOption.IGNORE_CASE)
    private val httpUrl = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    const val DEFAULT_ENGINE = "https://duckduckgo.com/?q=%s"

    /**
     * - `https://...` / `http://...` are kept;
     * - `example.com/path`, `www.x.fr`, IPv4 and `localhost:8080` get a scheme (https, or http for IP / localhost);
     * - anything else (spaces, a plain word, `javascript:...`) is searched with [searchTemplate]
     *   (`%s` is replaced by the URL-encoded query).
     */
    fun resolve(input: String, searchTemplate: String): String {
        val text = input.trim()
        if (text.isEmpty()) return home(searchTemplate)
        if (httpUrl.matches(text)) return text
        if (!text.any { it.isWhitespace() }) {
            if (localhost.matches(text) || ipv4.matches(text)) return "http://$text"
            if (hostLike.matches(text)) return "https://$text"
        }
        return search(text, searchTemplate)
    }

    fun search(query: String, searchTemplate: String): String {
        val template = if (searchTemplate.contains("%s") && httpUrl.matches(searchTemplate.replace("%s", "x"))) {
            searchTemplate
        } else {
            DEFAULT_ENGINE
        }
        return template.replace("%s", URLEncoder.encode(query, "UTF-8"))
    }

    /** Home page: the root of the search engine's site (https://duckduckgo.com/). */
    fun home(searchTemplate: String): String {
        val origin = Regex("^(https?://[^/?#%]+)", RegexOption.IGNORE_CASE).find(searchTemplate)?.value
        return (origin ?: "https://duckduckgo.com") + "/"
    }

    /** Short text for the address bar when not editing: no scheme, no trailing slash. */
    fun display(url: String): String =
        url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
}
