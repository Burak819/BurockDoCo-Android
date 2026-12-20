package com.burock.doco.engine

import java.io.File
import java.util.zip.ZipInputStream

/**
 * The yt-dlp versions on the phone, one file each, named by version. Programs that already run keep reading their
 * own file after an update, so nothing has to wait; old files go at the next start of the app.
 */
class YtDlpFiles(private val folder: File) {
    /** The newest one. Versions are dates with leading zeros ("2026.11.04"), so they sort as text. */
    fun current(): File? = folder.listFiles().orEmpty().maxByOrNull { it.name }

    fun version(): String? = current()?.name

    /** Moves [file] in under its version; an older one than the current is dropped. */
    fun add(file: File) {
        val version = versionOf(file) ?: error("not a yt-dlp: $file")
        folder.mkdirs()
        if (version <= version().orEmpty()) file.delete() else check(file.renameTo(File(folder, version))) { "could not move $file" }
    }

    fun deleteOld() = folder.listFiles().orEmpty().filter { it != current() }.forEach { it.delete() }

    companion object {
        /** yt-dlp is a zip archive behind a "#!" line. */
        fun versionOf(file: File): String? = file.inputStream().buffered().use { input ->
            input.mark(1)
            var byte = input.read()
            if (byte != '#'.code) input.reset() else while (byte >= 0 && byte != '\n'.code) byte = input.read()
            val zip = ZipInputStream(input)
            generateSequence { zip.nextEntry }.find { it.name == "yt_dlp/version.py" } ?: return null
            Regex("""__version__\s*=\s*'([\w.]+)'""").find(zip.readBytes().decodeToString())?.groupValues?.get(1)
        }
    }
}
