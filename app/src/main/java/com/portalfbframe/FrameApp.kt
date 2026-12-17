package com.portalfbframe

import android.app.Application

class FrameApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncWorker.schedule(this)
        Screensaver.watch(this)
    }
}
