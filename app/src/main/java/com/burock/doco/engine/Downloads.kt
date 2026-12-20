package com.burock.doco.engine

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import com.burock.doco.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the app does once after it was started; the first start shows it. */
enum class SetupStep { PROGRAMS, JS_ENGINE, YT_DLP, DONE, FAILED }

/**
 * The engine's front door: the screens read [queue], [history], [accounts] and [ytDlp] and call the functions here.
 * The work itself runs only while [DownloadService] keeps the app alive in the foreground.
 */
@SuppressLint("StaticFieldLeak") // The application context lives as long as the process.
object Downloads {
    /** Like on the desktop. */
    private const val MAX_RUNNING = 2

    /** Addresses in an answer work for hours, but the longer it waits the more likely something has changed. */
    private const val ANSWER_LIFETIME = 30 * 60 * 1000L

    /** How long downloads wait for the internet before the user has to continue them. */
    private const val WAIT_LIMIT = 10 * 60 * 1000L

    /** No cookies.txt is anywhere near this. */
    private const val MAX_COOKIES = 10_000_000L

    private lateinit var app: Context
    private lateinit var tools: Toolbox
    private lateinit var extractor: Extractor
    private lateinit var updater: YtDlpUpdater
    private lateinit var workFolder: File
    private lateinit var connection: Connection
    private lateinit var vault: CookieVault
    private lateinit var keepsHistory: suspend () -> Boolean
    lateinit var queue: DownloadQueue
        private set
    lateinit var history: History
        private set

    val ytDlp get() = updater.status
    val online get() = connection.online
    val accounts get() = vault.accounts

    private val setupState = MutableStateFlow(SetupStep.PROGRAMS)
    val setup: StateFlow<SetupStep> = setupState

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = mutableMapOf<Long, StopSignal>()

    /** Answers the download screen already got, so that the same link is not read twice. */
    private val answers = mutableMapOf<Long, Pair<Post, Long>>()

    /** [keepHistory] tells whether finished downloads are written down. */
    fun init(context: Context, keepHistory: suspend () -> Boolean) {
        app = context.applicationContext
        keepsHistory = keepHistory
        workFolder = File(app.noBackupFilesDir, "work")
        tools = Toolbox(app)
        vault = CookieVault(app)
        extractor = Extractor(tools, vault) { user -> ContextCompat.getContextForLanguage(app).getString(R.string.story_of, user) }
        updater = YtDlpUpdater(app, tools)
        queue = DownloadQueue(File(app.noBackupFilesDir, "queue.json"))
        history = History(app, scope)
        queue.recover(lastExit(), System.currentTimeMillis())
        scope.launch {
            val known = queue.jobs.value.map { "${it.id}" }
            workFolder.listFiles().orEmpty().filter { it.name !in known }.forEach { it.deleteRecursively() }
            // The list of finished downloads from before there was a database.
            File(app.filesDir, "history.json").delete()
            vault.open()
        }
        connection = Connection(app, ::connectionChanged) { queue.jobs.value.any { it.state.isRunning } }
        connection.watch()
    }

    // ------------------------------------------------------------------ for the screens

    /** Blocks; throws [EngineError] or [Stopped]. */
    fun read(link: Link, stop: StopSignal): Post = extractor.read(link, stop)

    fun enqueue(request: Request, post: Post, readAt: Long) {
        val job = queue.add(request, post.info.title, post.info.thumbnail, firstState())
        synchronized(answers) { answers[job.id] = post to readAt }
        begin(job)
    }

    /** A link nobody has read yet: one that was added without internet, or one from the history. */
    fun enqueue(request: Request, title: String? = null, thumbnail: String? = null) =
        begin(queue.add(request, title ?: request.url.substringAfter("://").removePrefix("www."), thumbnail, firstState()))

    fun repair(files: List<Repair>) {
        files.forEach { queue.add(it, it.name, null) }
        startService()
    }

    private fun firstState() = if (online.value) JobState.QUEUED else JobState.WAITING

    private fun begin(job: DownloadJob) {
        if (job.state == JobState.WAITING) giveUpLater()
        startService()
    }

    fun pause(id: Long) {
        queue.update(id) { if (it.state.isOpen) it.copy(state = JobState.PAUSED, speed = null, eta = null, waitedOut = false) else it }
        stop(id)
    }

    /** Goes on where a stopped download ended; starts a failed one again. */
    fun resume(id: Long) {
        putBack(id)
        startService()
    }

    internal fun putBack(id: Long) {
        val job = queue.update(id) {
            when {
                !it.state.isStopped && it.state != JobState.FAILED -> it
                it.work is Request && !online.value -> it.waiting(System.currentTimeMillis())
                else -> it.queued()
            }
        }
        if (job?.state == JobState.WAITING) giveUpLater()
    }

    /** Ends a job and forgets it with everything it had fetched; finished ones only leave the list. */
    fun remove(id: Long) {
        (queue.get(id)?.work as? Repair)?.let(::release)
        queue.remove(id)
        synchronized(answers) { answers.remove(id) }
        // A running one cleans up when its programs have ended.
        if (!stop(id)) scope.launch { File(workFolder, "$id").deleteRecursively() }
    }

