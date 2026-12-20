package com.burock.doco.engine

import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.util.Base64

/* ffmpeg's part of a download: the desktop's convert.rs with its default settings. */

data class Probe(
    val videoCodec: String? = null, val pixelFormat: String? = null, val width: Int? = null, val height: Int? = null,
    val audioCodec: String? = null, val audioChannels: Int = 0, val duration: Double? = null,
) {
    val shortSide = if (width != null && height != null) minOf(width, height) else null
    val tooLarge = (shortSide ?: 0) > COMPATIBLE_MAX
    val videoFits = videoCodec == "h264" && pixelFormat in setOf("yuv420p", "yuvj420p") && !tooLarge
    val audioFits = audioCodec == null || audioCodec == "aac"

    /** "Compatible" has to re-encode something. */
    val needsTranscode = !videoFits || !audioFits
}

val PROBE_ARGS = listOf(
    "-v", "error", "-show_entries",
    "stream=codec_type,codec_name,pix_fmt,width,height,channels:stream_disposition=attached_pic:format=duration", "-of", "json",
)

fun parseProbe(output: String): Probe {
    val json = JSONObject(output)
    val streams = json.list("streams").filterIsInstance<JSONObject>()
    // A cover picture is not the video.
    val video = streams.find {
        it.text("codec_type") == "video" && it.child("disposition")?.optInt("attached_pic") != 1 && it.text("codec_name") !in setOf("mjpeg", "png")
    }
    val audio = streams.find { it.text("codec_type") == "audio" }
    return Probe(
        video?.text("codec_name"), video?.text("pix_fmt"), video?.number("width")?.toInt(), video?.number("height")?.toInt(),
        audio?.text("codec_name"), audio?.number("channels")?.toInt() ?: 0, json.child("format")?.text("duration")?.toDoubleOrNull(),
    )
}

/** Title, channel and cover written into the file. */
data class Tags(val title: String, val artist: String?, val cover: File? = null)

/** A subtitle track that can be turned on and off. [language] as ISO 639-2 ("tur"). */
data class SubtitleTrack(val file: File, val language: String, val title: String)

internal val HEAD = listOf("-hide_banner", "-nostdin", "-y", "-v", "error", "-progress", "pipe:1", "-nostats")

