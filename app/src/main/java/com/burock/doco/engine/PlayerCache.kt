package com.burock.doco.engine

import java.io.File

/**
 * Looks after the YouTube players that yt-dlp has already prepared, which save most of the wait on later requests.
 * [report] is written by doco_yt_dlp.py during each run and says which files of the cache in [folder] were used.
 */
class PlayerCache(private val folder: File, val report: File, private val log: (String) -> Unit) {
    private val players = File(folder, "challenge-solver")

    /** False if the last run of yt-dlp could not switch its cache on. */
    var isOn = false
        private set

    /**
     * Runs yt-dlp through [run]. If that fails after using something from the cache, the cause may be a bad or
     * outdated entry: those files are deleted and the request runs once more without the cache.
     */
    fun use(stopped: () -> Boolean, run: (cache: Boolean) -> Toolbox.Result): Toolbox.Result {
        report.delete()
        val result = run(true)
        val lines = if (report.exists()) report.readLines() else emptyList()
        val loaded = lines.filesAfter("loaded ")
        val stored = lines.filesAfter("stored ")
        isOn = "on" in lines
        if (!isOn) {
            val reason = lines.firstOrNull { it.startsWith("off ") }?.removePrefix("off ") ?: "durum okunamadı"
            log("Oynatıcı önbelleği bu yt-dlp ile çalışmıyor, önbelleksiz devam ediliyor ($reason)")
        }
        if (!failed(result) || stopped()) {
            prune()
            return result
        }
        (loaded + stored).forEach { it.delete() }
        if (loaded.isEmpty()) return result
        log("Önbellekteki oynatıcıyla istek başarısız oldu, önbellek silindi, önbelleksiz tekrar deneniyor")
        val second = run(false)
        return Toolbox.Result(second.exitCode, second.output, result.millis + second.millis)
    }

    fun clear() {
        players.deleteRecursively()
    }

    /** YouTube changes its player often and each one takes about 5 MB. */
    private fun prune() {
        players.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
    }

    /** yt-dlp only warns when it cannot solve a player, and then goes on with fewer formats. */
    private fun failed(result: Toolbox.Result) =
        result.exitCode != 0 || result.output.lineSequence().any { it.startsWith("WARNING") && "solving failed" in it }

    private fun List<String>.filesAfter(word: String) =
        filter { it.startsWith(word) }.map { File(it.removePrefix(word)) }.distinct()

    private companion object {
        const val KEEP = 3
    }
}
