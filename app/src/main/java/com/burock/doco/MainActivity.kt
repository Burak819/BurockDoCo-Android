package com.burock.doco

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.burock.doco.data.Orientation
import com.burock.doco.ui.AppViewModel
import com.burock.doco.ui.DocoApp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** AppCompat only for the per-app language on Android 12 and older. */
class MainActivity : AppCompatActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            model.appearance.map { it.orientation }.distinctUntilChanged().collect(::applyOrientation)
        }
        setContent { DocoApp(model) }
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
