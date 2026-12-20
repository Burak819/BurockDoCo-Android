package com.burock.doco.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class JobState {
    QUEUED, PREPARING, DOWNLOADING, CONVERTING, SAVING,

    /** The user stopped it and can go on later. */
    PAUSED,

    /** Something else stopped it, see [Interruption]; the user can go on later. */
    INTERRUPTED,
    DONE, FAILED;

    val isRunning get() = this in PREPARING..SAVING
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
    val request: Request,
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
)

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
    fun add(request: Request, title: String, thumbnail: String?): DownloadJob {
        val id = maxOf(System.currentTimeMillis(), (state.value.maxOfOrNull { it.id } ?: 0) + 1)
        return DownloadJob(id, request, title, thumbnail).also { change(state.value + it) }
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
        return update(next.id) { it.copy(state = JobState.PREPARING, speed = null, eta = null) }
    }

    /** For the start of the app: what was running did not survive. Finished jobs stay for a day. */
    @Synchronized
    fun recover(reason: Interruption, now: Long) = change(
        state.value.filterNot { it.state.isFinished && now - it.finishedAt > DAY }
            .map { if (it.state.isRunning) it.copy(state = JobState.INTERRUPTED, interruption = reason, speed = null, eta = null) else it },
    )

    private fun change(jobs: List<DownloadJob>, important: Boolean = true) {
        state.value = jobs
        val now = System.nanoTime()
        if (!important && now - savedAt < SAVE_EVERY) return
        savedAt = now
        val fresh = File(file.path + ".new")
        fresh.writeText(JSONArray(jobs.map(::toJson)).toString())
        check(fresh.renameTo(file) || file.delete() && fresh.renameTo(file)) { "could not write $file" }
    }

    /** A damaged file must not keep the app from starting, and one unreadable job must not cost the others. */
    private fun load(): List<DownloadJob> = runCatching {
        JSONArray(file.readText()).toList().mapNotNull { runCatching { fromJson(it as JSONObject) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun toJson(job: DownloadJob) = JSONObject()
        .put("id", job.id).put("request", job.request.toJson()).put("title", job.title).put("thumbnail", job.thumbnail)
        .put("state", job.state.name).put("percent", job.percent).put("interruption", job.interruption?.name)
        .put("error", job.error?.name).put("failedItems", job.failedItems).put("finishedAt", job.finishedAt)
        .put("files", filesToJson(job.files))

    private fun fromJson(json: JSONObject) = DownloadJob(
        id = json.getLong("id"), request = Request.parse(json.getJSONObject("request")), title = json.getString("title"),
        thumbnail = json.text("thumbnail"), state = JobState.valueOf(json.getString("state")), percent = json.number("percent"),
        interruption = json.text("interruption")?.let(Interruption::valueOf), error = json.text("error")?.let(ErrorCode::valueOf),
        files = filesFromJson(json), failedItems = json.getInt("failedItems"), finishedAt = json.getLong("finishedAt"),
    )

    private companion object {
        const val DAY = 24 * 3600 * 1000L
        const val SAVE_EVERY = 5_000_000_000L
    }
}

internal fun filesToJson(files: List<SavedFile>) =
    JSONArray(files.map { JSONObject().put("uri", it.uri).put("kind", it.kind.name).put("label", it.label) })

internal fun filesFromJson(json: JSONObject) = json.list("files").filterIsInstance<JSONObject>()
    .map { SavedFile(it.getString("uri"), MediaKind.valueOf(it.getString("kind")), it.getString("label")) }
