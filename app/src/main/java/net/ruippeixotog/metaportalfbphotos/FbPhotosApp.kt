package net.ruippeixotog.metaportalfbphotos

import android.app.Application

class FbPhotosApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncWorker.schedule(this)
        Screensaver.watch(this)
    }
}
