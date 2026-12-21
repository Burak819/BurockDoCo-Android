package com.burock.doco.engine

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File

/* What a link holds: yt-dlp's and gallery-dl's answers, combined the way the desktop does it (analyze.rs, gallery.rs). */

// ------------------------------------------------------------------ what the screen shows

data class VideoQuality(val tier: Int, val size: Long?, val needsConversion: Boolean, val codec: VideoCodec)

/** [index] counts from 1; [Request.items] refers to it. */
data class PostItem(val index: Int, val isVideo: Boolean, val thumbnail: String?, val duration: Double?, val isGif: Boolean)

data class MediaInfo(
    val url: String,
    val platform: Platform,
    val title: String,
    val channel: String? = null,
    val duration: Double? = null,
    val thumbnail: String? = null,
    /** YYYYMMDD */
    val date: String? = null,
    /** Qualities the link has, highest first, when downloaded as "compatible" and as "best". */
    val compatible: List<VideoQuality> = emptyList(),
    val best: List<VideoQuality> = emptyList(),
    val hasAudio: Boolean = false,
    /** False for links that are nothing but sound. Some sites give a video without saying anything about its quality. */
    val hasVideo: Boolean = true,
    /** Subtitle languages written by people, and those from speech recognition (no machine translations). */
    val subtitles: List<String> = emptyList(),
    val autoSubtitles: List<String> = emptyList(),
    /** Languages of the audio tracks when there is more than one. */
    val audioLanguages: List<String> = emptyList(),
    /** The one the video was made in, if the site tells. */
    val originalLanguage: String? = null,
    /** Items of a post with several items or with photos; empty for a single video. */
    val items: List<PostItem> = emptyList(),
    /** The post has a sound of its own (TikTok photo slideshow). */
    val postAudio: Boolean = false,
    val isGif: Boolean = false,
    /** The link is an Instagram story of this user. */
    val storyOf: String? = null,
) {
    /** The language of the sound that will be downloaded: null if there is no choice or the site does not tell. */
    fun soundLanguage(turkish: Boolean) = if (audioLanguages.isEmpty()) null else if (turkish && "tr" in audioLanguages) "tr" else originalLanguage
}

// ------------------------------------------------------------------ yt-dlp

/** yt-dlp keys of the subtitles: written by people ("tr", "en-US"), automatic in the video's own language ("en-orig"). */
data class Subtitles(val manual: List<String> = emptyList(), val auto: List<String> = emptyList()) {
    /** Turkish first for "Turkish, else English"; people-written before automatic. */
    fun choose(choice: SubtitleChoice): ChosenSubtitle? {
        fun find(keys: List<String>, language: String) = keys.find { it.equals(language, true) }
            ?: keys.find { languageBase(it) == language && !it.endsWith("-orig") }
            ?: keys.find { languageBase(it) == language }
        choice.languages.forEach { language ->
            find(manual, language)?.let { return ChosenSubtitle(it, language, false) }
            find(auto, language)?.let { return ChosenSubtitle(it, language, true) }
        }
        return null
    }
}

data class ChosenSubtitle(val key: String, val language: String, val auto: Boolean)

/** One video as yt-dlp read it. [raw] goes back to yt-dlp for the download. */
class Entry(
    val title: String, val channel: String?, val duration: Double?, val thumbnail: String?, val date: String?,
    val webUrl: String?, val formats: List<Format>,
    /** The sound a TikTok video uses, often the whole song. */
    val music: Format?,
    val subtitles: Subtitles, val isGif: Boolean, val raw: JSONObject,
)

