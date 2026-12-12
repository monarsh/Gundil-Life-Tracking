package com.gundil.lifetracking.data

import android.content.Context
import com.gundil.lifetracking.location.SaverSetting

/** Small local preferences: selected circle, emergency contact, sharing toggle. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("gundil_settings", Context.MODE_PRIVATE)

    var selectedCircleId: String?
        get() = prefs.getString("circle", null)
        set(v) = prefs.edit().putString("circle", v).apply()

    var emergencyNumber: String
        get() = prefs.getString("sos_number", "") ?: ""   // empty until the user sets one
        set(v) = prefs.edit().putString("sos_number", v).apply()

    var sharingEnabled: Boolean
        get() = prefs.getBoolean("sharing", true)
        set(v) = prefs.edit().putBoolean("sharing", v).apply()

    var includePreReleases: Boolean
        get() = prefs.getBoolean("update_pre", true)
        set(v) = prefs.edit().putBoolean("update_pre", v).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("update_checked", 0L)
        set(v) = prefs.edit().putLong("update_checked", v).apply()

    var skippedVersion: String?
        get() = prefs.getString("update_skip", null)
        set(v) = prefs.edit().putString("update_skip", v).apply()

    var batterySaver: SaverSetting
        get() = runCatching { SaverSetting.valueOf(prefs.getString("battery_saver", "AUTO")!!) }.getOrDefault(SaverSetting.AUTO)
        set(v) = prefs.edit().putString("battery_saver", v.name).apply()
}
