package com.burock.doco.engine

import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/* "Repair files": what is in a file and what ffmpeg has to do with it. The rules of the desktop's repair.rs. */

enum class RepairResult {
    REPAIRED,

    /** It was fine for WhatsApp already and was only repaired. */
    ALREADY_FINE,
    CONVERTED,
}

/** A step between two frames longer than this is a broken clock when the tracks also disagree about the length. */
private const val MAX_STEP_SECONDS = 5

internal data class Track(
    val index: Int, val codec: String, val duration: Double?,
    /** Usual length of one frame or sound packet, as numerator and denominator in seconds. */
    val step: Pair<Long, Long>?,
    val sampleRate: Int = 0,
)

internal data class RepairSource(
    val probe: Probe, val video: Track?, val audio: List<Track>,
    /** Pictures of sound files. */
    val covers: List<Int> = emptyList(),
    /** Text subtitles, which MP4 can hold. */
    val subtitles: List<Int> = emptyList(),
    val transfer: String = "",
) {
    /** PQ (HDR10) or HLG, which phones record. */
    val isHdr get() = transfer == PQ || transfer == HLG

    /** The length in a file with a broken clock is wrong too; the shorter track tells the real one. */
    val duration get() = if (clockFix(this) != null) minOf(video!!.duration!!, audio[0].duration!!) else probe.duration
}

private const val PQ = "smpte2084"
private const val HLG = "arib-std-b67"
private val TEXT_SUBTITLES = setOf("mov_text", "subrip", "ass", "ssa", "webvtt", "text")

internal val REPAIR_PROBE_ARGS = listOf(
    "-v", "error", "-show_entries",
    "stream=index,codec_type,codec_name,pix_fmt,width,height,channels,sample_rate,duration,r_frame_rate,color_transfer" +
        ":stream_disposition=attached_pic:format=duration,format_name",
    "-of", "json",
)

internal fun parseRepairSource(output: String): RepairSource {
    val json = JSONObject(output)
    val format = json.child("format")?.text("format_name").orEmpty()
    // A picture is "video" for ffprobe too. Tracks without a codec name are ones ffmpeg does not know.
    val streams = if (format.endsWith("_pipe") || format == "image2") emptyList() else json.list("streams").filterIsInstance<JSONObject>()
        .filter { it.has("index") && it.text("codec_name") !in setOf(null, "none", "unknown") }
    fun JSONObject.isCover() = child("disposition")?.optInt("attached_pic") == 1
    fun of(type: String) = streams.filter { it.text("codec_type") == type }
    val video = of("video").find { !it.isCover() }
    val audio = of("audio")
    if (video == null && audio.isEmpty()) throw EngineError(ErrorCode.NOT_MEDIA)
    return RepairSource(
        Probe(
            video?.text("codec_name"), video?.text("pix_fmt"), video?.number("width")?.toInt(), video?.number("height")?.toInt(),
            audio.firstOrNull()?.text("codec_name"), audio.firstOrNull()?.number("channels")?.toInt() ?: 0,
            json.child("format")?.seconds(),
        ),
        video?.let {
            // "30000/1001" frames per second → 1001/30000 s per frame
            val rate = it.text("r_frame_rate").orEmpty().split('/').mapNotNull(String::toLongOrNull).takeIf { r -> r.size == 2 && r.all { n -> n > 0 } }
            Track(it.getInt("index"), it.getString("codec_name"), it.seconds(), rate?.let { (n, d) -> d to n })
        },
        audio.map {
            val rate = it.text("sample_rate")?.toIntOrNull() ?: 0
            val codec = it.getString("codec_name")
            val samples = mapOf("aac" to 1024L, "mp3" to 1152L)[codec].takeIf { rate > 0 }
            Track(it.getInt("index"), codec, it.seconds(), samples?.let { n -> n to rate.toLong() }, rate)
        },
        of("video").filter { it.isCover() && it.text("codec_name") in setOf("mjpeg", "png") }.map { it.getInt("index") },
        of("subtitle").filter { it.text("codec_name") in TEXT_SUBTITLES }.map { it.getInt("index") },
        video?.text("color_transfer").orEmpty(),
    )
}

