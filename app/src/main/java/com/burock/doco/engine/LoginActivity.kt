package com.burock.doco.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.burock.doco.R
import org.json.JSONTokener

/** The user signs in on the site's own page; only the resulting cookies are kept, encrypted. */
class LoginActivity : ComponentActivity() {
    private val platform by lazy { Platform.valueOf(intent.getStringExtra(PLATFORM)!!) }
    private val site by lazy { "https://www.${platform.site}" }
    private var done = false
    private lateinit var web: WebView
    private lateinit var frame: FrameLayout

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps the password out of screenshots and the recent apps list.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        // From here on the page may write cookies; if the app is killed, its next start wipes them.
        open++
        leftovers(this).edit(commit = true) { putBoolean(LEFTOVERS, true) }
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) = takeCookies()
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = takeCookies()
        }
        // A WebView draws under its own padding, so the room for the system bars is kept by a frame around it.
        frame = FrameLayout(this).apply { addView(web) }
        setContentView(frame)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        web.loadUrl(site + if (platform == Platform.INSTAGRAM) "/accounts/login/" else "/login/")
    }

    private fun takeCookies() {
        if (done) return
        val cookies = CookieManager.getInstance().getCookie(site).orEmpty().split(';')
            .map { it.trim().split('=', limit = 2) }
            .filter { it.size == 2 }
            .associate { (name, value) -> name to value }
        val now = System.currentTimeMillis() / 1000
        val text = netscape(cookies, platform, now)
        if (!hasSession(parseCookies(text), platform, now)) return
        done = true
        try {
            Downloads.connect(platform, text, imported = false)
        } catch (e: Exception) {
            AppLog.add("$platform: the session could not be kept: ${e.javaClass.name}")
            Toast.makeText(this, R.string.err_internal, Toast.LENGTH_LONG).show()
            return close()
        }
        AppLog.add("$platform: signed in, ${cookies.size} cookies kept encrypted")
        setResult(RESULT_OK)
        // The site's own pages are not for this app: while the name is asked for, only a short line shows.
        web.visibility = View.INVISIBLE
        frame.addView(
            TextView(this).apply {
                setText(R.string.login_finishing)
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setPadding(48, 0, 48, 0)
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        lookUpName(cookies["ds_user_id"].orEmpty())
    }

    /**
     * Like the desktop app: asks the site, inside the signed-in page, who is logged in. Outside the page
     * Instagram does not answer. Gives up after [NAME_WAIT]; the account then shows only "connected".
     */
    private fun lookUpName(userId: String) {
        val script = nameScript(platform, userId.takeIf { id -> id.isNotEmpty() && id.all(Char::isDigit) }.orEmpty())
        val start = System.currentTimeMillis()
        fun poll() {
            if (isFinishing || isDestroyed) return
            web.evaluateJavascript(script) { json ->
                val name = cleanUsername(runCatching { JSONTokener(json).nextValue() as? String }.getOrNull())
                when {
                    name != null -> {
                        Downloads.nameAccount(platform, name)
                        close()
                    }
                    System.currentTimeMillis() - start > NAME_WAIT -> web.evaluateJavascript("window.__docoWhy || ''") { why ->
                        // Only what kind of page the site sent, never a name or an id.
                        AppLog.add("$platform: the account name was not found (${why.trim('"').take(40)})")
                        close()
                    }
                    else -> {
                        // "" = not known on this page (yet), the site may still be redirecting: ask again.
                        if (json == "\"\"") web.evaluateJavascript(RETRY, null)
                        web.postDelayed({ poll() }, 1000)
                    }
                }
            }
        }
        poll()
    }

    private fun close() {
        if (isFinishing) return
        web.stopLoading()
        wipeCookies(this)
        finish()
    }

    override fun onDestroy() {
        if (isFinishing) web.clearCache(true)
        web.destroy()
        open--
        // Once more without the page: until it is gone, it can still write cookies.
        if (isFinishing) wipeCookies(this)
        super.onDestroy()
    }

    companion object {
        private const val PLATFORM = "platform"
        private const val NAME_WAIT = 10_000L
        private const val RETRY = "window.__docoUserJob = false; delete window.__docoUser;"

        /** Starts the lookup once per page and returns its result: null while it runs, "" if unknown. */
        private fun nameScript(platform: Platform, userId: String): String {
            val job = if (platform == Platform.INSTAGRAM) {
                """
                const csrf = (document.cookie.match(/(?:^|; )csrftoken=([^;]+)/) || [])[1] || "";
                let claim = "0"; try { claim = sessionStorage.getItem("www-claim-v2") || "0"; } catch (e) {}
                const h = { credentials: "include", headers: { "X-IG-App-ID": "936619743392459", "X-CSRFToken": csrf,
                  "X-IG-WWW-Claim": claim, "X-Requested-With": "XMLHttpRequest", "X-ASBD-ID": "129477" } };
                const urls = ["/api/v1/accounts/current_user/?edit=true"];
                const seen = [];
                if ("USER_ID") urls.unshift("/api/v1/users/USER_ID/info/");
                for (const url of urls) {
                  try { const r = await fetch(url, h); seen.push(r.status); const j = await r.json(); if (j && j.user && j.user.username) { u = j.user.username; break; } } catch (e) {}
                }
                window.__docoWhy = "HTTP " + seen.join(",");
                if (!u) {
                  // The menu links to the own profile ("/name/") with a picture whose alt text names the account.
                  for (const a of document.querySelectorAll('a[href^="/"]')) {
                    const m = /^\/([A-Za-z0-9._]{1,30})\/${'$'}/.exec(a.getAttribute("href") || "");
                    const img = a.querySelector("img[alt]");
                    if (m && img && img.alt.includes(m[1])) { u = m[1]; break; }
                  }
                }
                """.replace("USER_ID", userId)
            } else {
                """
                try {
                  const r = await fetch("/me", { credentials: "include" });
                  const p = new URL(r.url).pathname.split("/").filter(Boolean);
                  window.__docoWhy = new URL(r.url).host + " " + (p.length === 1 && /^(profile\.php|me|login|checkpoint|home\.php)${'$'}/i.test(p[0]) ? p[0] : p.length + " parts");
                  if (p.length === 1 && !/^(profile\.php|me|login|checkpoint|home\.php)${'$'}/i.test(p[0])) u = p[0];
                } catch (e) {}
                """
            }
            return """
                (() => {
                  if (!window.__docoUserJob) {
                    window.__docoUserJob = true;
                    (async () => { let u = ""; $job window.__docoUser = u; })();
                  }
                  return window.__docoUser === undefined ? null : window.__docoUser;
                })()
            """
        }

        fun intent(context: Context, platform: Platform): Intent = Intent(context, LoginActivity::class.java).putExtra(PLATFORM, platform.name)

        /** WebView keeps its own copy of the session unencrypted, so nothing of it stays. */
        private fun wipeCookies(context: Context) {
            val app = context.applicationContext
            val manager = CookieManager.getInstance()
            WebStorage.getInstance().deleteAllData()
            manager.removeAllCookies {
                manager.flush()
                if (open == 0) leftovers(app).edit { remove(LEFTOVERS) }
            }
        }

        /** Pages that are open right now. Main thread only, as everything here. */
        private var open = 0
        private const val LEFTOVERS = "login_open"

        private fun leftovers(context: Context) = context.getSharedPreferences("engine", MODE_PRIVATE)

        /** For the start of the app: it may have been killed while a login page was open. */
        fun wipeLeftovers(context: Context) {
            if (!leftovers(context).getBoolean(LEFTOVERS, false)) return
            AppLog.add("A sign-in page did not end properly, removing what it left")
            wipe(context)
        }

        /** Everything a login page may have left, for "remove". Main thread only. */
        fun wipe(context: Context) {
            wipeCookies(context)
            WebView(context).apply {
                clearCache(true)
                destroy()
            }
        }
    }
}
