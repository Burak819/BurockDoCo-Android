package com.burock.doco.engine

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

enum class SessionState { VALID, ENDED, UNKNOWN }

/** What a site says about a session. No internet or an answer the app does not know are no proof of anything. */
internal data class SessionAnswer(val state: SessionState, val username: String? = null)

/** Asks a site who is signed in with the saved session: once a day, and when a download asks for a sign-in. */
internal class AccountCheck(context: Context, private val vault: CookieVault) {
    private val prefs = context.getSharedPreferences("account_check", Context.MODE_PRIVATE)

    fun isDue(platform: Platform, now: Long = System.currentTimeMillis()) = isDaySince(prefs.getLong(platform.name, 0), now)

    /** Asks now and keeps the answer in the [vault]. Blocks; call it off the main thread. */
    fun check(platform: Platform): SessionState {
        prefs.edit { putLong(platform.name, System.currentTimeMillis()) }
        val answer = ask(platform)
        when (answer.state) {
            SessionState.ENDED -> vault.update(platform) { copy(expired = true) }
            SessionState.VALID -> vault.update(platform) { copy(username = answer.username ?: username, expired = false) }
            // Everything stays as it is.
            SessionState.UNKNOWN -> {}
        }
        return answer.state
    }

    private fun ask(platform: Platform): SessionAnswer {
        val session = vault.load(platform) ?: return SessionAnswer(SessionState.ENDED)
        val cookies = parseCookies(session.cookies).joinToString("; ") { "${it.name}=${it.value}" }
        return runCatching {
            if (platform == Platform.INSTAGRAM) askInstagram(cookies) else askFacebook(cookies)
        }.getOrElse {
            AppLog.add("$platform session check: ${it.javaClass.simpleName}")
            SessionAnswer(SessionState.UNKNOWN)
        }
    }

    /**
     * Both addresses give data to signed-in users only. The first one sometimes answers with a web page instead,
     * which also tells whether somebody is signed in; the second one makes up for a page that does not.
     */
    private fun askInstagram(cookies: String): SessionAnswer {
        for (path in listOf("accounts/edit/web_form_data/", "accounts/current_user/?edit=true")) {
            val (status, connection) = get("https://www.instagram.com/api/v1/$path", cookies, MOBILE) {
                // The public id of instagram.com's own web page.
                setRequestProperty("X-IG-App-ID", "936619743392459")
                setRequestProperty("X-Requested-With", "XMLHttpRequest")
            }
            val body = (if (status < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            val answer = instagramAnswer(status, connection.getHeaderField("Location"), connection.headerFields["Set-Cookie"].orEmpty(), body)
            connection.disconnect()
            // Only the kind of answer, never the name.
            val kind = if (body.trimStart().startsWith("<")) "a web page" else if (body.isEmpty()) "nothing" else "data"
            AppLog.add("Instagram session check (${path.substringBefore('?').trim('/').substringAfterLast('/')}): HTTP $status, $kind, ${answer.state}")
            if (answer.state != SessionState.UNKNOWN) return answer
        }
        return SessionAnswer(SessionState.UNKNOWN)
    }

    /** facebook.com/me leads to the own profile, or to the login page. Like a browser, or Facebook answers 400. */
    private fun askFacebook(cookies: String): SessionAnswer {
        for ((url, browser) in listOf("https://www.facebook.com/me" to DESKTOP, "https://m.facebook.com/me" to MOBILE)) {
            val (status, connection) = get(url, cookies, browser) { browserHeaders() }
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            val name = facebookName(location).takeIf { status in 300..399 }
            // Only the kind of answer, never the name.
            val kind = when {
                name != null -> "the profile"
                location == null -> "no redirect"
                else -> location.substringAfter("://").substringBefore('?').substringAfter('/').substringBefore('/').take(20)
            }
            AppLog.add("Facebook session check (${url.substringAfter("//").substringBefore('.')}): HTTP $status, $kind")
            if (name != null) return SessionAnswer(SessionState.VALID, name)
            if (status in 300..399 && "/login" in location.orEmpty()) return SessionAnswer(SessionState.ENDED)
        }
        return SessionAnswer(SessionState.UNKNOWN)
    }

    /** What a browser sends when a page is opened. */
    private fun HttpURLConnection.browserHeaders() {
        setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
        setRequestProperty("Sec-Fetch-Dest", "document")
        setRequestProperty("Sec-Fetch-Mode", "navigate")
        setRequestProperty("Sec-Fetch-Site", "none")
        setRequestProperty("Sec-Fetch-User", "?1")
        setRequestProperty("Upgrade-Insecure-Requests", "1")
    }

    private fun get(url: String, cookies: String, browser: String, more: HttpURLConnection.() -> Unit): Pair<Int, HttpURLConnection> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty("Cookie", cookies)
        connection.setRequestProperty("User-Agent", browser)
        connection.more()
        return connection.responseCode to connection
    }

    private companion object {
        const val MOBILE = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
        const val DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
    }
}

/** Every page of Instagram names the user it was made for; "0" is nobody. */
private val PAGE_USER = Regex(""""(?:NON_FACEBOOK_USER_ID|IG_USER_EIMU)":"(\d+)"""")

internal fun instagramAnswer(status: Int, location: String?, newCookies: List<String>, body: String): SessionAnswer {
    // A session that is not accepted any more is taken back.
    val takenBack = newCookies.any { Regex("""(?i)^\s*sessionid=("?"?|deleted)\s*(;|$)""").containsMatchIn(it) }
    if (takenBack || status in 300..399 && "/accounts/login" in location.orEmpty() || status in 400..499 && "login_required" in body)
        return SessionAnswer(SessionState.ENDED)
    if (status != 200) return SessionAnswer(SessionState.UNKNOWN)
    val json = runCatching { JSONObject(body) }.getOrNull()
    if (json != null) {
        val name = cleanUsername((json.child("form_data") ?: json.child("user"))?.text("username"))
        return SessionAnswer(if (name == null) SessionState.UNKNOWN else SessionState.VALID, name)
    }
    val users = PAGE_USER.findAll(body).map { it.groupValues[1] }.toSet()
    return SessionAnswer(if (users.isEmpty()) SessionState.UNKNOWN else if (users == setOf("0")) SessionState.ENDED else SessionState.VALID)
}
