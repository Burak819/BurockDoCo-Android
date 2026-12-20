package com.burock.doco.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's tests for its format choice (analyze.rs), plus the phone's "compatible" / "best" switch. */
class FormatsTest {
    private fun f(
        id: String, ext: String, w: Int?, h: Int?, v: String?, a: String?, bitrate: Double, protocol: String = "https",
        language: String? = null, preference: Int? = null,
    ) = Format(
        id, ext, w?.toDouble(), h?.toDouble(), v, a, bitrate, null, protocol,
        language = language, languagePreference = preference?.toDouble(),
    )

    private val youtube = listOf(
        f("140", "m4a", null, null, "none", "mp4a.40.2", 130.0),
        f("251", "webm", null, null, "none", "opus", 135.0),
        f("134", "mp4", 640, 360, "avc1.4D401E", "none", 461.0),
        f("298", "mp4", 1280, 720, "avc1.4D4020", "none", 2192.0),
        f("302", "webm", 1280, 720, "vp9", "none", 2500.0),
        f("299", "mp4", 1920, 1080, "avc1.64002A", "none", 4121.0),
        f("303", "webm", 1920, 1080, "vp9", "none", 4500.0),
        f("399", "mp4", 1920, 1080, "av01.0.08M.08", "none", 2500.0),
        f("308", "webm", 2560, 1440, "vp9", "none", 9000.0),
        f("400", "mp4", 2560, 1440, "av01.0.12M.08", "none", 6000.0),
        f("315", "webm", 3840, 2160, "vp9", "none", 18000.0),
        f("701", "mp4", 3840, 2160, "av01.0.13M.10", "none", 14000.0),
    )

    @Test
    fun compatibleUpTo1080IsH264AacMp4() {
        val plan = planVideo(youtube, 1080, duration = 10.0)
        assertEquals("299+140", plan.selector)
        assertEquals(1080, plan.tier)
        assertEquals(Container.MP4, plan.container)
        assertTrue(plan.compatible && !plan.needsConversion)
        assertEquals("298+140", planVideo(youtube, 720).selector)
    }

    @Test
    fun above1080TakesAv1ElseVp9() {
        val plan = planVideo(youtube, 2160)
        assertEquals("701+251", plan.selector)
        assertEquals(Container.MP4, plan.container)
        assertFalse(plan.compatible)
        val vp9 = planVideo(youtube.filter { it.id != "701" }, 2160)
        assertEquals("315+251" to Container.WEBM, vp9.selector to vp9.container)
        assertEquals(2160, planVideo(youtube, 0).tier)
    }

    @Test
    fun bestTakesAv1ElseVp9AtEveryQuality() {
        val plan = planVideo(youtube, 1080, best = true)
        assertEquals("399+251", plan.selector)
        assertFalse(plan.compatible || plan.needsConversion)
        val vp9 = planVideo(youtube.filter { it.id != "399" }, 1080, best = true)
        assertEquals("303+251" to Container.WEBM, vp9.selector to vp9.container)
        assertEquals("134+251", planVideo(youtube, 360, best = true).selector)
    }

    @Test
    fun compatibleAbove1080TakesH264WhereItExists() {
        val plan = planVideo(youtube + f("264", "mp4", 2560, 1440, "avc1.640032", "none", 8000.0), 1440)
        assertEquals("264+251", plan.selector)
        assertEquals(VideoCodec.H264, plan.codec)
        assertFalse("1440p is not scaled down", plan.compatible)
    }

    @Test
    fun removingTheAudioDownloadsNone() = assertEquals("299", planVideo(youtube, 1080, removeAudio = true).selector)

