package com.burock.doco.engine

import org.json.JSONObject

/*
 * Which streams a download takes. This is the desktop's analyze.rs with its default settings.
 *
 * Quality tiers use the video's *short* side, so an upright 1080×1920 reel counts as 1080p.
 *
 * "Compatible": 1080p and below always ends up as H.264 + AAC in MP4 (re-encoded if the site has no H.264), so it
 * plays everywhere. Above that most sites have no H.264; those qualities take AV1, else VP9, without re-encoding.
 * "Best": AV1, else VP9, at every quality (the desktop's "video codec: AV1").
 */

val TIERS = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)
val AUDIO_BITRATES = listOf(320, 256, 192, 128, 96, 64)

/** The highest tier that "compatible" always makes H.264 + AAC. */
const val COMPATIBLE_MAX = 1080

fun tierOf(shortSide: Int) = TIERS.find { shortSide <= it * 1.05 }

/** The usual name of a quality, if it has one. */
fun tierBadge(tier: Int) = when (tier) {
    720 -> "HD"
    1080 -> "FHD"
    1440 -> "2K"
    2160 -> "4K"
    4320 -> "8K"
    else -> null
}

/** "1080p", "2K", "4K", "8K". */
fun tierLabel(tier: Int) = tierBadge(tier).takeIf { tier >= 1440 } ?: "${tier}p"

enum class VideoCodec { H264, HEVC, AV1, VP9, OTHER }

enum class AudioCodec(val originalExtension: String) {
    AAC("m4a"), OPUS("opus"), VORBIS("ogg"), MP3("mp3"), FLAC("flac"), OTHER("mka");

    companion object {
        fun of(name: String): AudioCodec {
            val n = name.lowercase()
            return when {
                n.startsWith("mp4a.40.34") || n.startsWith("mp3") -> MP3
                n.startsWith("mp4a") || n.startsWith("aac") -> AAC
                n.startsWith("opus") -> OPUS
                n.startsWith("vorbis") -> VORBIS
                n.startsWith("flac") -> FLAC
                else -> OTHER
            }
        }
    }
}

enum class Container(val extension: String, private val audio: Set<AudioCodec>) {
    MP4("mp4", setOf(AudioCodec.AAC, AudioCodec.OPUS, AudioCodec.MP3, AudioCodec.FLAC)),
    WEBM("webm", setOf(AudioCodec.OPUS, AudioCodec.VORBIS));

    fun holds(codec: AudioCodec) = codec in audio
}

/** "en-US" → "en", "zh-Hans" → "zh". */
fun languageBase(language: String) = language.substringBefore('-').substringBefore('_').lowercase()

