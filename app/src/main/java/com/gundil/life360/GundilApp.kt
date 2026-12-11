package com.gundil.life360

import android.app.Application
import com.gundil.life360.location.Notifications
import org.osmdroid.config.Configuration

class GundilApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        Notifications.createChannels(this)
    }
}
