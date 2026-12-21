package com.burock.doco.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class MediaKind(val folder: String, internal val type: String) {
    VIDEO("Movies", "video"), AUDIO("Music", "audio"), PHOTO("Pictures", "image")
}

/** The app's folder inside Movies, Music and Pictures. */
const val SAVE_FOLDER = "Burock DoCo"

/** In the work folder of an item or a repair: which entry of Android's list its file is saved in. */
internal const val SAVED_NOTE = "saved-in"

/** How a file gets its number when its name is taken. */
internal enum class Numbers {
    /** Android's own way. */
    ANDROID,

    /** "name", "name (2)", "name (3)" */
    FROM_TWO,

    /** "name", "name (1)", "name (2)", as the desktop numbers repaired files. */
    FROM_ONE,
}

/** Copies finished files into the shared folders, where galleries and players find them. Needs no storage permission. */
object MediaSaver {
    /** Folders in which every app may save, see Android's MediaProvider. */
    private val OPEN_FOLDERS = setOf("Download", "Documents", "DCIM", "Movies", "Pictures", "Music", "Recordings", "Podcasts", "Audiobooks", "Ringtones", "Alarms", "Notifications")

    internal fun canSaveIn(path: String) = path.substringBefore('/') in OPEN_FOLDERS

    /**
     * Saves [file] as [name]`.`[extension] in the app's folder. If it is the [last] one, the job is complete with it.
     * [note] remembers the entry in Android's list, see [finished].
     */
    internal fun save(
        context: Context, file: File, name: String, extension: String, kind: MediaKind, stop: StopSignal, last: Boolean, note: File,
        numbers: Numbers = Numbers.ANDROID,
    ): Uri = write(
        context, file, collection(kind), Place("${kind.folder}/$SAVE_FOLDER", name, extension, mimeType(extension, kind), last, note), stop, numbers,
    )

