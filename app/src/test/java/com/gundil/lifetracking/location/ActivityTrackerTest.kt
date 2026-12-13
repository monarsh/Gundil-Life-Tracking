package com.gundil.lifetracking.location

import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.ActivityKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityTrackerTest {
    private val min = 60_000L
    private val lat0 = 3.1390
    private val lng0 = 101.6869
    // 0.001 deg latitude is about 111 m.

    private fun ActivityTracker.feed(lat: Double, lng: Double, t: Long, kmh: Double = 0.0, acc: Float = 10f): List<Activity> =
        onFix(lat, lng, acc, (kmh / 3.6).toFloat(), t)

    @Test fun stayThenDriveThenStay() {
        val tr = ActivityTracker(placeAt = { lat, _ -> if (lat < lat0 + 0.0005) "Home" else null })
        val out = ArrayList<Activity>()
        var t = 0L
        // 10 min at home, small GPS jitter.
        repeat(11) { i -> out += tr.feed(lat0 + (i % 2) * 0.0002, lng0, t); t += min }
        assertTrue(tr.isStaying)
        assertTrue(out.isEmpty())
        // Drive north 20 fixes of 10 s, ~333 m apart (~120 km/h), one at 130 km/h.
        repeat(20) { i -> out += tr.feed(lat0 + (i + 1) * 0.003, lng0, t, if (i == 5) 130.0 else 90.0); t += 10_000 }
        assertEquals(1, out.size)
        val stay = out[0]
        assertEquals(ActivityKind.STAY, stay.activityKind)
        assertEquals("Home", stay.placeName)
        assertEquals(0L, stay.startAt)
        assertEquals(10 * min, stay.endAt)
        // Park for 6 min at the end.
        val end = lat0 + 20 * 0.003
        repeat(7) { out += tr.feed(end, lng0, t); t += min }
        assertEquals(2, out.size)
        val drive = out[1]
        assertEquals(ActivityKind.DRIVE, drive.activityKind)
        assertEquals(6_660.0, drive.distanceM, 150.0)
        assertEquals(130.0, drive.maxKmh, 0.5)
        assertEquals(1, drive.speedingPoints.size)
        assertEquals(130.0, drive.speedingPoints[0].kmh, 0.5)
        assertTrue(drive.points.size in 2..ActivityTracker.MAX_PATH)
        assertEquals(lat0, drive.points.first().first, 1e-6)
        assertEquals(end, drive.points.last().first, 1e-6)
    }

    @Test fun shortWalkIsWalkAndDriftIsDropped() {
        val tr = ActivityTracker()
        val out = ArrayList<Activity>()
        var t = 0L
        repeat(6) { out += tr.feed(lat0, lng0, t); t += min }
        // Drift 150 m and back: too short for a trip, a new stay follows.
        out += tr.feed(lat0 + 0.00135, lng0, t); t += min
        repeat(7) { out += tr.feed(lat0, lng0, t); t += min }
        assertEquals(listOf(ActivityKind.STAY), out.map { it.activityKind })
        // Walk 600 m at 5 km/h, then stop.
        repeat(6) { i -> out += tr.feed(lat0 + (i + 1) * 0.001, lng0, t, 5.0); t += min }
        repeat(7) { out += tr.feed(lat0 + 6 * 0.001, lng0, t); t += min }
        assertEquals(listOf(ActivityKind.STAY, ActivityKind.STAY, ActivityKind.WALK), out.map { it.activityKind })
        assertTrue(out[2].speedingPoints.isEmpty())
    }

    @Test fun roughFixesDoNotEndAStay() {
        val tr = ActivityTracker()
        var t = 0L
        repeat(6) { tr.feed(lat0, lng0, t); t += min }
        // Cell fixes 400 m away with 500 m accuracy for an hour.
        repeat(60) { assertTrue(tr.feed(lat0 + 0.0036, lng0, t, acc = 500f).isEmpty()); t += min }
        assertTrue(tr.isStaying)
        val out = tr.feed(lat0 + 0.01, lng0, t, 40.0)
        assertEquals(65 * min, out.single().endAt)
    }

    @Test fun speedingMergesWithinAMinute() {
        val tr = ActivityTracker()
        val out = ArrayList<Activity>()
        var t = 0L
        repeat(6) { out += tr.feed(lat0, lng0, t); t += min }
        val kmh = listOf(115.0, 125.0, 118.0, 90.0, 90.0, 90.0, 90.0, 90.0, 90.0, 112.0)
        kmh.forEachIndexed { i, v -> out += tr.feed(lat0 + (i + 1) * 0.003, lng0, t, v); t += 10_000 }
        repeat(7) { out += tr.feed(lat0 + 10 * 0.003, lng0, t); t += min }
        val s = out.last().speedingPoints
        assertEquals(listOf(125.0, 112.0), s.map { it.kmh })
    }

    @Test fun longPathIsCapped() {
        val tr = ActivityTracker()
        val out = ArrayList<Activity>()
        var t = 0L
        repeat(6) { out += tr.feed(lat0, lng0, t); t += min }
        repeat(1000) { i -> out += tr.feed(lat0 + (i + 1) * 0.001, lng0, t, 60.0); t += 6_000 }
        repeat(7) { out += tr.feed(lat0 + 1000 * 0.001, lng0, t); t += min }
        val p = out.last().points
        assertEquals(ActivityTracker.MAX_PATH, p.size)
        assertEquals(lat0 + 1.0, p.last().first, 1e-6)
    }
}
