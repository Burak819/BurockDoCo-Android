package com.burock.doco.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread

/** "Cancel" and "pause" in the moment a download ends. */
class RunsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val queue by lazy { DownloadQueue(File(temp.root, "queue.json")) }
    private val ended = mutableListOf<StopSignal>()
    private val runs by lazy { Runs(queue, 2) { ended += it } }

    private fun add() = queue.add(Request("https://youtu.be/a", Platform.YOUTUBE), "a", null).id

    @Test
    fun cancelBeforeTheEndStopsTheWorkAndRemovesTheJob() {
        val id = add()
        val (_, signal) = runs.startNext()!!
        assertTrue(runs.cancel(id))
        assertNull(queue.get(id))
        assertEquals(listOf(signal), ended)
        // The work gets no further than this, so its partial file is deleted and nothing becomes visible.
        assertTrue(runCatching { signal.complete() }.exceptionOrNull() is Stopped)
    }

    @Test
    fun cancelAfterTheEndChangesNothing() {
        val id = add()
        val (_, signal) = runs.startNext()!!
        queue.update(id) { it.copy(state = JobState.SAVING) }
        signal.complete()
        // The file is there, the queue does not know it yet.
        assertFalse(runs.cancel(id))
        runs.pause(id)
        assertEquals(JobState.SAVING, queue.get(id)!!.state)
        assertFalse(signal.stopped)
        queue.update(id) { it.copy(state = JobState.DONE) }
        assertFalse(runs.cancel(id))
        runs.ended(id)
        // A button of a notification that is still on the screen.
        assertFalse(runs.cancel(id))
        assertEquals(JobState.DONE, queue.get(id)!!.state)
        assertTrue(ended.isEmpty())
    }

    @Test
    fun oneOfBothWinsWhenTheyComeTogether() {
        var cancelled = 0
        repeat(500) {
            val id = add()
            val (_, signal) = runs.startNext()!!
            val together = CyclicBarrier(2)
            var saved = false
            val work = thread {
                together.await()
                saved = runCatching { signal.complete() }.isSuccess
            }
            together.await()
            val removed = runs.cancel(id)
            work.join()
            assertEquals("saved and cancelled exclude each other", !saved, removed)
            assertEquals(saved, queue.get(id) != null)
            runs.ended(id)
            queue.remove(id)
            if (removed) cancelled++
        }
        println("cancel came first $cancelled times of 500")
    }

    @Test
    fun pausedJobsKeepTheirPlace() {
        val id = add()
        val (_, signal) = runs.startNext()!!
        runs.pause(id)
        assertEquals(JobState.PAUSED, queue.get(id)!!.state)
        assertTrue(signal.stopped)
        // It is put back while its last run is still ending.
        queue.update(id) { it.queued() }
        assertNull(runs.startNext())
        runs.ended(id)
        assertNotNull(runs.startNext())
    }

    @Test
    fun noMoreThanTheLimit() {
        repeat(3) { add() }
        assertNotNull(runs.startNext())
        val second = runs.startNext()!!.first.id
        assertNull(runs.startNext())
        runs.ended(second)
        assertNotNull(runs.startNext())
    }
}
