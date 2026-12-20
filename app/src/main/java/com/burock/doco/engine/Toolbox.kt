package com.burock.doco.engine

import android.content.Context
import com.deniscerri.ytdl.python.library.R as PythonR
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/** Starts the bundled programs: Python (yt-dlp, gallery-dl), ffmpeg and QuickJS. Several may run at once. */
class Toolbox(private val context: Context) {
    /** [output] is what the program printed, [errors] its separate stream for warnings and errors. */
    class Result(val exitCode: Int, val output: String, val errors: String)

    private val bin = File(context.applicationInfo.nativeLibraryDir)
    private val base = File(context.noBackupFilesDir, "tools")
    private val pythonHome = File(base, "python/usr")
    private val site = File(context.noBackupFilesDir, "site")
    private val home = File(context.noBackupFilesDir, "home").apply { mkdirs() }
    private val reports = File(context.cacheDir, "reports")

    /** Runs QuickJS-ng and falls back to the older QuickJS, see src/main/js-engine/run.sh. */
    private val jsEngine = File(bin, "libqjs-run.so")

    /** Survives app updates and Android's "clear cache". */
    private val ytDlpCache = File(home, "yt-dlp-cache")
    val players = PlayerCache(ytDlpCache, AppLog::add)

    /** Starts yt-dlp with its player cache switched on. */
    private val ytDlpStart = File(site, "doco_yt_dlp.py")
    private val ffmpeg = File(bin, "libffmpeg.so")
    private val ffprobe = File(bin, "libffprobe.so")
    private val python = File(bin, "libpython.so")

    val ytDlpFiles = YtDlpFiles(File(base, "yt-dlp-versions"))

    @Volatile
    private var ready = false

