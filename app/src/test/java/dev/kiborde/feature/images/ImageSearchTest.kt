package dev.kiborde.feature.images

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ImageSearchTest {
    private val bing = Bing("fr-FR")

    private fun result(name: String, scheme: String = "https", title: String = name) =
        """<li data-idx="1"><a aria-label="x" class="iusc" style="height:87px" m="{&quot;purl&quot;:&quot;https://www.site.fr/$name&quot;,""" +
            """&quot;murl&quot;:&quot;$scheme://site.fr/$name.jpg?a=1&amp;b=2&quot;,&quot;turl&quot;:&quot;https://ts1.mm.bing.net/th?id=$name&amp;pid=15.1&quot;,""" +
            """&quot;t&quot;:&quot;$title&quot;}" data-fnvg="1" href="/images/search?view=detailV2&amp;exph=627&amp;expw=1200&amp;q=x" h="ID=1"><img/></a>"""

    private val openverse = """{"result_count":1,"page_count":2,"results":[{"title":null,"url":"https://live.org/a.jpg",
        "thumbnail":"https://api.openverse.org/a/thumb/","width":500,"height":375,"foreign_landing_url":"https://flickr.com/a"}]}"""

    @Test
    fun bingResultIsRead() {
        val page = bing.parse(result("chat", title = "L&#39;\uE000chat\uE001 &amp; l&#233;o"), 1)
        val image = page.images.single()
        assertEquals("https://site.fr/chat.jpg?a=1&b=2", image.url)
        assertEquals("https://ts1.mm.bing.net/th?id=chat&pid=15.1", image.reduced)
        assertEquals("https://ts1.mm.bing.net/th?id=chat&pid=15.1&w=300", image.thumbnail)
        assertEquals("L'chat & léo", image.title)
        assertEquals(1200 to 627, image.width to image.height)
        assertEquals("site.fr", image.site)
        assertEquals(2, page.next)
    }

    @Test
    fun addressesInHttpBecomeHttpsAndABrokenResultIsSkipped() {
        val body = result("a", scheme = "http") + """<a class="iusc" m="{oops" href="/x">""" + result("b", scheme = "ftp") + result("c")
        val page = bing.parse(body, 36)
        assertEquals(listOf("https://site.fr/a.jpg?a=1&b=2", "https://site.fr/c.jpg?a=1&b=2"), page.images.map { it.url })
        assertEquals("Skipped results count in the position", 40, page.next)
    }

    @Test
    fun theQueryAndTheFilterAreInTheAddress() {
        val address = bing.address("chat & chien", ImageFilter.GIF, 36)
        assertTrue(address, "q=chat+%26+chien&first=36&" in address && address.endsWith("&qft=+filterui:photo-animatedgif"))
        assertFalse("qft" in bing.address("chat", ImageFilter.ALL, 1))
    }

    @Test
    fun aGifIsSentFromItsMovingCopyAndNeverStill() = runBlocking {
        val copy = "https://www.bing.com/th/id/OGC.1?pid=1.7&rurl=x"
        val gif = result("a").replace("&quot;turl", "&quot;bmurl&quot;:&quot;${copy.replace("&", "&amp;")}&quot;,&quot;turl")
        val original = result("b").replace("b.jpg", "b.gif")
        val found = ImageSearch("x", ImageFilter.GIF, "fr-FR") { gif + original + result("c") }.more()
        assertEquals("The still image is left out", listOf("a", "b"), found.map { it.title })
        assertEquals(listOf(copy, found[0].url), ImagePreview(found[0]).sources)
        assertEquals(listOf(found[1].url), ImagePreview(found[1]).sources)
        val photo = bing.parse(result("c"), 1).images.single()
        assertEquals(listOf(photo.url, photo.reduced), ImagePreview(photo).sources)
    }

    @Test
    fun pagesFollowWithoutRepeatingAnImage() = runBlocking {
        val bodies = ArrayDeque(listOf(result("a") + result("b"), result("b") + result("c"), result("c")))
        val asked = mutableListOf<String>()
        val search = ImageSearch("x", ImageFilter.ALL, "fr-FR") { asked += it; bodies.removeFirst() }
        assertEquals(listOf("a", "b"), search.more().map { it.title })
        assertEquals(listOf("c"), search.more().map { it.title })
        assertFalse(search.isComplete)
        assertTrue(search.more().isEmpty())
        assertTrue(search.isComplete)
        assertEquals(listOf("1", "3", "5"), asked.map { it.substringAfter("first=").substringBefore('&') })
    }

    @Test
    fun openverseServesWhenBingGivesNothing() = runBlocking {
        for (bingFails in listOf(true, false)) {
            val search = ImageSearch("x", ImageFilter.ALL, "fr-FR") {
                when {
                    "openverse" in it -> openverse
                    bingFails -> throw NetException(NetError.BLOCKED)
                    else -> "<html>something else</html>"
                }
            }
            val image = search.more().single()
            assertTrue(search.isFallback)
            assertFalse(search.isComplete)
            assertEquals("", image.title)
            assertEquals(500, image.width)
        }
    }

    @Test
    fun aFailureIsToldAndCanBeRetried() = runBlocking {
        var online = false
        val search = ImageSearch("x", ImageFilter.ALL, "fr-FR") { if (online) result("a") else throw NetException(NetError.OFFLINE) }
        try {
            search.more()
            fail("No error")
        } catch (e: NetException) {
            assertEquals(NetError.OFFLINE, e.kind)
        }
        online = true
        assertEquals(1, search.more().size)
        assertFalse(search.isFallback)
    }

    @Test
    fun noImageAnywhereIsNotAnError() = runBlocking {
        val search = ImageSearch("x", ImageFilter.ALL, "fr-FR") { if ("openverse" in it) """{"page_count":0,"results":[]}""" else "" }
        assertTrue(search.more().isEmpty())
        assertTrue(search.isComplete)
        assertNull(Openverse.parse(openverse, 2).next)
    }
}
