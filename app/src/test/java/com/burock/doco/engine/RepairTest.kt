package com.burock.doco.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The same cases as the desktop's repair.rs. */
class RepairTest {
    private fun source(vararg streams: String, format: String = "mov,mp4,m4a,3gp,3g2,mj2", duration: String = "20.0") = parseRepairSource(
        """{"streams":[${streams.withIndex().joinToString { (i, s) -> """{"index":$i,$s}""" }}],"format":{"format_name":"$format","duration":"$duration"}}""",
    )

    private val h264 = """"codec_type":"video","codec_name":"h264","pix_fmt":"yuv420p","width":1920,"height":1080,"duration":"20.0","r_frame_rate":"30000/1001""""
    private val aac = """"codec_type":"audio","codec_name":"aac","channels":2,"sample_rate":"48000","duration":"20.0""""
    private val vp9 = h264.replace("h264", "vp9").replace("1920", "3840").replace("1080", "2160")
    private val opus = aac.replace("aac", "opus").replace(":2,", ":6,")
    private val cover = """"codec_type":"video","codec_name":"mjpeg","disposition":{"attached_pic":1}"""

    private fun args(s: RepairSource, mode: RepairMode, cube: File? = null) =
        repairArgs(s, planRepair(s, mode), mode, File("in"), File("out"), cube).joinToString(" ")

    @Test
    fun aFittingVideoIsOnlyRepaired() {
        val s = source(h264, aac)
        assertEquals(RepairPlan(false, false, "mp4", "mp4", MediaKind.VIDEO, RepairResult.ALREADY_FINE), planRepair(s, RepairMode.WHATSAPP))
        assertEquals(RepairResult.REPAIRED, planRepair(s, RepairMode.REMUX).result)
        assertTrue("-map 0:0 -c:v:0 copy -map 0:1 -c:a copy -dn -movflags +faststart -f mp4" in args(s, RepairMode.WHATSAPP))
    }

    @Test
    fun othersAreConverted() {
        val s = source(vp9, opus)
        assertEquals(RepairResult.CONVERTED, planRepair(s, RepairMode.WHATSAPP).result)
        val a = args(s, RepairMode.WHATSAPP)
        listOf("libx264", SCALE_1080, "-c:a aac -b:a 192k -ac 2").forEach { assertTrue(it, it in a) }
        assertFalse("-ar" in a)
        // Screen recordings with odd sizes.
        assertTrue("trunc(iw/2)*2" in args(source(h264.replace("yuv420p", "yuv444p"), aac), RepairMode.WHATSAPP))
        assertTrue("-c:v:0 copy -tag:v:0 hvc1" in args(source(h264.replace("h264", "hevc"), aac), RepairMode.REMUX))
    }

