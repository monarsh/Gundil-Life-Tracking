package com.gundil.lifetracking.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gundil.lifetracking.data.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Settings(context).sharingEnabled) {
            runCatching { LocationService.start(context) }
        }
    }
}
