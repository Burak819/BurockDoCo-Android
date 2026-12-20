package com.burock.doco.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException

enum class MediaKind(val folder: String, internal val type: String) {
    VIDEO("Movies", "video"), AUDIO("Music", "audio"), PHOTO("Pictures", "image")
}

/** The app's folder inside Movies, Music and Pictures. */
const val SAVE_FOLDER = "Burock DoCo"

/** Copies finished files into the shared folders, where galleries and players find them. Needs no storage permission. */
object MediaSaver {
    /** Saves [file] as [name]`.`[extension]; Android numbers it if that name is taken. */
    fun save(context: Context, file: File, name: String, extension: String, kind: MediaKind, stop: StopSignal): Uri {
        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val collection = when (kind) {
            MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(volume)
            MediaKind.AUDIO -> MediaStore.Audio.Media.getContentUri(volume)
            MediaKind.PHOTO -> MediaStore.Images.Media.getContentUri(volume)
        }
        val resolver = context.contentResolver
        fun insert(title: String) = resolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$title.$extension")
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType(extension, kind))
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${kind.folder}/$SAVE_FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )
        val uri = try {
            insert(name)
        } catch (_: IllegalStateException) {
            // Android stops numbering after 32 files of the same name.
            insert("$name ${System.currentTimeMillis()}")
        } ?: throw EngineError(ErrorCode.SAVE_FAILED, detail = "MediaStore gave no entry")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("no stream")).use { out ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        stop.check()
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                    }
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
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
}