    @Test
    fun remuxKeepsEverySoundAndTextSubtitles() {
        val s = source(h264, aac, aac, """"codec_type":"subtitle","codec_name":"subrip"""", """"codec_type":"subtitle","codec_name":"dvd_subtitle"""")
        assertTrue("-map 0:1 -map 0:2 -c:a copy -map 0:3 -c:s mov_text -dn" in args(s, RepairMode.REMUX))
        assertFalse("-map 0:2" in args(s, RepairMode.WHATSAPP))
    }

    @Test
    fun soundFiles() {
        fun plan(codec: String, mode: RepairMode) = planRepair(source(aac.replace("aac", codec), cover), mode).let { listOf(it.extension, it.muxer, it.result.name) }
        assertEquals(listOf("mp3", "mp3", "ALREADY_FINE"), plan("mp3", RepairMode.WHATSAPP))
        assertEquals(listOf("m4a", "ipod", "ALREADY_FINE"), plan("aac", RepairMode.WHATSAPP))
        assertEquals(listOf("m4a", "ipod", "CONVERTED"), plan("flac", RepairMode.WHATSAPP))
        assertEquals(listOf("m4a", "mp4", "REPAIRED"), plan("opus", RepairMode.REMUX))
        val a = args(source(aac, cover), RepairMode.WHATSAPP)
        assertTrue("-map 0:1 -c:v copy -disposition:v:0 attached_pic" in a)
        assertTrue("-ar 48000" in args(source(aac.replace("aac", "flac").replace("48000", "96000")), RepairMode.WHATSAPP))
    }

    @Test
    fun otherFilesAreRefused() {
        fun code(read: () -> Unit) = assertThrows(EngineError::class.java) { read() }.code
        assertEquals(ErrorCode.NOT_MEDIA, code { source(h264, format = "png_pipe") })
        assertEquals(ErrorCode.NOT_MEDIA, code { source(cover) })
        assertEquals(ErrorCode.NOT_MEDIA, code { source(""""codec_type":"video"""") })
    }

    @Test
    fun aBrokenClockIsReplacedByUsualSteps() {
        assertNull(clockFix(source(h264, aac)))
        // A still picture that ends a little early is no fault.
        assertNull(clockFix(source(h264, aac.replace("20.0", "28.0"))))
        val s = source(h264.replace("20.0", "3620.0"), aac, duration = "3620.0")
        val (index, filter) = clockFix(s)!!
        assertEquals(0, index)
        assertTrue("(1001/30000)/TB" in filter)
        assertEquals(20.0, s.duration!!, 0.0)
        assertTrue(args(s, RepairMode.REMUX).let { it.indexOf("-bsf:0") in 0 until it.indexOf("-i in") })
        assertEquals(1, clockFix(source(h264, aac.replace("20.0", "3620.0")))!!.first)
    }

    @Test
    fun hdrBecomesNormal() {
        val s = source(h264.replace("yuv420p\"", "yuv420p\",\"color_transfer\":\"arib-std-b67\""), aac)
        assertTrue(planRepair(s, RepairMode.WHATSAPP).encodeVideo)
        assertTrue("lut3d=file=" in args(s, RepairMode.WHATSAPP, File("hdr.cube")))
        for (transfer in listOf("smpte2084", "arib-std-b67")) {
            val lines = hdrCube(transfer, 17).trim().lines()
            assertEquals("LUT_3D_SIZE 17", lines[0])
            assertEquals(17 * 17 * 17 + 1, lines.size)
            assertEquals("0.00000 0.00000 0.00000", lines[1])
            // Grey stays grey, gets brighter all the way and ends close to white.
            val greys = (0 until 17).map { lines[1 + it * (17 * 17 + 17 + 1)].split(' ').map(String::toDouble) }
            greys.forEach { (r, g, b) -> assertTrue("$r $g $b", maxOf(r, g, b) - minOf(r, g, b) < 0.002) }
            assertTrue(greys.zipWithNext().all { (a, b) -> b[1] >= a[1] })
            assertTrue("${greys.last()}", greys.last()[1] > 0.97)
        }
    }

    @Test
    fun whereTheFileLies() {
        val files = "content://com.android.externalstorage.documents/document/"
        assertEquals(Folder("external_primary", "Download/Clips"), originalFolder(files + "primary%3ADownload%2FClips%2Fa%20b.mp4"))
        assertEquals(Folder("1a2b-3c4d", "DCIM"), originalFolder(files + "1A2B-3C4D%3ADCIM%2Fa.mp4"))
        assertNull(originalFolder(files + "primary%3Aa.mp4"))
        val downloads = "content://com.android.providers.downloads.documents/document/"
        assertEquals(Folder("external_primary", "Download"), originalFolder(downloads + "msf%3A42"))
        assertEquals(Folder("external_primary", "Download/x"), originalFolder(downloads + "raw%3A%2Fstorage%2Femulated%2F0%2FDownload%2Fx%2Fa.mp4"))
        assertNull(originalFolder("content://media/external/video/media/7"))
        assertEquals("Movies/Burock DoCo" to false, repairPlace("content://media/external/video/media/7", false))
        assertEquals("Music/Burock DoCo" to false, repairPlace(files + "primary%3AAndroid%2Fmedia%2Fx%2Fa.mp3", true))
        assertEquals("Download" to true, repairPlace(files + "primary%3ADownload%2Fa.mp4", false))
    }
}
