package com.burock.doco.engine

/**
 * The jobs that run right now, at most [max], and what the user's buttons do to them. A button can be pressed in the
 * very moment a job is done; whichever was first counts, see [StopSignal.complete]. [end] ends the programs of a
 * stopped job, which takes a moment and so must not happen on the thread that calls it.
 */
internal class Runs(private val queue: DownloadQueue, private val max: Int, private val end: (StopSignal) -> Unit) {
    private val signals = mutableMapOf<Long, StopSignal>()

    /** The next waiting job, marked as started; null if none waits or there is no room. */
    @Synchronized
    fun startNext(): Pair<DownloadJob, StopSignal>? {
        if (signals.size >= max) return null
        // One that was just paused may still be ending.
        val next = queue.startNext(signals.keys) ?: return null
        return next to StopSignal().also { signals[next.id] = it }
    }

    @Synchronized
    fun ended(id: Long) {
        signals -= id
    }

    @Synchronized
    fun isRunning(id: Long) = id in signals

    /** Takes a job out of the queue. False if it is done: then it stays, with its files and its place in the history. */
    @Synchronized
    fun cancel(id: Long): Boolean {
        if (queue.get(id)?.state == JobState.DONE || !stop(id)) return false
        queue.remove(id)
        return true
    }

    @Synchronized
    fun pause(id: Long) {
        if (queue.get(id)?.state?.isOpen != true || !stop(id)) return
        queue.update(id) { it.copy(state = JobState.PAUSED, speed = null, eta = null, waitedOut = false) }
    }

    /** False if it was too late to stop it. */
    @Synchronized
    fun stop(id: Long): Boolean {
        val signal = signals[id] ?: return true
        if (!signal.request()) return false
        end(signal)
        return true
    }
}
