package com.burock.doco.engine

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** The user signs in on Instagram's own page; only the resulting cookies are kept, encrypted. */
class InstagramLoginActivity : ComponentActivity() {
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
        web.loadUrl("$SITE/accounts/login/")
    }

    private fun takeCookies() {
        val manager = CookieManager.getInstance()
        val cookies = manager.getCookie(SITE).orEmpty().split(';')
            .map { it.trim().split('=', limit = 2) }
            .filter { it.size == 2 }
            .associate { (name, value) -> name to value }
        if (done || cookies["sessionid"].isNullOrEmpty()) return
        done = true
        CookieVault(this).save(cookies)
        web.stopLoading()
        wipe()
        AppLog.add("Instagram: signed in, ${cookies.size} cookies kept encrypted")
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        if (isFinishing) web.clearCache(true)
        web.destroy()
        // Once more without the page: until it is gone, it can still write cookies.
        if (isFinishing) wipe()
        super.onDestroy()
    }

    /** WebView keeps its own copy of the session unencrypted, so nothing of it stays. */
    private fun wipe() {
        val manager = CookieManager.getInstance()
        manager.removeAllCookies { manager.flush() }
        WebStorage.getInstance().deleteAllData()
    }

    private companion object {
        const val SITE = "https://www.instagram.com"
    }
}
