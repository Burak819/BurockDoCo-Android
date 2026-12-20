package com.burock.doco.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Links, file names, progress lines and what may reach the log. */
class TextTest {
    @After
    fun reset() = Platform.entries.forEach { Redactor.setSecrets(it, emptyList()) }

    private fun codeOf(link: String) = assertThrows(EngineError::class.java) { detectLink(link) }.code

    @Test
    fun detectsTheSite() {
        mapOf(
            "https://www.youtube.com/watch?v=abc" to Platform.YOUTUBE,
            "youtu.be/abc" to Platform.YOUTUBE,
            "https://m.youtube.com/shorts/abc" to Platform.YOUTUBE,
            "https://www.instagram.com/reel/abc/" to Platform.INSTAGRAM,
            "https://web.facebook.com/watch/?v=1" to Platform.FACEBOOK,
            "https://fb.watch/abc/" to Platform.FACEBOOK,
            "https://x.com/NASA/status/1" to Platform.X,
            "https://mobile.twitter.com/a/status/1" to Platform.X,
            "https://www.tiktok.com/@nasa/video/7674221945767857422" to Platform.TIKTOK,
            "https://vm.tiktok.com/ZMabc123/" to Platform.TIKTOK,
        ).forEach { (link, platform) -> assertEquals(link, platform, detectLink(link).platform) }
        assertEquals("https://youtu.be/abc", detectLink(" youtu.be/abc ").url)
    }

    @Test
    fun rejectsOtherSites() {
        listOf("https://vimeo.com/1", "https://notyoutube.com/x", "https://faketiktok.com/x", "https://youtube.com.evil.com/x")
            .forEach { assertEquals(it, ErrorCode.UNSUPPORTED, codeOf(it)) }
        // The last one looks like YouTube but goes to evil.com.
        listOf("   ", "file:///sdcard/x", "just words", "https://youtube.com@evil.com/x")
            .forEach { assertEquals(it, ErrorCode.INVALID_URL, codeOf(it)) }
    }

    @Test
    fun findsTheLinkInsideSharedText() {
        assertEquals("https://youtu.be/abc?si=1", findLink("Video adı\nhttps://youtu.be/abc?si=1"))
        assertEquals("https://www.instagram.com/p/X/", findLink("Bak: https://www.instagram.com/p/X/."))
        assertEquals(
            "https://vt.tiktok.com/ZS1/",
            findLink("Check out this video! https://vt.tiktok.com/ZS1/ Download TikTok: https://www.example.com/app"),
        )
        assertEquals("https://x.com/a/status/1?s=20", findLink("https://example.com \"metin\" https://x.com/a/status/1?s=20"))
        assertEquals("https://example.com/a", findLink("sadece https://example.com/a"))
        assertEquals("youtu.be/abc", findLink(" youtu.be/abc "))
        assertNull(findLink("link yok"))
        assertNull(findLink(null))
    }

    @Test
    fun fileNames() {
        assertEquals("NASA - As December arrives- what's up", fileStem("NASA - As December arrives: what's up?"))
        assertEquals("Şarkı - Canlı", fileStem("Şarkı / Canlı"))
        assertEquals("a b c", fileStem("a\tb\n c..."))
        assertEquals("gizli", fileStem(".gizli"))
        assertEquals("video", fileStem("..."))
        assertEquals("video", fileStem(""))
        assertEquals(150, fileStem("a".repeat(400)).length)
        // Android's limit is 255 bytes for the whole name.
        assertTrue(fileStem("ğ".repeat(400)).toByteArray().size <= 225)
        assertTrue(fileStem("😀".repeat(400)).let { it.toByteArray().size <= 225 && it.endsWith("😀") })
    }

    @Test
    fun progressLines() {
        val line = parseProgress("DOCO|downloading|1048576|4194304|NA|524288.5|6|299")!!
        assertEquals(ProgressLine(false, 1048576.0, 4194304.0, 524288.5, 6.0, "299"), line)
        assertEquals(400.0, parseProgress("DOCO|downloading|100|NA|400.0|NA|NA|hls-585")!!.total!!, 0.0)
        assertNull(parseProgress("[download] 10%"))
    }

    @Test
    fun overallProgressWeightsTheParts() {
        fun line(done: Double, total: Double, id: String, finished: Boolean = false) = ProgressLine(finished, done, total, null, null, id)
        val overall = OverallProgress(listOf(Part("299", 900), Part("140", 100)))
        assertEquals(45.0, overall.update(line(450.0, 900.0, "299"))!!, 0.01)
        assertEquals(90.0, overall.update(line(900.0, 900.0, "299", true))!!, 0.01)
        assertEquals(95.0, overall.update(line(50.0, 100.0, "140"))!!, 0.01)
        assertEquals(25.0, OverallProgress(listOf(Part("a", null), Part("b", 5))).update(line(1.0, 2.0, "a"))!!, 0.01)
    }

    @Test
    fun requestSurvivesTheQueueFile() {
        val request = Request(
            "https://youtu.be/a", Platform.YOUTUBE, audio = true, quality = 320, audioFormat = AudioFormat.OGG, best = true,
            removeAudio = true, subtitles = SubtitleChoice.TR_ELSE_EN, items = listOf(1, 3), turkishAudio = true, originalSound = true, realGifs = true,
        )
        assertEquals(request, Request.parse(request.toJson()))
        assertEquals(request.copy(items = null), Request.parse(request.copy(items = null).toJson()))
    }

    @Test
    fun hidesCookieValues() {
        Redactor.setSecrets(Platform.INSTAGRAM, listOf("12345%3AsecretValue", "1"))
        Redactor.setSecrets(Platform.FACEBOOK, listOf("77:facebookValue"))
        val out = Redactor.clean("GET x 12345%3AsecretValue 77:facebookValue; sessionid=abc123; c_user=1000555; \"csrftoken\": \"zzz999\" 1080p")
        listOf("secretValue", "facebookValue", "abc123", "1000555", "zzz999").forEach { assertFalse(it in out) }
        assertTrue("1080p" in out)
    }

    @Test
    fun storiesAreNamedAfterTheUserAndTheTime() {
        assertEquals("kullanici", storyOwner("https://www.instagram.com/stories/kullanici/3512345/", null))
        assertEquals("nasa", storyOwner("https://www.instagram.com/stories/highlights/179/", "nasa"))
        assertNull(storyOwner("https://www.instagram.com/p/abc/", "nasa"))
        val time = java.time.LocalDateTime.of(2026, 12, 20, 18, 42, 59)
        assertEquals("kullanici hikâye 2026-12-20 18.42", storyFileName("kullanici hikâye", time))
        assertTrue(storyFileName("ş".repeat(300), time).let { it.endsWith(" 2026-12-20 18.42") && it.toByteArray().size <= 220 })
    }
}
