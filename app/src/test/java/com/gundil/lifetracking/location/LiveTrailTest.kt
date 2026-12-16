package com.gundil.lifetracking.location

import com.gundil.lifetracking.data.Member
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTrailTest {
    private val lat0 = 3.1390
    private val lng0 = 101.6869

    @Test fun drivingBuildsTrailAndStayClearsIt() {
        val t = LiveTrail()
        // 0.0003 deg is about 33 m.
        repeat(5) { i -> t.onFix(lat0 + i * 0.0003, lng0, 8f, 15f, drivingMode = true, staying = false) }
        assertEquals(Member.LIVE_DRIVING, t.moving)
        assertEquals(10, t.trail.size)
        // Stopped at a light: still driving (power mode), no new point.
        t.onFix(lat0 + 4 * 0.0003, lng0, 8f, 0f, drivingMode = true, staying = false)
        assertEquals(Member.LIVE_DRIVING, t.moving)
        assertEquals(10, t.trail.size)
        // Parked 5 min: a stay.
        t.onFix(lat0 + 4 * 0.0003, lng0, 8f, 0f, drivingMode = false, staying = true)
        assertEquals("", t.moving)
        assertTrue(t.trail.isEmpty())
    }

    @Test fun walkingSkipsCloseAndRoughFixes() {
        val t = LiveTrail()
        t.onFix(lat0, lng0, 10f, 1.4f, drivingMode = false, staying = false)
        t.onFix(lat0 + 0.0001, lng0, 10f, 1.4f, drivingMode = false, staying = false) // 11 m: too close
        t.onFix(lat0 + 0.001, lng0, 120f, 1.4f, drivingMode = false, staying = false) // rough
        t.onFix(lat0 + 0.0005, lng0, 10f, 1.4f, drivingMode = false, staying = false)
        assertEquals(Member.LIVE_MOVING, t.moving)
        assertEquals(listOf(lat0, lng0, lat0 + 0.0005, lng0), t.trail)
        t.onFix(lat0 + 0.0005, lng0, 10f, 0.2f, drivingMode = false, staying = false)
        assertEquals("", t.moving)
    }

    @Test fun trailKeepsLatestPoints() {
        val t = LiveTrail(maxPoints = 60)
        repeat(100) { i -> t.onFix(lat0 + i * 0.001, lng0, 5f, 20f, drivingMode = true, staying = false) }
        assertEquals(120, t.trail.size)
        assertEquals(lat0 + 99 * 0.001, t.trail[118], 1e-9)
    }

    @Test fun trailGoesEveryThirtySeconds() {
        val g = TrailGate()
        val t = listOf(3.0, 101.0, 3.001, 101.0)
        assertTrue(g.shouldSend(t, "DRIVING", 0))          // first
        assertFalse(g.shouldSend(t, "DRIVING", 10_000))    // server keeps the last trail
        assertFalse(g.shouldSend(t, "DRIVING", 20_000))
        assertTrue(g.shouldSend(t, "DRIVING", 30_000))
        assertTrue(g.shouldSend(emptyList(), "", 35_000))   // stopped: clear at once
        assertFalse(g.shouldSend(emptyList(), "", 90_000))  // still empty: nothing to send
        assertTrue(g.shouldSend(t, "MOVING", 95_000))       // moving again
    }
}
