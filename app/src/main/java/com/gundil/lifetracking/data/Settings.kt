package com.gundil.lifetracking.data

import android.content.Context

/** Small local preferences: selected circle, emergency contact, sharing toggle. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("gundil_settings", Context.MODE_PRIVATE)

    var selectedCircleId: String?
        get() = prefs.getString("circle", null)
        set(v) = prefs.edit().putString("circle", v).apply()

    var emergencyNumber: String
        get() = prefs.getString("sos_number", "999") ?: "999"
        set(v) = prefs.edit().putString("sos_number", v).apply()

    var sharingEnabled: Boolean
        get() = prefs.getBoolean("sharing", true)
        set(v) = prefs.edit().putBoolean("sharing", v).apply()
}
