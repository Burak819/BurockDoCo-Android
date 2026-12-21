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

    private fun state(status: Int, location: String? = null, cookies: List<String> = emptyList(), body: String = "") =
        instagramAnswer(status, location, cookies, body).state

    @Test
    fun onlyClearAnswersMeanTheSessionHasEnded() {
        assertEquals(SessionState.ENDED, state(302, "https://www.instagram.com/accounts/login/?next=x"))
        assertEquals(SessionState.ENDED, state(403, body = """{"message":"login_required"}"""))
        assertEquals(SessionState.ENDED, state(302, "https://www.instagram.com/", listOf("sessionid=deleted; path=/")))
        assertEquals(SessionState.ENDED, state(401, cookies = listOf("csrftoken=x", "sessionid=\"\"; Max-Age=0"), body = """{"require_login":true}"""))
        // Also comes when Instagram only wants less traffic.
        assertEquals(SessionState.UNKNOWN, state(401, body = """{"message":"Please wait a few minutes","require_login":true}"""))
        assertEquals(SessionState.UNKNOWN, state(200, cookies = listOf("csrftoken=x", "sessionid=new; path=/"), body = "{}"))
        assertEquals(SessionState.UNKNOWN, state(429, body = "wait"))
        assertEquals(SessionState.UNKNOWN, state(302, "https://www.instagram.com/challenge/"))
    }

    @Test
    fun instagramTellsWhoIsSignedIn() {
        assertEquals(SessionAnswer(SessionState.VALID, "some.one"), instagramAnswer(200, null, emptyList(), """{"form_data":{"username":"some.one"}}"""))
        assertEquals(SessionAnswer(SessionState.VALID, "some.one"), instagramAnswer(200, null, emptyList(), """{"user":{"username":"some.one"}}"""))
        // A web page instead of data is made for somebody or for nobody.
        assertEquals(SessionState.VALID, state(200, body = """<html>{"NON_FACEBOOK_USER_ID":"178414","IG_USER_EIMU":"178414"}"""))
        assertEquals(SessionState.ENDED, state(200, body = """<html>{"NON_FACEBOOK_USER_ID":"0","IG_USER_EIMU":"0"}"""))
        assertEquals(SessionState.UNKNOWN, state(200, body = "<html>something else</html>"))
    }

    @Test
    fun onceADay() {
        val day = 24 * 3600 * 1000L
        assertTrue(isDaySince(0, day * 20_000))
        assertFalse(isDaySince(1000, 1000))
        assertFalse(isDaySince(1000, 999 + day))
        assertTrue(isDaySince(1000, 1000 + day))
        // The phone's clock was set back.
        assertTrue(isDaySince(5000, 1000))
    }

    private val list = """{"version":"1.0.1","versionCode":2,"size":65000000,"sha256":"${"Ab".repeat(32)}",
        "url":"https://github.com/Burak819/BurockDoCo-Download/releases/download/android-v1.0.1/BurockDoCo-Android.apk",
        "notes":{"tr":"yeni","en":"new"}}"""

    @Test
    fun readsTheListOfVersions() {
        val release = AppRelease.parse(list)
        assertEquals("1.0.1", release.version)
        assertEquals(2, release.code)
        assertEquals("ab".repeat(32), release.sha256)
        assertEquals("yeni", release.notesIn("tr"))
        assertEquals("new", release.notesIn("de"))
        assertEquals("", AppRelease.parse(list.replace("notes", "other")).notesIn("tr"))
    }

    @Test
    fun refusesAListThatIsNotAsItMustBe() {
        listOf(
            list.replace("https://github.com/Burak819/", "https://github.com/Somebody/"), list.replace("https:", "http:"),
            list.replace("android-v1.0.1/", "../../x/"), list.replace("65000000", "0"), list.replace("65000000", "900000000000"),
            list.replace("AbAb", "Ab"), list.replace("\"1.0.1\"", "\"<b>1</b>\""), list.replace("versionCode", "code"), "", "[]", "<html>",
        ).forEach { bad -> assertTrue(bad, runCatching { AppRelease.parse(bad) }.isFailure) }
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
