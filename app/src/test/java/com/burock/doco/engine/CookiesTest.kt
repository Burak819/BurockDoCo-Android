package com.burock.doco.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CookiesTest {
    private val now = 1000L

    private fun line(domain: String, name: String, value: String = "v", expires: Long = 2000) = "$domain\tTRUE\t/\tTRUE\t$expires\t$name\t$value"

    @Test
    fun importTakesOnlyTheSitesOwnCookies() {
        val file = listOf(
            "# Netscape HTTP Cookie File", "", "#HttpOnly_" + line(".instagram.com", "sessionid"), line("www.instagram.com", "mid"),
            line(".facebook.com", "c_user"), line(".facebook.com", "xs", expires = 0), line(".bank.example", "login"), line("notinstagram.com", "sessionid"),
        ).joinToString("\r\n")
        val sessions = importedSessions(file, now)
        assertEquals(setOf(Platform.INSTAGRAM, Platform.FACEBOOK), sessions.keys)
        assertEquals(listOf("sessionid", "mid"), parseCookies(sessions[Platform.INSTAGRAM]!!).map { it.name })
        assertEquals(listOf("c_user", "xs"), parseCookies(sessions[Platform.FACEBOOK]!!).map { it.name })
        assertTrue(sessions[Platform.INSTAGRAM]!!.startsWith("# Netscape"))
    }

    @Test
    fun importSaysWhatIsWrong() {
        fun code(text: String) = assertThrows(EngineError::class.java) { importedSessions(text, now) }.code
        assertEquals(ErrorCode.COOKIES_INVALID, code("[{\"name\": \"sessionid\"}]"))
        assertEquals(ErrorCode.COOKIES_NO_SESSION, code(line(".instagram.com", "sessionid", expires = 900)))
        assertEquals(ErrorCode.COOKIES_NO_SESSION, code(line(".facebook.com", "c_user")))
        assertEquals(ErrorCode.COOKIES_NO_SESSION, code(line(".instagram.com", "sessionid", value = "")))
    }

    @Test
    fun loginCookiesBecomeACookieFile() {
        val text = netscape(mapOf("sessionid" to "a=b", "mid" to "m"), Platform.INSTAGRAM, now)
        val lines = text.trim().lines().drop(1)
        assertEquals(listOf(".instagram.com", "TRUE", "/", "TRUE", "${now + 365 * 24 * 3600}", "sessionid", "a=b"), lines[0].split("\t"))
        assertTrue(hasSession(parseCookies(text), Platform.INSTAGRAM, now))
        assertFalse(hasSession(parseCookies(text), Platform.FACEBOOK, now))
    }

    @Test
    fun sessionsOfTheFirstVersionsStillWork() {
        val old = JSONObject(mapOf("sessionid" to "abc", "ds_user_id" to "7")).toString()
        val session = readSession(old, Platform.INSTAGRAM, now)
        assertTrue(hasSession(parseCookies(session.cookies), Platform.INSTAGRAM, now))
        assertEquals(Account(), session.account)
        assertFalse("abc" in session.toString())
        val new = JSONObject().put("cookies", session.cookies).put("username", "kullanici").put("imported", true).toString()
        assertEquals(Account("kullanici", imported = true), readSession(new, Platform.INSTAGRAM, now).account)
        // A year later the cookies are too old.
        assertTrue(readSession(new, Platform.INSTAGRAM, now + 366L * 24 * 3600).account.expired)
    }

    @Test
    fun userNames() {
        assertEquals("kullanici", facebookName("https://www.facebook.com/kullanici?ref=1"))
        listOf("https://www.facebook.com/profile.php?id=1", "https://www.facebook.com/login/?next=me", "https://www.facebook.com/", null)
            .forEach { assertNull(it, facebookName(it)) }
        assertNull(cleanUsername("<script>"))
    }
}
