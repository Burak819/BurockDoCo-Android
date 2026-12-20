package com.burock.doco.engine

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/** Reads a link: asks yt-dlp and (for posts) gallery-dl at the same time and combines what they found. */
class Extractor(private val tools: Toolbox, private val vault: CookieVault) {
    /** Blocks; throws [EngineError] or [Stopped]. */
    fun read(link: Link, stop: StopSignal): Post {
        val session = session(link.platform)
        try {
            return read(link, session, stop)
        } catch (e: EngineError) {
            // A dead internet connection looks different; here the site answered that nobody is signed in.
            if (e.code != ErrorCode.SESSION_EXPIRED || link.platform != Platform.INSTAGRAM || instagramRejects()) throw e
            val story = "/stories/" in link.url.lowercase()
            throw EngineError(if (story) ErrorCode.WITHHELD_STORY else ErrorCode.WITHHELD_POST, link.platform, e.detail)
        }
    }

    /** The saved cookies of the link's account as a cookie file, or null. */
    fun session(platform: Platform): String? {
        if (platform != Platform.INSTAGRAM) return null
        val cookies = vault.load() ?: return null
        return netscapeCookies(cookies, System.currentTimeMillis() / 1000 + 365 * 24 * 3600)
    }

    private fun read(link: Link, session: String?, stop: StopSignal): Post {
        val platform = link.platform
        val useGallery = platform.hasPosts && !platform.isSingleVideo(link.url)
        val useYtDlp = !(platform == Platform.TIKTOK && "/photo/" in link.url.lowercase())

        val gallery = FutureTask(Callable { if (useGallery) askGallery(link.url, session, stop) else null })
        thread(name = "gallery-dl") { gallery.run() }
        val yt = runCatching { if (useYtDlp) askYtDlp(link, session, stop) else null }
        yt.exceptionOrNull()?.let { if (it !is EngineError) throw it }
        val (galleryPost, galleryText) = try {
            gallery.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } ?: (null to "")

        if (galleryPost == null) {
            val answer = yt.getOrThrow()
            if (answer == null) throw mapToolError(galleryText, platform, session != null).let {
                if (it.code == ErrorCode.DOWNLOAD_FAILED) EngineError(ErrorCode.NO_POST, platform, it.detail) else it
            }
            if (answer.result.entries.all { it == null }) throw mapToolError(answer.errors, platform, session != null)
        }
        val answer = yt.getOrNull()
        val post = buildPost(link.url, platform, answer?.result, galleryPost, answer?.outcome?.used.orEmpty())
        // The answers repeat the session's cookies, which must not reach the disk with them.
        if (session != null) post.entries.forEach { (it.source as? Source.YtDlp)?.entry?.raw?.let(::removeCookies) }
        return post
    }

    private class YtDlpAnswer(val result: YtDlpResult, val outcome: PlayerCache.Outcome) {
        val errors get() = outcome.result.errors
    }

    /** A post may come back with some items missing (exit code ≠ 0 but an answer): that is fine. */
    private fun askYtDlp(link: Link, session: String?, stop: StopSignal): YtDlpAnswer {
        val which = if (link.platform == Platform.YOUTUBE) listOf("--no-playlist") else listOf("--yes-playlist", "--playlist-items", "1:30", "-i")
        val outcome = tools.ytDlp(listOf("-J") + which + listOf("--", link.url), stop, cookies = session)
        if (outcome.result.output.isBlank()) throw mapToolError(outcome.result.errors, link.platform, session != null)
        return YtDlpAnswer(parseYtDlp(outcome.result.output, link.platform), outcome)
    }

    /** The items, or null and the error text. */
    private fun askGallery(url: String, session: String?, stop: StopSignal): Pair<GalleryPost?, String> {
        // TikTok first wants a JavaScript riddle solved.
        val result = tools.galleryDl(listOf("-j", "--", url), stop, session, timeoutSeconds = 90)
        val post = parseGallery(result.output)
        return post to if (post == null) galleryErrors(result.output, result.errors) else ""
    }

    /**
     * True only if Instagram clearly says that nobody is signed in: the "edit profile" data is for signed-in users,
     * everybody else is sent to the login page. No internet or an unknown answer is no proof.
     */
    private fun instagramRejects(): Boolean {
        val cookies = vault.load() ?: return true
        return runCatching {
            val connection = URL("https://www.instagram.com/api/v1/accounts/edit/web_form_data/").openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                // The public id of instagram.com's own web page.
                connection.setRequestProperty("X-IG-App-ID", "936619743392459")
                connection.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                connection.setRequestProperty("User-Agent", BROWSER)
                val status = connection.responseCode
                AppLog.add("Instagram session check: HTTP $status")
                val body = if (status in 400..499) connection.errorStream?.use { it.readBytes().decodeToString() }.orEmpty() else ""
                signedOut(status, connection.getHeaderField("Location"), connection.headerFields["Set-Cookie"].orEmpty(), body)
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
    }

    private companion object {
        const val BROWSER = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
    }
}

internal fun signedOut(status: Int, location: String?, newCookies: List<String>, body: String) =
    newCookies.any { "sessionid=deleted" in it.lowercase() } ||
        status in 300..399 && "/accounts/login" in location.orEmpty() ||
        status in 400..499 && "login_required" in body

/** Takes every "cookies" entry and Cookie header out of yt-dlp's answer, at any depth. */
internal fun removeCookies(json: Any?) {
    when (json) {
        is org.json.JSONObject -> {
            json.keys().asSequence().toList().forEach { key ->
                if (key.lowercase() in setOf("cookies", "cookie")) json.remove(key) else removeCookies(json.opt(key))
            }
        }
        is org.json.JSONArray -> (0 until json.length()).forEach { removeCookies(json.opt(it)) }
    }
}
