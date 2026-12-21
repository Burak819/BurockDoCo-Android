package com.burock.doco.engine

import android.content.Context
import com.burock.doco.R
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDateTime

/** A finished file in the phone's shared folders. [label] is "1080p", "MP3 · 320" or "JPG", [size] in bytes. */
data class SavedFile(val uri: String, val kind: MediaKind, val label: String, val size: Long = 0)

enum class Step { PREPARING, DOWNLOADING, REPAIRING, CONVERTING, SAVING }

/** How far a download is. [percent] counts over all items; speed in bytes per second, [eta] in seconds. */
data class Progress(val step: Step, val percent: Double? = null, val speed: Double? = null, val eta: Double? = null)

class Finished(val files: List<SavedFile>, val failedItems: Int)

/**
 * One download from link to saved files. Everything lives in [folder], so a later run with the same folder goes on
 * where this one ended: yt-dlp continues its .part files and finished items are not touched again.
 */
class Pipeline(
    private val context: Context, private val tools: Toolbox, private val extractor: Extractor,
    private val request: Request, private val folder: File, private val stop: StopSignal,
    private val onInfo: (MediaInfo) -> Unit, private val onProgress: (Progress) -> Unit,
) {
    /** What one chosen item becomes. [index] is its number in the post, 0 for the post's own sound. */
    private sealed class Task(val index: Int) {
        class Read(val entry: Entry, index: Int, val asGif: Boolean) : Task(index)
        class Gallery(val source: Source.Gallery, index: Int, val isVideo: Boolean, val asGif: Boolean = false) : Task(index)
    }

    private lateinit var tasks: List<Task>
    private lateinit var info: MediaInfo
    private val galleryFolder = File(folder, "gallery")

    /** [known] is an answer the app already has for this link, read moments ago. */
    fun run(known: Post?): Finished {
        tools.prepare()
        folder.mkdirs()
        try {
            return attempt(known ?: read())
        } catch (e: EngineError) {
            // Addresses that no longer work, or a badly solved player: read the link once more.
            if (e.code != ErrorCode.FORBIDDEN && e.code != ErrorCode.FORMAT_UNAVAILABLE) throw extractor.explain(e, request.url)
            AppLog.add("The site refused the download, reading the link again: $e")
            onProgress(Progress(Step.PREPARING))
            return attempt(read())
        } catch (e: IOException) {
            throw EngineError(if ("ENOSPC" in e.message.orEmpty()) ErrorCode.DISK_FULL else ErrorCode.INTERNAL, request.platform, "$e")
        }
    }

    private fun read(): Post = extractor.read(Link(request.platform, request.url), stop)

    private fun attempt(post: Post): Finished {
        info = post.info
        onInfo(info)
        tasks = tasksOf(post)
        // A slideshow's sound gets its first photo as the cover.
        val cover = post.entries.firstOrNull { !it.isVideo }?.source.takeIf { request.audio && tasks.any { it is Task.Gallery } } as? Source.Gallery
        val errors = mutableListOf<EngineError>()
        val files = mutableListOf<SavedFile>()
        try {
            downloadGallery(tasks.filterIsInstance<Task.Gallery>().map { it.source } + listOfNotNull(cover))
        } catch (e: EngineError) {
            if (tasks.all { it is Task.Gallery }) throw e
            AppLog.add("gallery-dl: $e")
        }
        tasks.forEachIndexed { i, task ->
            stop.check()
            try {
                files += runTask(i, task, cover)
            } catch (e: EngineError) {
                // Without a connection the other items would fail too; the download goes on later instead.
                if (tasks.size == 1 || e.code == ErrorCode.NETWORK || e.code == ErrorCode.DISK_FULL) {
                    if (e.code == ErrorCode.FORBIDDEN) tools.players.delete(post.players)
                    throw e
                }
                AppLog.add("Item ${task.index} failed: $e")
                errors += e
            }
        }
        if (files.isEmpty()) throw errors.first()
        // The last item may have been one that failed or was saved in an earlier run.
        stop.complete()
        return Finished(files, errors.size)
    }

    private fun tasksOf(post: Post): List<Task> {
        val chosen = if (request.items == null || post.info.items.isEmpty()) post.entries else post.entries.filter { it.index in request.items }
        val tasks = chosen.filter { !request.audio || it.isVideo && !it.isGif }.map { entry ->
            val asGif = entry.isGif && request.realGifs
            when (val source = entry.source) {
                is Source.YtDlp -> Task.Read(source.entry, entry.index, asGif)
                is Source.Gallery -> Task.Gallery(source, entry.index, entry.isVideo, asGif)
            }
        }
        if (tasks.isNotEmpty()) return tasks
        // A TikTok photo slideshow has one sound for all photos.
        post.audio?.takeIf { request.audio }?.let { return listOf(Task.Gallery(it, 0, false)) }
        throw EngineError(if (request.audio) ErrorCode.NO_AUDIO_IN_ITEMS else ErrorCode.NO_MEDIA, request.platform)
    }

    // ------------------------------------------------------------------ one item

    private fun runTask(i: Int, task: Task, cover: Source.Gallery?): SavedFile {
        val dir = File(folder, "item-${task.index}").apply { mkdirs() }
        val marker = File(dir, "ready.json")
        val ready = runCatching { Ready.parse(JSONObject(marker.readText())) }.getOrNull()?.takeIf { it.uri != null || File(dir, RESULT).exists() }
            ?: when (task) {
                is Task.Read -> if (request.audio) audioOf(i, task, dir) else if (task.asGif) gifOf(i, task, dir) else videoOf(i, task, dir)
                is Task.Gallery -> galleryItem(i, task, dir, cover)
            }.copy(size = File(dir, RESULT).length()).also {
                write(marker, it.toJson())
                // The sources are only in the way now: a long video would take its space three times.
                dir.listFiles().orEmpty().filter { file -> file.name != RESULT && file != marker }.forEach { file -> file.delete() }
            }
        ready.uri?.let { return SavedFile(it, ready.kind, ready.label, ready.size) }
        report(i, Step.SAVING, null)
        val stem = fileStem(info.title)
        val (name, numbers) = when {
            info.storyOf != null -> storyFileName(info.title, LocalDateTime.now()) to Numbers.FROM_TWO
            info.items.size > 1 && task.index > 0 -> "$stem - ${task.index}" to Numbers.ANDROID
            else -> stem to Numbers.ANDROID
        }
        val last = i == tasks.lastIndex
        val note = File(dir, SAVED_NOTE)
        // The app may have been killed right after it had saved this one.
        val uri = (MediaSaver.finished(context, note)?.also { if (last) stop.complete() else stop.check() }
            ?: MediaSaver.save(context, File(dir, RESULT), name, ready.extension, ready.kind, stop, last, note, numbers)).toString()
        // It is in the gallery, so nothing may turn this into a failed download any more; the note knows it as well.
        runCatching {
            write(marker, ready.copy(uri = uri).toJson())
            File(dir, RESULT).delete()
        }
        return SavedFile(uri, ready.kind, ready.label, ready.size)
    }

    /** An item whose file is finished; [uri] once it is in the shared folder. */
    private data class Ready(val extension: String, val kind: MediaKind, val label: String, val uri: String? = null, val size: Long = 0) {
        fun toJson(): String = JSONObject().put("extension", extension).put("kind", kind.name).put("label", label).put("uri", uri)
            .put("size", size).toString()

        companion object {
            fun parse(json: JSONObject) =
                Ready(json.getString("extension"), MediaKind.valueOf(json.getString("kind")), json.getString("label"), json.text("uri"), json.optLong("size"))
        }
    }

    private fun videoOf(i: Int, task: Task.Read, dir: File): Ready {
        val entry = task.entry
        val plan = planVideo(entry.formats, request.quality, request.best, request.removeAudio, entry.duration, request.platform, request.turkishAudio)
        val subtitle = entry.subtitles.choose(request.subtitles)
        val withCover = plan.container != Container.WEBM
        val args = buildList {
            addAll(listOf("-f", plan.selector, "--merge-output-format", "mkv"))
            if (subtitle != null) {
                add(if (subtitle.auto) "--write-auto-subs" else "--write-subs")
                addAll(listOf("--sub-langs", escape(subtitle.key), "--sub-format", "srt/vtt/best", "--convert-subs", "srt"))
            }
            if (withCover) addAll(COVER_ARGS)
        }
        val media = download(i, entry, args, plan.parts, dir)
        val probe = tools.probe(media, stop)
        val track = subtitle?.let { chosen ->
            companion(dir, "srt")?.let { SubtitleTrack(it, iso639(chosen.language) ?: "und", subtitleTitle(chosen)) }
        }
        val tags = Tags(info.title, info.channel, if (withCover) companion(dir, "jpg") else null)
        convert(i, dir, probe, plan.compatible && probe.needsTranscode) { output ->
            videoArgs(media, output, probe, plan.compatible, plan.container, request.removeAudio, plan.audioLanguage?.let(::iso639), track, tags)
        }
        return Ready(plan.container.extension, MediaKind.VIDEO, if (plan.tier > 0) tierLabel(plan.tier) else plan.container.extension.uppercase())
    }

    private fun gifOf(i: Int, task: Task.Read, dir: File): Ready {
        val plan = planVideo(task.entry.formats, 0, duration = task.entry.duration, platform = request.platform)
        return toGif(i, download(i, task.entry, listOf("-f", plan.selector, "--merge-output-format", "mkv"), plan.parts, dir), dir)
    }

    /** Galleries and Android's own rules count a GIF as a picture. */
    private fun toGif(i: Int, media: File, dir: File): Ready {
        convert(i, dir, tools.probe(media, stop), true) { output -> gifArgs(media, output) }
        return Ready("gif", MediaKind.PHOTO, "GIF")
    }

    private fun subtitleTitle(chosen: ChosenSubtitle): String {
        val name = context.getString(if (chosen.language == "tr") R.string.subtitle_turkish else R.string.subtitle_english)
        return if (chosen.auto) context.getString(R.string.subtitle_auto, name) else name
    }

    private fun audioOf(i: Int, task: Task.Read, dir: File): Ready {
        val plan = planAudio(
            task.entry.formats, task.entry.duration, request.turkishAudio,
            task.entry.music.takeIf { request.originalSound && request.platform == Platform.TIKTOK },
        )
        val media = download(i, task.entry, listOf("-f", plan.part.id) + COVER_ARGS, listOf(plan.part), dir)
        return soundOf(i, media, companion(dir, "jpg"), dir)
    }

    private fun galleryItem(i: Int, task: Task.Gallery, dir: File, cover: Source.Gallery?): Ready {
        val file = galleryFile(task.source) ?: throw EngineError(ErrorCode.DOWNLOAD_FAILED, request.platform, "gallery-dl left no file")
        if (request.audio) return soundOf(i, file, cover?.let(::galleryFile)?.takeIf { it.extension.lowercase() in setOf("jpg", "jpeg") }, dir)
        if (!task.isVideo) {
            file.copyTo(File(dir, RESULT), overwrite = true)
            val extension = file.extension.lowercase().ifEmpty { "jpg" }
            return Ready(extension, MediaKind.PHOTO, extension.uppercase())
        }
        if (task.asGif) return toGif(i, file, dir)
        // A video only gallery-dl could read becomes a compatible MP4 like any other.
        val probe = tools.probe(file, stop)
        convert(i, dir, probe, probe.needsTranscode) { output ->
            videoArgs(file, output, probe, true, Container.MP4, request.removeAudio, null, null, Tags(info.title, info.channel))
        }
        val tier = probe.shortSide?.let { tierOf(minOf(it, COMPATIBLE_MAX)) }
        return Ready("mp4", MediaKind.VIDEO, tier?.let(::tierLabel) ?: "MP4")
    }

    private fun soundOf(i: Int, media: File, cover: File?, dir: File): Ready {
        val probe = tools.probe(media, stop)
        val source = AudioCodec.of(probe.audioCodec ?: throw EngineError(ErrorCode.NO_AUDIO, request.platform))
        val format = request.audioFormat
        val extension = format.extension ?: source.originalExtension
        val style = coverStyle(extension)
        val tags = Tags(info.title, info.channel, cover.takeIf { style != CoverStyle.NONE })
        val comment = cover?.takeIf { style == CoverStyle.OGG_COMMENT }?.let { picture ->
            File(dir, "cover.ffmeta").apply { writeText(oggCover(picture.readBytes())) }
        }
        convert(i, dir, probe, format != AudioFormat.ORIGINAL) { output ->
            audioArgs(media, output, format, extension, request.quality, probe.audioChannels, tags, comment)
        }
        val name = if (format == AudioFormat.ORIGINAL) extension.uppercase() else format.name
        return Ready(extension, MediaKind.AUDIO, if (format.hasBitrate) "$name · ${request.quality}" else name)
    }

    // ------------------------------------------------------------------ the programs

    /** Downloads one yt-dlp entry into [dir], continuing what is already there, and gives the media file. */
    private fun download(i: Int, entry: Entry, args: List<String>, parts: List<Part>, dir: File): File {
        val infoFile = File(dir, "info.json").apply { writeText(entry.raw.toString()) }
        val overall = OverallProgress(parts)
        report(i, Step.DOWNLOADING, 0.0)
        val session = extractor.session(request.platform)
        val result = tools.ytDlp(
            listOf(
                "--load-info-json", "$infoFile", "--no-playlist", "--no-mtime", "--newline", "--progress-delta", "0.5",
                "--progress-template", PROGRESS_TEMPLATE, "--concurrent-fragments", "4", "--socket-timeout", "20",
                // About two minutes of patience when the connection drops.
                "--retry-sleep", "http:exp=1:20", "--retry-sleep", "fragment:exp=1:20",
                // The format is in the name, so that a later run never continues a file of another format.
                "-P", "$dir", "-o", "$MEDIA%(format_id)s.%(ext)s",
            ) + args,
            stop, session, keepOutput = false,
        ) { line -> parseProgress(line)?.let { report(i, Step.DOWNLOADING, overall.update(it), it.speed, it.eta) } }.result
        if (result.exitCode != 0) throw mapToolError(result.errors, request.platform, session != null)
        return dir.listFiles().orEmpty().filter { it.name.startsWith(MEDIA) && it.extension.lowercase() in MEDIA_FILES }
            // Merged files are MKV; anything else next to them is a leftover.
            .maxByOrNull { if (it.extension == "mkv") Long.MAX_VALUE else it.length() }
            ?: throw EngineError(ErrorCode.DOWNLOAD_FAILED, request.platform, "yt-dlp left no file")
    }

    /** The subtitle or cover that yt-dlp put next to the media file. */
    private fun companion(dir: File, extension: String) =
        dir.listFiles().orEmpty().find { it.name.startsWith(MEDIA) && it.extension.equals(extension, true) }

    /** Runs ffmpeg into the item's result file; [args] get the file to write to. */
    private fun convert(i: Int, dir: File, probe: Probe, reencodes: Boolean, args: (File) -> List<String>) {
        val step = if (reencodes) Step.CONVERTING else Step.SAVING
        val unfinished = File(dir, "$RESULT.tmp")
        report(i, step, if (reencodes) 0.0 else null)
        val result = tools.ffmpeg(args(unfinished), stop) { line ->
            val time = parseFfmpegTime(line)
            if (reencodes && time != null && (probe.duration ?: 0.0) > 0) report(i, step, (time / probe.duration!! * 100).coerceIn(0.0, 100.0))
        }
        if (result.exitCode != 0) {
            val full = "no space left" in result.errors.lowercase()
            throw EngineError(if (full) ErrorCode.DISK_FULL else ErrorCode.CONVERT_FAILED, request.platform, result.errors.lines().takeLast(6).joinToString("\n"))
        }
        check(unfinished.renameTo(File(dir, RESULT))) { "could not rename $unfinished" }
    }

    /** Photos, a slideshow's sound and videos yt-dlp could not read, in one go. Files that are there already stay. */
    private fun downloadGallery(items: List<Source.Gallery>) {
        val missing = items.distinct().filter { galleryFile(it) == null }.filterNot { item ->
            tasks.any { it is Task.Gallery && it.source == item && File(folder, "item-${it.index}/ready.json").exists() }
        }
        if (missing.isEmpty()) return
        report(0, Step.DOWNLOADING, 0.0)
        val session = extractor.session(request.platform)
        var done = 0
        val result = tools.galleryDl(
            listOf(
                "--no-mtime", "-D", "$galleryFolder", "-f", "item-{num}.{extension}",
                "--range", missing.map { it.pos }.sorted().joinToString(","), "--", request.url,
            ),
            stop, session,
        ) { line ->
            if (line.isNotBlank()) {
                done++
                val share = (missing.size.toDouble() / tasks.size).coerceAtMost(1.0)
                onProgress(Progress(Step.DOWNLOADING, (done * 100.0 / missing.size * share).coerceAtMost(100.0)))
            }
        }
        if (missing.all { galleryFile(it) == null }) {
            throw mapToolError(galleryErrors("", result.errors), request.platform, session != null)
        }
    }

    /** gallery-dl may have changed the extension, so only the number counts. */
    private fun galleryFile(item: Source.Gallery) =
        galleryFolder.listFiles().orEmpty().find { it.name.startsWith("item-${item.num}.") && !it.name.endsWith(".part") }

    /** [percent] within item [i] becomes the percentage of the whole download. */
    private fun report(i: Int, step: Step, percent: Double?, speed: Double? = null, eta: Double? = null) {
        val n = tasks.size
        val overall = percent?.let { (i * 100 + it) / n } ?: (i * 100.0 / n).takeIf { n > 1 }
        onProgress(Progress(step, overall, speed, eta.takeIf { n == 1 }))
    }

    /** yt-dlp reads subtitle names as regular expressions. */
    private fun escape(text: String) = text.replace(Regex("""[^\w-]""")) { "\\" + it.value }

    private fun write(file: File, text: String) {
        val fresh = File(file.path + ".new")
        fresh.writeText(text)
        check(fresh.renameTo(file)) { "could not write $file" }
    }

    private companion object {
        const val RESULT = "result"
        const val MEDIA = "media-"
        val COVER_ARGS = listOf("--write-thumbnail", "--convert-thumbnails", "jpg")
        val MEDIA_FILES = setOf("mp4", "mkv", "webm", "mov", "m4v", "m4a", "mp3", "opus", "ogg", "aac", "flac", "3gp", "ts", "flv", "weba")
    }
}
