package com.burock.doco

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.burock.doco.data.Orientation
import com.burock.doco.engine.Downloads
import com.burock.doco.ui.AppViewModel
import com.burock.doco.ui.DocoApp
import com.burock.doco.ui.DownloadModel
import com.burock.doco.ui.ToolsModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** AppCompat only for the per-app language on Android 12 and older. */
class MainActivity : AppCompatActivity() {
    private val model: AppViewModel by viewModels()
    private val download: DownloadModel by viewModels()
    private val tools: ToolsModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            model.appearance.map { it.orientation }.distinctUntilChanged().collect(::applyOrientation)
        }
        // Not when Android brings the app back: the link was already taken from the same intent.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) takeShared(intent)
        setContent { DocoApp(model, download, tools) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    override fun onStart() {
        super.onStart()
        Downloads.onAppVisible()
    }

    /** Android lets the app see the clipboard only once its window has the focus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) download.lookAtClipboard()
    }

    /** "Share › Burock DoCo" in another app: a link is downloaded, videos are repaired. */
    private fun takeShared(intent: Intent) {
        val files = when (intent.action) {
            // Some apps add a preview picture to a link.
            Intent.ACTION_SEND -> if (intent.type?.startsWith("video/") != true) emptyList() else listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        // Another app could name one of this app's own files, which only this app can read.
        val foreign = files.filter { it.scheme == "content" && it.authority?.substringAfterLast('@')?.startsWith(packageName) != true }
        if (foreign.isNotEmpty()) tools.share(foreign)
        else intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let(download::share)
    }

    /** Folding, unfolding and docking recreate the activity, so the size is read again each time. */
    private fun applyOrientation(choice: Orientation) {
        val large = resources.configuration.smallestScreenWidthDp >= 600
        requestedOrientation = when {
            large || choice == Orientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_USER
            choice == Orientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
}
