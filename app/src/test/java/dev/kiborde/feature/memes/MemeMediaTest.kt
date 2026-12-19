package dev.kiborde.feature.memes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemeMediaTest {
    @Test
    fun accepts() {
        assertTrue(MimeTypes.accepts(listOf("image/png", "image/gif"), "image/png"))
        assertTrue(MimeTypes.accepts(listOf("image/*"), "image/jpeg"))
        assertTrue(MimeTypes.accepts(listOf("*/*"), "image/webp"))
        assertTrue(MimeTypes.accepts(listOf("IMAGE/PNG"), "image/png"))
        assertFalse(MimeTypes.accepts(listOf("image/png"), "image/jpeg"))
        assertFalse(MimeTypes.accepts(emptyList(), "image/png"))
        assertFalse(MimeTypes.accepts(listOf("text/*"), "image/png"))
    }

    @Test
    fun sniffing() {
        assertEquals("image/png", MimeTypes.sniff(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertEquals("image/jpeg", MimeTypes.sniff(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
        assertEquals("image/gif", MimeTypes.sniff("GIF89a".toByteArray()))
        assertEquals("image/webp", MimeTypes.sniff("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1)))
        assertNull(MimeTypes.sniff("<html>".toByteArray()))
        assertNull(MimeTypes.sniff(ByteArray(0)))
    }

    @Test
    fun extensions() {
        assertEquals("image/jpeg", MimeTypes.fromExtension("https://x/y/z.JPG?w=1"))
        assertEquals("image/gif", MimeTypes.fromExtension("/data/a.gif"))
        assertNull(MimeTypes.fromExtension("a.txt"))
        assertEquals("png", MimeTypes.toExtension("image/png"))
        assertEquals("jpg", MimeTypes.toExtension("image/jpeg"))
    }
}
