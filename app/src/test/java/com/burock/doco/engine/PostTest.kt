package com.burock.doco.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's tests for reading a link (analyze.rs, gallery.rs). */
class PostTest {
    private fun codeOf(block: () -> Unit) = assertThrows(EngineError::class.java) { block() }.code

    @Test
    fun singleVideoWithItsQualities() {
        val json = """{"id":"abc","title":"Başlık","channel":"Kanal","duration":10,"thumbnail":"https://t/x.jpg",
            "upload_date":"20260101","webpage_url":"https://www.youtube.com/watch?v=abc",
            "formats":[
              {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","tbr":128,"filesize":160000,"language":"en","language_preference":10},
              {"format_id":"140-1","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","tbr":128,"filesize":160000,"language":"tr","language_preference":-1},
              {"format_id":"298","ext":"mp4","width":1280,"height":720,"vcodec":"avc1","acodec":"none","tbr":2000,"filesize":2500000},
              {"format_id":"401","ext":"mp4","width":3840,"height":2160,"vcodec":"av01.0.12M.08","acodec":"none","tbr":9000,"filesize":9000000},
              {"format_id":"sb0","ext":"mhtml","vcodec":"none","acodec":"none"}
            ],
            "subtitles":{"tr":[{"ext":"vtt","url":"https://x"}]}}"""
        val info = buildPost("u", Platform.YOUTUBE, parseYtDlp(json, Platform.YOUTUBE), null).info
        assertEquals("Başlık" to "Kanal", info.title to info.channel)
        assertEquals("https://www.youtube.com/watch?v=abc", info.url)
        assertEquals(listOf(2160, 720), info.compatible.map { it.tier })
        assertEquals(listOf(VideoCodec.AV1, VideoCodec.H264), info.compatible.map { it.codec })
        assertEquals(2_660_000L, info.compatible[1].size)
        assertEquals(listOf("tr"), info.subtitles)
        assertEquals(listOf("en", "tr"), info.audioLanguages)
        assertEquals("en", info.soundLanguage(turkish = false))
        assertEquals("tr", info.soundLanguage(turkish = true))
        assertEquals("en", info.copy(audioLanguages = listOf("en", "de")).soundLanguage(turkish = true))
        assertEquals(null, info.copy(audioLanguages = emptyList()).soundLanguage(turkish = true))
        assertTrue(info.items.isEmpty() && info.hasAudio)
    }

    @Test
    fun nothingFoundAndLive() {
        val nothing = parseYtDlp("null", Platform.X)
        assertTrue(nothing.entries.isEmpty())
        assertEquals(ErrorCode.NO_MEDIA, codeOf { buildPost("u", Platform.X, nothing, null) })
        assertEquals(ErrorCode.LIVE, codeOf { parseYtDlp("""{"id":"a","title":"t","is_live":true,"formats":[]}""", Platform.YOUTUBE) })
    }

    @Test
    fun translatedSubtitlesAreLeftOut() {
        val json = """{"id":"a","title":"t","formats":[{"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a","width":640,"height":360}],
            "subtitles":{"en":[{"ext":"vtt","url":"https://x/en"}],"live_chat":[{"ext":"json"}]},
            "automatic_captions":{"en-orig":[{"ext":"vtt","url":"https://x/a"}],"tr":[{"ext":"vtt","url":"https://x/a&tlang=tr"}]}}"""
        assertEquals(Subtitles(listOf("en"), listOf("en-orig")), parseEntry(JSONObject(json), Platform.YOUTUBE).subtitles)
    }

    @Test
    fun subtitleChoice() {
        val subtitles = Subtitles(listOf("en", "de"), listOf("en-orig", "en", "tr"))
        fun choose(choice: SubtitleChoice, from: Subtitles = subtitles) = from.choose(choice)?.let { it.key to it.auto }
        assertEquals("tr" to true, choose(SubtitleChoice.TR))
        assertEquals("en" to false, choose(SubtitleChoice.EN))
        assertEquals("tr" to true, choose(SubtitleChoice.TR_ELSE_EN))
        assertEquals("en-US" to false, choose(SubtitleChoice.TR_ELSE_EN, Subtitles(listOf("en-US"))))
        assertNull(choose(SubtitleChoice.OFF))
        assertNull(choose(SubtitleChoice.TR, Subtitles()))
    }

    @Test
    fun tiktokLeavesOutSongWatermarkAndH265() {
        val json = """{"id":"7","title":"t","duration":76,"formats":[
            {"format_id":"audio","ext":"mp3","vcodec":"none","acodec":"mp3"},
            {"format_id":"download","ext":"mp4","vcodec":"h264","acodec":"aac","format_note":"watermarked"},
            {"format_id":"bytevc1_1080p","ext":"mp4","vcodec":"h265","acodec":"aac","width":1080,"height":1920,"tbr":851},
            {"format_id":"h264_720p","ext":"mp4","vcodec":"h264","acodec":"aac","width":720,"height":1280,"tbr":902}]}"""
        val entry = parseEntry(JSONObject(json), Platform.TIKTOK)
        assertEquals(2, entry.formats.size)
        assertEquals("h264_720p", planVideo(entry.formats, 1080, platform = Platform.TIKTOK).selector)
        assertEquals(listOf(720), tiersOf(entry.formats, Platform.TIKTOK))
        assertEquals("h264_720p", planAudio(entry.formats).part.id)
        assertEquals("audio", planAudio(entry.formats, music = entry.music).part.id)
    }

