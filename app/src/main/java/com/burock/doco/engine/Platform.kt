package com.burock.doco.engine

/** The sites the app downloads from; the same five as on the desktop. */
enum class Platform(val displayName: String, private vararg val domains: String) {
    YOUTUBE("YouTube", "youtube.com", "youtu.be", "youtube-nocookie.com"),
    INSTAGRAM("Instagram", "instagram.com", "instagr.am"),
    FACEBOOK("Facebook", "facebook.com", "fb.watch", "fb.com"),
    X("X", "x.com", "twitter.com"),
    TIKTOK("TikTok", "tiktok.com");

    /** Posts can hold several items or photos, which gallery-dl reads. */
    val hasPosts get() = this != YOUTUBE

    /** Some content needs a connected account. */
    val hasAccount get() = this == INSTAGRAM || this == FACEBOOK

    /** Links that are always one video: no need to ask gallery-dl. */
    fun isSingleVideo(url: String): Boolean {
        val u = url.lowercase()
        return when (this) {
            YOUTUBE -> true
            TIKTOK -> "/video/" in u
            INSTAGRAM -> "/reel/" in u || "/reels/" in u || "/tv/" in u
            FACEBOOK -> "/reel/" in u || "/watch" in u || "/videos/" in u || "fb.watch" in u
            X -> false
        }
    }

    companion object {
        internal fun ofHost(host: String) =
            entries.find { platform -> platform.domains.any { host == it || host.endsWith(".$it") } }
    }
}

class Link(val platform: Platform, val url: String)

private val LINK = Regex("""^(?:([a-z][a-z0-9+.-]*)://)?([^/?#\s@:]+)(?::\d+)?(?:[/?#]\S*)?$""", RegexOption.IGNORE_CASE)

/** Checks a pasted link and tells its site; throws the error to show otherwise. */
fun detectLink(text: String): Link {
    val link = text.trim()
    if (link.isEmpty()) throw EngineError(ErrorCode.INVALID_URL)
    val (scheme, host) = LINK.find(link)?.destructured ?: throw EngineError(ErrorCode.INVALID_URL)
    if (scheme.lowercase() !in setOf("", "http", "https") || '.' !in host) throw EngineError(ErrorCode.INVALID_URL)
    val platform = Platform.ofHost(host.lowercase().trimEnd('.')) ?: throw EngineError(ErrorCode.UNSUPPORTED)
    return Link(platform, if (scheme.isEmpty()) "https://$link" else link)
}

fun isSupportedLink(text: String) = runCatching { detectLink(text) }.isSuccess

/**
 * The link inside shared or copied text: TikTok and X put a title or an advert next to it. Links of the supported
 * sites go first; a text that is nothing but a link without "https://" counts too.
 */
fun findLink(text: CharSequence?): String? {
    val links = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE).findAll(text ?: return null)
        .map { it.value.trimEnd('.', ',', ';', ':', '!', ')', ']', '\'', '…', '”', '’') }.toList()
    return links.find(::isSupportedLink) ?: links.firstOrNull() ?: text.trim().toString().takeIf(::isSupportedLink)
}
