package com.burock.doco

import android.app.Application
import com.burock.doco.engine.AppLog

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
    }
}
