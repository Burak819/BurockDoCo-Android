package com.burock.doco

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File

enum class Job(val title: String, val needsLink: Boolean = false) {
    DIAGNOSE("Sürümler"),
    UPDATE("yt-dlp güncelle"),
    COMPARE("Format karşılaştır", true),
    VIDEO("1080p indir", true),
    AUDIO("MP3 indir", true),
    INSTAGRAM("Instagram indir", true),
    TO_MP3("Video → MP3"),
    REMUX("Remux"),
    WHATSAPP("WhatsApp'a çevir"),
    LONG("Uzun indirme", true),
}

/** Every trial; runs on the service thread and reports into [AppLog]. */
class Jobs(private val context: Context, private val tools: Toolbox, private val progress: (Int) -> Unit) {
    /** Last 1080p download, kept as input for the conversion trials. */
    private val sample = File(context.filesDir, "sample.mp4")
    private val work = File(context.cacheDir, "work")

    fun run(job: Job, link: String?) {
        val url = link.orEmpty()
        require(!job.needsLink || url.isNotEmpty()) { "Önce bir link yaz" }
        work.deleteRecursively()
        work.mkdirs()
        try {
            when (job) {
                Job.DIAGNOSE -> diagnose()
                Job.UPDATE -> update()
                Job.COMPARE -> compare(url)
                Job.VIDEO -> {
                    val file = download(url, *VIDEO_1080)
                    file.copyTo(sample, overwrite = true)
                    save(file)
                }
                Job.AUDIO -> save(download(url, "-x", "--audio-format", "mp3", "--audio-quality", "0"))
                Job.INSTAGRAM -> instagram(url)
                Job.TO_MP3 -> convert("mp3", "-vn", "-c:a", "libmp3lame", "-q:a", "2")
                Job.REMUX -> convert("mkv", "-map", "0", "-c", "copy")
                Job.WHATSAPP -> whatsApp()
                Job.LONG -> download(url, *VIDEO_1080, "--limit-rate", "700K")
            }
        } finally {
            work.deleteRecursively()
        }
    }

    private fun version() = tools.ytDlp("--version").let { "${it.output.trim()} (${it.millis} ms)" }

    private fun diagnose() {
        val python = tools.python("import sys, gallery_dl; print(sys.version.split()[0], '| gallery-dl', gallery_dl.__version__)")
        AppLog.add("Python ${python.output.trim()} (${python.millis} ms)")
        AppLog.add("yt-dlp ${version()}")
        tools.ytDlp("-v").output.lines()
            .filter { line -> listOf("Optional libraries", "JS runtimes", "exe versions").any { it in line } }
            .forEach { AppLog.add(it) }
        AppLog.add(tools.ffmpeg("-version").output.lines().first())
    }

    private fun update() {
        AppLog.add("Önce: yt-dlp ${version()}")
        val status = YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
        AppLog.add("Güncelleme: $status")
        AppLog.add("Sonra: yt-dlp ${version()}")
    }

    private fun compare(url: String) {
        for (withJs in listOf(false, true)) {
            val name = if (withJs) "motorlu" else "motorsuz"
            val result = tools.ytDlp("-F", "--no-playlist", "-v", url, withJs = withJs)
            File(context.filesDir, "formats-$name.txt").writeText(Redactor.clean(result.output))
            val found = readFormats(result.output)
            AppLog.add("[$name] ${result.millis} ms, çıkış ${result.exitCode}, video ${found.video.size}, ses ${found.audio.size}")
            AppLog.add("[$name] yükseklikler: ${found.heights.joinToString()}")
            AppLog.add("[$name] ses: ${found.audio.joinToString()}")
            result.output.lines().filter { it.startsWith("WARNING") || it.startsWith("ERROR") }
                .forEach { AppLog.add("[$name] $it") }
        }
    }

