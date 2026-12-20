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
    private val cache by lazy { PlayerCache(temp.root, log::add) }
    private var used = emptyList<File>()

    private fun player(name: String, age: Long = 0) = File(temp.root, "challenge-solver/$name").apply {
        parentFile!!.mkdirs()
        writeText("{}")
        setLastModified(1_700_000_000_000 - age * 1000)
    }

    /** Plays one request; each entry of [results] answers one run and [report] is what the first run leaves behind. */
    private fun request(report: String?, vararg results: Toolbox.Result, stopped: Boolean = false): Toolbox.Result {
        runs.clear()
        val file = File(temp.root, "report.txt").apply { delete() }
        val outcome = cache.use(file, { stopped }) { withCache ->
            if (withCache && report != null) file.writeText(report)
            results[runs.size].also { runs += withCache }
        }
        used = outcome.used
        return outcome.result
    }

    private fun failure(text: String) = Toolbox.Result(1, "", text)
    private val ok = Toolbox.Result(0, "fine", "")
    private val error = failure("ERROR: Requested format is not available")

    @Test
    fun successKeepsThePlayer() {
        val player = player("a")
        assertEquals(ok, request("on\nloaded $player", ok))
        assertEquals(listOf(true), runs)
        assertTrue(player.exists() && log.isEmpty())
        assertEquals(listOf(player), used)
    }

    @Test
    fun failureWithCachedPlayerDeletesOnlyThatAndRunsOnceMoreWithoutCache() {
        val used = player("a")
        val other = player("b")
        val signature = File(temp.root, "youtube-sigfuncs/a").apply { parentFile!!.mkdirs(); writeText("{}") }
        val result = request("on\nloaded $used\nloaded $used\nloaded $signature", error, ok)
        assertEquals(listOf(true, false), runs)
        assertEquals(0, result.exitCode)
        assertFalse(used.exists() || signature.exists())
        assertTrue(other.exists())
    }

    @Test
    fun unsolvedPlayerCountsAsFailureEvenWithExitCodeZero() {
        val used = player("a")
        val warning = "WARNING: [youtube] x: n challenge solving failed: Some (or all) formats may be missing."
        request("on\nloaded $used", Toolbox.Result(0, "{}", warning), ok)
        assertEquals(listOf(true, false), runs)
        assertFalse(used.exists())
    }

    @Test
    fun networkProblemsDoNotBlameThePlayer() {
        val player = player("a")
        listOf(
            "ERROR: [youtube] x: Unable to download API page: <urlopen error [Errno 7] No address associated with hostname>",
            "ERROR: [youtube] x: Unable to download API page: The read operation timed out",
            "ERROR: [youtube] x: ('Connection aborted.', ConnectionResetError(104, 'Connection reset by peer'))",
            // The dropped connection also leaves yt-dlp without formats.
            "WARNING: [youtube] x: Only images are available for download\nERROR: [youtube] x: Unable to download webpage: timed out",
        ).forEach {
            request("on\nloaded $player", failure(it))
            assertEquals(it, listOf(true), runs)
            assertTrue(it, player.exists())
        }
    }

    @Test
    fun otherErrorsDoNotBlameThePlayer() {
        val player = player("a")
        listOf("ERROR: [youtube] x: Private video", "ERROR: [youtube] x: Video unavailable", "ERROR: unable to write data: No space left").forEach {
            request("on\nloaded $player", failure(it))
            assertEquals(it, listOf(true), runs)
            assertTrue(it, player.exists())
        }
    }

    @Test
    fun anEarlierRetryDoesNotHideAPlayerProblem() {
        val player = player("a")
        val text = "WARNING: [youtube] Unable to download webpage: timed out. Retrying (1/3)...\nERROR: [youtube] x: Requested format is not available"
        request("on\nloaded $player", failure(text), ok)
        assertEquals(listOf(true, false), runs)
        assertFalse(player.exists())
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
        request("on\nloaded $used", failure("ERROR: Requested format is not available"), stopped = true)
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
