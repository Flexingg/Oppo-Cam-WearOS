package com.oppocam.mobile

import android.app.Application
import com.oppocam.mobile.wear.RemoteCameraCoordinator

class OppoCamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RemoteCameraCoordinator.init(this)
    }
}