internal val X264 = listOf("-c:v:0", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt:v:0", "yuv420p", "-profile:v:0", "high")

/** Keeps the aspect ratio: short side 1080, even dimensions. */
internal const val SCALE_1080 = "scale='if(gt(iw,ih),-2,1080)':'if(gt(iw,ih),1080,-2)'"

/** "tr" → "tur" (MP4 only takes three-letter codes). */
fun iso639(language: String): String? = mapOf(
    "tr" to "tur", "en" to "eng", "de" to "deu", "fr" to "fra", "es" to "spa", "it" to "ita", "pt" to "por", "ru" to "rus",
    "ar" to "ara", "ja" to "jpn", "ko" to "kor", "zh" to "zho", "hi" to "hin", "nl" to "nld", "pl" to "pol", "id" to "ind",
)[languageBase(language)]

private fun tagArgs(tags: Tags) = buildList {
    addAll(listOf("-map_metadata", "-1", "-map_chapters", "-1", "-metadata", "title=${tags.title}"))
    tags.artist?.let { addAll(listOf("-metadata", "artist=$it")) }
}

/** The final video file: streams copied, or made H.264 (at most 1080p) + AAC for [compatible]. */
fun videoArgs(
    input: File, output: File, probe: Probe, compatible: Boolean, container: Container, removeAudio: Boolean,
    audioLanguage: String?, subtitle: SubtitleTrack?, tags: Tags,
): List<String> = buildList {
    addAll(HEAD)
    addAll(listOf("-i", input.path))
    subtitle?.let { addAll(listOf("-i", it.file.path)) }
    // MP4 carries the cover as an attached picture, WebM not at all.
    val cover = tags.cover?.takeIf { container == Container.MP4 }
    cover?.let { addAll(listOf("-i", it.path)) }

    val keepAudio = !removeAudio && probe.audioCodec != null
    addAll(listOf("-map", "0:v:0"))
    if (keepAudio) addAll(listOf("-map", "0:a:0"))
    if (subtitle != null) addAll(listOf("-map", "1:s:0"))
    if (cover != null) addAll(listOf("-map", "${if (subtitle != null) 2 else 1}:v:0"))
    add("-dn")

    if (compatible && !probe.videoFits) {
        addAll(X264)
        if (probe.tooLarge) addAll(listOf("-filter:v:0", SCALE_1080))
    } else {
        addAll(listOf("-c:v:0", "copy"))
        if (container == Container.MP4 && probe.videoCodec == "hevc") addAll(listOf("-tag:v:0", "hvc1"))
    }
    if (cover != null) addAll(listOf("-c:v:1", "copy", "-disposition:v:1", "attached_pic"))

    if (keepAudio) {
        val copy = if (compatible) probe.audioFits else container.holds(AudioCodec.of(probe.audioCodec))
        addAll(
            when {
                copy -> listOf("-c:a:0", "copy")
                container == Container.WEBM -> listOf("-c:a:0", "libopus", "-b:a:0", "160k")
                else -> listOf("-c:a:0", "aac", "-b:a:0", "192k", "-ac:a:0", "2")
            },
        )
        audioLanguage?.let { addAll(listOf("-metadata:s:a:0", "language=$it")) }
    }
    if (subtitle != null) {
        val codec = if (container == Container.MP4) "mov_text" else "webvtt"
        addAll(listOf("-c:s:0", codec, "-disposition:s:0", "default"))
        addAll(listOf("-metadata:s:s:0", "language=${subtitle.language}", "-metadata:s:s:0", "title=${subtitle.title}"))
    }
    addAll(tagArgs(tags))
    // Galleries sort by this date: new downloads belong on top, whatever the age of the post.
    addAll(listOf("-metadata", "creation_time=${Instant.now()}"))
    if (container == Container.MP4) addAll(listOf("-movflags", "+faststart", "-f", "mp4")) else addAll(listOf("-f", "webm"))
    add(output.path)
}

/** An X GIF, which is a video, as a real GIF with colors picked from the clip. */
fun gifArgs(input: File, output: File): List<String> = HEAD + listOf(
    "-i", input.path, "-filter_complex",
    "[0:v]split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle",
    "-an", "-loop", "0", "-f", "gif", output.path,
)

enum class CoverStyle {
    PICTURE,

    /** A METADATA_BLOCK_PICTURE comment, see [oggCover]. */
    OGG_COMMENT,
    NONE,
}

fun coverStyle(extension: String) = when (extension) {
    "mp3", "m4a", "flac" -> CoverStyle.PICTURE
    "opus", "ogg" -> CoverStyle.OGG_COMMENT
    else -> CoverStyle.NONE
}

/** The final audio file. [oggCover] is the file written from the function of that name. */
fun audioArgs(
    input: File, output: File, format: AudioFormat, extension: String, kbps: Int, channels: Int, tags: Tags, oggCover: File?,
): List<String> = buildList {
    val picture = tags.cover?.takeIf { coverStyle(extension) == CoverStyle.PICTURE }
    addAll(HEAD)
    addAll(listOf("-i", input.path))
    picture?.let { addAll(listOf("-i", it.path)) }
    oggCover?.let { addAll(listOf("-f", "ffmetadata", "-i", it.path)) }
    addAll(listOf("-map", "0:a:0", "-sn", "-dn"))
    if (picture != null) addAll(listOf("-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
    fun encode(codec: String) = listOf("-c:a", codec, "-b:a", "${kbps}k")
    addAll(
        when (format) {
            AudioFormat.MP3 -> encode("libmp3lame") + if (channels > 2) listOf("-ac", "2") else emptyList()
            AudioFormat.M4A -> encode("aac")
            AudioFormat.OPUS -> encode("libopus")
            AudioFormat.OGG -> encode("libvorbis")
            AudioFormat.WAV -> listOf("-c:a", "pcm_s16le")
            AudioFormat.ORIGINAL -> listOf("-c:a", "copy")
        },
    )
    addAll(tagArgs(tags))
    // After "-map_metadata -1": the cover comment.
    if (oggCover != null) addAll(listOf("-map_metadata", "1"))
    if (picture != null && extension == "mp3") addAll(listOf("-id3v2_version", "3"))
    if (extension == "m4a") addAll(listOf("-movflags", "+faststart"))
    val muxer = when (extension) {
        "m4a" -> "ipod"
        "mka" -> "matroska"
        else -> extension
    }
    addAll(listOf("-f", muxer, output.path))
}

/** FFMETADATA text with the cover as a FLAC picture block, the way Opus and OGG files carry it. */
fun oggCover(jpeg: ByteArray): String {
    val mime = "image/jpeg".toByteArray()
    val (width, height) = jpegSize(jpeg) ?: (0 to 0)
    val block = ByteBuffer.allocate(32 + mime.size + jpeg.size)
        .putInt(3).putInt(mime.size).put(mime).putInt(0) // front cover, type, no description
        .putInt(width).putInt(height).putInt(24).putInt(0).putInt(jpeg.size).put(jpeg).array()
    return ";FFMETADATA1\nMETADATA_BLOCK_PICTURE=${Base64.getEncoder().encodeToString(block).replace("=", "\\=")}\n"
}

/** Width and height from the JPEG's frame header. */
fun jpegSize(data: ByteArray): Pair<Int, Int>? {
    fun byte(i: Int) = data[i].toInt() and 0xFF
    fun short(i: Int) = byte(i) shl 8 or byte(i + 1)
    var i = 2
    while (i + 9 < data.size) {
        if (byte(i) != 0xFF) {
            i++
            continue
        }
        if (byte(i + 1) in 0xC0..0xCF && byte(i + 1) !in setOf(0xC4, 0xC8, 0xCC)) return short(i + 7) to short(i + 5)
        i += 2 + short(i + 2)
    }
    return null
}