fun parseEntry(json: JSONObject, platform: Platform): Entry {
    if (json.opt("is_live") == true || json.text("live_status") in setOf("is_live", "is_upcoming")) throw EngineError(ErrorCode.LIVE)
    val listed = json.list("formats").filterIsInstance<JSONObject>().map(Format::parse)
    // Some sites return a single format at top level.
    val all = listed.ifEmpty { listOf(Format.parse(json)) }.filter { it.id.isNotEmpty() && it.ext != "mhtml" } // storyboards
    // TikTok: "audio" is the video's song, "download" the watermarked copy.
    val formats = if (platform == Platform.TIKTOK) all.filter { it.id != "audio" && it.id != "download" } else all
    fun keys(field: String, skipTranslated: Boolean) = json.child(field)?.let { all ->
        all.keys().asSequence().filter { key ->
            val tracks = all.list(key).filterIsInstance<JSONObject>()
            key != "live_chat" && tracks.isNotEmpty() && !(skipTranslated && tracks.any { "tlang=" in it.text("url").orEmpty() })
        }.toList()
    }.orEmpty()
    return Entry(
        title = json.text("title") ?: json.text("fulltitle") ?: "video",
        channel = json.text("channel") ?: json.text("uploader") ?: json.text("uploader_id"),
        duration = json.number("duration"), thumbnail = json.text("thumbnail"), date = json.text("upload_date"),
        webUrl = json.text("webpage_url"), formats = formats, music = (all - formats.toSet()).find { it.id == "audio" },
        subtitles = Subtitles(keys("subtitles", false), keys("automatic_captions", true)),
        isGif = platform == Platform.X && formats.isNotEmpty() && formats.all { it.isXGif }, raw = json,
    )
}

/**
 * yt-dlp's answer for a link: one video, or the videos of a post. `null` marks an item yt-dlp could not read
 * (Instagram photos), so positions stay as in the post.
 */
class YtDlpResult(val entries: List<Entry?>, val title: String? = null, val channel: String? = null)

fun parseYtDlp(output: String, platform: Platform): YtDlpResult {
    // "null" when it read nothing (an X post without a video).
    val json = try {
        JSONTokener(output).nextValue() as? JSONObject ?: return YtDlpResult(emptyList())
    } catch (_: JSONException) {
        // Its message would hold the whole answer, with the addresses and cookies in it.
        throw EngineError(ErrorCode.INTERNAL, platform, "yt-dlp's answer is damaged, ${output.length} characters")
    }
    if (json.text("_type") != "playlist") return YtDlpResult(listOf(parseEntry(json, platform)))
    return YtDlpResult(
        json.list("entries").map { item ->
            (item as? JSONObject)?.takeIf { it.has("formats") || it.has("url") }?.let { parseEntry(it, platform) }
        },
        json.text("description") ?: json.text("title"),
        json.text("channel") ?: json.text("uploader") ?: json.text("uploader_id"),
    )
}

// ------------------------------------------------------------------ gallery-dl

enum class GalleryKind {
    VIDEO, PHOTO,

    /** The sound of a TikTok photo slideshow. */
    AUDIO,
}

/** [pos] is the place among the listed files (`--range`), [num] gallery-dl's own number (the file name). */
data class GalleryItem(
    val pos: Int, val num: Int, val kind: GalleryKind, val url: String, val thumbnail: String? = null, val isGif: Boolean = false,
)

class GalleryPost(val items: List<GalleryItem>, val title: String? = null, val channel: String? = null, val date: String? = null)

private val VIDEO_FILES = setOf("mp4", "webm", "mov", "m4v", "mkv", "m3u8")
private val AUDIO_FILES = setOf("mp3", "m4a", "aac", "ogg", "opus")

