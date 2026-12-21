package com.burock.doco.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import com.burock.doco.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Lies on the main branch of the download repository. "releases/latest" there belongs to the Windows app. */
private const val LIST = "https://raw.githubusercontent.com/Burak819/BurockDoCo-Download/main/android-latest.json"

/** Updates come from nowhere else. */
private const val FILES = "https://github.com/Burak819/BurockDoCo-Download/releases/download/"

/** SHA-256 of the certificate every release is signed with, see "Signing key" in RELEASING.md. */
private const val CERTIFICATE = "b614d69c7a0c456323d044a058d20eeac33f04da0fd6922523876618f551c441"

private const val MAX_LIST = 64 * 1024
private const val MAX_APK = 500_000_000L

/** What android-latest.json says about the newest version. */
data class AppRelease(val version: String, val code: Long, val url: String, val size: Long, val sha256: String, val notes: Map<String, String>) {
    /** "What's new" in [language], or in English. */
    fun notesIn(language: String) = notes[language] ?: notes["en"].orEmpty()

    companion object {
        /** Throws if anything is missing or not as it must be. */
        fun parse(text: String): AppRelease = JSONObject(text).run {
            val notes = child("notes")
            AppRelease(
                getString("version"), getLong("versionCode"), getString("url"), getLong("size"), getString("sha256").lowercase(),
                listOf("tr", "en").mapNotNull { language -> notes?.text(language)?.let { language to it } }.toMap(),
            )
        }.also {
            require(Regex("""\d+(\.\d+){1,3}""").matches(it.version)) { "bad version" }
            require(it.url.startsWith(FILES) && ".." !in it.url) { "bad address" }
            require(it.size in 1..MAX_APK) { "bad size" }
            require(Regex("[0-9a-f]{64}").matches(it.sha256)) { "bad SHA-256" }
        }
    }
}

enum class UpdatePhase { IDLE, CHECKING, DOWNLOADING, READY, FAILED }

enum class UpdateProblem(@StringRes val text: Int) {
    NETWORK(R.string.update_err_network), NOT_VERIFIED(R.string.update_err_not_verified), DISK(R.string.err_disk_full)
}

data class AppUpdate(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    /** A version newer than this one. */
    val next: AppRelease? = null,
    val percent: Int = 0,
    /** Why the last download failed. */
    val problem: UpdateProblem? = null,
    /** How the last look for a new version went; null if there was none since the app was started. */
    val checked: Boolean? = null,
    /** "Later": no band until the app is started again. */
    val hidden: Boolean = false,
)

/**
 * Updates of the app itself. An APK is only handed to Android's installer if its SHA-256 is the published one and it
 * is signed with the certificate named above; Android then checks the signature once more by itself.
 */
