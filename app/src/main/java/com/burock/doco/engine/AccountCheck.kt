package com.burock.doco.engine

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Asks a site who is signed in with the saved session. */
internal class AccountCheck(private val vault: CookieVault) {
    /** [signedOut] is true only if the site clearly says so; no internet or an unknown answer is no proof. */
    class Answer(val signedOut: Boolean, val username: String?)

    fun ask(platform: Platform): Answer {
        val session = vault.load(platform) ?: return Answer(true, null)
        val cookies = parseCookies(session.cookies).joinToString("; ") { "${it.name}=${it.value}" }
        return runCatching {
            if (platform == Platform.INSTAGRAM) askInstagram(cookies) else askFacebook(cookies)
        }.getOrElse {
            AppLog.add("$platform session check: ${it.javaClass.simpleName}")
            Answer(false, null)
        }
    }

    /** The "edit profile" data is for signed-in users, everybody else is sent to the login page. */
    private fun askInstagram(cookies: String) = get("https://www.instagram.com/api/v1/accounts/edit/web_form_data/", cookies, MOBILE) {
        // The public id of instagram.com's own web page.
        setRequestProperty("X-IG-App-ID", "936619743392459")
        setRequestProperty("X-Requested-With", "XMLHttpRequest")
    }.let { (status, connection) ->
        AppLog.add("Instagram session check: HTTP $status")
        val body = (if (status < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        connection.disconnect()
        val name = runCatching { JSONObject(body).child("form_data")?.text("username") }.getOrNull()
        Answer(
            signedOut(status, connection.getHeaderField("Location"), connection.headerFields["Set-Cookie"].orEmpty(), if (status in 400..499) body else ""),
            cleanUsername(name),
        )
    }

    /** facebook.com/me leads to the own profile, or to the login page. */
    private fun askFacebook(cookies: String) = get("https://www.facebook.com/me", cookies, DESKTOP) {}.let { (status, connection) ->
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        val login = status in 300..399 && "/login" in location.orEmpty()
        AppLog.add("Facebook session check: HTTP $status${if (login) ", sent to the login page" else ""}")
        Answer(login, facebookName(location).takeIf { status in 300..399 && !login })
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

internal fun signedOut(status: Int, location: String?, newCookies: List<String>, body: String) =
    newCookies.any { "sessionid=deleted" in it.lowercase() } ||
        status in 300..399 && "/accounts/login" in location.orEmpty() ||
        status in 400..499 && "login_required" in body
