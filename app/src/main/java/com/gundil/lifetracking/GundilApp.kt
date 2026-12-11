package com.gundil.lifetracking

import android.app.Application
import com.gundil.lifetracking.location.Notifications
import org.osmdroid.config.Configuration

class GundilApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        Notifications.createChannels(this)
    }
}
