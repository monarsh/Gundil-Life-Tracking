package com.gundil.lifetracking.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** Reads the phone settings that decide whether location sharing can work. */
object LocationChecks {
    data class Result(
        val fine: Boolean,
        val background: Boolean,
        val locationOn: Boolean,
        val notifications: Boolean,
        val batteryUnrestricted: Boolean,
        val motion: Boolean = true,
    )

    private fun granted(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    fun read(c: Context): Result {
        val lm = c.getSystemService(LocationManager::class.java)
        val pm = c.getSystemService(PowerManager::class.java)
        return Result(
            fine = granted(c, Manifest.permission.ACCESS_FINE_LOCATION),
            background = granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            locationOn = lm != null && LocationManagerCompat.isLocationEnabled(lm),
            notifications = Build.VERSION.SDK_INT < 33 || granted(c, Manifest.permission.POST_NOTIFICATIONS),
            batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(c.packageName) == true,
            motion = MotionSensor.hasPermission(c),
        )
    }

    /** Asks Android to stop battery optimisation for this app, so it is not stopped in the background. */
    @SuppressLint("BatteryLife")
    fun openBatterySettings(c: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))
        runCatching { c.startActivity(direct) }.onFailure {
            runCatching { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }
}