/** One entry of `formats` in yt-dlp's JSON, reduced to what is needed. */
data class Format(
    val id: String, val ext: String = "", val width: Double? = null, val height: Double? = null,
    val vcodec: String? = null, val acodec: String? = null, val bitrate: Double = 0.0, val size: Double? = null,
    val protocol: String? = null, val url: String? = null, val language: String? = null,
    val languagePreference: Double? = null, val note: String = "",
) {
    val hasVideo get() = if (vcodec == null) height != null || width != null else vcodec != "none"
    val hasAudio get() = acodec != "none"
    val isAudioOnly get() = vcodec == "none" && acodec != "none"

    /** Nothing known at all (an X GIF: one plain MP4 link). */
    val isUnknown get() = vcodec == null && acodec == null && width == null && height == null

    /** Sound built in. */
    val isCombined get() = if (acodec == null) vcodec == null else acodec != "none"

    val videoCodec: VideoCodec
        get() {
            val v = vcodec?.lowercase() ?: return if (ext == "mp4") VideoCodec.H264 else VideoCodec.OTHER
            fun starts(vararg names: String) = names.any(v::startsWith)
            return when {
                starts("avc1", "avc3", "h264") -> VideoCodec.H264
                starts("hvc1", "hev1", "h265", "hevc", "bytevc1") -> VideoCodec.HEVC
                starts("av01", "av1") -> VideoCodec.AV1
                starts("vp9", "vp09") -> VideoCodec.VP9
                else -> VideoCodec.OTHER
            }
        }

    val audioCodec: AudioCodec
        get() = when {
            acodec != null -> AudioCodec.of(acodec)
            ext == "mp4" || ext == "m4a" -> AudioCodec.AAC
            ext == "webm" -> AudioCodec.OPUS
            ext == "mp3" -> AudioCodec.MP3
            else -> AudioCodec.OTHER
        }

    val shortSide: Int?
        get() = when {
            height == null || height <= 0 -> null
            width == null -> height.toInt()
            width > 0 -> Math.round(minOf(width, height)).toInt()
            else -> null
        }
    val tier get() = shortSide?.let(::tierOf)
    val isHttps get() = protocol == "https" || protocol == "http"
    val isDrc get() = "drc" in id || "DRC" in note
    val isOriginalLanguage get() = (languagePreference ?: 0.0) >= 10 || "original" in note
    val language2 get() = language?.let(::languageBase)?.takeIf { it.isNotEmpty() }
    val isTurkish get() = isAudioOnly && language2 == "tr"
    val isXGif get() = url?.contains("/tweet_video/") == true

    fun sizeEstimate(duration: Double?): Long? =
        size?.toLong() ?: duration?.let { (bitrate * 1000 / 8 * it).toLong() }?.takeIf { it > 0 }

    companion object {
        fun parse(json: JSONObject) = Format(
            id = json.text("format_id").orEmpty(), ext = json.text("ext").orEmpty(),
            width = json.number("width"), height = json.number("height"),
            vcodec = json.text("vcodec"), acodec = json.text("acodec"),
            bitrate = json.number("tbr") ?: json.number("vbr") ?: json.number("abr") ?: 0.0,
            size = json.number("filesize") ?: json.number("filesize_approx"),
            protocol = json.text("protocol"), url = json.text("url"), language = json.text("language"),
            languagePreference = json.number("language_preference"), note = json.text("format_note").orEmpty(),
        )
    }
}

/** One stream to download: yt-dlp's format id and the expected size (for the progress bar). */
data class Part(val id: String, val size: Long?)

data class VideoPlan(
    val parts: List<Part>,
    /** Quality actually used (may be lower than requested); 0 when the site gives no size. */
    val tier: Int,
    /** H.264 (yuv420p, at most 1080p) + AAC, re-encoded when needed. */
    val compatible: Boolean,
    val container: Container,
    val codec: VideoCodec,
    val needsConversion: Boolean,
    val audioLanguage: String? = null,
) {
    val selector get() = parts.joinToString("+") { it.id }
    val size get() = parts.map { it.size ?: return@map null }.let { sizes -> if (null in sizes) null else sizes.sumOf { it!! } }
}

data class AudioPlan(val part: Part, val codec: AudioCodec)

private val BEST = listOf(VideoCodec.AV1, VideoCodec.VP9, VideoCodec.H264, VideoCodec.HEVC, VideoCodec.OTHER)
private val H264_FIRST = listOf(VideoCodec.H264, VideoCodec.AV1, VideoCodec.VP9, VideoCodec.HEVC, VideoCodec.OTHER)

/** TikTok's H.265 files do not open everywhere, so they are left out (the desktop's default). */
private fun Format.isVideoFor(platform: Platform?) =
    hasVideo && tier != null && (platform != Platform.TIKTOK || videoCodec != VideoCodec.HEVC)

fun tiersOf(formats: List<Format>, platform: Platform?) =
    formats.filter { it.isVideoFor(platform) }.mapNotNull { it.tier }.distinct().sortedDescending()

/**
 * The plan for a video of at most [requested] (0 = best there is): the next lower quality if it is missing, or the
 * lowest one.
 */
