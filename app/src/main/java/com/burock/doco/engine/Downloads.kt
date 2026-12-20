package com.burock.doco.engine

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * The engine's front door: the screens read [queue], [history] and [ytDlp] and call the functions here. The work itself
 * runs only while [DownloadService] keeps the app alive in the foreground.
 */
@SuppressLint("StaticFieldLeak") // The application context lives as long as the process.
object Downloads {
    /** Like on the desktop. */
    private const val MAX_RUNNING = 2

    /** Addresses in an answer work for hours, but the longer it waits the more likely something has changed. */
    private const val ANSWER_LIFETIME = 30 * 60 * 1000L

    private lateinit var app: Context
    private lateinit var tools: Toolbox
    private lateinit var extractor: Extractor
    private lateinit var updater: YtDlpUpdater
    private lateinit var workFolder: File
    lateinit var queue: DownloadQueue
        private set
    lateinit var history: History
        private set
    lateinit var vault: CookieVault
        private set

    val ytDlp get() = updater.status

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = mutableMapOf<Long, StopSignal>()

    /** Answers the download screen already got, so that the same link is not read twice. */
    private val answers = mutableMapOf<Long, Pair<Post, Long>>()

    @Volatile
    private var blockedAt = -1L

    fun init(context: Context) {
        app = context.applicationContext
        workFolder = File(app.noBackupFilesDir, "work")
        tools = Toolbox(app)
        vault = CookieVault(app)
        extractor = Extractor(tools, vault)
        updater = YtDlpUpdater(app, tools)
        queue = DownloadQueue(File(app.noBackupFilesDir, "queue.json"))
        history = History(File(app.filesDir, "history.json"))
        queue.recover(lastExit(), System.currentTimeMillis())
        scope.launch {
            val known = queue.jobs.value.map { "${it.id}" }
            workFolder.listFiles().orEmpty().filter { it.name !in known }.forEach { it.deleteRecursively() }
        }
        watchNetwork()
    }

    // ------------------------------------------------------------------ for the screens

    /** Blocks; throws [EngineError] or [Stopped]. */
    fun read(link: Link, stop: StopSignal): Post = extractor.read(link, stop)

    fun enqueue(request: Request, post: Post, readAt: Long) {
        val job = queue.add(request, post.info.title, post.info.thumbnail)
        synchronized(answers) { answers[job.id] = post to readAt }
        startService()
    }

    fun pause(id: Long) {
        queue.update(id) { if (it.state.isRunning || it.state == JobState.QUEUED) it.copy(state = JobState.PAUSED, speed = null, eta = null) else it }
        stop(id)
    }

    /** Goes on where a stopped download ended; starts a failed one again. */
    fun resume(id: Long) {
        putBack(id)
        startService()
    }

    internal fun putBack(id: Long) = queue.update(id) {
        if (it.state.isStopped || it.state == JobState.FAILED) it.copy(state = JobState.QUEUED, interruption = null, error = null) else it
    }

    /** Ends a download and forgets it with everything it had fetched; finished ones only leave the list. */
    fun remove(id: Long) {
        queue.remove(id)
        synchronized(answers) { answers.remove(id) }
        // A running one cleans up when its programs have ended.
        if (!stop(id)) scope.launch { File(workFolder, "$id").deleteRecursively() }
    }

    /** Every time the app comes to the screen: yt-dlp's weekly update, and what still waits in the queue. */
    fun onAppVisible() {
        scope.launch { updater.checkIfDue() }
        if (queue.jobs.value.any { it.state == JobState.QUEUED }) startService()
    }

    // ------------------------------------------------------------------ for the service

    internal val notificationColor get() = prefs().getInt("accent", 0xFFFFB000.toInt())

    /** The color of the notifications: the accent of the theme on screen. */
    fun setNotificationColor(color: Int) {
        if (color != notificationColor) prefs().edit { putInt("accent", color) }
    }

    /** Starts waiting downloads while there is room. */
    internal fun pump() {
        while (true) {
            val (job, stop) = synchronized(running) {
                if (running.size >= MAX_RUNNING) return
                // One that was just paused may still be ending.
                val next = queue.startNext(running.keys) ?: return
                next to StopSignal().also { running[next.id] = it }
            }
            scope.launch {
                try {
                    run(job, stop)
                } finally {
                    synchronized(running) { running.remove(job.id) }
                    if (queue.get(job.id) == null) File(workFolder, "${job.id}").deleteRecursively()
                    pump()
                }
            }
        }
    }

    /** Stops everything, for example because Android wants the service to end. */
    internal fun interruptAll(reason: Interruption) {
        queue.jobs.value.filter { it.state.isRunning || it.state == JobState.QUEUED }.forEach { job ->
            queue.update(job.id) { it.interrupted(reason) }
            stop(job.id)
        }
    }

    // ------------------------------------------------------------------ inside

