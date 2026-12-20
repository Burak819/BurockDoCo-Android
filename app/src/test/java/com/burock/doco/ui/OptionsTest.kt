package com.burock.doco.ui

import com.burock.doco.data.OfferedLinks
import com.burock.doco.engine.DownloadJob
import com.burock.doco.engine.JobState
import com.burock.doco.engine.MediaInfo
import com.burock.doco.engine.Platform
import com.burock.doco.engine.PostItem
import com.burock.doco.engine.Request
import com.burock.doco.engine.SubtitleChoice
import com.burock.doco.engine.VideoCodec
import com.burock.doco.engine.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OptionsTest {
    private fun qualities(vararg tiers: Int) =
        tiers.map { VideoQuality(it, null, false, if (it > 1080) VideoCodec.AV1 else VideoCodec.H264) }

    private val video = MediaInfo("https://youtu.be/x", Platform.YOUTUBE, "Title", compatible = qualities(2160, 1080, 720), hasAudio = true)

    private fun item(index: Int, video: Boolean, gif: Boolean = false) = PostItem(index, video, null, null, gif)

    private val post = MediaInfo(
        "https://instagram.com/p/x", Platform.INSTAGRAM, "Post", compatible = qualities(1080), hasAudio = true,
        items = listOf(item(1, false), item(2, true), item(3, true, gif = true)),
    )

    @Test
    fun startsAsACompatible1080pVideo() {
        val request = Options().fittedTo(video).toRequest(video)
        assertEquals(Request("https://youtu.be/x", Platform.YOUTUBE), request)
    }

    @Test
    fun takesTheNextLowerQualityOrTheLowest() {
        assertEquals(720, Options().fittedTo(video.copy(compatible = qualities(2160, 720, 480))).tier)
        assertEquals(1440, Options().fittedTo(video.copy(compatible = qualities(2160, 1440))).tier)
    }

    @Test
    fun above1080pIsBestUnlessH264Exists() {
        val fourK = Options(tier = 2160)
        assertTrue(fourK.toRequest(video).best)
        val h264 = video.copy(compatible = listOf(VideoQuality(2160, null, false, VideoCodec.H264)))
        assertFalse(fourK.toRequest(h264).best)
    }

    @Test
    fun soundOnlyWhereThereIsSomeAndAloneWhereThereIsNoVideo() {
        assertFalse(Options(audio = true).fittedTo(video.copy(hasAudio = false)).audio)
        assertTrue(Options().fittedTo(video.copy(compatible = emptyList(), hasVideo = false)).audio)
        val unknown = video.copy(compatible = emptyList())
        assertEquals(Request("https://youtu.be/x", Platform.YOUTUBE, quality = 0), Options().fittedTo(unknown).toRequest(unknown))
    }

    @Test
    fun soundTakesVideosOfAPostOnly() {
        assertNull(Options().toRequest(post).items)
        assertEquals(listOf(2), Options(audio = true).toRequest(post).items)
        assertEquals(listOf(1, 3), Options(skipped = setOf(2)).toRequest(post).items)
        assertEquals(emptyList<Int>(), Options(skipped = setOf(1, 2, 3)).toRequest(post).items)
    }

    @Test
    fun slideshowSoundNeedsNoItem() {
        val slides = post.copy(platform = Platform.TIKTOK, items = listOf(item(1, false), item(2, false)), postAudio = true, compatible = emptyList())
        assertNull(Options(audio = true, skipped = setOf(1, 2)).toRequest(slides).items)
        assertEquals(0, Options().toRequest(slides).quality)
    }

    @Test
    fun extrasAreForSingleVideosOnly() {
        val options = Options(removeAudio = true, subtitles = SubtitleChoice.TR)
        assertTrue(options.toRequest(video).removeAudio)
        assertFalse(options.toRequest(post).removeAudio)
        assertEquals(SubtitleChoice.OFF, options.toRequest(post).subtitles)
        assertFalse(options.copy(audio = true).toRequest(video).removeAudio)
    }

    @Test
    fun offersOnlySubtitlesThatExist() {
        assertEquals(emptyList<SubtitleChoice>(), subtitleChoices(video))
        assertEquals(
            listOf(SubtitleChoice.OFF, SubtitleChoice.EN, SubtitleChoice.TR_ELSE_EN), subtitleChoices(video.copy(subtitles = listOf("en", "de"))),
        )
        assertEquals(SubtitleChoice.OFF, Options(subtitles = SubtitleChoice.TR).fittedTo(video).subtitles)
    }

    @Test
    fun runningDownloadsComeFirstAndFinishedOnesLast() {
        val request = Request("https://youtu.be/x", Platform.YOUTUBE)
        fun job(id: Long, state: JobState, finishedAt: Long = 0) = DownloadJob(id, request, "t", state = state, finishedAt = finishedAt)
        val jobs = listOf(
            job(1, JobState.DONE, 10), job(2, JobState.INTERRUPTED), job(3, JobState.QUEUED), job(4, JobState.DONE, 20),
            job(5, JobState.DOWNLOADING), job(6, JobState.FAILED, 30),
        )
        assertEquals(listOf(5L, 3L, 2L, 6L, 4L, 1L), queueOrder(jobs).map { it.id })
        assertTrue(hasNews(jobs, 100))
        assertFalse(hasNews(jobs.filter { it.state == JobState.DONE }, 20))
        assertTrue(hasNews(jobs.filter { it.state == JobState.DONE }, 15))
    }

    @Test
    fun aClipboardLinkIsOfferedOnce() {
        val links = OfferedLinks(emptyList())
        assertFalse("a" in links)
        links.add("a")
        assertTrue("a" in links)
        (1..50).forEach { links.add("$it") }
        assertFalse("a" in links)
        assertEquals(50, links.links.size)
    }

    @Test
    fun longPostTextsBecomeShortTitles() {
        assertEquals("Big Buck Bunny", shortTitle("Big Buck Bunny"))
        assertEquals("a b c", shortTitle(" a\n\nb   c "))
        val short = shortTitle("😀".repeat(200))
        assertEquals("😀".repeat(79) + "…", short)
    }

    @Test
    fun photosAloneHaveNoQuality() {
        val post = video.copy(platform = Platform.INSTAGRAM, items = listOf(item(1, false), item(2, true)))
        assertEquals(1080, Options(tier = 1080).toRequest(post).quality)
        val photo = Options(tier = 1080, skipped = setOf(2))
        assertFalse(photo.takesVideo(post))
        assertEquals(0, photo.toRequest(post).quality)
        assertEquals(listOf(1), photo.toRequest(post).items)
        assertTrue(Options().takesVideo(video))
    }
}