/** Reads `gallery-dl -j`: `[2, post]`, then `[3, url, item]` per file. Null when it found nothing. */
fun parseGallery(output: String): GalleryPost? {
    val messages = runCatching { JSONTokener(output).nextValue() as? JSONArray }.getOrNull()?.toList().orEmpty().filterIsInstance<JSONArray>()
    val items = messages.filter { it.optInt(0) == 3 && it.opt(2) is JSONObject }.mapIndexed { i, message ->
        val url = message.optString(1)
        val meta = message.getJSONObject(2)
        val ext = meta.text("extension").orEmpty().lowercase()
        val type = meta.text("type").orEmpty().lowercase()
        val isGif = type == "animated_gif" || "/tweet_video/" in url
        val kind = when {
            type == "audio" || ext in AUDIO_FILES && type != "video" -> GalleryKind.AUDIO
            type == "video" || isGif || ext in VIDEO_FILES || url.startsWith("ytdl:") -> GalleryKind.VIDEO
            else -> GalleryKind.PHOTO
        }
        GalleryItem(i + 1, meta.number("num")?.toInt() ?: (i + 1), kind, url, galleryThumbnail(url, meta, kind), isGif)
    }
    if (items.isEmpty()) return null
    val meta = messages.firstNotNullOfOrNull { message -> (1 until message.length()).firstNotNullOfOrNull { message.opt(it) as? JSONObject } }
    fun first(vararg keys: String) = keys.firstNotNullOfOrNull { meta?.text(it)?.trim() }
    val author = meta?.child("author")
    val user = meta?.child("user")
    return GalleryPost(
        items,
        first("desc", "content", "description", "caption", "title"), // TikTok, X, Instagram, others
        author?.text("uniqueId") ?: author?.text("name") ?: first("username") ?: user?.text("name") ?: user?.text("username") ?: first("fullname"),
        first("date")?.filter(Char::isDigit)?.take(8)?.takeIf { it.length == 8 },
    )
}

private fun galleryThumbnail(url: String, meta: JSONObject, kind: GalleryKind): String? = when (kind) {
    GalleryKind.AUDIO -> null
    // X: a small copy for the list; the download keeps name=orig.
    GalleryKind.PHOTO -> if ("pbs.twimg.com/media/" in url && "name=" in url) url.substringBefore("name=") + "name=small" else url
    GalleryKind.VIDEO -> meta.text("display_url") ?: meta.child("video")?.text("cover") ?: meta.text("thumbnail")
        ?: "https://pbs.twimg.com/tweet_video_thumb/${url.substringAfterLast('/').substringBefore('.')}.jpg".takeIf { "video.twimg.com/tweet_video/" in url }
}

/** gallery-dl's errors as yt-dlp would write them, so that one set of rules reads both. */
fun galleryErrors(output: String, err: String): String {
    val messages = runCatching { JSONTokener(output).nextValue() as? JSONArray }.getOrNull()?.toList().orEmpty().filterIsInstance<JSONArray>()
        .filter { it.optInt(0) == -1 }.mapNotNull { it.opt(1) as? JSONObject }.map { "${it.text("error").orEmpty()}: ${it.text("message").orEmpty()}" }
    return (outputLines(err).filter { "][error]" in it } + messages).joinToString("\n") { "ERROR: $it" }
}

// ------------------------------------------------------------------ the post

/** Whose story an Instagram link is; [channel] tells it for highlights, whose links have no name. Null for other links. */
internal fun storyOwner(url: String, channel: String?): String? {
    val (name) = Regex("""/stories/([^/?#]+)""").find(url)?.destructured ?: return null
    return if (name == "highlights") channel ?: "instagram" else name
}

sealed interface Source {
    /** A video yt-dlp can read (qualities, codecs, subtitles). */
    class YtDlp(val entry: Entry) : Source

    /** A file gallery-dl downloads as it is (photos, or a video yt-dlp could not read). */
    data class Gallery(val pos: Int, val num: Int) : Source
}

class PostEntry(val index: Int, val isVideo: Boolean, val isGif: Boolean, val source: Source)

class Post(
    val info: MediaInfo, val entries: List<PostEntry>,
    /** The post's sound (TikTok photo slideshow). */
    val audio: Source.Gallery?,
    /** Files of the player cache that yt-dlp used for this answer. */
    val players: List<File> = emptyList(),
)

/**
 * Combines both answers. Videos are matched by order: the k-th video gallery-dl lists is the k-th video yt-dlp read
 * (Instagram gives yt-dlp a placeholder per photo, X leaves photos out).
 */
