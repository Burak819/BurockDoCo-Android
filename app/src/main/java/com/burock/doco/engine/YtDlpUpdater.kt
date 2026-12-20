package com.burock.doco.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** [current] is null while it is being checked; false if the last check failed or is too long ago. */
data class YtDlpStatus(val version: String?, val current: Boolean?)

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

    /** Blocks; call it off the main thread. */
    fun checkIfDue(now: Long = System.currentTimeMillis()) {
        if (!running.tryLock()) return
        try {
            tools.prepare()
            val checked = runCatching { stamp.readText().toLong() }.getOrDefault(0)
            if (now - checked in 0 until WEEK) {
                state.value = YtDlpStatus(tools.ytDlpFiles.version(), true)
                return
            }
            state.value = YtDlpStatus(tools.ytDlpFiles.version(), null)
            val error = runCatching(::update).exceptionOrNull()
            if (error == null) stamp.writeText(now.toString()) else AppLog.add("yt-dlp could not be updated: ${error.message ?: error}")
            state.value = YtDlpStatus(tools.ytDlpFiles.version(), error == null)
        } finally {
            download.delete()
            running.unlock()
        }
    }

    /** Fetches the latest official yt-dlp and checks it against the published SHA-256. */
    private fun update() {
        val expected = String(fetch("SHA2-256SUMS")).lines().single { it.endsWith("  yt-dlp") }.substringBefore(' ')
        if (sha256(tools.ytDlpFiles.current()!!.readBytes()) == expected) return
        val bytes = fetch("yt-dlp")
        check(sha256(bytes) == expected) { "the download does not match its checksum" }
        download.writeBytes(bytes)
        check(tools.starts(download)) { "the new version does not start on this phone" }
        tools.ytDlpFiles.add(download)
        // The new version may prepare players differently.
        tools.players.clear()
        AppLog.add("yt-dlp updated to ${tools.ytDlpFiles.version()}")
    }

    private fun fetch(name: String): ByteArray {
        val connection = URL("https://github.com/yt-dlp/yt-dlp/releases/latest/download/$name").openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val WEEK = 7 * 24 * 3600 * 1000L
    }
}
