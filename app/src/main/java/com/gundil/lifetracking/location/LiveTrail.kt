package com.gundil.lifetracking.location

import com.gundil.lifetracking.car.distanceM
import com.gundil.lifetracking.data.Member

/**
 * Live state that this phone sends with each location: moving or driving, and the recent path
 * of the current trip. Members' maps draw the path as a live trail.
 *
 * - Driving: speed above [driveMps] or the power mode is driving (stays on at traffic lights).
 * - Moving: speed at least [moveMps] and not in a stay.
 * - The trail keeps fixes at least [stepM] apart (accuracy within [maxAccuracyM]), at most
 *   [maxPoints]. It clears when the phone is still in a stay.
 *
 * Pure logic, no Android types, so it is unit tested.
 */
class LiveTrail(
    private val stepM: Double = 25.0,
    private val maxPoints: Int = 60,
    private val moveMps: Float = 0.8f,
    private val driveMps: Float = 6.7f,
    private val maxAccuracyM: Float = 50f,
) {
    private val pts = ArrayDeque<Pair<Double, Double>>()

    /** "DRIVING", "MOVING" or "" after the last fix. */
    var moving: String = ""
        private set

    /** Flat lat, lng, ... oldest first. */
    val trail: List<Double> get() = pts.flatMap { listOf(it.first, it.second) }

    fun onFix(lat: Double, lng: Double, accuracyM: Float, speedMps: Float, drivingMode: Boolean, staying: Boolean) {
        moving = when {
            speedMps > driveMps || (drivingMode && !staying) -> Member.LIVE_DRIVING
            !staying && speedMps >= moveMps -> Member.LIVE_MOVING
            else -> ""
        }
        if (staying) { pts.clear(); return }
        if (moving.isEmpty() || accuracyM > maxAccuracyM) return
        val last = pts.lastOrNull()
        if (last != null && distanceM(last.first, last.second, lat, lng) < stepM) return
        pts.addLast(lat to lng)
        while (pts.size > maxPoints) pts.removeFirst()
    }
}

/**
 * Decides when to send the trail with a location update. The trail is the biggest part of the
 * update, so it goes at most every [everyMs]; between, the server keeps the last trail and the
 * map draws a line from its end to the pin. Sent at once when live state changes or the trail
 * is cleared. Pure logic, unit tested.
 */
class TrailGate(private val everyMs: Long = 30_000L) {
    private var sentAt = Long.MIN_VALUE / 2
    private var sentEmpty = true
    private var sentMoving: String? = null

    fun shouldSend(trail: List<Double>, moving: String, now: Long): Boolean {
        val send = trail.isEmpty() != sentEmpty || moving != sentMoving || (trail.isNotEmpty() && now - sentAt >= everyMs)
        if (send) { sentAt = now; sentEmpty = trail.isEmpty(); sentMoving = moving }
        return send
    }
}
