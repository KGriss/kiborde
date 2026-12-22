package dev.kiborde.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrlResolverTest {
    private val ddg = "https://duckduckgo.com/?q=%s"

    @Test
    fun fullUrlsAreKept() {
        assertEquals("https://example.com/a?b=1", UrlResolver.resolve("https://example.com/a?b=1", ddg))
        assertEquals("http://example.com", UrlResolver.resolve("  http://example.com  ", ddg))
    }

    @Test
    fun hostsGetHttps() {
        assertEquals("https://wikipedia.org", UrlResolver.resolve("wikipedia.org", ddg))
        assertEquals("https://www.lemonde.fr/politique/", UrlResolver.resolve("www.lemonde.fr/politique/", ddg))
        assertEquals("https://fr.wikipedia.org/wiki/Caf%C3%A9", UrlResolver.resolve("fr.wikipedia.org/wiki/Caf%C3%A9", ddg))
        assertEquals("https://example.com:8443/x", UrlResolver.resolve("example.com:8443/x", ddg))
    }

    @Test
    fun localAddressesGetHttp() {
        assertEquals("http://192.168.1.1", UrlResolver.resolve("192.168.1.1", ddg))
        assertEquals("http://localhost:8080/x", UrlResolver.resolve("localhost:8080/x", ddg))
    }

    @Test
    fun everythingElseIsASearch() {
        assertEquals("https://duckduckgo.com/?q=meilleur+caf%C3%A9+paris", UrlResolver.resolve("meilleur café paris", ddg))
        assertEquals("https://duckduckgo.com/?q=chat", UrlResolver.resolve("chat", ddg))
        assertEquals("https://duckduckgo.com/?q=3.14", UrlResolver.resolve("3.14", ddg))
        assertEquals("https://duckduckgo.com/?q=a%26b%3Dc", UrlResolver.resolve("a&b=c", ddg))
    }

    @Test
    fun dangerousSchemesAreSearchedNotLoaded() {
        assertEquals("https://duckduckgo.com/?q=javascript%3Aalert%281%29", UrlResolver.resolve("javascript:alert(1)", ddg))
        assertEquals("https://duckduckgo.com/?q=file%3A%2F%2F%2Fetc%2Fpasswd", UrlResolver.resolve("file:///etc/passwd", ddg))
    }

    @Test
    fun customEngine() {
        assertEquals("https://www.qwant.com/?q=chat&t=web", UrlResolver.resolve("chat", "https://www.qwant.com/?q=%s&t=web"))
        // invalid templates fall back to the default engine
        assertEquals("https://duckduckgo.com/?q=chat", UrlResolver.resolve("chat", "not a url"))
        assertEquals("https://duckduckgo.com/?q=chat", UrlResolver.resolve("chat", ""))
    }

    @Test
    fun home() {
        assertEquals("https://duckduckgo.com/", UrlResolver.home(ddg))
        assertEquals("https://www.qwant.com/", UrlResolver.home("https://www.qwant.com/?q=%s"))
        assertEquals("https://duckduckgo.com/", UrlResolver.home("garbage"))
        assertEquals("https://duckduckgo.com/", UrlResolver.resolve("", ddg))
    }

    @Test
    fun display() {
        assertEquals("example.com/a", UrlResolver.display("https://www.example.com/a"))
        assertEquals("duckduckgo.com", UrlResolver.display("https://duckduckgo.com/"))
        assertEquals("http://nas.local", UrlResolver.display("http://nas.local/"))
    }

    @Test
    fun jsSelectionDecoding() {
        assertEquals("Bonjour\nle monde \"cité\"", JsResult.decodeString("\"Bonjour\\nle monde \\\"cité\\\"\""))
        assertEquals("", JsResult.decodeString("\"\""))
        assertNull(JsResult.decodeString("null"))
        assertNull(JsResult.decodeString(null))
        assertNull(JsResult.decodeString("42"))
    }
}
