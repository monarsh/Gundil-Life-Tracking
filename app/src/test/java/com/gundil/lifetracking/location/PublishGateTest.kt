package com.gundil.lifetracking.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishGateTest {
    private val t0 = 1_000_000L

    @Test fun firstFixIsAlwaysSent() = assertTrue(PublishGate().shouldPublish(3.0, 101.0, t0))

    @Test fun stayingHomeSendsHeartbeatEveryTwoMinutes() {
        val g = PublishGate()
        g.shouldPublish(3.0, 101.0, t0)
        assertFalse(g.shouldPublish(3.0, 101.0, t0 + 30_000))
        assertFalse(g.shouldPublish(3.00001, 101.0, t0 + 119_000)) // ~1 m drift
        assertTrue(g.shouldPublish(3.0, 101.0, t0 + 120_000))
    }

    @Test fun movingTenMetresSendsAtOnce() {
        val g = PublishGate()
        g.shouldPublish(3.0, 101.0, t0)
        assertTrue(g.shouldPublish(3.0001, 101.0, t0 + 15_000)) // ~11 m
    }

    @Test fun forceSends() {
        val g = PublishGate()
        g.shouldPublish(3.0, 101.0, t0)
        assertTrue(g.shouldPublish(3.0, 101.0, t0 + 1_000, force = true))
    }

    @Test fun drivingSendsAtMostEveryTenSeconds() {
        val g = PublishGate(minMoveM = 30.0, heartbeatMs = 30_000, minIntervalMs = 10_000)
        assertTrue(g.shouldPublish(3.0, 101.0, t0))
        assertFalse(g.shouldPublish(3.001, 101.0, t0 + 5_000))  // 111 m, but only 5 s later
        assertTrue(g.shouldPublish(3.002, 101.0, t0 + 10_000))
        assertTrue(g.shouldPublish(3.002, 101.0, t0 + 11_000, force = true)) // live state change: at once
    }
}