private fun JSONObject.seconds() = text("duration")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

internal data class RepairPlan(
    val encodeVideo: Boolean, val encodeAudio: Boolean, val extension: String, val muxer: String, val kind: MediaKind, val result: RepairResult,
)

internal fun planRepair(s: RepairSource, mode: RepairMode): RepairPlan {
    val whatsapp = mode == RepairMode.WHATSAPP
    fun result(encodes: Boolean) = if (encodes) RepairResult.CONVERTED else if (whatsapp) RepairResult.ALREADY_FINE else RepairResult.REPAIRED
    if (s.video != null) {
        val video = whatsapp && (!s.probe.videoFits || s.isHdr)
        val audio = whatsapp && !s.probe.audioFits
        return RepairPlan(video, audio, "mp4", "mp4", MediaKind.VIDEO, result(video || audio))
    }
    val codec = s.audio[0].codec
    val encode = whatsapp && codec != "aac" && codec != "mp3"
    val (extension, muxer) = when {
        codec == "mp3" -> "mp3" to "mp3"
        codec == "aac" || codec == "alac" || encode -> "m4a" to "ipod"
        // Opus, FLAC, PCM … copied into an M4A: only the MP4 muxer takes them.
        else -> "m4a" to "mp4"
    }
    return RepairPlan(false, encode, extension, muxer, MediaKind.AUDIO, result(encode))
}

/**
 * Copied streams carry their clock along, and a jump of an hour in one of them makes players and WhatsApp see an
 * hour-long video. Gives the stream to fix and a filter that replaces the jumps by one usual step. Tracks of about
 * equal length are left alone: a long still picture is no fault.
 */
internal fun clockFix(s: RepairSource): Pair<Int, String>? {
    val video = s.video ?: return null
    val audio = s.audio.firstOrNull() ?: return null
    val v = video.duration ?: return null
    val a = audio.duration ?: return null
    if (abs(v - a) <= maxOf(10.0, minOf(v, a) * 0.1)) return null
    val bad = if (v > a) video else audio
    val (n, d) = bad.step ?: return null
    val step = "($n/$d)/TB"
    val dts = "if(eq(N\\,0)\\,DTS\\,PREV_OUTDTS+if(gt(DTS-PREV_INDTS\\,$MAX_STEP_SECONDS/TB)+lt(DTS\\,PREV_INDTS)\\,$step\\,DTS-PREV_INDTS))"
    return bad.index to "setts=dts=$dts:pts=PTS-DTS+$dts:duration=if(gt(DURATION\\,$MAX_STEP_SECONDS/TB)\\,$step\\,DURATION)"
}

/** Scaling (short side at most 1080, even sizes) and, with [cube], HDR to normal colors. */
private fun videoFilter(s: RepairSource, cube: File?): String {
    // 4:2:0 needs even sizes; screen recordings often have odd ones.
    val scale = if (s.probe.tooLarge) SCALE_1080 else "scale=trunc(iw/2)*2:trunc(ih/2)*2"
    return if (cube == null) scale
    else "$scale,scale=in_color_matrix=bt2020:in_range=tv:out_range=pc,format=gbrp16le,lut3d=file=${cube.path}:interp=tetrahedral," +
        "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p," +
        "setparams=color_primaries=bt709:color_trc=bt709:colorspace=bt709:range=tv,sidedata=mode=delete"
}

