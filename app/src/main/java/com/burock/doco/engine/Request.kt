package com.burock.doco.engine

import org.json.JSONArray
import org.json.JSONObject

enum class AudioFormat(val extension: String?) {
    MP3("mp3"), M4A("m4a"), OPUS("opus"), OGG("ogg"), WAV("wav"),

    /** The site's audio as it is. */
    ORIGINAL(null);

    /** WAV and original have no bitrate to choose. */
    val hasBitrate get() = this != WAV && this != ORIGINAL
}

enum class SubtitleChoice(vararg val languages: String) { OFF, TR("tr"), EN("en"), TR_ELSE_EN("tr", "en") }

/** What a job in the queue does. */
sealed interface Work

/** The two choices of "repair files". */
enum class RepairMode {
    /** H.264 + AAC, at most 1080p; a file that already fits is only repaired. */
    WHATSAPP,

    /** Picture and sound go into a fresh file as they are. */
    REMUX,
}

/** "Repair files" on the tools page: [uri] is the file the user chose, [name] its file name. */
data class Repair(val uri: String, val name: String, val mode: RepairMode) : Work {
    fun toJson(): JSONObject = JSONObject().put("uri", uri).put("name", name).put("mode", mode.name)

    companion object {
        fun parse(json: JSONObject) = Repair(json.getString("uri"), json.getString("name"), RepairMode.valueOf(json.getString("mode")))
    }
}

/** What the user asked for on the download screen. */
data class Request(
    val url: String,
    val platform: Platform,
    /** Sound only. */
    val audio: Boolean = false,
    /** Video: 144 … 4320, 0 = best there is. Audio: kbps. */
    val quality: Int = 1080,
    val audioFormat: AudioFormat = AudioFormat.MP3,
    /** "Best quality (AV1/VP9)" instead of "compatible (H.264)". */
    val best: Boolean = false,
    val removeAudio: Boolean = false,
    val subtitles: SubtitleChoice = SubtitleChoice.OFF,
    /** Items of a post to download ([PostItem.index]); null = all. */
    val items: List<Int>? = null,
    /** The Turkish sound track of a video that has several, if there is one; otherwise the original. */
    val turkishAudio: Boolean = false,
    /** The whole song of a TikTok video instead of the video's own sound. */
    val originalSound: Boolean = false,
    /** X's GIFs, which are videos, as real GIF files. */
    val realGifs: Boolean = false,
) : Work {
    fun toJson(): JSONObject = JSONObject().put("url", url).put("platform", platform.name).put("audio", audio)
        .put("quality", quality).put("audioFormat", audioFormat.name).put("best", best).put("removeAudio", removeAudio)
        .put("subtitles", subtitles.name).put("turkishAudio", turkishAudio).put("originalSound", originalSound).put("realGifs", realGifs)
        .apply { items?.let { put("items", JSONArray(it)) } }

    companion object {
        fun parse(json: JSONObject) = Request(
            json.getString("url"), Platform.valueOf(json.getString("platform")), json.getBoolean("audio"),
            json.getInt("quality"), AudioFormat.valueOf(json.getString("audioFormat")), json.getBoolean("best"),
            json.getBoolean("removeAudio"), SubtitleChoice.valueOf(json.getString("subtitles")),
            if (json.has("items")) json.list("items").map { (it as Number).toInt() } else null,
            json.optBoolean("turkishAudio"), json.optBoolean("originalSound"), json.optBoolean("realGifs"),
        )
    }
}
