package com.gundil.lifetracking.location

import com.gundil.lifetracking.car.distanceM
import com.gundil.lifetracking.data.Drive

/**
 * Detects drives from location fixes. A drive starts above [startMps] (~24 km/h) and ends
 * after [stopAfterMs] below [slowMps]. Drives shorter than [minKm] are dropped.
 * Pure logic, no Android types, so it is unit tested.
 */
class DriveTracker(
    private val startMps: Float = 6.7f,
    private val slowMps: Float = 2.0f,
    private val stopAfterMs: Long = 3 * 60_000L,
    private val minKm: Double = 0.5,
) {
    private var startAt = 0L
    private var lastLat = 0.0
    private var lastLng = 0.0
    private var lastFastAt = 0L
    private var meters = 0.0
    private var maxMps = 0f

    val driving: Boolean get() = startAt != 0L

    /** Feeds one fix. Returns a finished [Drive] when a drive ends, else null. */
    fun onFix(lat: Double, lng: Double, speedMps: Float, time: Long): Drive? {
        if (!driving) {
            if (speedMps >= startMps) {
                startAt = time; lastFastAt = time; meters = 0.0; maxMps = speedMps
                lastLat = lat; lastLng = lng
            }
            return null
        }
        meters += distanceM(lastLat, lastLng, lat, lng)
        lastLat = lat; lastLng = lng
        if (speedMps > maxMps) maxMps = speedMps
        if (speedMps >= slowMps) lastFastAt = time
        if (time - lastFastAt < stopAfterMs) return null

        val drive = Drive(startAt = startAt, endAt = lastFastAt, distanceKm = meters / 1000.0, maxKmh = maxMps * 3.6)
        startAt = 0L
        return drive.takeIf { it.distanceKm >= minKm }
    }
}