/** [cube] is the file written from [hdrCube], for HDR videos that are converted. */
internal fun repairArgs(s: RepairSource, p: RepairPlan, mode: RepairMode, input: File, output: File, cube: File?): List<String> = buildList {
    fun add(vararg args: String) = addAll(args)
    addAll(HEAD)
    add("-fflags", "+genpts")
    clockFix(s)?.let { (index, filter) -> add("-bsf:$index", filter) }
    add("-i", input.path)
    s.video?.let {
        add("-map", "0:${it.index}")
        if (p.encodeVideo) {
            addAll(X264)
            add("-filter:v:0", videoFilter(s, cube))
        } else {
            add("-c:v:0", "copy")
            // Plays on Apple devices and in more players.
            if (it.codec == "hevc") add("-tag:v:0", "hvc1")
        }
    }
    // WhatsApp plays one sound track; a plain repair keeps them all.
    val tracks = if (mode == RepairMode.WHATSAPP || s.video == null) s.audio.take(1) else s.audio
    tracks.forEach { add("-map", "0:${it.index}") }
    if (p.encodeAudio) {
        add("-c:a", "aac", "-b:a", "192k")
        if (s.probe.audioChannels > 2) add("-ac", "2")
        if (tracks.any { it.sampleRate > 48_000 }) add("-ar", "48000")
    } else add("-c:a", "copy")
    if (s.video == null) {
        s.covers.firstOrNull()?.let { add("-map", "0:$it", "-c:v", "copy", "-disposition:v:0", "attached_pic") }
    } else if (mode == RepairMode.REMUX) {
        s.subtitles.forEach { add("-map", "0:$it") }
        add("-c:s", "mov_text")
    }
    add("-dn")
    if (p.muxer == "mp3") add("-id3v2_version", "3") else add("-movflags", "+faststart")
    add("-f", p.muxer, output.path)
}

// ------------------------------------------------------------------ HDR to normal colors

/**
 * A color table (".cube") from HDR to BT.709. The desktop computes the same with ffmpeg's zscale and tonemap filters,
 * but the ffmpeg for Android is built without zscale. "mobius" keeps faces and skies as bright and colorful as in a
 * normal recording and only compresses the highlights.
 */
internal fun hdrCube(transfer: String, size: Int = 33): String = buildString {
    append("LUT_3D_SIZE $size\n")
    val linear = DoubleArray(size) { if (transfer == PQ) pqToLinear(it / (size - 1.0)) else hlgToLinear(it / (size - 1.0)) }
    for (b in linear) for (g in linear) for (r in linear) {
        // BT.2020 to BT.709 primaries, in linear light.
        val red = 1.660491 * r - 0.587641 * g - 0.072850 * b
        val green = -0.124550 * r + 1.132900 * g - 0.008349 * b
        val blue = -0.018151 * r - 0.100579 * g + 1.118730 * b
        val peak = maxOf(red, green, blue, 1e-6)
        val scale = mobius(peak) / peak
        listOf(red, green, blue).joinTo(this, " ", postfix = "\n") {
            "%.5f".format(Locale.ROOT, (it * scale).coerceIn(0.0, 1.0).pow(1 / 2.4))
        }
    }
}

/** 1.0 is the white of normal video, 100 cd/m². */
private fun pqToLinear(x: Double): Double {
    val p = x.pow(1 / 78.84375)
    return (maxOf(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p)).pow(1 / 0.1593017578125) * 100
}

private fun hlgToLinear(x: Double): Double {
    val scene = if (x <= 0.5) x * x / 3 else (exp((x - 0.55991073) / 0.17883277) + 0.28466892) / 12
    return scene.pow(1.2) * 10
}

/** Values up to 0.3 stay as they are; those up to ten times white are squeezed in above. */
private fun mobius(x: Double): Double {
    val j = 0.3
    val peak = 10.0
    if (x <= j) return x
    val a = -j * j * (peak - 1) / (j * j - 2 * j + peak)
    val b = (j * j - 2 * j * peak + peak) / (peak - 1)
    return (b * b + 2 * b * j + j * j) / (b - a) * (x + a) / (x + b)
}
