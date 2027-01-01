package dev.kiborde.feature.images

import dev.kiborde.feature.browser.UrlResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PagePictureTest {

    @Test
    fun theOriginalComesBeforeTheReducedCopy() {
        val p = PagePicture.parse("""{"urls":["https://a.org/x.jpg","https://tbn0.gstatic.com/x","https://a.org/x.jpg"],"title":"Chat"}""")!!
        assertEquals(listOf("https://a.org/x.jpg", "https://tbn0.gstatic.com/x"), p.urls)
        assertEquals("Chat", p.title)
        assertEquals("https://a.org/x.jpg", p.link)
        assertEquals(p.link, p.id)
    }

    @Test
    fun anImageWrittenInThePageHasNoLink() {
        val p = PagePicture(listOf("data:image/png;base64,AAAA"))
        assertNull(p.link)
        assertEquals(p.id, PagePicture(listOf("data:image/png;base64,AAAA")).id)
    }

    @Test
    fun nothingShown() {
        for (json in listOf(null, "", "null", "[]", "{}", """{"urls":[]}""")) assertNull(PagePicture.parse(json))
    }

    @Test
    fun enginesTakeTheQuery() {
        for ((template, name) in ImageEngines.ALL) {
            val url = UrlResolver.search("chat & chien", template)
            assertEquals(name, template.replace("%s", "chat+%26+chien"), url)
        }
    }
}
