package com.burock.doco.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * [current] is null while it is being checked; false if the last check failed or is too long ago. While a newer one
 * is being fetched, [next] is its version and [percent] how much of it is there.
 */
data class YtDlpStatus(
    val version: String?, val current: Boolean?, val next: String? = null, val percent: Int? = null,
    /** The version before an update that happened since the app was started. */
    val previous: String? = null,
)

/**
 * Keeps yt-dlp up to date: at the first start of the app and then weekly, quietly in the background. Without
 * internet the version on the phone goes on working, and the next start of the app tries again.
 */
class YtDlpUpdater(context: Context, private val tools: Toolbox) {
    /** Holds the time of the last successful check. */
    private val stamp = File(context.noBackupFilesDir, "yt-dlp-checked.txt")
    private val download = File(context.cacheDir, "yt-dlp.download")
    private val running = Mutex()
    private val state = MutableStateFlow(YtDlpStatus(null, null))
    val status: StateFlow<YtDlpStatus> = state

    /** With [force] also before the week is over. Blocks; call it off the main thread. */
    fun check(force: Boolean, online: Boolean, now: Long = System.currentTimeMillis()) {
        if (!running.tryLock()) return
        try {
            tools.prepare()
            val checked = runCatching { stamp.readText().toLong() }.getOrDefault(0)
            val old = tools.ytDlpFiles.version()
            if (!force && now - checked in 0 until WEEK) {
                state.value = state.value.copy(version = old, current = true)
                return
            }
            state.value = YtDlpStatus(old, null)
            val error = if (online) runCatching(::update).exceptionOrNull() else IOException("no internet")
            if (error == null) stamp.writeText(now.toString()) else AppLog.add("yt-dlp could not be updated: ${error.message ?: error}")
            val new = tools.ytDlpFiles.version()
            state.value = YtDlpStatus(new, error == null, previous = old.takeIf { it != new })
        } finally {
            download.delete()
            running.unlock()
        }
    }

    /** Fetches the latest official yt-dlp and checks it against the published SHA-256. */
    private fun update() {
        val version = latestVersion()
        val expected = String(fetch(version, "SHA2-256SUMS")).lines().single { it.endsWith("  yt-dlp") }.substringBefore(' ')
        if (sha256(tools.ytDlpFiles.current()!!.readBytes()) == expected) return
        state.value = state.value.copy(next = version, percent = 0)
        val bytes = fetch(version, "yt-dlp") { state.value = state.value.copy(percent = it) }
        check(sha256(bytes) == expected) { "the download does not match its checksum" }
        download.writeBytes(bytes)
        check(tools.starts(download)) { "the new version does not start on this phone" }
        tools.ytDlpFiles.add(download)
        // The new version may prepare players differently.
        tools.players.clear()
        AppLog.add("yt-dlp updated to ${tools.ytDlpFiles.version()}")
    }

    /** GitHub's "latest" leads to ".../releases/tag/2026.12.12". */
    private fun latestVersion(): String {
        val connection = open("$RELEASES/latest").apply { instanceFollowRedirects = false }
        try {
            return connection.getHeaderField("Location")?.substringAfter("/tag/", "")?.takeIf { it.isNotEmpty() } ?: error("no release found")
        } finally {
            connection.disconnect()
        }
    }

    private fun fetch(version: String, name: String, onPercent: (Int) -> Unit = {}): ByteArray {
        val connection = open("$RELEASES/download/$version/$name")
        try {
            val size = connection.contentLength
            val bytes = ByteArrayOutputStream()
            val part = ByteArray(1 shl 16)
            connection.inputStream.use { input ->
                while (true) {
                    val count = input.read(part)
                    if (count < 0) break
                    bytes.write(part, 0, count)
                    if (size > 0) onPercent((bytes.size() * 100L / size).toInt())
                }
            }
            return bytes.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val RELEASES = "https://github.com/yt-dlp/yt-dlp/releases"
        const val WEEK = 7 * 24 * 3600 * 1000L
    }
}
