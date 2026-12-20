package com.burock.doco.engine

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadQueueTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "queue.json") }
    private val queue by lazy { DownloadQueue(file) }
    private val request = Request("https://youtu.be/a", Platform.YOUTUBE)

    /** The same file after the app was closed and opened again. */
    private fun reopened(reason: Interruption = Interruption.CLOSED, now: Long = 0) = DownloadQueue(file).apply { recover(reason, now) }

    @Test
    fun startsInOrderAndSkipsBusyOnes() {
        val (a, b, c) = listOf("a", "b", "c").map { queue.add(request, it, null) }
        assertEquals(a.id, queue.startNext(emptySet())!!.id)
        assertEquals(b.id, queue.startNext(emptySet())!!.id)
        // Paused and put back while its last run is still ending.
        queue.update(a.id) { it.copy(state = JobState.QUEUED) }
        assertEquals(c.id, queue.startNext(setOf(a.id))!!.id)
        assertNull(queue.startNext(setOf(a.id)))
        assertEquals(JobState.PREPARING, queue.get(b.id)!!.state)
    }

    @Test
    fun runningDownloadsComeBackAsInterrupted() {
        val running = queue.add(request, "running", "https://t/x.jpg")
        val waiting = queue.add(request, "waiting", null)
        val paused = queue.add(request, "paused", null)
        queue.update(running.id) { it.copy(state = JobState.DOWNLOADING, percent = 62.0, speed = 5.0) }
        queue.update(paused.id) { it.copy(state = JobState.PAUSED) }
        val later = reopened(Interruption.REBOOT)
        assertEquals(
            running.copy(state = JobState.INTERRUPTED, percent = 62.0, interruption = Interruption.REBOOT), later.get(running.id),
        )
        assertEquals(listOf(JobState.INTERRUPTED, JobState.QUEUED, JobState.PAUSED), later.jobs.value.map { it.state })
        assertEquals(waiting.request, later.get(waiting.id)!!.request)
    }

    @Test
    fun finishedOnesStayForADay() {
        val done = queue.add(request, "done", null)
        val files = listOf(SavedFile("content://media/1", MediaKind.VIDEO, "1080p"))
        queue.update(done.id) { it.copy(state = JobState.DONE, files = files, finishedAt = 1000) }
        assertEquals(files, reopened(now = 2000).get(done.id)!!.files)
        assertNull(reopened(now = 1000 + 25 * 3600 * 1000).get(done.id))
    }

    @Test
    fun progressAloneIsNotWrittenEveryTime() {
        val job = queue.add(request, "a", null)
        queue.update(job.id) { it.copy(state = JobState.DOWNLOADING) }
        val written = file.readText()
        queue.update(job.id) { it.copy(percent = 10.0) }
        assertEquals(written, file.readText())
        assertEquals(10.0, queue.get(job.id)!!.percent!!, 0.0)
        // The next change of state takes the progress along.
        queue.update(job.id) { it.copy(state = JobState.PAUSED) }
        assertEquals(10.0, reopened().get(job.id)!!.percent!!, 0.0)
    }

    @Test
    fun removedJobsStayAway() {
        val job = queue.add(request, "a", null)
        queue.remove(job.id)
        assertNull(queue.update(job.id) { it.copy(state = JobState.DONE) })
        assertTrue(queue.jobs.value.isEmpty() && reopened().jobs.value.isEmpty())
    }

    @Test
    fun damagedFileDoesNotStopTheApp() {
        file.writeText("[{\"id\":")
        assertTrue(DownloadQueue(file).jobs.value.isEmpty())
        // One job of a newer app version among good ones.
        queue.add(request, "good", null)
        file.writeText(file.readText().dropLast(1) + ",{\"id\":7,\"state\":\"TELEPORTING\"}]")
        assertEquals(listOf("good"), DownloadQueue(file).jobs.value.map { it.title })
    }

    @Test
    fun everyJobHasItsOwnNumber() {
        val ids = List(50) { queue.add(request, "$it", null).id }
        assertEquals(ids.distinct(), ids)
        assertEquals(ids.sorted(), ids)
    }

    @Test
    fun whyTheAppEnded() {
        assertEquals(Interruption.BACKGROUND, exitReason(ApplicationExitInfo.REASON_LOW_MEMORY, ""))
        assertEquals(Interruption.BACKGROUND, exitReason(ApplicationExitInfo.REASON_OTHER, "PowerKeeper kill"))
        assertEquals(Interruption.CLOSED, exitReason(ApplicationExitInfo.REASON_OTHER, "SwipeUpClean"))
        assertEquals(Interruption.CLOSED, exitReason(ApplicationExitInfo.REASON_USER_REQUESTED, ""))
        assertEquals(Interruption.CLOSED, exitReason(ApplicationExitInfo.REASON_CRASH, ""))
    }

    @Test
    fun historyKeepsTheNewestFirst() {
        val path = File(temp.root, "history.json")
        fun entry(n: Long) = HistoryEntry(n, "t$n", "https://x.com/$n", Platform.X, null, listOf(SavedFile("content://$n", MediaKind.PHOTO, "JPG")))
        History(path).apply { add(entry(1)); add(entry(2)) }
        assertEquals(listOf(entry(2), entry(1)), History(path).entries.value)
    }
}
