package com.gundil.lifetracking.location

import com.gundil.lifetracking.car.distanceM
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.ActivityKind

/**
 * Splits location fixes into an activity log: stays, walks and drives, with speeding points.
 *
 * - STAY: the phone stays within [stayRadiusM] of one point for [stayMs] or more.
 * - Trip (WALK or DRIVE): the movement between two stays. DRIVE when the top speed is at least
 *   [driveKmh]. Trips that never go [minTripM] from their start are dropped (GPS drift out
 *   and back).
 * - Speeding: fixes at or above [speedLimitKmh]; fixes less than a minute apart merge into one
 *   point at the top speed.
 *
 * Pure logic, no Android types, so it is unit tested. [placeAt] gives the saved place name at a
 * point, or null.
 */
class ActivityTracker(
    private val placeAt: (Double, Double) -> String? = { _, _ -> null },
    private val stayRadiusM: Double = 100.0,
    private val stayMs: Long = 5 * 60_000L,
    private val minTripM: Double = 200.0,
    private val driveKmh: Double = 25.0,
    val speedLimitKmh: Double = 110.0,
    private val maxAccuracyM: Float = 100f,
) {
    private class P(val lat: Double, val lng: Double, val t: Long, val kmh: Double)

    private val trip = ArrayList<P>()
    private var anchor: P? = null
    private var anchorIdx = 0
    private var lastNear = 0L
    private var staying = false

    /** True while a stay is confirmed and not yet ended. */
    val isStaying: Boolean get() = staying

    /** Feeds one fix. Returns the activities that ended with it (often none). */
    fun onFix(lat: Double, lng: Double, accuracyM: Float, speedMps: Float, time: Long): List<Activity> {
        val a = anchor
        // Speed spikes above 250 km/h are GPS errors.
        val kmh = (Math.round(speedMps * 36.0) / 10.0).takeIf { it in 0.0..250.0 } ?: 0.0 // 0.1 km/h steps
        if (accuracyM > maxAccuracyM) {
            // A rough fix cannot start a trip, but it can show the phone is still near the stay.
            if (a != null && distanceM(a.lat, a.lng, lat, lng) <= stayRadiusM + accuracyM) lastNear = time
            return emptyList()
        }
        val p = P(lat, lng, time, kmh)
        if (a == null) { anchor = p; trip.add(p); anchorIdx = 0; lastNear = time; return emptyList() }

        val out = ArrayList<Activity>(2)
        if (distanceM(a.lat, a.lng, lat, lng) <= stayRadiusM) {
            lastNear = time
            if (!staying) {
                trip.add(p)
                if (time - a.t >= stayMs) {
                    finishTrip(anchorIdx)?.let(out::add)
                    trip.clear()
                    staying = true
                }
            }
        } else {
            if (staying) {
                out.add(stay(a))
                staying = false
                trip.clear()
                trip.add(P(a.lat, a.lng, lastNear, 0.0))
            }
            trip.add(p)
            anchor = p; anchorIdx = trip.lastIndex; lastNear = time
        }
        return out
    }

    private fun stay(a: P) = Activity(
        kind = ActivityKind.STAY.name, startAt = a.t, endAt = lastNear,
        lat = a.lat, lng = a.lng, placeName = placeAt(a.lat, a.lng).orEmpty(),
    )

    /** The trip from its first point to [endIdx], or null when it is too short. */
    private fun finishTrip(endIdx: Int): Activity? {
        val pts = trip.subList(0, (endIdx + 1).coerceAtMost(trip.size))
        if (pts.size < 2) return null
        var meters = 0.0
        for (i in 1 until pts.size) meters += distanceM(pts[i - 1].lat, pts[i - 1].lng, pts[i].lat, pts[i].lng)
        val reach = pts.maxOf { distanceM(pts[0].lat, pts[0].lng, it.lat, it.lng) }
        if (reach < minTripM) return null
        val maxKmh = pts.maxOf { it.kmh }
        return Activity(
            kind = (if (maxKmh >= driveKmh) ActivityKind.DRIVE else ActivityKind.WALK).name,
            startAt = pts.first().t, endAt = pts.last().t,
            lat = pts.last().lat, lng = pts.last().lng,
            distanceM = meters, maxKmh = maxKmh,
            path = thin(pts).flatMap { listOf(it.lat, it.lng) },
            speeding = speeding(pts).flatMap { listOf(it.lat, it.lng, it.kmh, it.t.toDouble()) },
        )
    }

    private fun speeding(pts: List<P>): List<P> {
        val out = ArrayList<P>()
        for (p in pts) {
            if (p.kmh < speedLimitKmh) continue
            val last = out.lastOrNull()
            if (last != null && p.t - last.t < 60_000L) { if (p.kmh > last.kmh) out[out.lastIndex] = p }
            else out.add(p)
        }
        return out.take(MAX_SPEEDING)
    }

    companion object {
        const val PATH_STEP_M = 50.0
        const val MAX_PATH = 300
        const val MAX_SPEEDING = 50

        /** Keeps points at least [PATH_STEP_M] apart, plus the last; at most [MAX_PATH]. */
        private fun thin(pts: List<P>): List<P> {
            val kept = ArrayList<P>()
            for (p in pts) {
                val last = kept.lastOrNull()
                if (last == null || distanceM(last.lat, last.lng, p.lat, p.lng) >= PATH_STEP_M) kept.add(p)
            }
            if (kept.last() !== pts.last()) kept.add(pts.last())
            if (kept.size <= MAX_PATH) return kept
            val step = kept.size.toDouble() / MAX_PATH
            return (0 until MAX_PATH).map { kept[(it * step).toInt()] }.toMutableList().also { it[it.lastIndex] = kept.last() }
        }
    }
}
