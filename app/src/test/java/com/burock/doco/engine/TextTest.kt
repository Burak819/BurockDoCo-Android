package com.burock.doco.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TextTest {
    @After
    fun reset() = Redactor.setSecrets(emptyList())

    @Test
    fun findsLinkInsideSharedText() {
        assertEquals("https://youtu.be/abc?si=1", firstLink("Video adı\nhttps://youtu.be/abc?si=1"))
        assertEquals("https://www.instagram.com/p/X/", firstLink("Bak: https://www.instagram.com/p/X/."))
        assertNull(firstLink("link yok"))
        assertNull(firstLink(null))
    }

    @Test
    fun hidesCookieValues() {
        Redactor.setSecrets(listOf("12345%3AsecretValue", "1"))
        val out = Redactor.clean("GET x 12345%3AsecretValue; sessionid=abc123; \"csrftoken\": \"zzz999\" 1080p")
        assertFalse(out.contains("secretValue"))
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("zzz999"))
        assertEquals(true, out.contains("1080p"))
    }

    @Test
    fun cookieFileHasOneTabSeparatedLinePerCookie() {
        val lines = netscapeCookies(mapOf("sessionid" to "a=b", "mid" to "m"), 99).trim().lines().drop(1)
        assertEquals(listOf(".instagram.com", "TRUE", "/", "TRUE", "99", "sessionid", "a=b"), lines[0].split("\t"))
        assertEquals(2, lines.size)
    }

    @Test
    fun readsFormatTable() {
        val table = """
            ID  EXT  RESOLUTION FPS | PROTO | VCODEC
            ------------------------------------------
            sb0 mhtml 48x27      1 | mhtml | images
            140 m4a   audio only   | https | audio only
            137 mp4   1920x1080 30 | https | avc1
            313 webm  3840x2160 30 | https | vp9
        """.trimIndent()
        val f = readFormats(table)
        assertEquals(setOf(1080, 2160), f.heights)
        assertEquals(listOf("140"), f.audio)
        assertEquals(listOf("137", "313"), f.video)
    }
}
