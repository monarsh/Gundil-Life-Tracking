package com.gundil.life360.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gundil.life360.data.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Settings(context).sharingEnabled) {
            runCatching { LocationService.start(context) }
        }
    }
}
