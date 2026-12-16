package com.gundil.lifetracking.location

import com.gundil.lifetracking.car.distanceM

/** Location source cost: HIGH = GPS, BALANCED = Wi-Fi/cell (~100 m), LOW = cell only (~km, almost free). */
enum class Accuracy { HIGH, BALANCED, LOW }

/** How often to read location and how often to send to the circle. */
enum class PowerMode(
    val label: String,
    val accuracy: Accuracy,
    val intervalMs: Long,
    val minIntervalMs: Long,
    val minMoveM: Double,
    val heartbeatMs: Long,
) {
    /** Live: members see the car move almost in real time (sent at most every 10 s, see [publishEveryMs]). */
    DRIVING("Driving, live: GPS every 5 s", Accuracy.HIGH, 5_000, 2_000, 30.0, 30_000),
    /** Live: GPS while walking or riding; Wi-Fi and cell fixes are too rough for a live trail. */
    MOVING("Moving, live: GPS every 10 s", Accuracy.HIGH, 10_000, 5_000, 10.0, 60_000),
    STILL("Still: every 3 min", Accuracy.BALANCED, 180_000, 60_000, 30.0, 600_000),
    /** Motion sensor says still: GPS and Wi-Fi scans rest. The sensor wakes us when the phone moves. */
    RESTING("Still (motion sensor): every 15 min", Accuracy.LOW, 900_000, 300_000, 100.0, 900_000),
    SAVER_MOVING("Battery saver, moving: every 2 min", Accuracy.BALANCED, 120_000, 60_000, 50.0, 600_000),
    SAVER_STILL("Battery saver, still: every 10 min", Accuracy.BALANCED, 600_000, 300_000, 50.0, 1_200_000),
    ;
    val saver: Boolean get() = this == SAVER_MOVING || this == SAVER_STILL
    /** Shortest time between two sends. Driving: 10 s halves server messages and data; the map slides the pin between them. */
    val publishEveryMs: Long get() = if (this == DRIVING) 10_000L else 0L
    /** Few wake-ups: let Android batch fixes. */
    val batched: Boolean get() = saver || this == RESTING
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
    /** When a fix last showed the phone leaving its spot. */
    var movedAt = 0L; private set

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
            movedAt = time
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

    /** A fix that left the spot in this time beats the sensor's "still" (sensor can lag). */
    const val TRUST_LOCATION_MS = 2 * 60_000L

    /**
     * [sensor] is the motion sensor state (null = not available: location-only rules).
     * Sensor "in vehicle" means driving at once; "on foot" means moving; "still" lets GPS rest,
     * unless a recent fix shows the phone moved.
     */
    fun mode(motion: MotionState, saver: Boolean, charging: Boolean, sensor: Motion? = null, now: Long = 0L): PowerMode {
        val movedRecently = sensor == Motion.STILL && motion.movedAt > 0 && now - motion.movedAt < TRUST_LOCATION_MS && !motion.still
        val driving = sensor == Motion.IN_VEHICLE || (motion.driving && sensor != Motion.STILL)
        val still = when (sensor) {
            Motion.STILL -> !movedRecently
            Motion.ON_FOOT, Motion.IN_VEHICLE -> false
            null -> motion.still
        }
        return when {
            driving -> if (saver) PowerMode.SAVER_MOVING else PowerMode.DRIVING
            still && charging -> PowerMode.MOVING
            still && sensor == Motion.STILL -> PowerMode.RESTING // cheaper than saver modes too
            still -> if (saver) PowerMode.SAVER_STILL else PowerMode.STILL
            else -> if (saver) PowerMode.SAVER_MOVING else PowerMode.MOVING
        }
    }
}
