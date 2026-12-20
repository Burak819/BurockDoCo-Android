package com.burock.doco.data

/** The "downloads" part of the settings; the defaults are the desktop's. */
data class DownloadSettings(
    /** "Best quality (AV1/VP9)" instead of "compatible (H.264)". */
    val best: Boolean = false,
    val quality: Int = 1080,
    /** Offer a link from the clipboard when the app is opened. */
    val clipboard: Boolean = true,
    /** The Turkish sound track of videos that have several. */
    val turkishAudio: Boolean = false,
    /** The whole song of a TikTok video when only the sound is downloaded. */
    val originalSound: Boolean = false,
    /** X's GIFs, which are videos, as GIF files. */
    val realGifs: Boolean = false,
    val keepHistory: Boolean = true,
)