    /** Every time the app comes to the screen: yt-dlp's weekly update, and what still waits in the queue. */
    fun onAppVisible() {
        setUp()
        if (online.value) queue.connectionBack()
        if (queue.jobs.value.any { it.state == JobState.QUEUED }) startService()
    }

    /** Unpacks the programs after an install or update and looks for a newer yt-dlp. */
    fun setUp() {
        setupState.compareAndSet(SetupStep.FAILED, SetupStep.PROGRAMS)
        scope.launch {
            try {
                tools.prepare()
                if (setupState.compareAndSet(SetupStep.PROGRAMS, SetupStep.JS_ENGINE)) {
                    if (!tools.jsEngineStarts()) AppLog.add("The script engine does not start")
                    setupState.value = SetupStep.YT_DLP
                }
                updater.check(force = false)
                // A second call comes back at once while the first one is still updating.
                if (ytDlp.value.current != null) setupState.compareAndSet(SetupStep.YT_DLP, SetupStep.DONE)
            } catch (e: Exception) {
                AppLog.add("The programs could not be unpacked: $e")
                setupState.value = SetupStep.FAILED
            }
        }
    }

    fun updateYtDlp() {
        scope.launch { updater.check(force = true) }
    }

    /** Bytes of the prepared YouTube players. */
    suspend fun playerCacheSize(): Long = withContext(Dispatchers.IO) { tools.players.size() }

    suspend fun clearPlayerCache() = withContext(Dispatchers.IO) { tools.players.clear() }

    // ------------------------------------------------------------------ history

    /** The addresses of the files that are still where they were saved. */
    suspend fun existingFiles(): Set<String> = withContext(Dispatchers.IO) { MediaSaver.existing(app) }

    /** Takes a download out of the history, with its files if [withFiles]. False if Android kept one of them. */
    suspend fun forget(entry: HistoryEntry, withFiles: Boolean): Boolean = withContext(Dispatchers.IO) {
        val deleted = !withFiles || entry.files.map { MediaSaver.delete(app, it.uri) }.all { it }
        if (deleted) history.remove(entry.id)
        deleted
    }

    // ------------------------------------------------------------------ accounts

    /** Keeps a session and asks the site for the user's name. */
    internal fun connect(platform: Platform, cookies: String, imported: Boolean) {
        vault.save(platform, Session(cookies, Account(imported = imported)))
        scope.launch { checkAccount(platform) }
    }

    /** The account name the login page told. */
    internal fun nameAccount(platform: Platform, username: String) {
        vault.update(platform) { copy(username = username, expired = false) }
    }

    /** Looks whether the sessions still work, for the settings. */
    fun checkAccounts() {
        scope.launch { accounts.value.keys.forEach(::checkAccount) }
    }

    private fun checkAccount(platform: Platform) {
        val answer = AccountCheck(vault).ask(platform)
        // Without a clear answer everything stays as it is.
        if (answer.signedOut) vault.update(platform) { copy(expired = true) }
        else if (answer.username != null) vault.update(platform) { copy(username = answer.username, expired = false) }
    }

    /** Forgets the account with everything a login page has left. Main thread only. */
    fun disconnect(platform: Platform) {
        vault.clear(platform)
        LoginActivity.wipe(app)
        AppLog.add("$platform: disconnected")
    }

    /** Takes the sessions out of a cookies.txt without keeping the file. Throws the [EngineError] to show. */
    suspend fun importCookies(uri: String): Set<Platform> = withContext(Dispatchers.IO) {
        val text = try {
            app.contentResolver.openAssetFileDescriptor(uri.toUri(), "r")!!.use { file ->
                if (file.length > MAX_COOKIES) throw EngineError(ErrorCode.COOKIES_INVALID)
                file.createInputStream().use { it.readBytes() }.decodeToString()
            }
        } catch (e: EngineError) {
            throw e
        } catch (e: Exception) {
            throw EngineError(ErrorCode.FILE_GONE, detail = e.javaClass.simpleName)
        }
        val sessions = importedSessions(text, System.currentTimeMillis() / 1000)
        sessions.forEach { (platform, cookies) -> connect(platform, cookies, imported = true) }
        sessions.keys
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
        queue.jobs.value.filter { it.state.isOpen }.forEach { job ->
            // Links that were added without internet start when the app is opened with it.
            queue.update(job.id) { if (it.state == JobState.WAITING && !it.started) it.copy(waitedOut = true) else it.interrupted(reason) }
            stop(job.id)
        }
    }

    // ------------------------------------------------------------------ the internet connection

    private fun connectionChanged(online: Boolean) {
        if (online) return connectionIsBack()
        // Not yt-dlp's own patience of several minutes: it would not notice when the connection is back.
        queue.connectionLost(System.currentTimeMillis()).forEach(::stop)
        giveUpLater()
    }

