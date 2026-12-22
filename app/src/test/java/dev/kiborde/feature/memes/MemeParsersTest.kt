package dev.kiborde.feature.memes

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MemeParsersTest {

    @Test
    fun lemmyTilesUseSmallImages() {
        val body = """{"posts":[{"post":{"name":"Chat","url":"https://a.org/x.png","ap_id":"p1",
            "thumbnail_url":"https://lemmy.world/pictrs/image/abc.png"}},
            {"post":{"name":"Chien","url":"https://a.org/y.png","ap_id":"p2"}}]}"""
        val memes = MemeParsers.parseLemmyPosts(body)
        assertEquals("https://lemmy.world/pictrs/image/abc.png?format=webp&thumbnail=320", memes[0].thumbUrl)
        assertEquals("https://a.org/x.png", memes[0].fullUrl)
        assertEquals("https://a.org/y.png", memes[1].thumbUrl)
    }

    @Test
    fun imgflip() {
        // recorded from https://api.imgflip.com/get_memes (2026-12-19), truncated
        val body = """{"success":true,"data":{"memes":[
          {"id":"181913649","name":"Drake Hotline Bling","url":"https://i.imgflip.com/30b1gx.jpg","width":1200,"height":1200,"box_count":2,"captions":1599000},
          {"id":"87743020","name":"Two Buttons","url":"https://i.imgflip.com/1g8my4.jpg","width":600,"height":908,"box_count":3,"captions":1237250}]}}"""
        val list = MemeParsers.parseImgflip(body)
        assertEquals(2, list.size)
        assertEquals("imgflip:181913649", list[0].id)
        assertEquals("Drake Hotline Bling", list[0].title)
        assertEquals("https://i.imgflip.com/30b1gx.jpg", list[0].fullUrl)
        assertEquals(3, list[1].boxCount)
        assertEquals(MemeSource.IMGFLIP, list[0].source)
    }

    @Test
    fun imgflip_failure() {
        try {
            MemeParsers.parseImgflip("""{"success":false,"error_message":"Rate limited"}""")
            fail()
        } catch (e: NetException) {
            assertEquals(NetError.SERVER, e.kind)
        }
    }

    private val redditListing = """{"kind":"Listing","data":{"children":[
      {"kind":"t3","data":{"title":"Un bon meme &amp; co","subreddit":"rance","over_18":false,"spoiler":false,"is_video":false,"stickied":false,
        "url":"https://i.redd.it/abc123.png","url_overridden_by_dest":"https://i.redd.it/abc123.png",
        "preview":{"images":[{"source":{"url":"https://preview.redd.it/abc123.png?auto=webp&s=1","width":900},
          "resolutions":[{"url":"https://preview.redd.it/abc123.png?width=108&crop=smart&auto=webp&s=a","width":108},
                         {"url":"https://preview.redd.it/abc123.png?width=320&crop=smart&auto=webp&s=b","width":320},
                         {"url":"https://preview.redd.it/abc123.png?width=640&crop=smart&auto=webp&s=c","width":640}]}]}}},
      {"kind":"t3","data":{"title":"nsfw","over_18":true,"url":"https://i.redd.it/nsfw.png"}},
      {"kind":"t3","data":{"title":"spoiler","spoiler":true,"url":"https://i.redd.it/sp.png"}},
      {"kind":"t3","data":{"title":"video","is_video":true,"url":"https://v.redd.it/xyz"}},
      {"kind":"t3","data":{"title":"link","url":"https://example.com/article"}},
      {"kind":"t3","data":{"title":"imgur gif","url":"https://i.imgur.com/Qw12.gif"}},
      {"kind":"t3","data":{"title":"imgur page","url":"https://imgur.com/gallery/Qw12"}},
      {"kind":"t3","data":{"title":"pinned","stickied":true,"url":"https://i.redd.it/pin.png"}},
      {"kind":"t3","data":{"title":"gallery","is_gallery":true,"url":"https://www.reddit.com/gallery/abc"}}
    ]}}"""

    @Test
    fun redditListing_keepsOnlyDirectSafeImages() {
        val list = MemeParsers.parseRedditListing(redditListing)
        assertEquals(listOf("r:abc123", "r:Qw12"), list.map { it.id })
        val first = list[0]
        assertEquals("Un bon meme & co", first.title)
        assertEquals("https://i.redd.it/abc123.png", first.fullUrl)
        assertEquals("https://preview.redd.it/abc123.png?width=320&crop=smart&auto=webp&s=b", first.thumbUrl)
        assertTrue(list[1].isGif)
        assertEquals(MemeSource.REDDIT, first.source)
    }

    @Test
    fun redditListing_blockedPageIsBadResponse() {
        try {
            MemeParsers.parseRedditListing("<body class=theme-beta><div>blocked</div></body>")
            fail()
        } catch (e: NetException) {
            assertEquals(NetError.BAD_RESPONSE, e.kind)
        }
    }

    @Test
    fun memeApi() {
        // recorded from https://meme-api.com/gimme/rance/3 (2026-12-19), truncated
        val body = """{"count":2,"memes":[
          {"postLink":"https://redd.it/1ykq2n0","subreddit":"rance","title":"« Citations de femmes inspirantes »","url":"https://i.redd.it/m6fsh2e6pj7i1.png","nsfw":false,"spoiler":false,"author":"Narann","ups":331,
           "preview":["https://preview.redd.it/m6fsh2e6pj7i1.png?width=108&crop=smart&auto=webp&s=a","https://preview.redd.it/m6fsh2e6pj7i1.png?width=216&crop=smart&auto=webp&s=b","https://preview.redd.it/m6fsh2e6pj7i1.png?width=320&crop=smart&auto=webp&s=c","https://preview.redd.it/m6fsh2e6pj7i1.png?width=640&crop=smart&auto=webp&s=d"]},
          {"postLink":"https://redd.it/x","subreddit":"rance","title":"nsfw one","url":"https://i.redd.it/n.png","nsfw":true,"spoiler":false,"preview":[]},
          {"postLink":"https://redd.it/y","subreddit":"rance","title":"no preview","url":"https://i.redd.it/np.jpg","nsfw":false,"spoiler":false,"preview":[]}]}"""
        val list = MemeParsers.parseMemeApi(body)
        assertEquals(listOf("r:m6fsh2e6pj7i1", "r:np"), list.map { it.id })
        assertEquals("https://preview.redd.it/m6fsh2e6pj7i1.png?width=320&crop=smart&auto=webp&s=c", list[0].thumbUrl)
        assertEquals("https://i.redd.it/np.jpg", list[1].thumbUrl)
    }

    @Test
    fun memeApi_errorMessage() {
        try {
            MemeParsers.parseMemeApi("""{"code":400,"message":"r/doesnotexist_zzz has no Posts with Images"}""")
            fail()
        } catch (e: NetException) {
            assertEquals(NetError.BAD_RESPONSE, e.kind)
        }
    }

    @Test
    fun directImageDetection() {
        assertTrue(MemeParsers.isDirectImage("https://i.redd.it/a.jpg"))
        assertTrue(MemeParsers.isDirectImage("https://i.imgur.com/a.gif?x=1"))
        assertFalse(MemeParsers.isDirectImage("https://i.redd.it/a"))
        assertFalse(MemeParsers.isDirectImage("https://imgur.com/a.png"))
        assertFalse(MemeParsers.isDirectImage("http://evil.example/i.redd.it/a.png"))
        assertFalse(MemeParsers.isDirectImage("https://i.redd.it/a.mp4"))
        assertFalse(MemeParsers.isDirectImage(null))
    }

    @Test
    fun search_isAccentAndCaseInsensitive_andAllWordsMustMatch() {
        assertTrue(MemeParsers.matches("Le Chat à la plage", "chat plage"))
        assertTrue(MemeParsers.matches("Élection présidentielle", "election presid"))
        assertFalse(MemeParsers.matches("Drake Hotline Bling", "drake chat"))
        assertTrue(MemeParsers.matches("anything", "   "))
    }

    @Test
    fun interleave_dedupesAndAlternates() {
        fun m(id: String) = Meme(id, id, id, id, MemeSource.REDDIT)
        val merged = MemeParsers.interleave(listOf(listOf(m("a"), m("b"), m("c")), listOf(m("x"), m("a"))))
        assertEquals(listOf("a", "x", "b", "c"), merged.map { it.id })
    }

    @Test
    fun parsesLemmySearchKeepingSafeImagePostsOnly() {
        val body = """
            {"posts":[
              {"post":{"name":"Le chat du lundi","url":"https://jlai.lu/pictrs/image/a.webp","ap_id":"https://jlai.lu/post/1","nsfw":false}},
              {"post":{"name":"NSFW","url":"https://x.org/b.png","ap_id":"2","nsfw":true}},
              {"post":{"name":"Lien","url":"https://example.com/article","ap_id":"3"}},
              {"post":{"name":"Texte seul","ap_id":"4"}}
            ]}
        """.trimIndent()
        val list = MemeParsers.parseLemmyPosts(body)
        assertEquals(1, list.size)
        assertEquals("Le chat du lundi", list[0].title)
        assertEquals(MemeSource.LEMMY, list[0].source)
        assertEquals("lemmy:https://jlai.lu/post/1", list[0].id)
    }

    @Test
    fun searchScorePrefersWholeWordsAndUsesTranslation() {
        val terms = listOf("chat", "cat")
        assertEquals(3, MemeParsers.score("Grumpy Cat", terms))
        assertEquals(2, MemeParsers.score("Un chaton perdu", terms))
        assertEquals(0, MemeParsers.score("Distracted Boyfriend", terms))
        assertEquals(0, MemeParsers.score("Drake, approuvé", listOf("drake non")))
        assertEquals(6, MemeParsers.score("Drake: non / oui", listOf("drake non")))
        assertEquals(3, MemeParsers.score("Été fatigué", listOf("fatigue")))
    }

    @Test
    fun memegenTemplatesAndDuplicates() {
        val list = MemeParsers.parseMemegen(
            """[{"id":"aag","name":"Ancient Aliens Guy","lines":2,"blank":"https://api.memegen.link/images/aag.jpg"},{"id":"x"}]""",
        )
        assertEquals(1, list.size)
        assertEquals("https://api.memegen.link/images/aag.jpg", list[0].fullUrl)
        val twin = list[0].copy(id = "imgflip:1", title = "Ancient aliens guy")
        assertEquals(listOf("imgflip:1"), MemeParsers.distinctTemplates(listOf(twin, list[0])).map { it.id })
    }

    @Test
    fun crossPostedImageIsShownOnce() {
        val a = Meme("lemmy:a", "A", "https://i.redd.it/1.png", "https://i.redd.it/1.png", MemeSource.LEMMY)
        assertEquals(1, MemeParsers.interleave(listOf(listOf(a), listOf(a.copy(id = "lemmy:b")))).size)
    }
}
