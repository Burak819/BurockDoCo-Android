package com.burock.doco.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlayerCacheTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val log = mutableListOf<String>()
    private val runs = mutableListOf<Boolean>()
    private val cache by lazy { PlayerCache(temp.root, File(temp.root, "report.txt"), log::add) }

    private fun player(name: String, age: Long = 0) = File(temp.root, "challenge-solver/$name").apply {
        parentFile!!.mkdirs()
        writeText("{}")
        setLastModified(1_700_000_000_000 - age * 1000)
    }

    /** Plays one request; each entry of [results] answers one run and [report] is what the first run leaves behind. */
    private fun request(report: String?, vararg results: Toolbox.Result, stopped: Boolean = false): Toolbox.Result {
        runs.clear()
        return cache.use({ stopped }) { withCache ->
            if (withCache && report != null) cache.report.writeText(report)
            results[runs.size].also { runs += withCache }
        }
    }

    private val ok = Toolbox.Result(0, "fine", 10)
    private val error = Toolbox.Result(1, "ERROR: Requested format is not available", 10)

    @Test
    fun successKeepsThePlayer() {
        val used = player("a")
        assertEquals(ok, request("on\nloaded $used", ok))
        assertEquals(listOf(true), runs)
        assertTrue(used.exists() && cache.isOn && log.isEmpty())
    }

    @Test
    fun failureWithCachedPlayerDeletesOnlyThatAndRunsOnceMoreWithoutCache() {
        val used = player("a")
        val other = player("b")
        val signature = File(temp.root, "youtube-sigfuncs/a").apply { parentFile!!.mkdirs(); writeText("{}") }
        val result = request("on\nloaded $used\nloaded $used\nloaded $signature", error, ok)
        assertEquals(listOf(true, false), runs)
        assertEquals(0, result.exitCode)
        assertEquals(20, result.millis)
        assertFalse(used.exists() || signature.exists())
        assertTrue(other.exists())
    }

    @Test
    fun unsolvedPlayerCountsAsFailureEvenWithExitCodeZero() {
        val used = player("a")
        val warning = "WARNING: [youtube] x: n challenge solving failed: Some (or all) formats may be missing."
        request("on\nloaded $used", Toolbox.Result(0, warning, 10), ok)
        assertEquals(listOf(true, false), runs)
        assertFalse(used.exists())
    }

    @Test
    fun secondFailureIsFinal() {
        assertEquals(1, request("on\nloaded ${player("a")}", error, error).exitCode)
        assertEquals(listOf(true, false), runs)
    }

    @Test
    fun failureWithoutCachedPlayerIsNotRepeatedAndItsPlayerNotKept() {
        val fresh = player("a")
        request("on\nstored $fresh", error)
        assertEquals(listOf(true), runs)
        assertFalse(fresh.exists())
    }

    @Test
    fun stoppedRequestIsNotRepeated() {
        val used = player("a")
        request("on\nloaded $used", Toolbox.Result(143, "", 10), stopped = true)
        assertEquals(listOf(true), runs)
        assertTrue(used.exists())
    }

    @Test
    fun keepsTheThreeLastUsedPlayers() {
        val files = (0L..4L).map { player("p$it", age = it) }
        request("on", ok)
        assertEquals(listOf(true, true, true, false, false), files.map { it.exists() })
    }

    @Test
    fun cacheThatCannotBeSwitchedOnIsLoggedAndHarmless() {
        assertEquals(ok, request("off AttributeError: gone", ok))
        assertFalse(cache.isOn)
        assertTrue("AttributeError: gone" in log.single())
        request(null, ok)
        assertEquals(2, log.size)
    }

    @Test
    fun clearRemovesEveryPlayer() {
        val file = player("a")
        cache.clear()
        assertFalse(file.exists())
    }
}