    @Test
    fun dubbedVideoKeepsItsOriginalLanguage() {
        val formats = youtube.filterNot { it.isAudioOnly } + listOf(
            f("140-0", "m4a", null, null, "none", "mp4a.40.2", 129.0, language = "tr", preference = -1),
            f("140-1", "m4a", null, null, "none", "mp4a.40.2", 129.0, language = "en-US", preference = 10),
            f("140-drc", "m4a", null, null, "none", "mp4a.40.2", 130.0, language = "en-US", preference = 10),
            f("251-0", "webm", null, null, "none", "opus", 125.0, language = "tr", preference = -1),
            f("251-1", "webm", null, null, "none", "opus", 126.0, language = "en-US", preference = 10),
        )
        assertEquals("299+140-1", planVideo(formats, 1080).selector)
        assertEquals("en-US", planVideo(formats, 1080).audioLanguage)
        assertEquals("251-1", planAudio(formats).part.id)
        assertEquals("299+140-0", planVideo(formats, 1080, turkish = true).selector)
        assertEquals("tr", planVideo(formats, 1080, turkish = true).audioLanguage)
        assertEquals("299", planVideo(formats, 1080, removeAudio = true, turkish = true).selector)
        assertEquals("251-0", planAudio(formats, turkish = true).part.id)
        // Without a Turkish track the original stays.
        assertEquals("299+140", planVideo(youtube, 1080, turkish = true).selector)
        // YouTube's 360p file with the sound built in.
        assertEquals("18", planVideo(formats + f("18", "mp4", 640, 360, "avc1.42001E", "mp4a.40.2", 600.0), 360).selector)
        assertEquals("134+140-0", planVideo(formats + f("18", "mp4", 640, 360, "avc1.42001E", "mp4a.40.2", 600.0), 360, turkish = true).selector)
    }

    @Test
    fun fallsBackToTheNextLowerQuality() {
        assertEquals(360 to "134+140", planVideo(youtube, 480).let { it.tier to it.selector })
        assertEquals(360, planVideo(youtube, 144).tier)
    }

    @Test
    fun convertsWhenThereIsNoH264() {
        val formats = listOf(f("251", "webm", null, null, "none", "opus", 125.0), f("303", "webm", 1920, 1080, "vp9", "none", 4500.0))
        val plan = planVideo(formats, 1080)
        assertEquals("303+251", plan.selector)
        assertTrue(plan.compatible && plan.needsConversion)
    }

    @Test
    fun qualityIsTheShortSide() {
        fun tier(w: Int, h: Int) = f("1", "mp4", w, h, "avc1", "mp4a", 1.0).tier
        assertEquals(1080, tier(1080, 1920))
        assertEquals(1080, tier(1920, 1088))
        // Widescreen: only 800 lines high, so it fits into the next tier above them.
        assertEquals(1080, tier(1920, 800))
        assertEquals(720, tier(1280, 544))
        assertNull(tier(0, 0))
    }

    @Test
    fun xVideosWithUnknownCodecs() {
        val formats = listOf(
            f("hls-audio-128000-Audio", "mp4", null, null, "none", null, 128.0, "m3u8_native"),
            f("http-2176", "mp4", 1280, 720, null, null, 2176.0),
            f("hls-585", "mp4", 1280, 720, "avc1.64001F", "none", 585.0, "m3u8_native"),
            f("http-832", "mp4", 640, 360, null, null, 832.0),
        )
        val plan = planVideo(formats, 1080, duration = 10.0)
        assertEquals(720 to "http-2176", plan.tier to plan.selector)
        assertFalse(plan.needsConversion)
    }

    @Test
    fun xGifWithoutAnyFormatInfo() {
        val plan = planVideo(listOf(Format("http", "mp4", protocol = "https")), 1080)
        assertEquals(0 to "http", plan.tier to plan.selector)
        assertTrue(plan.compatible)
    }

    @Test
    fun soundOfAVideoWithoutSeparateAudio() {
        val video = f("h264_720p", "mp4", 720, 1280, "h264", "aac", 902.0)
        assertEquals("h264_720p", planAudio(listOf(video)).part.id)
        val silent = assertThrows(EngineError::class.java) { planAudio(listOf(video.copy(acodec = "none"))) }
        assertEquals(ErrorCode.NO_AUDIO, silent.code)
    }
}
