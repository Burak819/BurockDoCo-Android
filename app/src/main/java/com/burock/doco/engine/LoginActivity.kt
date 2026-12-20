package com.burock.doco.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** The user signs in on the site's own page; only the resulting cookies are kept, encrypted. */
class LoginActivity : ComponentActivity() {
    private val platform by lazy { Platform.valueOf(intent.getStringExtra(PLATFORM)!!) }
    private val site by lazy { "https://www.${platform.site}" }
    private var done = false
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps the password out of screenshots and the recent apps list.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) = takeCookies()
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = takeCookies()
        }
        setContentView(web)
        ViewCompat.setOnApplyWindowInsetsListener(web) { view, insets ->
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
        Downloads.connect(platform, text, imported = false)
        web.stopLoading()
        wipeCookies()
        AppLog.add("$platform: signed in, ${cookies.size} cookies kept encrypted")
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        if (isFinishing) web.clearCache(true)
        web.destroy()
        // Once more without the page: until it is gone, it can still write cookies.
        if (isFinishing) wipeCookies()
        super.onDestroy()
    }

    companion object {
        private const val PLATFORM = "platform"

        fun intent(context: Context, platform: Platform): Intent = Intent(context, LoginActivity::class.java).putExtra(PLATFORM, platform.name)

        /** WebView keeps its own copy of the session unencrypted, so nothing of it stays. */
        private fun wipeCookies() {
            val manager = CookieManager.getInstance()
            manager.removeAllCookies { manager.flush() }
            WebStorage.getInstance().deleteAllData()
        }

        /** Everything a login page may have left, for "remove". Main thread only. */
        fun wipe(context: Context) {
            wipeCookies()
            WebView(context).apply {
                clearCache(true)
                destroy()
            }
        }
    }
}
