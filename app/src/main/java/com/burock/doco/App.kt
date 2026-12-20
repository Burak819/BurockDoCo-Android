package com.burock.doco

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
    }
}
