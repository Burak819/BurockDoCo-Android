package com.burock.doco

import android.app.Application
import com.burock.doco.data.SettingsStore
import com.burock.doco.engine.AppLog
import com.burock.doco.engine.Downloads
import com.burock.doco.ui.FirstStart
import kotlinx.coroutines.flow.first

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        // Before the engine leaves its first traces.
        FirstStart.init(this)
        val settings = SettingsStore(this)
        Downloads.init(this) { settings.downloads.first().keepHistory }
    }
}
