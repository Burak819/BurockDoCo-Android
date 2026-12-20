package com.burock.doco.engine

import java.io.File

/**
 * Looks after the YouTube players that yt-dlp has already prepared, which save most of the wait on later requests.
 * doco_yt_dlp.py writes during each run which files of the cache in [folder] were used.
 */
class PlayerCache(private val folder: File, private val log: (String) -> Unit) {
    private val players = File(folder, "challenge-solver")

    /** [used] are the cached files behind a result that worked. */
    class Outcome(val result: Toolbox.Result, val used: List<File>)

    /**
     * Runs yt-dlp through [run], which writes its report to the given file. If yt-dlp then complains about the
     * player and that came from the cache, the entry may be bad or outdated: it is deleted and the request runs once
     * more without the cache. Other failures (no internet, a deleted video) say nothing about the player.
     */
    fun use(report: File, stopped: () -> Boolean, run: (cache: Boolean) -> Toolbox.Result): Outcome {
        val result = run(true)
        val lines = if (report.exists()) report.readLines() else emptyList()
        val loaded = lines.filesAfter("loaded ")
        val stored = lines.filesAfter("stored ")
        if ("on" !in lines) {
            val reason = lines.firstOrNull { it.startsWith("off ") }?.removePrefix("off ") ?: "no report"
            log("The player cache does not work with this yt-dlp, going on without it ($reason)")
        }
        if (stopped() || !blamesPlayer(result.errors)) {
            prune()
            return Outcome(result, (loaded + stored).filter { it.exists() })
        }
        delete(loaded + stored)
        if (loaded.isEmpty()) return Outcome(result, emptyList())
        log("A request with a cached player failed; the player was deleted and the request runs again without the cache")
        return Outcome(run(false), emptyList())
    }

    fun delete(files: List<File>) = files.forEach { it.delete() }

    /** Bytes on the phone. */
    fun size(): Long = players.listFiles().orEmpty().sumOf { it.length() }

    fun clear() {
        players.deleteRecursively()
    }

    /** YouTube changes its player often and each one takes about 5 MB. */
    private fun prune() {
        players.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
    }

    private fun List<String>.filesAfter(word: String) =
        filter { it.startsWith(word) }.map { File(it.removePrefix(word)) }.distinct()

    companion object {
        private const val KEEP = 3

        /** What yt-dlp says when a player was solved wrongly or not at all. */
        private val PLAYER_PROBLEMS = listOf(
            "solving failed", "requested format is not available", "no video formats found", "only images are available",
            "signature extraction failed", "nsig extraction failed", "http error 403",
        )

        /** yt-dlp only warns when it cannot solve a player and goes on with fewer formats, so warnings count too. */
        fun blamesPlayer(errors: String): Boolean {
            val lines = outputLines(errors)
            if (lines.any { it.startsWith("ERROR") && isNetworkProblem(it) }) return false
            return lines.any { line ->
                (line.startsWith("ERROR") || line.startsWith("WARNING")) && line.lowercase().let { PLAYER_PROBLEMS.any(it::contains) }
            }
        }
    }
}