    /** Also when Android wakes the app for this, see [ConnectionJob]. Main thread only. */
    internal fun connectionIsBack() {
        val waited = queue.jobs.value.filter { it.state == JobState.WAITING }.map { it.id }
        if (!queue.connectionBack()) return
        if (DownloadService.active) pump() else startService {
            // Android's rule for apps in the background; they start when the app is opened.
            waited.forEach { id -> queue.update(id) { it.waiting(it.waitingSince).copy(waitedOut = true) } }
        }
    }

    private fun giveUpLater() {
        scope.launch {
            // A little more, so that those that began to wait just now are due as well.
            delay(WAIT_LIMIT + 1000)
            queue.giveUpWaiting(System.currentTimeMillis(), WAIT_LIMIT)
            if (queue.jobs.value.any { it.state == JobState.WAITING && it.waitedOut }) ConnectionJob.schedule(app)
        }
    }

    // ------------------------------------------------------------------ inside

    private suspend fun run(job: DownloadJob, stop: StopSignal) {
        val id = job.id
        val folder = File(workFolder, "$id")
        // Late messages of a download that is stopping must not bring it back to life.
        fun whileRunning(change: (DownloadJob) -> DownloadJob) = queue.update(id) { if (it.state.isRunning) change(it) else it }
        fun onProgress(p: Progress) {
            val state = JobState.valueOf(p.step.name)
            whileRunning {
                // While yt-dlp joins picture and sound it reports nothing; the last percentage stays.
                it.copy(state = state, percent = p.percent ?: it.percent.takeIf { _ -> it.state == state }, speed = p.speed, eta = p.eta)
            }
        }
        fun finish(files: List<SavedFile>, failedItems: Int = 0, repaired: RepairResult? = null) = queue.update(id) {
            it.copy(
                state = JobState.DONE, percent = 100.0, speed = null, eta = null, interruption = null,
                files = files, failedItems = failedItems, repaired = repaired, finishedAt = System.currentTimeMillis(),
            )
        }
        try {
            when (val work = job.work) {
                is Request -> {
                    val known = synchronized(answers) { answers[id] }?.takeIf { System.currentTimeMillis() - it.second < ANSWER_LIFETIME }?.first
                    var channel: String? = null
                    val done = Pipeline(
                        app, tools, extractor, work, folder, stop,
                        onInfo = { info ->
                            channel = info.channel
                            whileRunning { it.copy(title = info.title, thumbnail = info.thumbnail) }
                        },
                        onProgress = ::onProgress,
                    ).run(known)
                    val saved = finish(done.files, done.failedItems)
                    if (saved != null && keepsHistory()) {
                        // A download again of a file that was deleted takes the place of its old entry.
                        val existing = MediaSaver.existing(app)
                        history.entries.value.orEmpty()
                            .filter { old -> old.request.url == work.url && old.files.none { it.uri in existing } }
                            .forEach { history.remove(it.id) }
                        history.add(
                            HistoryEntry(
                                time = saved.finishedAt, title = saved.title, channel = channel, thumbnail = saved.thumbnail,
                                request = work, files = done.files,
                            ),
                        )
                    }
                }
                is Repair -> {
                    val (file, result) = RepairRun(app, tools, work, folder, stop, ::onProgress).run()
                    finish(listOf(file), repaired = result)
                    release(work)
                }
            }
            synchronized(answers) { answers.remove(id) }
            folder.deleteRecursively()
        } catch (_: Stopped) {
            // Whoever stopped it has already set the state.
        } catch (e: Exception) {
            if (stop.stopped) return
            AppLog.add("Job $id (${job.request?.platform ?: "repair"}): ${e as? EngineError ?: e.stackTraceToString()}")
            val error = e as? EngineError ?: EngineError(ErrorCode.INTERNAL)
            if (error.code == ErrorCode.NETWORK) {
                whileRunning { it.interrupted(if (connection.wasBlocked()) Interruption.BACKGROUND else Interruption.NETWORK) }
            } else {
                synchronized(answers) { answers.remove(id) }
                if (job.work is Repair) folder.deleteRecursively()
                whileRunning { it.copy(state = JobState.FAILED, error = error.code, speed = null, eta = null, finishedAt = System.currentTimeMillis()) }
            }
        }
    }

    /** Gives back the lasting permission for a file the user chose; Android grants only so many. */
    private fun release(repair: Repair) {
        runCatching { app.contentResolver.releasePersistableUriPermission(repair.uri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** False if it was not running. */
    private fun stop(id: Long): Boolean {
        val signal = synchronized(running) { running[id] } ?: return false
        // Finding the programs takes a moment, and the screens call this.
        scope.launch { signal.stop() }
        return true
    }

    private fun startService(refused: () -> Unit = { interruptAll(Interruption.BACKGROUND) }) {
        try {
            ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        } catch (e: IllegalStateException) {
            // Android does not let an app that is not on screen start work.
            AppLog.add("The download service could not start: $e")
            refused()
        }
    }

    private fun prefs() = app.getSharedPreferences("engine", Context.MODE_PRIVATE)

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
