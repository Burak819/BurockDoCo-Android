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
) {
    fun toJson(): JSONObject = JSONObject().put("url", url).put("platform", platform.name).put("audio", audio)
        .put("quality", quality).put("audioFormat", audioFormat.name).put("best", best).put("removeAudio", removeAudio)
        .put("subtitles", subtitles.name).apply { items?.let { put("items", JSONArray(it)) } }

    companion object {
        fun parse(json: JSONObject) = Request(
            json.getString("url"), Platform.valueOf(json.getString("platform")), json.getBoolean("audio"),
            json.getInt("quality"), AudioFormat.valueOf(json.getString("audioFormat")), json.getBoolean("best"),
            json.getBoolean("removeAudio"), SubtitleChoice.valueOf(json.getString("subtitles")),
            if (json.has("items")) json.list("items").map { (it as Number).toInt() } else null,
        )
    }
}
