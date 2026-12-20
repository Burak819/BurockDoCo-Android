package com.burock.doco.engine

import java.io.File

/** Stops one piece of work from another thread: running programs are ended, and [check] ends the code between them. */
class StopSignal {
    private val running = mutableSetOf<Process>()

    @Volatile
    var stopped = false
        private set

    fun stop() {
        stopped = true
        synchronized(running) { running.toList() }.forEach(::killTree)
    }

    fun check() {
        if (stopped) throw Stopped()
    }

    fun <T> whileRunning(process: Process, block: () -> T): T {
        synchronized(running) { running += process }
        // stop() may have come just before the line above.
        if (stopped) killTree(process)
        try {
            return block()
        } finally {
            synchronized(running) { running -= process }
        }
    }
}

/** yt-dlp and gallery-dl start programs of their own (ffmpeg, QuickJS), which would otherwise go on alone. */
internal fun killTree(process: Process) {
    val id = Regex("""pid=(\d+)""").find(process.toString())?.groupValues?.get(1)?.toIntOrNull()
    val children = if (id == null) emptyList() else descendants(id)
    process.destroy()
    children.forEach { android.os.Process.killProcess(it) }
}

private fun descendants(root: Int): List<Int> {
    val parents = File("/proc").list().orEmpty().mapNotNull { it.toIntOrNull() }.mapNotNull { pid ->
        // "123 (name) S 45 …": the name may hold spaces and brackets, the parent is the second field after it.
        runCatching { File("/proc/$pid/stat").readText().substringAfterLast(") ").split(' ')[1].toInt() }.getOrNull()?.let { pid to it }
    }
    val found = mutableListOf(root)
    var i = 0
    while (i < found.size) {
        val parent = found[i++]
        found += parents.filter { it.second == parent && it.first !in found }.map { it.first }
    }
    return found.drop(1)
}
