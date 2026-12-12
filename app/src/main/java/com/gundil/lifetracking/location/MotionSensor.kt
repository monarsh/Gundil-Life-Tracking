package com.gundil.lifetracking.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the phone's motion sensor says now. Null: no sensor data (no permission or not yet). */
enum class Motion { STILL, ON_FOOT, IN_VEHICLE }

/**
 * Android Activity Recognition (motion sensor, very low power). Tells the location service
 * when the phone stops or starts moving, so GPS can rest while the phone is still.
 */
object MotionSensor {
    private val _motion = MutableStateFlow<Motion?>(null)
    val motion: StateFlow<Motion?> = _motion

    fun hasPermission(c: Context): Boolean = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun pendingIntent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 7, Intent(c, MotionReceiver::class.java),
        // Mutable: Play services adds the result to the intent.
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    @SuppressLint("MissingPermission")
    fun start(c: Context) {
        if (!hasPermission(c)) { _motion.value = null; return }
        val types = listOf(DetectedActivity.STILL, DetectedActivity.WALKING, DetectedActivity.RUNNING,
            DetectedActivity.ON_BICYCLE, DetectedActivity.IN_VEHICLE)
        val transitions = types.flatMap { t ->
            listOf(ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT).map { k ->
                ActivityTransition.Builder().setActivityType(t).setActivityTransition(k).build()
            }
        }
        runCatching {
            ActivityRecognition.getClient(c).requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), pendingIntent(c))
        }
    }

    @SuppressLint("MissingPermission")
    fun stop(c: Context) {
        if (hasPermission(c)) runCatching { ActivityRecognition.getClient(c).removeActivityTransitionUpdates(pendingIntent(c)) }
        _motion.value = null
    }

    /** Maps a transition to [Motion]. Only ENTER events change the state. */
    fun fromTransition(activityType: Int, transition: Int): Motion? {
        if (transition != ActivityTransition.ACTIVITY_TRANSITION_ENTER) return null
        return when (activityType) {
            DetectedActivity.STILL -> Motion.STILL
            DetectedActivity.IN_VEHICLE -> Motion.IN_VEHICLE
            DetectedActivity.WALKING, DetectedActivity.RUNNING, DetectedActivity.ON_BICYCLE -> Motion.ON_FOOT
            else -> null
        }
    }

    internal fun set(m: Motion) { _motion.value = m }
}

class MotionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
        events.mapNotNull { MotionSensor.fromTransition(it.activityType, it.transitionType) }.lastOrNull()?.let(MotionSensor::set)
    }
}