    private fun run(job: DownloadJob, stop: StopSignal) {
        val id = job.id
        val known = synchronized(answers) { answers[id] }?.takeIf { System.currentTimeMillis() - it.second < ANSWER_LIFETIME }?.first
        // Late messages of a download that is stopping must not bring it back to life.
        fun whileRunning(change: (DownloadJob) -> DownloadJob) = queue.update(id) { if (it.state.isRunning) change(it) else it }
        try {
            val done = Pipeline(
                app, tools, extractor, job.request, File(workFolder, "$id"), stop,
                onInfo = { info -> whileRunning { it.copy(title = info.title, thumbnail = info.thumbnail) } },
                onProgress = { p ->
                    val state = JobState.valueOf(p.step.name)
                    whileRunning {
                        // While yt-dlp joins picture and sound it reports nothing; the last percentage stays.
                        it.copy(state = state, percent = p.percent ?: it.percent.takeIf { _ -> it.state == state }, speed = p.speed, eta = p.eta)
                    }
                },
            ).run(known)
            val now = System.currentTimeMillis()
            val saved = queue.update(id) {
                it.copy(
                    state = JobState.DONE, percent = 100.0, speed = null, eta = null, interruption = null,
                    files = done.files, failedItems = done.failedItems, finishedAt = now,
                )
            }
            if (saved != null) history.add(HistoryEntry(now, saved.title, job.request.url, job.request.platform, saved.thumbnail, done.files))
            synchronized(answers) { answers.remove(id) }
            File(workFolder, "$id").deleteRecursively()
        } catch (_: Stopped) {
            // Whoever stopped it has already set the state.
        } catch (e: Exception) {
            if (stop.stopped) return
            AppLog.add("Download $id (${job.request.platform}): ${e as? EngineError ?: e.stackTraceToString()}")
            val error = e as? EngineError ?: EngineError(ErrorCode.INTERNAL)
            if (error.code == ErrorCode.NETWORK) {
                whileRunning { it.interrupted(if (wasBlocked()) Interruption.BACKGROUND else Interruption.NETWORK) }
            } else {
                synchronized(answers) { answers.remove(id) }
                whileRunning { it.copy(state = JobState.FAILED, error = error.code, speed = null, eta = null, finishedAt = System.currentTimeMillis()) }
            }
        }
    }

    private fun DownloadJob.interrupted(reason: Interruption) =
        copy(state = JobState.INTERRUPTED, interruption = reason, speed = null, eta = null)

    /** False if it was not running. */
    private fun stop(id: Long): Boolean {
        val signal = synchronized(running) { running[id] } ?: return false
        // Finding the programs takes a moment, and the screens call this.
        scope.launch { signal.stop() }
        return true
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        } catch (e: IllegalStateException) {
            // Android does not let an app that is not on screen start work.
            AppLog.add("The download service could not start: $e")
            interruptAll(Interruption.BACKGROUND)
        }
    }

    private fun prefs() = app.getSharedPreferences("engine", Context.MODE_PRIVATE)

    /** Android can cut an app in the background off from the internet although the phone is online. */
    private fun watchNetwork() {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                // An app with nothing to do is cut off as well, which says nothing about a later download.
                if (blocked && queue.jobs.value.any { it.state.isRunning }) blockedAt = SystemClock.elapsedRealtime()
            }

            /** yt-dlp keeps trying for a few minutes; the last speed would be wrong all that time. */
            override fun onLost(network: Network) = queue.jobs.value.filter { it.state.isRunning }.forEach { job ->
                queue.update(job.id) { it.copy(speed = null, eta = null) }
            }
        }
        runCatching { app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback) }
            .onFailure { AppLog.add("The network cannot be watched: $it") }
    }

    /** yt-dlp tries for a few minutes before it gives up, so the cause may lie a little back. */
    private fun wasBlocked(): Boolean {
        if (PowerSettings.isUnrestricted(app)) return false
        val recently = blockedAt >= 0 && SystemClock.elapsedRealtime() - blockedAt < 5 * 60 * 1000
        return recently || app.getSystemService(PowerManager::class.java).isDeviceIdleMode
    }

    /** Why downloads that were running when the app ended did not go on. */
    private fun lastExit(): Interruption {
        val boots = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val before = prefs().getInt("boots", boots)
        prefs().edit { putInt("boots", boots) }
        if (boots != before) return Interruption.REBOOT
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || PowerSettings.isUnrestricted(app)) return Interruption.CLOSED
        val exit = runCatching { app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1) }
            .getOrNull()?.firstOrNull() ?: return Interruption.CLOSED
        AppLog.add("The app ended last time: reason ${exit.reason}, ${exit.description}")
        return exitReason(exit.reason, exit.description.orEmpty())
    }
}

/** Xiaomi's "clean" buttons in the recent apps end apps with a description instead of a reason of its own. */
internal fun exitReason(reason: Int, description: String) = when (reason) {
    ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
    ApplicationExitInfo.REASON_FREEZER,
    -> Interruption.BACKGROUND
    ApplicationExitInfo.REASON_OTHER -> if ("clean" in description.lowercase()) Interruption.CLOSED else Interruption.BACKGROUND
    else -> Interruption.CLOSED
}
