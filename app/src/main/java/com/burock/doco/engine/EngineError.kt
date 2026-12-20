package com.burock.doco.engine

import android.content.Context
import androidx.annotation.StringRes
import com.burock.doco.R

/** Everything that can go wrong, with the text for the user (same texts as on the desktop). "%1$s" is the site. */
enum class ErrorCode(@StringRes val text: Int) {
    INVALID_URL(R.string.err_invalid_url),
    UNSUPPORTED(R.string.err_unsupported),
    SESSION_EXPIRED(R.string.err_session_expired),
    /** The saved session is fine, but the site does not hand out the content: connecting again would not help. */
    WITHHELD_STORY(R.string.err_withheld_story),
    WITHHELD_POST(R.string.err_withheld_post),
    PRIVATE(R.string.err_private),
    PRIVATE_ACCOUNT(R.string.err_private_account),
    AGE_RESTRICTED(R.string.err_age_restricted),
    BOT_CHECK(R.string.err_bot_check),
    LOGIN_REQUIRED(R.string.err_login_required),
    LOGIN_REQUIRED_ACCOUNT(R.string.err_login_required_account),
    GEO_BLOCKED(R.string.err_geo_blocked),
    LIVE(R.string.err_live),
    NO_VIDEO(R.string.err_no_video),
    NO_MEDIA(R.string.err_no_media),
    NO_POST(R.string.err_no_post),
    NO_AUDIO(R.string.err_no_audio),
    NO_AUDIO_IN_ITEMS(R.string.err_no_audio_in_items),
    UNAVAILABLE(R.string.err_unavailable),
    RATE_LIMITED(R.string.err_rate_limited),
    FORBIDDEN(R.string.err_forbidden),
    FORMAT_UNAVAILABLE(R.string.err_format_unavailable),
    NETWORK(R.string.err_network),
    DISK_FULL(R.string.err_disk_full),
    DOWNLOAD_FAILED(R.string.err_download_failed),
    CONVERT_FAILED(R.string.err_convert_failed),
    SAVE_FAILED(R.string.err_save_failed),
    NOT_MEDIA(R.string.err_not_media),
    FILE_UNREADABLE(R.string.err_file_unreadable),
    FILE_GONE(R.string.err_file_gone),
    CANNOT_REMUX(R.string.err_cannot_remux),
    COOKIES_INVALID(R.string.err_cookies_invalid),
    COOKIES_NO_SESSION(R.string.err_cookies_no_session),
    INTERNAL(R.string.err_internal);

    fun message(context: Context, platform: Platform?): String =
        context.getString(text, platform?.displayName ?: context.getString(R.string.err_site))

    /** Signing in (again) helps. */
    fun asksForLogin(platform: Platform?) =
        platform?.hasAccount == true && this in setOf(SESSION_EXPIRED, PRIVATE_ACCOUNT, LOGIN_REQUIRED_ACCOUNT)
}

/** [detail] is the programs' own output, for the log only. */
class EngineError(val code: ErrorCode, val platform: Platform? = null, val detail: String = "") :
    Exception("$code${if (detail.isBlank()) "" else ": $detail"}")

/** The user paused, cancelled or changed the link. */
class Stopped : Exception()

private val NETWORK = listOf(
    "getaddrinfo failed", "unable to download webpage", "timed out", "connection reset", "connection refused",
    "connection aborted", "network is unreachable", "urlopen error", "failed to resolve", "nodename nor servname",
    "no address associated with hostname", "temporary failure in name resolution", "name or service not known",
    "software caused connection abort", "remote end closed connection", "incompleteread", "bytes read,", "ssl",
)

/** A sign that the connection broke, whatever program says it. */
fun isNetworkProblem(text: String): Boolean {
    val t = text.lowercase()
    // "Unable to download webpage: HTTP Error 404" did reach the site.
    return "http error" !in t && NETWORK.any { it in t }
}

/**
 * The lines of a program's output. yt-dlp writes "ERROR: \r[download] Got error: …", and [String.lines] would split
 * the message from its "ERROR:".
 */
fun outputLines(output: String) = output.split('\n').map { it.replace("\r", "").trim() }

/** Turns the errors of yt-dlp (and gallery-dl) into one for the user; the same rules as on the desktop. */
fun mapToolError(output: String, platform: Platform?, withSession: Boolean): EngineError {
    val errors = outputLines(output).filter { it.startsWith("ERROR:") }.distinct()
    val detail = if (errors.isEmpty()) outputLines(output).filter { it.isNotEmpty() }.takeLast(6).joinToString("\n") else errors.joinToString("\n")
    val text = detail.lowercase()
    fun has(vararg parts: String) = parts.any { it in text }
    val account = platform?.hasAccount == true

    val code = when {
        account && withSession && has("failed to load cookies") -> ErrorCode.SESSION_EXPIRED
        has("private video", "this video is private", "video is private") || account && has("this content isn't available") -> when {
            !account -> ErrorCode.PRIVATE
            withSession -> ErrorCode.SESSION_EXPIRED
            else -> ErrorCode.PRIVATE_ACCOUNT
        }
        has("sign in to confirm your age", "age-restricted", "inappropriate for some users") -> ErrorCode.AGE_RESTRICTED
        has("sign in to confirm you") && has("bot") -> ErrorCode.BOT_CHECK
        has("login required", "log in", "logged-in", "login_required", "requires authentication") || account && has("cookies") -> when {
            !account -> ErrorCode.LOGIN_REQUIRED
            withSession -> ErrorCode.SESSION_EXPIRED
            else -> ErrorCode.LOGIN_REQUIRED_ACCOUNT
        }
        has("not available in your country", "geo restricted", "geo-restricted", "not made this video available in your country") -> ErrorCode.GEO_BLOCKED
        has("is live") && has("not") && has("support") || has("live stream", "this live event", "premieres in", "is_live") -> ErrorCode.LIVE
        has(
            "no video formats found", "no video could be found", "there's no video", "no video in this",
            "does not contain a video", "no media found",
        ) -> ErrorCode.NO_VIDEO
        has(
            "video unavailable", "is unavailable", "video is not available", "has been removed", "does not exist", "not found",
            "http error 404", "account has been terminated", "no longer available", "this tweet is unavailable",
            "content isn't available", "content is not available",
        ) -> ErrorCode.UNAVAILABLE
        has("unsupported url") -> ErrorCode.UNSUPPORTED
        has("http error 429", "too many requests", "rate limit") -> ErrorCode.RATE_LIMITED
        has("http error 403", "forbidden") -> ErrorCode.FORBIDDEN
        errors.none(::isNetworkProblem) && has("requested format is not available", "requested format not available") -> ErrorCode.FORMAT_UNAVAILABLE
        NETWORK.any { it in text } -> ErrorCode.NETWORK
        has("no space left", "not enough space", "disk full") -> ErrorCode.DISK_FULL
        else -> ErrorCode.DOWNLOAD_FAILED
    }
    return EngineError(code, platform, detail)
}