    /**
     * The file a [note] speaks of, if it is completely in the shared folder. If the app was killed while it was
     * writing it, the unfinished one is deleted: nobody can see it, but it takes up space.
     */
    internal fun finished(context: Context, note: File): Uri? {
        val uri = runCatching { note.readText() }.getOrNull()?.takeIf { it.isNotEmpty() }?.toUri() ?: return null
        val column = arrayOf(MediaStore.MediaColumns.IS_PENDING)
        val pending = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val all = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE) }
                context.contentResolver.query(uri, column, all, null)
            } else {
                @Suppress("DEPRECATION")
                context.contentResolver.query(MediaStore.setIncludePending(uri), column, null, null, null)
            }?.use { if (it.moveToFirst()) it.getInt(0) == 1 else null }
        }.getOrNull()
        if (pending == false) return uri
        if (pending == true) delete(context, "$uri")
        return null
    }

    /** Saves into [folder], the one of the original file; null if Android does not allow it there. */
    internal fun saveBeside(
        context: Context, file: File, name: String, extension: String, kind: MediaKind, folder: Folder, stop: StopSignal, note: File,
    ): Uri? {
        if (!canSaveIn(folder.path)) return null
        val place = Place(folder.path, name, extension, mimeType(extension, kind), last = true, note)
        // Which list takes a folder differs: "Download" belongs to the files, "Movies" to the videos.
        listOf(collection(kind, folder.volume), MediaStore.Files.getContentUri(folder.volume)).forEach { collection ->
            try {
                return write(context, file, collection, place, stop, Numbers.FROM_ONE)
            } catch (e: IllegalArgumentException) {
                AppLog.add("No saving in ${folder.path.substringBefore('/')}: ${e.message}")
            }
        }
        return null
    }

    private fun collection(kind: MediaKind, volume: String = MediaStore.VOLUME_EXTERNAL_PRIMARY): Uri = when (kind) {
        MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(volume)
        MediaKind.AUDIO -> MediaStore.Audio.Media.getContentUri(volume)
        MediaKind.PHOTO -> MediaStore.Images.Media.getContentUri(volume)
    }

    private class Place(val folder: String, val name: String, val extension: String, val mimeType: String, val last: Boolean, val note: File)

    /** Names that files being written right now will get. */
    private val claimed = mutableSetOf<String>()

    private fun write(context: Context, file: File, collection: Uri, place: Place, stop: StopSignal, numbers: Numbers): Uri {
        if (numbers == Numbers.ANDROID) return try {
            write(context, file, collection, place, place.name, stop)
        } catch (_: IllegalStateException) {
            // Android stops numbering after 32 files of the same name.
            write(context, file, collection, place, "${place.name} ${System.currentTimeMillis()}", stop)
        }
        val first = if (numbers == Numbers.FROM_TWO) 2 else 1
        val name = synchronized(claimed) {
            generateSequence(first - 1) { it + 1 }.map { if (it < first) place.name else "${place.name} ($it)" }
                .first { "${place.folder}/$it.${place.extension}" !in claimed && !isTaken(context, collection, place, it) }
                .also { claimed += "${place.folder}/$it.${place.extension}" }
        }
        try {
            return write(context, file, collection, place, name, stop)
        } finally {
            synchronized(claimed) { claimed -= "${place.folder}/$name.${place.extension}" }
        }
    }

    private fun isTaken(context: Context, collection: Uri, place: Place, name: String): Boolean {
        val file = "$name.${place.extension}"
        @Suppress("DEPRECATION") // Only asks whether the name is there; Android 10 answers no, which the query below makes up for.
        if (File(Environment.getExternalStorageDirectory(), "${place.folder}/$file").exists()) return true
        val where = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        return context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), where, arrayOf(file, "${place.folder}/"), null)
            ?.use { it.count > 0 } == true
    }

    private fun write(context: Context, file: File, collection: Uri, place: Place, name: String, stop: StopSignal): Uri {
        val resolver = context.contentResolver
        val uri = resolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.${place.extension}")
                put(MediaStore.MediaColumns.MIME_TYPE, place.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, place.folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: throw EngineError(ErrorCode.SAVE_FAILED, detail = "MediaStore gave no entry")
        try {
            place.note.writeText("$uri")
            (resolver.openOutputStream(uri) ?: throw IOException("no stream")).use { out -> file.inputStream().use { copy(it, out, stop) } }
            // From the next line on the file is in the gallery.
            if (place.last) stop.complete() else stop.check()
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            place.note.delete()
            if (e !is IOException) throw e
            throw EngineError(if ("ENOSPC" in e.message.orEmpty()) ErrorCode.DISK_FULL else ErrorCode.SAVE_FAILED, detail = "$e")
        }
        return uri
    }

    /** Android's own list calls some audio files "application/…", which the Music folder refuses. */
    private fun mimeType(extension: String, kind: MediaKind): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)?.takeIf { it.startsWith("${kind.type}/") } ?: when (extension) {
            "opus", "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "mka" -> "audio/x-matroska"
            "jpg" -> "image/jpeg"
            else -> "${kind.type}/$extension"
        }

    // ------------------------------------------------------------------ files of the history

    /** The addresses of all files this app has saved and that are still there (not in the gallery's trash). */
    internal fun existing(context: Context): Set<String> = MediaKind.entries.flatMap { kind ->
        val collection = collection(kind)
        context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { rows ->
            List(rows.count) {
                rows.moveToPosition(it)
                ContentUris.withAppendedId(collection, rows.getLong(0)).toString()
            }
        }.orEmpty()
    }.toSet()

    /** False if Android refuses, for example for a file that a gallery has taken over. */
    internal fun delete(context: Context, uri: String): Boolean = try {
        context.contentResolver.delete(Uri.parse(uri), null, null)
        true
    } catch (e: SecurityException) {
        AppLog.add("A file could not be deleted: ${e.javaClass.simpleName}")
        false
    }
}

internal fun copy(from: InputStream, to: OutputStream, stop: StopSignal) {
    val buffer = ByteArray(1 shl 20)
    while (true) {
        stop.check()
        val count = from.read(buffer)
        if (count < 0) return
        to.write(buffer, 0, count)
    }
}
