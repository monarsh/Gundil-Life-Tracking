package com.gundil.lifetracking.location

import com.gundil.lifetracking.car.distanceM

/**
 * Decides when to write this phone's location to Firestore.
 * Sends when moved at least [minMoveM], or when [heartbeatMs] passed (so a phone that stays
 * home still shows "just now" to the circle), or when forced (e.g. after joining a circle).
 * Never sends twice within [minIntervalMs], unless forced.
 * LocationService changes [minMoveM], [heartbeatMs] and [minIntervalMs] with the power mode.
 * Pure logic, unit tested.
 */
class PublishGate(var minMoveM: Double = 10.0, var heartbeatMs: Long = 120_000L, var minIntervalMs: Long = 0L) {
    private var lastLat = Double.NaN
    private var lastLng = Double.NaN
    private var lastAt = 0L

    fun shouldPublish(lat: Double, lng: Double, time: Long, force: Boolean = false): Boolean {
        val first = lastLat.isNaN()
        val moved = !first && distanceM(lastLat, lastLng, lat, lng) >= minMoveM
        val stale = time - lastAt >= heartbeatMs
        if (!(first || moved || stale || force)) return false
        if (!first && !force && time - lastAt < minIntervalMs) return false
        lastLat = lat; lastLng = lng; lastAt = time
        return true
    }
}