    /** Unpacks everything after an install or update; later calls return at once. */
    @Synchronized
    fun prepare() {
        if (ready) return
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val stamp = File(base, ".installed")
        if (!stamp.exists() || stamp.readText() != installed || ytDlpFiles.current() == null) {
            File(base, "python").deleteRecursively()
            site.deleteRecursively()
            unzip(File(bin, "libpython.zip.so").inputStream(), File(base, "python"))
            context.assets.list("wheels")!!.forEach { unzip(context.assets.open("wheels/$it"), site) }
            context.assets.open("python/${ytDlpStart.name}").use { it.copyInto(ytDlpStart) }
            // The build puts the latest one here; an even newer one that the app fetched itself stays.
            val packaged = File(base, "yt-dlp.packaged")
            context.resources.openRawResource(PythonR.raw.ytdlp).use { it.copyInto(packaged) }
            ytDlpFiles.add(packaged)
            stamp.writeText(installed)
        }
        // Nothing runs yet, so nobody uses the older ones any more.
        ytDlpFiles.deleteOld()
        ready = true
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

    /** The folder is in the cache, which Android may empty at any time. */
    private fun report(name: String) = File.createTempFile("report-$name-", ".txt", reports.apply { mkdirs() })

    /**
     * Reads or downloads a video. [cookies] (Netscape format) go in through stdin, so they never exist as a readable
     * file. The result tells which cached players were used.
     */
    fun ytDlp(
        args: List<String>, stop: StopSignal, cookies: String? = null, keepOutput: Boolean = true, onLine: (String) -> Unit = {},
    ): PlayerCache.Outcome {
        prepare()
        val file = ytDlpFiles.current() ?: throw EngineError(ErrorCode.INTERNAL, detail = "no yt-dlp")
        val playerReport = report("players")
        val jsReport = report("js")
        try {
            return players.use(playerReport, { stop.stopped }) { cache ->
                val result = run(
                    listOf("$python", "$ytDlpStart", "--ignore-config", "--ffmpeg-location", "$ffmpeg") +
                        (if (cache) listOf("--cache-dir", "$ytDlpCache") else listOf("--no-cache-dir")) +
                        listOf("--js-runtimes", "quickjs:$jsEngine") + args,
                    stop, stdin = cookies, ytDlp = file, keepOutput = keepOutput, onLine = onLine,
                    environment = mapOf(
                        "DOCO_PLAYER_CACHE" to "$playerReport", "DOCO_JS_FALLBACK" to "$jsReport",
                        "DOCO_COOKIES" to if (cookies == null) "" else "stdin",
                    ),
                )
                if (jsReport.length() > 0) {
                    AppLog.add("QuickJS-ng did not work, the older QuickJS was used (${jsReport.readText().trim()})")
                    jsReport.writeText("")
                }
                result
            }
        } finally {
            playerReport.delete()
            jsReport.delete()
        }
    }

    /** True if the script engine for YouTube's players starts here. */
    fun jsEngineStarts(): Boolean = run(listOf("$jsEngine", "--help"), StopSignal(), timeoutSeconds = 20).output.isNotBlank()

    /** True if [file] is a yt-dlp that starts here. */
    fun starts(file: File): Boolean =
        run(listOf("$python", "$ytDlpStart", "--ignore-config", "--version"), StopSignal(), ytDlp = file, timeoutSeconds = 60)
            .let { it.exitCode == 0 && it.output.isNotBlank() }

    fun galleryDl(
        args: List<String>, stop: StopSignal, cookies: String? = null, timeoutSeconds: Long? = null, onLine: (String) -> Unit = {},
    ): Result {
        prepare()
        return run(
            listOf(
                "$python", "-m", "gallery_dl", "--config-ignore", "-o", "cookies-update=false", "-o", "cache.file=null",
                "-o", "downloader.ytdl.raw-options={\"ffmpeg_location\": \"$ffmpeg\"}",
            ) + (if (cookies == null) emptyList() else listOf("--cookies", "/dev/stdin")) + args,
            stop, stdin = cookies, ytDlp = ytDlpFiles.current(), timeoutSeconds = timeoutSeconds, onLine = onLine,
        )
    }

    fun ffmpeg(args: List<String>, stop: StopSignal, onLine: (String) -> Unit): Result =
        run(listOf("$ffmpeg") + args, stop, keepOutput = false, onLine = onLine)

    fun ffprobe(args: List<String>, stop: StopSignal): Result = run(listOf("$ffprobe") + args, stop)

    fun probe(file: File, stop: StopSignal): Probe {
        val result = ffprobe(PROBE_ARGS + "$file", stop)
        if (result.exitCode != 0) throw EngineError(ErrorCode.CONVERT_FAILED, detail = result.errors)
        return parseProbe(result.output)
    }

    /** Throws [Stopped] if [stop] ended the program. */
    private fun run(
        command: List<String>, stop: StopSignal, stdin: String? = null, ytDlp: File? = null, timeoutSeconds: Long? = null,
        environment: Map<String, String> = emptyMap(), keepOutput: Boolean = true, onLine: (String) -> Unit = {},
    ): Result {
        stop.check()
        val builder = ProcessBuilder(command).directory(home)
        builder.environment().apply {
            put("LD_LIBRARY_PATH", "$bin")
            put("SSL_CERT_FILE", "$pythonHome/etc/tls/cert.pem")
            put("PYTHONHOME", "$pythonHome")
            // gallery-dl hands some videos to yt-dlp, so it must be importable too.
            put("PYTHONPATH", listOfNotNull(site, ytDlp).joinToString(":"))
            put("PYTHONIOENCODING", "utf-8")
            put("PATH", "${System.getenv("PATH")}:$bin")
            put("HOME", "$home")
            put("TMPDIR", "${context.cacheDir}")
            putAll(environment)
        }
        val process = builder.start()
        val output = StringBuilder()
        val errors = StringBuffer()
        val exit = stop.whileRunning(process) {
            // Killing a program closes its streams, which the readers may answer with an exception.
            val reader = thread(name = "errors") {
                runCatching { readErrors(process.errorStream, errors) }
            }
            val watchdog = timeoutSeconds?.let {
                thread(name = "timeout", isDaemon = true) {
                    runCatching { if (!process.waitFor(it, TimeUnit.SECONDS)) killTree(process) }
                }
            }
            runCatching { process.outputStream.use { out -> stdin?.let { out.write(it.toByteArray()) } } }
            try {
                process.inputStream.bufferedReader().forEachLine {
                    if (keepOutput) output.append(it).append('\n')
                    onLine(it)
                }
            } catch (_: java.io.IOException) {
                // Killed; the exit code tells.
            }
            process.waitFor().also {
                watchdog?.interrupt()
                // A grandchild that survived could keep the stream open.
                reader.join(2000)
            }
        }
        stop.check()
        return Result(exit, output.toString(), errors.toString())
    }
}

/** Not line by line: yt-dlp writes a "\r" in the middle of its errors, which would count as the end of a line. */
internal fun readErrors(from: InputStream, into: StringBuffer) {
    val reader = from.bufferedReader()
    val part = CharArray(4096)
    while (true) {
        val n = reader.read(part)
        if (n < 0) return
        into.append(part, 0, n)
    }
}
