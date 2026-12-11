package com.gundil.lifetracking.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveTrackerTest {
    private val t0 = 1_000_000L

    @Test fun walkingNeverStartsADrive() {
        val t = DriveTracker()
        repeat(20) { i -> assertNull(t.onFix(3.0 + i * 0.0001, 101.0, 1.5f, t0 + i * 30_000L)) }
        assertFalse(t.driving)
    }

    @Test fun driveEndsAfterThreeSlowMinutes() {
        val t = DriveTracker()
        // 10 fixes at ~54 km/h, 30 s apart, moving ~0.0045 deg lat (~500 m) each.
        for (i in 0 until 10) assertNull(t.onFix(3.0 + i * 0.0045, 101.0, 15f, t0 + i * 30_000L))
        assertTrue(t.driving)
        val lastFast = t0 + 9 * 30_000L
        assertNull(t.onFix(3.0 + 9 * 0.0045, 101.0, 0f, lastFast + 60_000L))
        val drive = t.onFix(3.0 + 9 * 0.0045, 101.0, 0f, lastFast + 180_000L)
        assertNotNull(drive)
        assertEquals(4.5, drive!!.distanceKm, 0.1) // 9 gaps of ~500 m
        assertEquals(54.0, drive.maxKmh, 0.1)
        assertEquals(t0, drive.startAt)
        assertEquals(lastFast, drive.endAt)
        assertFalse(t.driving)
    }

    @Test fun shortHopIsDropped() {
        val t = DriveTracker()
        t.onFix(3.0, 101.0, 8f, t0)
        t.onFix(3.001, 101.0, 8f, t0 + 30_000)
        assertNull(t.onFix(3.001, 101.0, 0f, t0 + 30_000 + 200_000))
        assertFalse(t.driving)
    }
}