fun planVideo(
    formats: List<Format>, requested: Int, best: Boolean = false, removeAudio: Boolean = false,
    duration: Double? = null, platform: Platform? = null, turkish: Boolean = false,
): VideoPlan {
    val videos = formats.filter { it.isVideoFor(platform) }
    if (videos.isEmpty()) return planUnknown(formats, duration)
    val tiers = tiersOf(formats, platform)
    val tier = tiers.find { requested == 0 || it <= requested } ?: tiers.last()
    // A file with the sound built in (YouTube's 360p) has the original language, so it is no choice when the Turkish
    // track is wanted and there is one.
    val wantsTrack = turkish && !removeAudio && formats.any { it.isTurkish }
    val atTier = videos.filter { it.tier == tier }.let { all -> if (wantsTrack) all.filterNot { it.isCombined }.ifEmpty { all } else all }
    val compatible = !best && tier <= COMPATIBLE_MAX

    if (compatible) {
        val audio = if (removeAudio) null else pickAudio(formats, turkish) { if (it == AudioCodec.AAC) 1 else 0 }
        fun fits(f: Format) = f.videoCodec == VideoCodec.H264 && when {
            f.isCombined -> removeAudio || f.audioCodec == AudioCodec.AAC
            else -> audio == null || audio.audioCodec == AudioCodec.AAC
        }
        // H.264 + AAC first, then a plain file over HLS (exact size, one request), then bitrate.
        val video = atTier.maxWith(compareBy<Format> { fits(it) }.thenBy { it.isHttps }.thenBy { it.bitrate })
        return plan(video, audio.takeUnless { video.isCombined }, tier, true, Container.MP4, !fits(video), duration)
    }
    // "Compatible" above 1080p still takes H.264 where a site has it.
    val order = if (best) BEST else H264_FIRST.takeIf { atTier.any { it.videoCodec == VideoCodec.H264 } } ?: BEST
    val video = atTier.maxWith(
        compareByDescending<Format> { order.indexOf(it.videoCodec) }.thenBy { it.isHttps }.thenBy { it.shortSide }.thenBy { it.bitrate },
    )
    val container = if (video.videoCodec == VideoCodec.VP9) Container.WEBM else Container.MP4
    val audio = if (removeAudio || video.isCombined) null else pickAudio(formats, turkish) { if (container.holds(it)) 1 else 0 }
    return plan(video, audio, tier, false, container, false, duration)
}

private fun plan(
    video: Format, audio: Format?, tier: Int, compatible: Boolean, container: Container, needsConversion: Boolean, duration: Double?,
) = VideoPlan(
    listOfNotNull(video, audio).map { Part(it.id, it.sizeEstimate(duration)) },
    tier, compatible, container, video.videoCodec, needsConversion, audio?.language,
)

/** A site that tells nothing about its formats (X GIFs): the best plain link, checked after the download. */
private fun planUnknown(formats: List<Format>, duration: Double?): VideoPlan {
    val best = formats.filter { !it.isAudioOnly && (it.isUnknown || it.hasVideo) }
        .maxWithOrNull(compareBy<Format> { it.isHttps }.thenBy { it.bitrate }) ?: throw EngineError(ErrorCode.NO_VIDEO)
    return plan(best, null, 0, true, Container.MP4, best.videoCodec != VideoCodec.H264, duration)
}

/** The best separate audio track in the wanted language: [score] first (AAC for MP4), then bitrate. */
private fun pickAudio(formats: List<Format>, turkish: Boolean, score: (AudioCodec) -> Int): Format? {
    val all = formats.filter { it.isAudioOnly }
    val wanted = all.filter { turkish && it.isTurkish }.ifEmpty { all.filter { it.isOriginalLanguage } }.ifEmpty { all }
    return wanted.filterNot { it.isDrc }.ifEmpty { wanted }
        .maxWithOrNull(compareBy<Format> { score(it.audioCodec) }.thenBy { it.bitrate }.thenBy { it.isHttps })
}

/** [music] if it is wanted, else the best audio track in the wanted language, else the sound of the best video that has one. */
fun planAudio(formats: List<Format>, duration: Double? = null, turkish: Boolean = false, music: Format? = null): AudioPlan {
    // Opus is the best-sounding track at the same bitrate on YouTube.
    val ranking = listOf(AudioCodec.VORBIS, AudioCodec.AAC, AudioCodec.OPUS)
    val chosen = music ?: pickAudio(formats, turkish) { ranking.indexOf(it) }
        ?: formats.filter { (it.hasVideo || it.isUnknown) && it.hasAudio }.maxWithOrNull(compareBy<Format> { it.isHttps }.thenBy { it.bitrate })
        ?: throw EngineError(ErrorCode.NO_AUDIO)
    return AudioPlan(Part(chosen.id, chosen.sizeEstimate(duration)), chosen.audioCodec)
}
