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
    fun withoutInternetDownloadsWaitAndRepairsGoOn() {
        val running = queue.add(request, "running", null)
        val saving = queue.add(request, "saving", null)
        val repair = queue.add(Repair("content://a", "a.mp4", RepairMode.REMUX), "a.mp4", null)
        val queued = queue.add(request, "queued", null)
        val paused = queue.add(request, "paused", null)
        queue.update(running.id) { it.copy(state = JobState.DOWNLOADING, percent = 40.0, speed = 5.0, started = true) }
        queue.update(saving.id) { it.copy(state = JobState.SAVING) }
        queue.update(paused.id) { it.copy(state = JobState.PAUSED) }
        assertEquals(listOf(running.id), queue.connectionLost(1000))
        fun states() = listOf(running, saving, repair, queued, paused).map { queue.get(it.id)!!.state }
        assertEquals(listOf(JobState.WAITING, JobState.SAVING, JobState.QUEUED, JobState.WAITING, JobState.PAUSED), states())
        assertEquals(40.0, queue.get(running.id)!!.percent!!, 0.0)
        assertNull(queue.get(running.id)!!.speed)
        assertTrue(queue.connectionBack())
        assertEquals(listOf(JobState.QUEUED, JobState.SAVING, JobState.QUEUED, JobState.QUEUED, JobState.PAUSED), states())
        assertEquals(false, queue.connectionBack())
    }

    @Test
    fun aLongWaitEnds() {
        val begun = queue.add(request, "begun", null)
        queue.startNext(emptySet())
        val fresh = queue.add(request, "fresh", null)
        queue.connectionLost(1000)
        queue.giveUpWaiting(1999, 1000)
        assertEquals(listOf(JobState.WAITING, JobState.WAITING), queue.jobs.value.map { it.state })
        queue.giveUpWaiting(2000, 1000)
        assertEquals(JobState.INTERRUPTED to Interruption.NETWORK, queue.get(begun.id)!!.let { it.state to it.interruption })
        assertTrue(queue.get(fresh.id)!!.let { it.state == JobState.WAITING && it.waitedOut })
        // Only the one that still waits goes on by itself.
        queue.connectionBack()
        assertEquals(listOf(JobState.INTERRUPTED, JobState.QUEUED), queue.jobs.value.map { it.state })
        assertEquals(false, queue.get(fresh.id)!!.waitedOut)
    }

    @Test
    fun waitingOnesSurviveARestart() {
        val job = queue.add(request, "later", null, JobState.WAITING)
        val repair = Repair("content://a", "a.mp4", RepairMode.WHATSAPP)
        val fixed = queue.add(repair, "a.mp4", null)
        queue.update(fixed.id) { it.copy(state = JobState.DONE, repaired = RepairResult.ALREADY_FINE) }
        val later = reopened()
        assertTrue(later.get(job.id)!!.let { it.state == JobState.WAITING && it.waitedOut })
        assertEquals(repair to RepairResult.ALREADY_FINE, later.get(fixed.id)!!.let { it.work to it.repaired })
    }

    @Test
    fun onlyANetworkThatWorkedBeforeCountsAsLost() {
        val rule = OnlineRule()
        assertTrue(rule.available())
        assertTrue(rule.checked(false)) // Android could never confirm it; it may still work.
        assertTrue(rule.checked(true))
        assertEquals(false, rule.checked(false))
        assertTrue(rule.checked(true))
        assertTrue(rule.available() && rule.checked(false))
    }

    @Test
    fun historySearch() {
        val files = listOf(SavedFile("content://1", MediaKind.VIDEO, "1080p", 5), SavedFile("content://2", MediaKind.PHOTO, "JPG", 7))
        val entry = HistoryEntry(1, 1000, "Işık Şehri", "NASA", null, request, files)
        listOf("", " ışık ", "ISIK".replace('S', 'ş'), "şehri", "nasa", "YOUTUBE", "1080").forEach { assertTrue(it, entry.matches(it)) }
        assertEquals(false, entry.matches("tiktok"))
        assertEquals(listOf(true, false, true), MediaKind.entries.map(entry::has))
        assertEquals(12L, entry.size)
        // What the database keeps as text.
        val text = HistoryConverters()
        assertEquals(files, text.textToFiles(text.filesToText(files)))
        assertEquals(request, text.textToRequest(text.requestToText(request)))
    }

    @Test
    fun aFullDiskDoesNotStopTheApp() {
        val broken = DownloadQueue(File(temp.root, "missing/queue.json"))
        val job = broken.add(request, "a", null)
        broken.update(job.id) { it.copy(state = JobState.FAILED, error = ErrorCode.DISK_FULL) }
        broken.recover(Interruption.CLOSED, 0)
        assertEquals(ErrorCode.DISK_FULL, broken.get(job.id)!!.error)
        // There is room again: the next change is written.
        File(temp.root, "missing").mkdirs()
        broken.update(job.id) { it.copy(percent = 5.0) }
        assertEquals(1, DownloadQueue(File(temp.root, "missing/queue.json")).jobs.value.size)
    }
}
