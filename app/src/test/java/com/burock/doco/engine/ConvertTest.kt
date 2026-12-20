package com.burock.doco.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConvertTest {
    private fun List<String>.has(a: String, b: String) = zipWithNext().any { it == a to b }

    private fun probe(video: String, width: Int, height: Int, audio: String) = parseProbe(
        """{"streams":[{"codec_type":"video","codec_name":"$video","pix_fmt":"yuv420p","width":$width,"height":$height},
            {"codec_type":"audio","codec_name":"$audio","channels":2}],"format":{"duration":"11.0"}}""",
    )

    private val good = probe("h264", 1920, 1080, "aac")
    private val large = probe("vp9", 3840, 2160, "opus")
    private val tags = Tags("Başlık", "Kanal", File("c.jpg"))

    private fun video(
        probe: Probe, compatible: Boolean = false, container: Container = Container.MP4, removeAudio: Boolean = false,
        subtitle: SubtitleTrack? = null,
    ) = videoArgs(File("in.mkv"), File("out"), probe, compatible, container, removeAudio, "tur", subtitle, tags)

    private fun audio(format: AudioFormat, extension: String, channels: Int = 2, oggCover: File? = null) =
        audioArgs(File("in.webm"), File("o"), format, extension, 64, channels, tags, oggCover)

    @Test
    fun whatNeedsReencoding() {
        assertFalse(good.needsTranscode)
        assertEquals(11.0, good.duration!!, 0.0)
        assertTrue(probe("vp9", 1920, 1080, "aac").needsTranscode)
        assertTrue(probe("h264", 2560, 1440, "aac").needsTranscode)
        assertTrue(probe("h264", 1920, 1080, "opus").needsTranscode)
        val song = parseProbe("""{"streams":[{"codec_type":"audio","codec_name":"mp3"},{"codec_type":"video","codec_name":"png","disposition":{"attached_pic":1}}]}""")
        assertNull("a cover is not the video", song.videoCodec)
    }

    @Test
    fun compatibleCopiesOrEncodes() {
        val copy = video(good, compatible = true)
        assertTrue(copy.has("-c:v:0", "copy") && copy.has("-c:a:0", "copy") && copy.has("-movflags", "+faststart") && copy.has("-map_metadata", "-1"))
        assertTrue(copy.any { it.startsWith("creation_time=") })
        val encode = video(large, compatible = true)
        assertTrue(encode.has("-c:v:0", "libx264") && encode.has("-c:a:0", "aac") && "-filter:v:0" in encode)
    }

    @Test
    fun containersSubtitlesAndTags() {
        val subtitle = SubtitleTrack(File("s.srt"), "tur", "Türkçe (otomatik)")
        val webm = video(large, container = Container.WEBM, subtitle = subtitle)
        assertTrue(webm.has("-c:a:0", "copy") && webm.has("-c:s:0", "webvtt") && webm.has("-f", "webm") && webm.has("-metadata", "title=Başlık"))
        assertFalse("WebM has no cover", "c.jpg" in webm)
        val mp4 = video(large, subtitle = subtitle)
        assertTrue(mp4.has("-c:s:0", "mov_text") && mp4.has("-disposition:v:1", "attached_pic") && mp4.has("-map", "2:v:0"))
        assertTrue(mp4.has("-metadata:s:a:0", "language=tur"))
        assertFalse(video(large, removeAudio = true).has("-map", "0:a:0"))
    }

    @Test
    fun audioFormats() {
        val mp3 = audio(AudioFormat.MP3, "mp3", channels = 6)
        assertTrue(mp3.has("-c:a", "libmp3lame") && mp3.has("-b:a", "64k") && mp3.has("-f", "mp3") && mp3.has("-ac", "2"))
        assertTrue(audio(AudioFormat.ORIGINAL, "opus").let { it.has("-c:a", "copy") && it.has("-f", "opus") })
        assertTrue(audio(AudioFormat.WAV, "wav").let { it.has("-c:a", "pcm_s16le") && "c.jpg" !in it })
        assertTrue(audio(AudioFormat.M4A, "m4a").let { it.has("-disposition:v:0", "attached_pic") && it.has("-f", "ipod") })
        val ogg = audio(AudioFormat.OGG, "ogg", oggCover = File("m.txt"))
        assertTrue(ogg.has("-c:a", "libvorbis") && ogg.has("-map_metadata", "1") && "c.jpg" !in ogg)
        assertTrue("the cover comes after the old tags are dropped", ogg.lastIndexOf("-1") < ogg.lastIndexOf("1"))
        assertEquals("m4a", AudioCodec.of("mp4a.40.2").originalExtension)
    }

    @Test
    fun oggCoverBlock() {
        assertTrue(oggCover(byteArrayOf(-1, -40, -1)).startsWith(";FFMETADATA1\nMETADATA_BLOCK_PICTURE=AAAAAwAAAAppbWFnZS9qcGVn"))
        val jpeg = intArrayOf(0xFF, 0xD8, 0xFF, 0xE0, 0, 4, 0, 0, 0xFF, 0xC0, 0, 0x11, 8, 1, 0x68, 2, 0x80, 3, 0, 0, 0, 0)
        assertEquals(640 to 360, jpegSize(ByteArray(jpeg.size) { jpeg[it].toByte() }))
    }

    @Test
    fun ffmpegTime() {
        assertEquals(2.5, parseFfmpegTime("out_time_us=2500000")!!, 0.0)
        assertNull(parseFfmpegTime("frame=10"))
        assertNull(parseFfmpegTime("out_time_us=N/A"))
    }
}
