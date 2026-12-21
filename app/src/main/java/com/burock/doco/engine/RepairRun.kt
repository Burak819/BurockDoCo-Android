package com.burock.doco.engine

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.burock.doco.R
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** One run of "repair files", from the chosen file to the saved copy. The original is only ever read. */
internal class RepairRun(
    private val context: Context, private val tools: Toolbox, private val repair: Repair, private val folder: File, private val stop: StopSignal,
    private val onProgress: (Progress) -> Unit,
) {
    fun run(): Pair<SavedFile, RepairResult> {
        tools.prepare()
        // What an earlier run left is of no use: a half repaired file cannot be continued.
        MediaSaver.finished(context, File(folder, SAVED_NOTE))
        folder.deleteRecursively()
        folder.mkdirs()
        val source = File(folder, "source")
        try {
            fetch(source)
        } catch (e: IOException) {
            throw EngineError(if ("ENOSPC" in e.message.orEmpty()) ErrorCode.DISK_FULL else ErrorCode.FILE_UNREADABLE, detail = "$e")
        }
        val (probe, errors) = tools.ffprobe(REPAIR_PROBE_ARGS + source.path, stop).let { it.output.takeIf { _ -> it.exitCode == 0 } to it.errors }
        val file = parseRepairSource(probe ?: throw EngineError(ErrorCode.FILE_UNREADABLE, detail = errors))
        val plan = planRepair(file, repair.mode)
        val cube = if (plan.encodeVideo && file.isHdr) File(folder, "hdr.cube").apply { writeText(hdrCube(file.transfer)) } else null
        val result = File(folder, "result")
        convert(repairArgs(file, plan, repair.mode, source, result, cube), if (plan.result == RepairResult.CONVERTED) Step.CONVERTING else Step.REPAIRING, file.duration)
        source.delete()
        onProgress(Progress(Step.SAVING))
        return save(result, plan) to plan.result
    }

    /** ffmpeg jumps back and forth in the file and cannot read another app's one directly. */
    private fun fetch(target: File) {
        val input = try {
            context.contentResolver.openInputStream(repair.uri.toUri())
        } catch (e: SecurityException) {
            // The permission for a shared file ends with the app that shared it.
            throw EngineError(ErrorCode.FILE_GONE, detail = "$e")
        } catch (e: FileNotFoundException) {
            throw EngineError(ErrorCode.FILE_GONE, detail = "$e")
        } ?: throw EngineError(ErrorCode.FILE_GONE)
        input.use { target.outputStream().use { out -> copy(it, out, stop) } }
    }

    private fun convert(args: List<String>, step: Step, duration: Double?) {
        onProgress(Progress(step, 0.0.takeIf { duration != null }))
        val result = tools.ffmpeg(args, stop) { line ->
            val time = parseFfmpegTime(line)
            if (time != null && duration != null && duration > 0) onProgress(Progress(step, (time / duration * 100).coerceIn(0.0, 100.0)))
        }
        if (result.exitCode == 0) return
        val errors = result.errors.lowercase()
        val code = when {
            "no space left" in errors -> ErrorCode.DISK_FULL
            // "Could not find tag for codec vp8 in stream #0, codec not currently supported in container"
            repair.mode == RepairMode.REMUX && ("could not find tag" in errors || "not currently supported in container" in errors) -> ErrorCode.CANNOT_REMUX
            else -> ErrorCode.CONVERT_FAILED
        }
        throw EngineError(code, detail = result.errors.lines().takeLast(6).joinToString("\n"))
    }

    private fun save(result: File, plan: RepairPlan): SavedFile {
        val suffix = ContextCompat.getContextForLanguage(context).getString(R.string.repaired_suffix)
        val name = "${fileStem(repair.name.substringBeforeLast('.'), room = 20)} ($suffix)"
        val size = result.length()
        val place = originalFolder(repair.uri)
        val note = File(folder, SAVED_NOTE)
        val uri = place?.let { MediaSaver.saveBeside(context, result, name, plan.extension, plan.kind, it, stop, note) }
            ?: MediaSaver.save(context, result, name, plan.extension, plan.kind, stop, last = true, note, Numbers.FROM_ONE)
        return SavedFile(uri.toString(), plan.kind, plan.extension.uppercase(), size)
    }
}

/** A folder of the phone: the storage's name for MediaStore and the path in it. */
internal data class Folder(val volume: String, val path: String)

private const val FILES = "com.android.externalstorage.documents"
private const val DOWNLOADS = "com.android.providers.downloads.documents"

/**
 * Where the chosen file lies, if Android tells; null for the gallery, which only hands out the file itself. The
 * addresses look like "content://…/document/primary%3ADownload%2Fclip.mp4".
 */
internal fun originalFolder(uri: String): Folder? {
    val (authority, id) = Regex("""^content://([^/]+)/(?:tree/[^/]+/)?document/([^/?#]+)""").find(uri)?.destructured ?: return null
    val document = java.net.URLDecoder.decode(id.replace("+", "%2B"), "UTF-8")
    return when (authority) {
        FILES -> {
            val storage = document.substringBefore(':')
            val path = document.substringAfter(':', "").substringBeforeLast('/', "")
            Folder(if (storage == "primary") PRIMARY else storage.lowercase(), path).takeIf { path.isNotEmpty() }
        }
        DOWNLOADS -> {
            val path = document.substringAfter("raw:/storage/emulated/0/", "").substringBeforeLast('/', "")
            Folder(PRIMARY, path.ifEmpty { "Download" })
        }
        else -> null
    }
}

private const val PRIMARY = "external_primary"

/** The place the result goes to, for the screen: "Download" or "Movies/Burock DoCo"; true if that is the file's own folder. */
fun repairPlace(uri: String, isAudio: Boolean): Pair<String, Boolean> {
    val own = originalFolder(uri)
    return if (own != null && MediaSaver.canSaveIn(own.path)) own.path to true
    else "${(if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO).folder}/$SAVE_FOLDER" to false
}

/** A chosen file as the screen shows it. */
data class ChosenFile(val uri: String, val name: String, val size: Long?, val isAudio: Boolean) {
    companion object {
        fun of(resolver: ContentResolver, uri: Uri): ChosenFile {
            var name: String? = null
            var size: Long? = null
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
                    if (row.moveToFirst()) {
                        name = row.getString(0)
                        size = if (row.isNull(1)) null else row.getLong(1)
                    }
                }
            }
            val type = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
            return ChosenFile(uri.toString(), name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "video", size, type.startsWith("audio/"))
        }
    }
}
