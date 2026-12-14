package com.gundil.lifetracking

import android.app.Application
import com.gundil.lifetracking.location.Notifications
import org.osmdroid.config.Configuration

class GundilApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().apply {
            userAgentValue = packageName
            // Fetch map tiles again after 7 days, so new roads and buildings show.
            expirationOverrideDuration = com.gundil.lifetracking.ui.components.MapStyle.TILE_MAX_AGE_MS
        }
        com.gundil.lifetracking.ui.components.MapStyle.load(this)
        Notifications.createChannels(this)
    }
}
