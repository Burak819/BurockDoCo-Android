package com.burock.doco.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

enum class JobState {
    QUEUED,

    /** There is no internet; it goes on by itself when there is. */
    WAITING,
    PREPARING, DOWNLOADING, REPAIRING, CONVERTING, SAVING,

    /** The user stopped it and can go on later. */
    PAUSED,

    /** Something else stopped it, see [Interruption]; the user can go on later. */
    INTERRUPTED,
    DONE, FAILED;

    val isRunning get() = this in PREPARING..SAVING

    /** Goes on without the user. */
    val isOpen get() = this in QUEUED..SAVING
    val isFinished get() = this == DONE || this == FAILED

    /** Waits for the user's "go on". */
    val isStopped get() = this == PAUSED || this == INTERRUPTED
}

enum class Interruption {
    /** The phone stopped the app or its connection in the background. */
    BACKGROUND,

    /** Android's limit of about six hours a day for work in the background. */
    TIME_LIMIT,
    REBOOT, CLOSED, NETWORK,
}

data class DownloadJob(
    val id: Long,
    val work: Work,
    val title: String,
    val thumbnail: String? = null,
    val state: JobState = JobState.QUEUED,
    /** 0–100, null while unknown. */
    val percent: Double? = null,
    val speed: Double? = null,
    val eta: Double? = null,
    val interruption: Interruption? = null,
    val error: ErrorCode? = null,
    val files: List<SavedFile> = emptyList(),
    /** Items of a post that could not be downloaded although the rest could. */
    val failedItems: Int = 0,
    val finishedAt: Long = 0,
    /** It ran before, so there may be something to go on from. */
    val started: Boolean = false,
    /** Since when it is [JobState.WAITING]. */
    val waitingSince: Long = 0,
    /** It has waited so long that nothing keeps the app running for it any more. */
    val waitedOut: Boolean = false,
    val repaired: RepairResult? = null,
) {
    /** Null for repairs. */
    val request get() = work as? Request
    val usesNetwork get() = work is Request && (state == JobState.QUEUED || state == JobState.PREPARING || state == JobState.DOWNLOADING)

    fun queued() = copy(state = JobState.QUEUED, interruption = null, error = null, waitedOut = false, speed = null, eta = null)

    fun waiting(now: Long) = copy(state = JobState.WAITING, interruption = null, error = null, waitingSince = now, waitedOut = false, speed = null, eta = null)

    fun interrupted(reason: Interruption) = copy(state = JobState.INTERRUPTED, interruption = reason, speed = null, eta = null)
}

/**
 * The downloads in order, kept in [file] so that they outlive the app and a restart of the phone. All changes go
 * through here; nothing in this class knows how a download works.
 */
class DownloadQueue(private val file: File) {
    private val state = MutableStateFlow(load())
    val jobs: StateFlow<List<DownloadJob>> = state
    private var savedAt = 0L

    fun get(id: Long): DownloadJob? = state.value.find { it.id == id }

    @Synchronized
    fun add(work: Work, title: String, thumbnail: String?, state: JobState = JobState.QUEUED): DownloadJob {
        val now = System.currentTimeMillis()
        val id = maxOf(now, (jobs.value.maxOfOrNull { it.id } ?: 0) + 1)
        return DownloadJob(id, work, title, thumbnail, state, waitingSince = now).also { change(jobs.value + it) }
    }

    /** Null if the job is gone. Progress alone is written to the file only every few seconds. */
    @Synchronized
    fun update(id: Long, change: (DownloadJob) -> DownloadJob): DownloadJob? {
        val old = get(id) ?: return null
        val new = change(old)
        if (new == old) return old
        val important = new.copy(percent = null, speed = null, eta = null) != old.copy(percent = null, speed = null, eta = null)
        change(state.value.map { if (it.id == id) new else it }, important)
        return new
    }

    @Synchronized
    fun remove(id: Long) = change(state.value.filter { it.id != id })

    /** The next waiting job, marked as started; null if none waits. [busy] ones are still ending their last run. */
    @Synchronized
    fun startNext(busy: Set<Long>): DownloadJob? {
        val next = state.value.find { it.state == JobState.QUEUED && it.id !in busy } ?: return null
        return update(next.id) { it.copy(state = JobState.PREPARING, speed = null, eta = null, started = true) }
    }

    /** There is no internet any more: everything that needs it waits from now on. The answer is what was running. */
    @Synchronized
    fun connectionLost(now: Long): List<Long> {
        val affected = jobs.value.filter { it.usesNetwork }
        if (affected.isNotEmpty()) change(jobs.value.map { if (it.usesNetwork) it.waiting(now) else it })
        return affected.filter { it.state.isRunning }.map { it.id }
    }