class AppUpdater(private val context: Context) {
    private val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, FOLDER)
    private val installed = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    private val checking = Mutex()

    @Volatile
    private var download = StopSignal()

    /** False for debug builds and copies somebody else has built: Android would refuse to put a release over them. */
    val supported = certificatesOf(installed) == setOf(CERTIFICATE)

    private val state = MutableStateFlow(AppUpdate(next = saved()?.takeIf { it.isNewer }))
    val status: StateFlow<AppUpdate> = state

    private val newsState = MutableStateFlow<AppRelease?>(null)

    /** The version on the phone, after an update and until the user has seen what is new. */
    val news: StateFlow<AppRelease?> = newsState

    init {
        // A first install is no news.
        if (!prefs.contains(SEEN)) newsSeen()
        showNews(saved())
    }

    private val AppRelease.isNewer get() = supported && code > installed.longVersionCode

    /** The list as it was at the last look. */
    private fun saved() = prefs.getString(LATEST, null)?.let { runCatching { AppRelease.parse(it) }.getOrNull() }

    private fun showNews(release: AppRelease?) {
        if (release?.code == installed.longVersionCode && prefs.getLong(SEEN, 0) < release.code) newsState.value = release
    }

    fun newsSeen() {
        prefs.edit { putLong(SEEN, installed.longVersionCode) }
        newsState.value = null
    }

    /** Looks for a newer version, by itself at most once a day. Blocks; call it off the main thread. */
    fun check(force: Boolean, now: Long = System.currentTimeMillis()) {
        if (!supported || !force && !isDaySince(prefs.getLong(CHECKED, 0), now) || !checking.tryLock()) return
        try {
            val before = synchronized(this) {
                val now = state.value
                if (now.phase != UpdatePhase.IDLE && now.phase != UpdatePhase.FAILED) return
                state.value = now.copy(phase = UpdatePhase.CHECKING)
                now
            }
            prefs.edit { putLong(CHECKED, now) }
            val newest = runCatching(::fetchList).onFailure { AppLog.add("App update: the list could not be read: $it") }
            synchronized(this) {
                // "Later" may have been pressed in the meantime.
                val hidden = state.value.hidden
                state.value = newest.fold(
                    { AppUpdate(next = it.takeIf { release -> release.isNewer }, checked = true, hidden = hidden && !force) },
                    { AppUpdate(next = before.next, checked = false, hidden = hidden) },
                )
            }
        } finally {
            checking.unlock()
        }
    }

    private fun fetchList(): AppRelease {
        val text = open(LIST).use { it.readUpTo(MAX_LIST) }.decodeToString()
        val release = AppRelease.parse(text)
        prefs.edit { putString(LATEST, text) }
        showNews(release)
        AppLog.add("App update: newest is ${release.version} (${release.code}), installed ${installed.longVersionCode}")
        return release
    }

    /** Downloads and checks the new version. Blocks; call it off the main thread. */
    fun start() {
        val mine = StopSignal()
        val before = synchronized(this) {
            val now = state.value
            if (now.phase != UpdatePhase.IDLE && now.phase != UpdatePhase.FAILED || now.next == null) return
            download = mine
            state.value = now.copy(phase = UpdatePhase.DOWNLOADING, percent = 0, problem = null, hidden = false)
            now
        }
        // After a cancel or a second start this one has nothing to say any more.
        fun say(change: AppUpdate.() -> AppUpdate) = synchronized(this) { if (download === mine && !mine.stopped) state.value = state.value.change() }
        val problem = try {
            // The published file may have been replaced since it failed.
            val release = if (before.phase == UpdatePhase.FAILED) fetchList() else before.next!!
            if (!release.isNewer) return say { AppUpdate(checked = true) }
            say { copy(next = release) }
            val apk = apkOf(release)
            if (problemWith(apk, release) != null) {
                fetch(release, apk, mine) { percent -> say { copy(percent = percent) } }
                problemWith(apk, release)?.let {
                    apk.delete()
                    throw NotVerified(it)
                }
            }
            AppLog.add("App update: ${release.version} is verified")
            return say { copy(phase = UpdatePhase.READY) }
        } catch (_: Stopped) {
            return
        } catch (e: Exception) {
            AppLog.add("App update failed: $e")
            when {
                e is NotVerified || e !is IOException -> UpdateProblem.NOT_VERIFIED
                "ENOSPC" in e.message.orEmpty() -> UpdateProblem.DISK
                else -> UpdateProblem.NETWORK
            }
        }
        say { copy(phase = UpdatePhase.FAILED, problem = problem) }
    }

    private class NotVerified(message: String) : Exception(message)

    fun cancel() = synchronized(this) {
        download.stop()
        // A look for a new version ends by itself.
        if (state.value.phase != UpdatePhase.CHECKING) state.value = state.value.copy(phase = UpdatePhase.IDLE, problem = null)
    }

    /** No band until the app is started again, unless the update is started from the settings. */
    fun later() = synchronized(this) {
        cancel()
        state.value = state.value.copy(hidden = true)
    }

    /** Removes downloaded versions that are of no use any more. */
    fun cleanUp() {
        val wanted = state.value.next?.let(::apkOf)
        folder.listFiles().orEmpty().filter { it != wanted }.forEach { it.delete() }
    }

    private fun apkOf(release: AppRelease) = File(folder, "update-${release.code}.apk")

    private fun fetch(release: AppRelease, target: File, stop: StopSignal, onPercent: (Int) -> Unit) {
        folder.mkdirs()
        val part = File.createTempFile("download-", ".part", folder)
        try {
            open(release.url).use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        stop.check()
                        val count = input.read(buffer)
                        if (count < 0) break
                        done += count
                        if (done > release.size) throw NotVerified("larger than announced")
                        output.write(buffer, 0, count)
                        onPercent((done * 100 / release.size).toInt())
                    }
                }
            }
            if (!part.renameTo(target)) throw IOException("could not rename the download")
        } finally {
            part.delete()
        }
    }

    /** Null if [apk] is what was announced, otherwise what is wrong with it. */
    private fun problemWith(apk: File, release: AppRelease): String? {
        if (!apk.exists()) return "not there"
        if (sha256(apk) != release.sha256) return "the SHA-256 differs"
        // Android 10 fills in the certificates only for the older flag.
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        val info = context.packageManager.getPackageArchiveInfo(apk.path, flags) ?: return "no APK"
        return when {
            info.packageName != context.packageName -> "another app"
            info.longVersionCode != release.code -> "another version"
            certificatesOf(info) != setOf(CERTIFICATE) -> "signed with another key"
            else -> null
        }
    }

    private fun certificatesOf(info: PackageInfo): Set<String> {
        @Suppress("DEPRECATION")
        val signatures = info.signingInfo?.apkContentsSigners ?: info.signatures
        return signatures.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()
    }

    // ------------------------------------------------------------------ handing over to Android

    /** The user lets this app open Android's installer. */
    fun mayInstall() = context.packageManager.canRequestPackageInstalls()

    /** The page with that switch. */
    fun openPermission(activity: Context) = runCatching {
        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
    }.onFailure { AppLog.add("The page for installing apps did not open: $it") }.isSuccess

    /** Opens Android's installer with the verified file, which is checked once more. */
    suspend fun install(activity: Context) {
        val release = state.value.takeIf { it.phase == UpdatePhase.READY }?.next ?: return
        val problem = withContext(Dispatchers.IO) { problemWith(apkOf(release), release) }
        if (problem != null) {
            AppLog.add("App update failed: $problem")
            state.value = state.value.copy(phase = UpdatePhase.FAILED, problem = UpdateProblem.NOT_VERIFIED)
            return
        }
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.update", apkOf(release))
        AppLog.add("App update: opening Android's installer for ${release.version}")
        runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { AppLog.add("Android's installer did not open: $it") }
    }

    private fun open(url: String): InputStream {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.useCaches = false
        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        return connection.inputStream
    }

    companion object {
        /** Where the APK of this version can be downloaded by hand. */
        const val PAGE = "https://github.com/Burak819/BurockDoCo-Download#readme"

        /** Also in res/xml/update_files.xml. */
        private const val FOLDER = "update"
        private const val APK_TYPE = "application/vnd.android.package-archive"
        private const val LATEST = "latest"
        private const val CHECKED = "checked"
        private const val SEEN = "seen"
    }
}

private fun InputStream.readUpTo(limit: Int): ByteArray {
    val bytes = ByteArrayOutputStream()
    val part = ByteArray(8192)
    while (true) {
        val count = read(part)
        if (count < 0) return bytes.toByteArray()
        bytes.write(part, 0, count)
        if (bytes.size() > limit) throw IOException("longer than expected")
    }
}

internal fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

internal fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val part = ByteArray(1 shl 16)
        while (true) {
            val count = input.read(part)
            if (count < 0) break
            digest.update(part, 0, count)
        }
    }
    return hex(digest.digest())
}

private const val DAY = 24 * 3600 * 1000L

/** For everything the app looks up by itself at most once a day. A clock that was set back counts as "yes". */
internal fun isDaySince(last: Long, now: Long) = now - last !in 0 until DAY
