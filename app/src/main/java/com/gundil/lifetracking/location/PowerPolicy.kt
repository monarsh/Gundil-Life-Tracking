package com.gundil.lifetracking.location

import com.gundil.lifetracking.car.distanceM

/** How often to read GPS and how often to send to the circle. */
enum class PowerMode(
    val label: String,
    val highAccuracy: Boolean,
    val intervalMs: Long,
    val minIntervalMs: Long,
    val minMoveM: Double,
    val heartbeatMs: Long,
) {
    DRIVING("Driving: GPS every 10 s", true, 10_000, 5_000, 50.0, 60_000),
    MOVING("Moving: every 30 s", false, 30_000, 15_000, 10.0, 120_000),
    STILL("Still: every 3 min", false, 180_000, 60_000, 30.0, 600_000),
    SAVER_MOVING("Battery saver, moving: every 2 min", false, 120_000, 60_000, 50.0, 600_000),
    SAVER_STILL("Battery saver, still: every 10 min", false, 600_000, 300_000, 50.0, 1_200_000),
    ;
    val saver: Boolean get() = this == SAVER_MOVING || this == SAVER_STILL
}

enum class SaverSetting(val label: String) { AUTO("Auto"), ON("Always on"), OFF("Off") }

/**
 * Tracks if the phone is still. Still = no move of more than [stillRadiusM] from one spot
 * for [stillAfterMs]. Moving again as soon as a fix leaves that spot or speed shows travel.
 * Pure logic, unit tested.
 */
class MotionState(private val stillRadiusM: Double = 60.0, private val stillAfterMs: Long = 5 * 60_000L) {
    private var anchorLat = Double.NaN
    private var anchorLng = Double.NaN
    private var anchorAt = 0L
    private var lastDrivingAt: Long? = null
    private var lastFixAt = 0L

    var still = false; private set

    /** A driving speed in the last 3 minutes (short stops at traffic lights stay "driving"). */
    val driving: Boolean get() = lastDrivingAt?.let { !still && lastFixAt - it < 3 * 60_000L } ?: false

    fun onFix(lat: Double, lng: Double, accuracyM: Float, speedMps: Float, time: Long) {
        lastFixAt = time
        if (speedMps > DRIVE_MPS) lastDrivingAt = time
        val radius = maxOf(stillRadiusM, accuracyM.toDouble())
        val left = anchorLat.isNaN() || distanceM(anchorLat, anchorLng, lat, lng) > radius || speedMps > 2f
        if (left) {
            anchorLat = lat; anchorLng = lng; anchorAt = time
            still = false
        } else if (time - anchorAt >= stillAfterMs) {
            still = true
        }
    }

    companion object { const val DRIVE_MPS = 6.7f }
}

object PowerPolicy {
    const val LOW_BATTERY = 20

    /** True when the battery saver should be on. Charging always turns it off. */
    fun saverOn(setting: SaverSetting, battery: Int, charging: Boolean, systemSaver: Boolean): Boolean = when {
        charging -> false
        setting == SaverSetting.ON -> true
        setting == SaverSetting.OFF -> false
        else -> systemSaver || battery in 0..LOW_BATTERY
    }

    fun mode(motion: MotionState, saver: Boolean, charging: Boolean): PowerMode = when {
        motion.driving -> if (saver) PowerMode.SAVER_MOVING else PowerMode.DRIVING
        motion.still && !charging -> if (saver) PowerMode.SAVER_STILL else PowerMode.STILL
        else -> if (saver) PowerMode.SAVER_MOVING else PowerMode.MOVING
    }
}
