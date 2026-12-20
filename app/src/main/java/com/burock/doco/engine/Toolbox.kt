package com.burock.doco.engine

import android.content.Context
import com.deniscerri.ytdl.python.library.R as PythonR
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipInputStream

/** Starts the bundled programs: Python (yt-dlp, gallery-dl), ffmpeg and QuickJS. */
class Toolbox(private val context: Context) {
    class Result(val exitCode: Int, val output: String, val millis: Long)

    private val bin = File(context.applicationInfo.nativeLibraryDir)
    private val base = File(context.noBackupFilesDir, "tools")
    private val pythonHome = File(base, "python/usr")
    private val ytDlp = File(base, "yt-dlp")
    private val site = File(context.noBackupFilesDir, "site")
    private val home = File(context.noBackupFilesDir, "home").apply { mkdirs() }
    /** Runs QuickJS-ng and falls back to the older QuickJS, see src/main/js-engine/run.sh. */
    private val jsEngine = File(bin, "libqjs-run.so")
    private val jsFallback = File(context.cacheDir, "js-engine-fallback.txt")
    /** Survives app updates and Android's "clear cache". */
    private val ytDlpCache = File(home, "yt-dlp-cache")
    private val players = PlayerCache(ytDlpCache, File(context.cacheDir, "player-cache.txt"), AppLog::add)
    /** Starts [ytDlp] with its player cache switched on. */
    private val ytDlpStart = File(site, "doco_yt_dlp.py")
    private val ffmpeg = File(bin, "libffmpeg.so")
    private val ffprobe = File(bin, "libffprobe.so")
    private val python = File(bin, "libpython.so")

    @Volatile
    private var process: Process? = null

    @Volatile
    private var stopped = false

    /** Unpacks everything after an install or update; later calls return quickly. */
    fun prepare() = synchronized(Toolbox::class.java) {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val stamp = File(base, ".installed")
        if (stamp.exists() && stamp.readText() == installed) return@synchronized
        File(base, "python").deleteRecursively()
        site.deleteRecursively()
        unzip(File(bin, "libpython.zip.so").inputStream(), File(base, "python"))
        context.assets.list("wheels")!!.forEach { unzip(context.assets.open("wheels/$it"), site) }
        context.assets.open("python/${ytDlpStart.name}").use { it.copyInto(ytDlpStart) }
        // A yt-dlp updated inside the app is newer than the packaged one, so it stays.
        if (!ytDlp.exists()) context.resources.openRawResource(PythonR.raw.ytdlp).use { it.copyInto(ytDlp) }
        stamp.writeText(installed)
    }