    private fun download(url: String, vararg args: String): File {
        val result = tools.ytDlp(
            "--newline", "--no-playlist", "--no-mtime", "-o", "$work/%(title).80B [%(id)s].%(ext)s", *args, url,
            onLine = ::showLine,
        )
        val file = work.listFiles()?.filter { it.extension != "part" }?.maxByOrNull { it.length() }
        check(result.exitCode == 0 && file != null) { "yt-dlp çıkış kodu ${result.exitCode}" }
        AppLog.add("İndi: ${file.name}, ${file.length() / 1024} KB, ${result.millis} ms")
        AppLog.add("İçerik: ${tools.describe(file)}")
        return file
    }

    private fun instagram(url: String) {
        val cookies = CookieVault(context).load()
        AppLog.add(if (cookies == null) "Instagram: giriş yok, girişsiz deneniyor" else "Instagram: kayıtlı oturum kullanılıyor")
        val expires = System.currentTimeMillis() / 1000 + 30L * 24 * 3600
        val result = tools.galleryDl(
            "-D", "$work", "-f", "{username}_{media_id}.{extension}", url,
            cookies = cookies?.let { netscapeCookies(it, expires) }, onLine = ::showLine,
        )
        val files = work.walk().filter { it.isFile && it.extension != "part" }.sortedBy { it.name }.toList()
        AppLog.add("gallery-dl: çıkış ${result.exitCode}, ${files.size} dosya, ${result.millis} ms")
        files.forEach(::save)
        check(files.isNotEmpty()) { "Dosya inmedi" }
    }

    private fun convert(extension: String, vararg args: String) {
        check(sample.exists()) { "Önce \"1080p indir\" denemesini çalıştır" }
        val out = File(work, "deneme-${System.currentTimeMillis()}.$extension")
        val total = tools.seconds(sample)
        val result = tools.ffmpeg("-progress", "pipe:1", "-i", "$sample", *args, "$out", onLine = { line ->
            val done = line.substringAfter("out_time_us=", "").toLongOrNull()
            if (done != null && total > 0) progress((done / 10_000 / total).toInt().coerceIn(0, 100))
        })
        check(result.exitCode == 0) {
            val reasons = result.output.lines().filter { Regex("(?i)error|failed|invalid").containsMatchIn(it) }
            "ffmpeg çıkış ${result.exitCode}: ${reasons.take(3).joinToString(" / ")}"
        }
        AppLog.add("ffmpeg .$extension: ${result.millis} ms (kaynak $total sn), ${out.length() / 1024} KB")
        AppLog.add("İçerik: ${tools.describe(out)}")
        save(out)
    }

    private fun whatsApp() {
        val scale = "scale='if(gt(iw,ih),min(1920,iw),min(1080,iw))':'if(gt(iw,ih),min(1080,ih),min(1920,ih))'" +
            ":force_original_aspect_ratio=decrease:force_divisible_by=2"
        val audio = arrayOf("-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart")
        AppLog.add("İşlemciyle (libx264):")
        convert("mp4", "-vf", scale, "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p", *audio)
        AppLog.add("Video çipiyle (h264_mediacodec):")
        runCatching { convert("mp4", "-vf", "$scale,format=nv12", "-c:v", "h264_mediacodec", "-b:v", "5M", *audio) }
            .onFailure { AppLog.add("Çip ile çeviri olmadı: ${it.message}") }
    }

    private fun save(file: File) = AppLog.add("Kaydedildi: ${MediaSaver.save(context, file)}")

    private fun showLine(line: String) {
        val percent = Regex("""^\[download]\s+([\d.]+)%""").find(line)
        if (percent != null) progress(percent.groupValues[1].toDouble().toInt())
        // gallery-dl prints one path per file; the app logs what it saves itself.
        else if (line.isNotBlank() && !line.startsWith(work.path) && !line.startsWith("# ")) AppLog.add(line)
    }

    private companion object {
        /**
         * "res" looks at the shorter side, so upright 1080x1920 videos count as 1080p too. The width limit
         * stops ultra-wide 1440p videos (2560x1072) from slipping through as 1080p.
         */
        val VIDEO_1080 = arrayOf(
            "-f", "bv*[width<=1920][ext=mp4]+ba[ext=m4a]/bv*[width<=1920]+ba/b", "-S", "res:1080",
            "--merge-output-format", "mp4",
        )
    }
}