fun buildPost(url: String, platform: Platform, yt: YtDlpResult?, gallery: GalleryPost?, players: List<File> = emptyList()): Post {
    val videos = yt?.entries.orEmpty().filterNotNull()
    val listed = gallery?.items.orEmpty().filter { it.kind != GalleryKind.AUDIO }
    val audio = gallery?.items?.find { it.kind == GalleryKind.AUDIO }?.takeIf { listed.isNotEmpty() }?.let { Source.Gallery(it.pos, it.num) }

    val thumbnails = mutableListOf<String?>()
    val entries = if (listed.isEmpty()) videos.mapIndexed { i, entry ->
        thumbnails += entry.thumbnail
        PostEntry(i + 1, true, entry.isGif, Source.YtDlp(entry))
    } else {
        val unread = videos.iterator()
        listed.mapIndexed { i, item ->
            val isVideo = item.kind == GalleryKind.VIDEO
            val entry = if (isVideo && unread.hasNext()) unread.next() else null
            thumbnails += entry?.thumbnail ?: item.thumbnail
            PostEntry(
                i + 1, isVideo, isVideo && (item.isGif || entry?.isGif == true),
                entry?.let { Source.YtDlp(it) } ?: Source.Gallery(item.pos, item.num),
            )
        }
    }
    if (entries.isEmpty()) throw EngineError(ErrorCode.NO_MEDIA)

    val read = entries.mapNotNull { (it.source as? Source.YtDlp)?.entry }
    val first = read.firstOrNull()
    val single = first.takeIf { entries.size == 1 }
    val withFormats = entries.filter { !it.isGif }.mapNotNull { (it.source as? Source.YtDlp)?.entry }
    fun qualities(best: Boolean) = TIERS.reversed().mapNotNull { tier ->
        val plans = withFormats.filter { tier in tiersOf(it.formats, platform) }
            .map { planVideo(it.formats, tier, best, duration = it.duration, platform = platform) }
        plans.firstOrNull()?.let { VideoQuality(tier, it.size.takeIf { single != null }, plans.any { p -> p.needsConversion }, it.codec) }
    }
    val languages = single?.formats.orEmpty().filter { it.isAudioOnly }.mapNotNull { it.language2 }.distinct()

    val info = MediaInfo(
        url = single?.webUrl ?: url, platform = platform,
        title = (if (single != null) single.title else gallery?.title ?: yt?.title ?: first?.title) ?: "video",
        channel = single?.channel ?: gallery?.channel ?: yt?.channel ?: first?.channel,
        duration = single?.duration,
        thumbnail = if (single != null) single.thumbnail else thumbnails.firstNotNullOfOrNull { it },
        date = first?.date ?: gallery?.date,
        compatible = qualities(false), best = qualities(true),
        hasAudio = audio != null || entries.any { e ->
            e.isVideo && !e.isGif && (e.source as? Source.YtDlp)?.entry?.let { entry -> entry.music != null || entry.formats.any { it.hasAudio } } ?: true
        },
        hasVideo = entries.any { e -> (e.source as? Source.YtDlp)?.entry?.formats?.any { !it.isAudioOnly } ?: true },
        subtitles = single?.subtitles?.manual.orEmpty().map(::languageBase).distinct(),
        autoSubtitles = single?.subtitles?.auto.orEmpty().map(::languageBase).distinct(),
        audioLanguages = languages.takeIf { it.size > 1 }.orEmpty(),
        originalLanguage = single?.formats.orEmpty().find { it.isAudioOnly && it.isOriginalLanguage }?.language2,
        items = if (single != null) emptyList() else entries.zip(thumbnails) { e, thumbnail ->
            PostItem(e.index, e.isVideo, thumbnail, (e.source as? Source.YtDlp)?.entry?.duration, e.isGif)
        },
        postAudio = audio != null,
        isGif = single != null && entries[0].isGif,
        storyOf = if (platform == Platform.INSTAGRAM) storyOwner(url, gallery?.channel ?: yt?.channel ?: first?.channel) else null,
    )
    return Post(info, entries, audio, players)
}
