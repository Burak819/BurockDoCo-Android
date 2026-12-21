package com.burock.doco.engine

import java.io.File

/** Stops one piece of work from another thread: running programs are ended, and [check] ends the code between them. */
class StopSignal {
    private val running = mutableSetOf<Process>()
    private var complete = false

    @Volatile
    var stopped = false
        private set

    /** Ends the work, unless it was [complete] before: then the answer is false and nothing happens. */
    fun stop(): Boolean {
        if (!request()) return false
        synchronized(running) { running.toList() }.forEach(::killTree)
        return true
    }

    /** The first half of [stop], which takes no time; the programs are not ended yet. */
    @Synchronized
    fun request(): Boolean {
        if (!complete) stopped = true
        return !complete
    }

    /**
     * Called right before the step that makes the result visible to the user. Either this or [stop] comes first and
     * wins: work that is stopped throws [Stopped] here, and work that is complete cannot be stopped any more.
     */
    @Synchronized
    fun complete() {
        check()
        complete = true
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
