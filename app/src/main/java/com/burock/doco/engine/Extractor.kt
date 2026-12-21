package com.burock.doco.engine

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/** Reads a link: asks yt-dlp and (for posts) gallery-dl at the same time and combines what they found. */
class Extractor internal constructor(
    private val tools: Toolbox, private val vault: CookieVault, private val check: AccountCheck, private val storyTitle: (user: String) -> String,
) {
    /** Blocks; throws [EngineError] or [Stopped]. */
    fun read(link: Link, stop: StopSignal): Post {
        val session = session(link.platform)
        try {
            return read(link, session, stop)
        } catch (e: EngineError) {
            throw explain(e, link.url)
        }
    }

    /**
     * A site asks for a sign-in although there is a session: asks it whether the session has ended, or whether it
     * just does not hand out this content.
     */
    internal fun explain(e: EngineError, url: String): EngineError {
        val platform = e.platform
        if (e.code != ErrorCode.SESSION_EXPIRED || platform == null) return e
        if (vault.accounts.value[platform]?.expired == true || check.check(platform) == SessionState.ENDED) return e
        val story = "/stories/" in url.lowercase()
        return EngineError(if (story) ErrorCode.WITHHELD_STORY else ErrorCode.WITHHELD_POST, platform, e.detail)
    }

    /** The saved cookies of the link's account as a cookie file, or null. */
    fun session(platform: Platform): String? = if (platform.hasAccount) vault.load(platform)?.cookies else null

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
        // Stories have no title; yt-dlp calls them all "video".
        val user = post.info.storyOf ?: return post
        return Post(post.info.copy(title = storyTitle(user), channel = user), post.entries, post.audio, post.players)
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
}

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