    private fun unzip(source: InputStream, folder: File) = ZipInputStream(source.buffered()).use { zip ->
        generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
            val target = File(folder, entry.name)
            check(target.canonicalPath.startsWith(folder.canonicalPath + File.separator))
            zip.copyInto(target)
        }
    }

    private fun InputStream.copyInto(target: File) {
        target.parentFile!!.mkdirs()
        target.outputStream().use { copyTo(it) }
    }

    /** Fetches the latest official yt-dlp and checks it against the published SHA-256. False if already current. */
    fun updateYtDlp(): Boolean {
        val release = "https://github.com/yt-dlp/yt-dlp/releases/latest/download"
        val expected = URL("$release/SHA2-256SUMS").readText().lines()
            .single { it.endsWith("  yt-dlp") }.substringBefore(' ')
        if (sha256(ytDlp) == expected) return false
        val fresh = File(base, "yt-dlp.new")
        URL("$release/yt-dlp").openStream().use { it.copyInto(fresh) }
        check(sha256(fresh) == expected) { "İndirilen yt-dlp doğrulanamadı" }
        check(fresh.renameTo(ytDlp)) { "Yeni yt-dlp yerine konamadı" }
        // The new version may prepare players differently.
        players.clear()
        ytDlp("--version")
        if (players.isOn) AppLog.add("Oynatıcı önbelleği yeni yt-dlp ile çalışıyor")
        return true
    }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        .joinToString("") { "%02x".format(it) }

    /** [withJs] false leaves yt-dlp without any JavaScript engine, for the comparison. */
    fun ytDlp(vararg args: String, withJs: Boolean = true, onLine: (String) -> Unit = {}): Result {
        val js = if (withJs) listOf("--js-runtimes", "quickjs:$jsEngine") else listOf("--no-js-runtimes")
        stopped = false
        return players.use({ stopped }) { cache ->
            jsFallback.delete()
            val cacheArgs = if (cache) listOf("--cache-dir", "$ytDlpCache") else listOf("--no-cache-dir")
            val result = run(
                listOf("$python", "$ytDlpStart", "--ffmpeg-location", "$ffmpeg") + cacheArgs + js + args,
                onLine = onLine,
            )
            if (jsFallback.exists()) AppLog.add("QuickJS-ng çalışmadı, eski QuickJS kullanıldı (${jsFallback.readText().trim()})")
            result
        }
    }

    /** Cookies go in through stdin, so they never exist as a readable file. */
    fun galleryDl(vararg args: String, cookies: String? = null, onLine: (String) -> Unit = {}): Result {
        val cookieArgs = if (cookies == null) emptyList() else listOf("--cookies", "/dev/stdin")
        return run(
            listOf(
                "$python", "-m", "gallery_dl", "--config-ignore",
                "-o", "cookies-update=false", "-o", "cache.file=null",
                "-o", "downloader.ytdl.raw-options={\"ffmpeg_location\": \"$ffmpeg\"}",
            ) + cookieArgs + args,
            stdin = cookies, onLine = onLine,
        )
    }

    fun python(code: String): Result = run(listOf("$python", "-c", code))

    fun ffmpeg(vararg args: String, onLine: (String) -> Unit = {}): Result =
        run(listOf("$ffmpeg", "-hide_banner", "-nostdin", "-y", *args), onLine = onLine)

    /** One line per stream plus one for the container. */
    fun describe(file: File): String = probe(
        file, "stream=codec_name,width,height,avg_frame_rate:format=format_name,duration,bit_rate",
    ).replace("\n", " / ")

    /**
     * Galleries sort by the date inside a video, so an old post would land far down. If [file] carries one,
     * writes a copy dated now to [target], without re-encoding. False if [file] should be kept as it is.
     */
    fun dateNow(file: File, target: File): Boolean {
        val isVideo = file.extension.lowercase() in setOf("mp4", "mov", "m4v", "mkv", "webm")
        if (!isVideo || probe(file, "format_tags=creation_time").isEmpty()) return false
        val now = "creation_time=${Instant.now()}"
        val result = ffmpeg("-i", "$file", "-map", "0", "-c", "copy", "-metadata", now, "-metadata:s", now, "$target")
        // The date only affects sorting, so a failure must not cost the download.
        if (result.exitCode != 0) AppLog.add("Video tarihi değiştirilemedi (ffmpeg ${result.exitCode}), olduğu gibi kaydediliyor")
        return result.exitCode == 0
    }

    fun seconds(file: File): Double = probe(file, "format=duration").substringAfter('|').toDoubleOrNull() ?: 0.0

    private fun probe(file: File, entries: String) =
        run(listOf("$ffprobe", "-v", "error", "-show_entries", entries, "-of", "compact=nk=1", "$file")).output.trim()

    fun stop() {
        stopped = true
        process?.destroy()
    }

    private fun run(command: List<String>, stdin: String? = null, onLine: (String) -> Unit = {}): Result {
        val start = System.nanoTime()
        val builder = ProcessBuilder(command).redirectErrorStream(true).directory(home)
        builder.environment().apply {
            put("LD_LIBRARY_PATH", "$bin")
            put("SSL_CERT_FILE", "$pythonHome/etc/tls/cert.pem")
            put("PYTHONHOME", "$pythonHome")
            // gallery-dl hands some videos to yt-dlp, so it must be importable too.
            put("PYTHONPATH", "$site:$ytDlp")
            put("PYTHONIOENCODING", "utf-8")
            put("PATH", "${System.getenv("PATH")}:$bin")
            put("HOME", "$home")
            put("TMPDIR", "${context.cacheDir}")
            put("DOCO_JS_FALLBACK", "$jsFallback")
            put("DOCO_PLAYER_CACHE", "${players.report}")
        }
        val started = builder.start()
        process = started
        started.outputStream.use { out -> stdin?.let { out.write(it.toByteArray()) } }
        val output = StringBuilder()
        started.inputStream.bufferedReader().forEachLine {
            output.append(it).append('\n')
            onLine(it)
        }
        val exit = started.waitFor()
        process = null
        return Result(exit, output.toString(), (System.nanoTime() - start) / 1_000_000)
    }
}