    /** True if something has waited for this. */
    @Synchronized
    fun connectionBack(): Boolean {
        if (jobs.value.none { it.state == JobState.WAITING }) return false
        change(jobs.value.map { if (it.state == JobState.WAITING) it.queued() else it })
        return true
    }

    /**
     * Ends the wait for the internet after [limit]: downloads that had begun ask the user to go on, those that never
     * ran go on waiting, but nothing keeps the app running for them.
     */
    @Synchronized
    fun giveUpWaiting(now: Long, limit: Long) {
        val late = jobs.value.filter { it.state == JobState.WAITING && !it.waitedOut && now - it.waitingSince >= limit }.map { it.id }
        if (late.isNotEmpty()) change(
            jobs.value.map { if (it.id !in late) it else if (it.started) it.interrupted(Interruption.NETWORK) else it.copy(waitedOut = true) },
        )
    }

    /** For the start of the app: what was running did not survive. Finished jobs stay for a day. */
    @Synchronized
    fun recover(reason: Interruption, now: Long) = change(
        state.value.filterNot { it.state.isFinished && now - it.finishedAt > DAY }
            .map {
                when {
                    it.state.isRunning -> it.interrupted(reason)
                    // Nothing waits for the connection any more until the app is opened.
                    it.state == JobState.WAITING -> it.copy(waitedOut = true)
                    else -> it
                }
            },
    )

    private fun change(jobs: List<DownloadJob>, important: Boolean = true) {
        state.value = jobs
        val now = System.nanoTime()
        if (!important && now - savedAt < SAVE_EVERY) return
        savedAt = now
        // On a full disk the app goes on with what it has in memory, and the next change tries again.
        try {
            val fresh = File(file.path + ".new")
            fresh.writeText(JSONArray(jobs.map(::toJson)).toString())
            if (!fresh.renameTo(file) && !(file.delete() && fresh.renameTo(file))) throw IOException("could not rename")
        } catch (e: IOException) {
            savedAt = 0
            AppLog.add("The queue could not be written: $e")
        }
    }

    /** A damaged file must not keep the app from starting, and one unreadable job must not cost the others. */
    private fun load(): List<DownloadJob> = runCatching {
        JSONArray(file.readText()).toList().mapNotNull { runCatching { fromJson(it as JSONObject) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun toJson(job: DownloadJob) = JSONObject()
        .put("id", job.id).put("title", job.title).put("thumbnail", job.thumbnail)
        .put("state", job.state.name).put("percent", job.percent).put("interruption", job.interruption?.name)
        .put("error", job.error?.name).put("failedItems", job.failedItems).put("finishedAt", job.finishedAt)
        .put("files", filesToJson(job.files)).put("started", job.started).put("waitingSince", job.waitingSince).put("repaired", job.repaired?.name)
        .apply {
            when (job.work) {
                is Request -> put("request", job.work.toJson())
                is Repair -> put("repair", job.work.toJson())
            }
        }

    private fun fromJson(json: JSONObject) = DownloadJob(
        id = json.getLong("id"), work = json.child("repair")?.let(Repair::parse) ?: Request.parse(json.getJSONObject("request")), title = json.getString("title"),
        thumbnail = json.text("thumbnail"), state = JobState.valueOf(json.getString("state")), percent = json.number("percent"),
        interruption = json.text("interruption")?.let(Interruption::valueOf), error = json.text("error")?.let(ErrorCode::valueOf),
        files = filesFromJson(json.getJSONArray("files")), failedItems = json.getInt("failedItems"), finishedAt = json.getLong("finishedAt"),
        started = json.optBoolean("started"), waitingSince = json.optLong("waitingSince"),
        repaired = json.text("repaired")?.let(RepairResult::valueOf),
    )

    private companion object {
        const val DAY = 24 * 3600 * 1000L
        const val SAVE_EVERY = 5_000_000_000L
    }
}

internal fun filesToJson(files: List<SavedFile>) =
    JSONArray(files.map { JSONObject().put("uri", it.uri).put("kind", it.kind.name).put("label", it.label).put("size", it.size) })

internal fun filesFromJson(json: JSONArray) = json.toList().filterIsInstance<JSONObject>()
    .map { SavedFile(it.getString("uri"), MediaKind.valueOf(it.getString("kind")), it.getString("label"), it.optLong("size")) }
