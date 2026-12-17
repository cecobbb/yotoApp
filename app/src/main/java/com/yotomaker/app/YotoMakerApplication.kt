package com.yotomaker.app

import android.app.Application

class YotoMakerApplication : Application() {
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    companion object {
        const val APP_ID = "com.yotomaker.app"
    }
}