    /** Facebook often gives one file and nothing about what is in it. */
    @Test
    fun aVideoOfUnknownQualityIsStillAVideo() {
        fun info(format: String) =
            buildPost("u", Platform.FACEBOOK, parseYtDlp("""{"id":"a","title":"t","formats":[$format]}""", Platform.FACEBOOK), null).info
        assertTrue(info("""{"format_id":"hd","ext":"mp4","url":"https://f/a.mp4"}""").hasVideo)
        assertFalse(info("""{"format_id":"a","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","url":"https://f/a.m4a"}""").hasVideo)
    }

    @Test
    fun xGifIsRecognised() {
        val json = """{"id":"1","title":"t","formats":[{"format_id":"http","ext":"mp4","protocol":"https","url":"https://video.twimg.com/tweet_video/GY.mp4"}]}"""
        assertTrue(buildPost("u", Platform.X, parseYtDlp(json, Platform.X), null).info.isGif)
    }

    private fun item(pos: Int, num: Int, kind: GalleryKind) = GalleryItem(pos, num, kind, "https://cdn/$num.jpg")

    @Test
    fun instagramPostWithPhotosAndVideos() {
        // yt-dlp leaves null for a photo, gallery-dl lists every item.
        fun video(id: String) = """{"id":"$id","title":"v","duration":5,"thumbnail":"https://t/$id.jpg",
            "formats":[{"format_id":"1","ext":"mp4","vcodec":"avc1","acodec":"mp4a","width":1080,"height":1920,"tbr":3000}]}"""
        val yt = parseYtDlp("""{"_type":"playlist","title":"Post","uploader":"insta","entries":[${video("a")},null,${video("b")}]}""", Platform.INSTAGRAM)
        val gallery = GalleryPost(
            listOf(item(1, 1, GalleryKind.VIDEO), item(2, 2, GalleryKind.PHOTO), item(3, 3, GalleryKind.VIDEO)), "Açıklama", "kullanici",
        )
        val post = buildPost("u", Platform.INSTAGRAM, yt, gallery)
        assertEquals(listOf(true, false, true), post.info.items.map { it.isVideo })
        assertEquals("Açıklama" to "kullanici", post.info.title to post.info.channel)
        assertEquals(listOf(1080), post.info.compatible.map { it.tier })
        assertEquals("b", (post.entries[2].source as Source.YtDlp).entry.raw.getString("id"))
        assertEquals(Source.Gallery(2, 2), post.entries[1].source)
        assertEquals("https://t/a.jpg", post.info.items[0].thumbnail)
    }

    @Test
    fun tiktokSlideshowIsPhotosAndASound() {
        val json = """[[2,{"desc":"Titan","author":{"uniqueId":"nasa"},"date":"2026-12-17 20:35:20"}],
            [3,"https://p16/a.jpeg",{"num":1,"extension":"jpeg","type":"image"}],
            [3,"https://p16/b.jpeg",{"num":2,"extension":"jpeg","type":"image"}],
            [3,"https://music/x.mp3",{"num":0,"extension":"mp3","type":"audio"}]]"""
        val gallery = parseGallery(json)!!
        assertEquals(Triple("Titan", "nasa", "20261217"), Triple(gallery.title, gallery.channel, gallery.date))
        val post = buildPost("u", Platform.TIKTOK, null, gallery)
        assertEquals(2, post.info.items.size)
        assertEquals(Source.Gallery(3, 0), post.audio)
        assertTrue(post.info.postAudio && post.info.hasAudio && post.info.compatible.isEmpty())
    }

    @Test
    fun xGifAndPhotoFromGalleryDl() {
        val json = """[[2,{"content":"Kirby","author":{"name":"GrimboGrim"}}],
            [3,"https://video.twimg.com/tweet_video/GYWCeZAaMAQ32uh.mp4",{"num":1,"extension":"mp4","type":"animated_gif"}],
            [3,"https://pbs.twimg.com/media/G9iy8?format=jpg&name=orig",{"num":2,"extension":"jpg","type":"photo"}]]"""
        val (gif, photo) = parseGallery(json)!!.items
        assertTrue(gif.isGif && gif.kind == GalleryKind.VIDEO)
        assertEquals("https://pbs.twimg.com/tweet_video_thumb/GYWCeZAaMAQ32uh.jpg", gif.thumbnail)
        assertEquals("https://pbs.twimg.com/media/G9iy8?format=jpg&name=small", photo.thumbnail)
    }

    @Test
    fun galleryDlErrors() {
        val json = """[[-1,{"error":"AuthRequired","message":"login required"}]]"""
        assertNull(parseGallery(json))
        assertNull(parseGallery("not json"))
        assertEquals("ERROR: [instagram][error] boom\nERROR: AuthRequired: login required", galleryErrors(json, "[instagram][error] boom\n[info] x"))
    }

    @Test
    fun singlePhotoAndSingleVideo() {
        val photo = buildPost("u", Platform.X, null, GalleryPost(listOf(item(1, 1, GalleryKind.PHOTO)))).info
        assertEquals(1, photo.items.size)
        assertEquals(false, photo.hasAudio)
        val yt = parseYtDlp("""{"id":"v","title":"Video","formats":[{"format_id":"1","ext":"mp4","vcodec":"avc1","acodec":"mp4a","width":720,"height":1280}]}""", Platform.TIKTOK)
        val video = buildPost("u", Platform.TIKTOK, yt, GalleryPost(listOf(item(1, 0, GalleryKind.VIDEO)), "desc")).info
        assertTrue(video.items.isEmpty())
        assertEquals("Video", video.title)
    }

    @Test
    fun aDamagedAnswerIsNotRepeatedInTheError() {
        val error = runCatching { parseYtDlp("""{"formats":[{"url":"https://signed.example/SECRET","cookies":"SECRET" """, Platform.INSTAGRAM) }.exceptionOrNull()
        assertEquals(ErrorCode.INTERNAL, (error as EngineError).code)
        assertEquals(false, "SECRET" in error.stackTraceToString())
    }
}
