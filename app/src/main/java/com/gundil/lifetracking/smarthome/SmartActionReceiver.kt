package com.gundil.lifetracking.smarthome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The Run button on an "ask first" Smart Life notification. */
class SmartActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ruleId = intent.getStringExtra(EXTRA_RULE) ?: return
        val pending = goAsync()
        SmartHome.runById(context.applicationContext, ruleId, intent.getStringExtra(EXTRA_WHY).orEmpty()) { pending.finish() }
    }

    companion object {
        const val EXTRA_RULE = "rule"
        const val EXTRA_WHY = "why"
    }
}
