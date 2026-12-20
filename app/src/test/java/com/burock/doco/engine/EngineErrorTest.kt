package com.burock.doco.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineErrorTest {
    private fun code(text: String, platform: Platform? = Platform.YOUTUBE, session: Boolean = false) = mapToolError(text, platform, session).code

    @Test
    fun instagramWithoutAndWithASession() {
        val text = "ERROR: [Instagram] abc: Requested content is not available, rate-limit reached or login required. Use --cookies"
        assertEquals(ErrorCode.LOGIN_REQUIRED_ACCOUNT, code(text, Platform.INSTAGRAM))
        assertEquals(ErrorCode.SESSION_EXPIRED, code(text, Platform.INSTAGRAM, true))
        assertTrue(ErrorCode.LOGIN_REQUIRED_ACCOUNT.asksForLogin(Platform.INSTAGRAM))
        assertFalse(ErrorCode.WITHHELD_STORY.asksForLogin(Platform.INSTAGRAM))
    }

    @Test
    fun privateVideos() {
        assertEquals(ErrorCode.PRIVATE_ACCOUNT, code("ERROR: [facebook] 123: This video is private", Platform.FACEBOOK))
        assertEquals(ErrorCode.PRIVATE, code("WARNING: [youtube] No supported JavaScript runtime\nERROR: [youtube] x: Private video. Sign in if you've been granted access"))
    }

    @Test
    fun networkUnavailableAndUnknown() {
        assertEquals(ErrorCode.NETWORK, code("ERROR: [youtube] x: Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>"))
        assertEquals(ErrorCode.UNAVAILABLE, code("ERROR: [youtube] aaaaaaaaaaa: This video is unavailable"))
        assertEquals(ErrorCode.UNAVAILABLE, code("ERROR: unable to download webpage: HTTP Error 404: Not Found"))
        assertEquals(ErrorCode.FORBIDDEN, code("ERROR: unable to download video data: HTTP Error 403: Forbidden"))
        val unknown = mapToolError("ERROR: something new happened", null, false)
        assertEquals(ErrorCode.DOWNLOAD_FAILED to "ERROR: something new happened", unknown.code to unknown.detail)
    }

    /** yt-dlp goes back to the start of the line before its own message. */
    @Test
    fun aDownloadThatLostTheNetwork() {
        val output = "WARNING: [download] Got error: timed out. Retrying (10/10)...\r\n" +
            "ERROR: \r[download] Got error: HTTPSConnection(host='x.googlevideo.com'): Failed to resolve 'x.googlevideo.com'. Giving up after 10 retries\n"
        val read = StringBuffer().also { readErrors(output.byteInputStream(), it) }.toString()
        val error = mapToolError(read, Platform.YOUTUBE, false)
        assertEquals(ErrorCode.NETWORK, error.code)
        assertTrue(error.detail, "Failed to resolve" in error.detail)
        assertFalse(PlayerCache.blamesPlayer("WARNING: nsig extraction failed\n$read"))
    }

    /** After a lost connection yt-dlp reads the link again by itself and then finds no formats. */
    @Test
    fun theLostNetworkCountsMoreThanTheMissingFormat() {
        val missing = "ERROR: [youtube] x: Requested format is not available. Use --list-formats"
        assertEquals(ErrorCode.FORMAT_UNAVAILABLE, mapToolError(missing, Platform.YOUTUBE, false).code)
        assertEquals(ErrorCode.NETWORK, mapToolError("ERROR: \r[download] Got error: timed out\n$missing", Platform.YOUTUBE, false).code)
    }

    @Test
    fun networkProblems() {
        listOf(
            "ERROR: [youtube] x: Unable to download API page: The read operation timed out",
            "ERROR: unable to download video data: [Errno 104] Connection reset by peer",
            "ERROR: [download] Got error: 1234 bytes read, 5678 more expected",
        ).forEach { assertTrue(it, isNetworkProblem(it)) }
        listOf("ERROR: unable to download webpage: HTTP Error 403: Forbidden", "ERROR: Requested format is not available")
            .forEach { assertFalse(it, isNetworkProblem(it)) }
    }
}
