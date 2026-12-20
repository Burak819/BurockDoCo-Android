package com.burock.doco

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.util.zip.ZipInputStream

/** Starts the bundled programs: Python (yt-dlp, gallery-dl), ffmpeg and QuickJS. */
class Toolbox(private val context: Context) {
    class Result(val exitCode: Int, val output: String, val millis: Long)

    private val bin = File(context.applicationInfo.nativeLibraryDir)
    private val base = File(context.noBackupFilesDir, YoutubeDL.baseName)
    private val packages = File(base, "packages")
    private val ytDlp = File(base, "${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")
    private val site = File(context.noBackupFilesDir, "site")
    private val home = File(context.noBackupFilesDir, "home").apply { mkdirs() }
    private val quickJs = File(bin, "libqjs.so")
    private val ffmpeg = File(bin, "libffmpeg.so")
    private val ffprobe = File(bin, "libffprobe.so")
    private val python = File(bin, "libpython.so")

    @Volatile
    private var process: Process? = null

    /** Unpacks everything on first start; later calls return quickly. */
    fun prepare() = synchronized(Toolbox::class.java) {
        YoutubeDL.init(context)
        FFmpeg.init(context)
        unpackWheels()
    }

    private fun unpackWheels() {
        val names = context.assets.list("wheels")!!.sorted()
        val stamp = File(site, ".wheels")
        if (stamp.exists() && stamp.readText() == names.joinToString()) return
        site.deleteRecursively()
        names.forEach { name ->
            ZipInputStream(context.assets.open("wheels/$name").buffered()).use { zip ->
                generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                    val target = File(site, entry.name)
                    check(target.canonicalPath.startsWith(site.canonicalPath + File.separator))
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        stamp.writeText(names.joinToString())
    }

    /** [withJs] false leaves yt-dlp without any JavaScript engine, for the comparison. */
    fun ytDlp(vararg args: String, withJs: Boolean = true, onLine: (String) -> Unit = {}): Result {
        val js = if (withJs) listOf("--js-runtimes", "quickjs:$quickJs") else listOf("--no-js-runtimes")
        return run(
            listOf("$python", "$ytDlp", "--ffmpeg-location", "$ffmpeg", "--cache-dir", "$home/yt-dlp-cache") + js + args,
            onLine = onLine,
        )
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

    fun seconds(file: File): Double = probe(file, "format=duration").substringAfter('|').toDoubleOrNull() ?: 0.0

    private fun probe(file: File, entries: String) =
        run(listOf("$ffprobe", "-v", "error", "-show_entries", entries, "-of", "compact=nk=1", "$file")).output.trim()

    fun stop() {
        process?.destroy()
    }

    private fun run(command: List<String>, stdin: String? = null, onLine: (String) -> Unit = {}): Result {
        val start = System.nanoTime()
        val builder = ProcessBuilder(command).redirectErrorStream(true).directory(home)
        builder.environment().apply {
            put("LD_LIBRARY_PATH", "$packages/python/usr/lib:$packages/ffmpeg/usr/lib")
            put("SSL_CERT_FILE", "$packages/python/usr/etc/tls/cert.pem")
            put("PYTHONHOME", "$packages/python/usr")
            // gallery-dl hands some videos to yt-dlp, so it must be importable too.
            put("PYTHONPATH", "$site:$ytDlp")
            put("PYTHONIOENCODING", "utf-8")
            put("PATH", "${System.getenv("PATH")}:$bin")
            put("HOME", "$home")
            put("TMPDIR", "${context.cacheDir}")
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
