package com.burock.doco.ui

import android.content.Context
import com.burock.doco.R
import com.burock.doco.engine.AudioFormat
import com.burock.doco.engine.COMPATIBLE_MAX
import com.burock.doco.engine.Link
import com.burock.doco.engine.MediaInfo
import com.burock.doco.engine.PostItem
import com.burock.doco.engine.Request
import com.burock.doco.engine.SubtitleChoice
import com.burock.doco.engine.Subtitles
import com.burock.doco.engine.VideoCodec
import com.burock.doco.engine.tierLabel

/** The choices on the download screen. The defaults are the desktop's, with "compatible" as the video format. */
data class Options(
    val audio: Boolean = false,
    val tier: Int = COMPATIBLE_MAX,
    val best: Boolean = false,
    val audioFormat: AudioFormat = AudioFormat.MP3,
    val bitrate: Int = 320,
    val removeAudio: Boolean = false,
    val subtitles: SubtitleChoice = SubtitleChoice.OFF,
    /** Items of a post that are left out. */
    val skipped: Set<Int> = emptySet(),
) {
    /** Puts every choice in reach of what [info] offers. */
    fun fittedTo(info: MediaInfo): Options {
        val tiers = info.compatible.map { it.tier }
        return copy(
            audio = if (audio) info.hasAudio else !info.hasVideo,
            tier = tiers.find { it <= tier } ?: tiers.lastOrNull() ?: tier,
            subtitles = subtitles.takeIf { it in subtitleChoices(info) } ?: SubtitleChoice.OFF,
        )
    }

    /** Above 1080p most videos have no H.264, so only "best" is left there. */
    fun mustBeBest(info: MediaInfo) = tier > COMPATIBLE_MAX && info.compatible.find { it.tier == tier }?.codec != VideoCodec.H264

    /** The items of a post this download takes; null = the whole link. */
    fun chosenItems(info: MediaInfo): List<Int>? =
        if (!info.isPost || takesPostSound(info)) null
        else info.items.filter { it.index !in skipped && canTake(it) }.map { it.index }

    /** False if only photos of a post are chosen: quality and format say nothing then. */
    fun takesVideo(info: MediaInfo): Boolean {
        val chosen = chosenItems(info) ?: return !audio
        return !audio && info.items.any { it.isVideo && it.index in chosen }
    }

    /** "Sound" takes videos only, and GIFs have none. */
    fun canTake(item: PostItem) = !audio || item.isVideo && !item.isGif

    /** The sound of a TikTok photo slideshow belongs to the post, so there is no item to choose. */
    fun takesPostSound(info: MediaInfo) = audio && info.postAudio && info.items.none { it.isVideo && !it.isGif }

    fun toRequest(info: MediaInfo, url: String = info.url): Request {
        val video = takesVideo(info) && info.compatible.isNotEmpty()
        val chosen = chosenItems(info)
        return Request(
            url = url, platform = info.platform, audio = audio,
            quality = if (audio) bitrate else if (video) tier else 0,
            audioFormat = audioFormat, best = video && (best || mustBeBest(info)),
            removeAudio = video && removeAudio && !info.isPost,
            subtitles = if (video && !info.isPost) subtitles else SubtitleChoice.OFF,
            items = chosen?.takeIf { it.size < info.items.size },
        )
    }

    /** For a link that could not be read: the closest there is will be taken. */
    fun toRequest(link: Link) = Request(
        url = link.url, platform = link.platform, audio = audio, quality = if (audio) bitrate else tier,
        audioFormat = audioFormat, best = !audio && (best || tier > COMPATIBLE_MAX),
    )
}

val MediaInfo.isPost get() = items.size > 1

/** The subtitle choices that find something in this video; empty if there are none. */
fun subtitleChoices(info: MediaInfo): List<SubtitleChoice> {
    val subtitles = Subtitles(info.subtitles, info.autoSubtitles)
    val found = SubtitleChoice.entries.filter { subtitles.choose(it) != null }
    return if (found.isEmpty()) found else listOf(SubtitleChoice.OFF) + found
}

/** "1080p", "4K", "MP3 320", "WAV"; null for photos and GIFs, which have no quality to name. */
fun qualityLabel(context: Context, request: Request): String? = when {
    !request.audio -> request.quality.takeIf { it > 0 }?.let(::tierLabel)
    request.audioFormat.hasBitrate -> "${formatLabel(context, request.audioFormat)} ${request.quality}"
    else -> formatLabel(context, request.audioFormat)
}

fun formatLabel(context: Context, format: AudioFormat) =
    if (format == AudioFormat.ORIGINAL) context.getString(R.string.audio_original) else format.name

/** Instagram and X give the whole text of a post as its title. */
fun shortTitle(title: String): String {
    val line = title.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    return if (line.codePointCount(0, line.length) <= 80) line else line.substring(0, line.offsetByCodePoints(0, 79)).trimEnd() + "…"
}
