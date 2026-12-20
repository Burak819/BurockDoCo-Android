package com.burock.doco.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SessionAndUpdateTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** yt-dlp's shape: a zip archive behind a "#!" line. */
    private fun ytDlp(version: String, shebang: Boolean = true) = temp.newFile().apply {
        outputStream().use { out ->
            if (shebang) out.write("#!/usr/bin/env python3\n".toByteArray())
            ZipOutputStream(out).apply {
                listOf("__main__.py" to "import x", "yt_dlp/version.py" to "# generated\n\n__version__ = '$version'\n").forEach { (name, text) ->
                    putNextEntry(ZipEntry(name))
                    write(text.toByteArray())
                }
                finish()
            }
        }
    }

    @Test
    fun readsTheVersionOfYtDlp() {
        assertEquals("2026.12.12", YtDlpFiles.versionOf(ytDlp("2026.12.12")))
        assertEquals("2026.12.12", YtDlpFiles.versionOf(ytDlp("2026.12.12", shebang = false)))
        assertNull(YtDlpFiles.versionOf(temp.newFile().apply { writeText("#!/bin/sh\nnothing") }))
    }

    @Test
    fun onlyNewerVersionsTakeOver() {
        val files = YtDlpFiles(File(temp.root, "versions"))
        assertNull(files.version())
        files.add(ytDlp("2026.11.04"))
        files.add(ytDlp("2026.12.12"))
        // An app update that packs an older one than the app has fetched.
        val old = ytDlp("2026.12.01")
        files.add(old)
        assertFalse(old.exists())
        assertEquals("2026.12.12", files.version())
        // A download may still be using the one before.
        assertEquals(2, File(temp.root, "versions").list()!!.size)
        files.deleteOld()
        assertEquals(listOf("2026.12.12"), File(temp.root, "versions").list()!!.toList())
    }

    @Test
    fun onlyClearAnswersMeanSignedOut() {
        assertTrue(signedOut(302, "https://www.instagram.com/accounts/login/?next=x", emptyList(), ""))
        assertTrue(signedOut(403, null, emptyList(), """{"message":"login_required"}"""))
        assertTrue(signedOut(200, null, listOf("sessionid=deleted; path=/"), ""))
        assertFalse(signedOut(200, null, listOf("csrftoken=x"), "{}"))
        assertFalse(signedOut(429, null, emptyList(), "wait"))
        assertFalse(signedOut(302, "https://www.instagram.com/challenge/", emptyList(), ""))
    }

    @Test
    fun cookiesLeaveYtDlpsAnswer() {
        val json = JSONObject(
            """{"cookies":"sessionid=SECRET","formats":[{"format_id":"1","cookies":"a=SECRET","http_headers":{"Cookie":"SECRET","User-Agent":"x"}}]}""",
        )
        removeCookies(json)
        assertFalse("SECRET" in json.toString())
        assertEquals("x", json.getJSONArray("formats").getJSONObject(0).getJSONObject("http_headers").getString("User-Agent"))
    }
}
