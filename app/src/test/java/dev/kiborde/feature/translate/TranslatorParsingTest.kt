package dev.kiborde.feature.translate

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TranslatorParsingTest {

    private fun assertFails(kind: NetError, block: () -> Unit): NetException {
        try {
            block()
        } catch (e: NetException) {
            assertEquals(kind, e.kind)
            return e
        }
        fail("expected NetException($kind)")
        throw IllegalStateException()
    }

    // ------------------------------------------------------------------ MyMemory (recorded 2026-12-19)

    @Test
    fun myMemory_success() {
        val body = """{"responseData":{"translatedText":"Good morning everybody!","match":0.99},"quotaFinished":false,"mtLangSupported":null,"responseDetails":"","responseStatus":200,"responderId":null,"exception_code":null,"matches":[{"id":"803894684952362793","segment":"Bonjour tout le monde","translation":"Good morning everybody!","source":"fr-FR","target":"en-GB","match":0.99}]}"""
        val r = MyMemoryTranslator.parse(body)
        assertEquals("Good morning everybody!", r.text)
        assertNull(r.detectedSource)
        assertEquals("mymemory", r.provider)
    }

    @Test
    fun myMemory_autodetect_reportsDetectedLanguage() {
        val body = """{"responseData":{"translatedText":"Bonjour tout le monde","match":0.85,"detectedLanguage":"en"},"quotaFinished":false,"responseDetails":"","responseStatus":200}"""
        val r = MyMemoryTranslator.parse(body)
        assertEquals("en", r.detectedSource)
    }

    @Test
    fun myMemory_statusAsString_andEntities() {
        val body = """{"responseData":{"translatedText":"J&#39;ai un caf&eacute; &amp; un th&#xE9;"},"responseDetails":"","responseStatus":"200"}"""
        // &eacute; is not decoded (unsupported named entity) but numeric ones and &amp; are.
        assertEquals("J'ai un caf&eacute; & un thé", MyMemoryTranslator.parse(body).text)
    }

    @Test
    fun myMemory_quotaMessage() {
        val body = """{"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY. NEXT AVAILABLE IN  03 HOURS 10 MINUTES 21 SECONDS VISIT https://mymemory.translated.net/doc/usagelimits.php TO TRANSLATE MORE"},"quotaFinished":true,"responseDetails":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY. NEXT AVAILABLE IN  03 HOURS 10 MINUTES 21 SECONDS VISIT https://mymemory.translated.net/doc/usagelimits.php TO TRANSLATE MORE","responseStatus":429}"""
        val e = assertFails(NetError.QUOTA) { MyMemoryTranslator.parse(body) }
        assertTrue(e.message!!.contains("3 h 10 min") || e.message!!.contains("03 h 10 min"))
    }

    @Test
    fun myMemory_quotaWithoutStatus() {
        val body = """{"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY."},"quotaFinished":null,"responseDetails":"","responseStatus":200}"""
        assertFails(NetError.QUOTA) { MyMemoryTranslator.parse(body) }
    }

    @Test
    fun myMemory_queryTooLong() {
        val body = """{"responseData":{"translatedText":"QUERY LENGTH LIMIT EXCEEDED. MAX ALLOWED QUERY : 500 CHARS"},"quotaFinished":null,"responseDetails":"QUERY LENGTH LIMIT EXCEEDED. MAX ALLOWED QUERY : 500 CHARS","responseStatus":"403","matches":""}"""
        val e = assertFails(NetError.BAD_RESPONSE) { MyMemoryTranslator.parse(body) }
        assertTrue(e.message!!.contains("trop long"))
    }

    @Test
    fun myMemory_garbage() {
        assertFails(NetError.BAD_RESPONSE) { MyMemoryTranslator.parse("<html>Just a moment...</html>") }
    }

    @Test
    fun myMemory_languageCodes() {
        assertEquals("Autodetect", MyMemoryTranslator.code("auto"))
        assertEquals("zh-CN", MyMemoryTranslator.code("zh"))
        assertEquals("fr", MyMemoryTranslator.code("fr"))
    }

    // ------------------------------------------------------------------ Lingva

    @Test
    fun lingva_success() {
        val body = """{"translation":"Hello everyone","info":{"detectedSource":"fr","pronunciation":{},"definitions":[],"examples":[],"similar":[],"extraTranslations":[]}}"""
        val r = LingvaTranslator.parse(body)
        assertEquals("Hello everyone", r.text)
        assertEquals("fr", r.detectedSource)
    }

    @Test
    fun lingva_minimal() {
        assertEquals("Hola", LingvaTranslator.parse("""{"translation":"Hola"}""").text)
    }

    @Test
    fun lingva_error() {
        // recorded from lingva.vercel.app 2026-12-19 (HTTP 500)
        assertFails(NetError.SERVER) { LingvaTranslator.parse("""{"error":"An error occurred while retrieving the translation"}""") }
    }

    @Test
    fun lingva_antiBotPage() {
        assertFails(NetError.BAD_RESPONSE) { LingvaTranslator.parse("<!DOCTYPE html><html lang=\"en-US\"><head><title>Just a moment...</title>") }
    }

    // ------------------------------------------------------------------ LibreTranslate

    @Test
    fun libre_success() {
        val body = """{"detectedLanguage":{"confidence":92,"language":"fr"},"translatedText":"Hello"}"""
        val r = LibreTranslator.parse(200, body)
        assertEquals("Hello", r.text)
        assertEquals("fr", r.detectedSource)
    }

    @Test
    fun libre_successWithoutDetection() {
        assertEquals("Hello", LibreTranslator.parse(200, """{"translatedText":"Hello"}""").text)
    }

    @Test
    fun libre_apiKeyRequired() {
        // recorded from libretranslate.com 2026-12-19 (HTTP 400)
        assertFails(NetError.BLOCKED) {
            LibreTranslator.parse(400, """{"error":"Visit https://portal.libretranslate.com to get an API key"}""")
        }
    }

    @Test
    fun libre_rateLimited() {
        assertFails(NetError.QUOTA) { LibreTranslator.parse(429, """{"error":"Slowdown: 60 per 1 minute"}""") }
    }

    @Test
    fun libre_badLanguage() {
        val e = assertFails(NetError.BAD_RESPONSE) { LibreTranslator.parse(400, """{"error":"xx is not supported"}""") }
        assertTrue(e.message!!.contains("not supported"))
    }
}
