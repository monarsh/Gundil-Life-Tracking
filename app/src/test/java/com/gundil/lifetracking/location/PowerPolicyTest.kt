package com.gundil.lifetracking.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerPolicyTest {
    private val lat = 3.0
    private val lng = 101.0
    private val min = 60_000L

    @Test fun becomesStillAfterFiveMinutesInOneSpot() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0)
        m.onFix(lat + 0.0002, lng, 20f, 0f, 4 * min)   // ~22 m: same spot
        assertFalse(m.still)
        m.onFix(lat, lng, 20f, 0f, 5 * min)
        assertTrue(m.still)
        assertEquals(PowerMode.STILL, PowerPolicy.mode(m, saver = false, charging = false))
    }

    @Test fun movingAgainWhenLeavingSpot() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0)
        m.onFix(lat, lng, 20f, 0f, 6 * min)
        assertTrue(m.still)
        m.onFix(lat + 0.001, lng, 20f, 1f, 7 * min)    // ~111 m away
        assertFalse(m.still)
        assertEquals(PowerMode.MOVING, PowerPolicy.mode(m, saver = false, charging = false))
    }

    @Test fun poorAccuracyDoesNotLookLikeMoving() {
        val m = MotionState()
        m.onFix(lat, lng, 150f, 0f, 0)
        m.onFix(lat + 0.001, lng, 150f, 0f, 6 * min)  // 111 m jump inside 150 m accuracy
        assertTrue(m.still)
    }

    @Test fun drivingThenSaver() {
        val m = MotionState()
        m.onFix(lat, lng, 10f, 15f, 0)
        assertTrue(m.driving)
        assertEquals(PowerMode.DRIVING, PowerPolicy.mode(m, saver = false, charging = false))
        assertEquals(PowerMode.SAVER_MOVING, PowerPolicy.mode(m, saver = true, charging = false))
        m.onFix(lat + 0.01, lng, 10f, 0.5f, 4 * min)   // stopped for more than 3 min
        assertFalse(m.driving)
    }

    @Test fun chargingKeepsFullUpdates() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0); m.onFix(lat, lng, 20f, 0f, 6 * min)
        assertEquals(PowerMode.MOVING, PowerPolicy.mode(m, saver = false, charging = true))
        assertEquals(PowerMode.SAVER_STILL, PowerPolicy.mode(m, saver = true, charging = false))
    }

    @Test fun sensorStillLetsGpsRest() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0)
        // Sensor says still before the 5-minute location rule: rest at once (fix is old enough).
        assertEquals(PowerMode.RESTING, PowerPolicy.mode(m, false, false, Motion.STILL, now = 3 * min))
        assertEquals(Accuracy.LOW, PowerMode.RESTING.accuracy)
    }

    @Test fun recentMoveBeatsSensorStill() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0)
        m.onFix(lat + 0.002, lng, 20f, 1f, 10 * min)   // left the spot just now
        assertEquals(PowerMode.MOVING, PowerPolicy.mode(m, false, false, Motion.STILL, now = 10 * min + 30_000))
        assertEquals(PowerMode.RESTING, PowerPolicy.mode(m, false, false, Motion.STILL, now = 13 * min))
    }

    @Test fun sensorVehicleAndFoot() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0); m.onFix(lat, lng, 20f, 0f, 6 * min)   // location says still
        assertEquals(PowerMode.DRIVING, PowerPolicy.mode(m, false, false, Motion.IN_VEHICLE, 6 * min))
        assertEquals(PowerMode.MOVING, PowerPolicy.mode(m, false, false, Motion.ON_FOOT, 6 * min))
        assertEquals(PowerMode.STILL, PowerPolicy.mode(m, false, false, null, 6 * min))
    }

    @Test fun chargingStaysFullEvenWithSensor() {
        val m = MotionState()
        m.onFix(lat, lng, 20f, 0f, 0)
        assertEquals(PowerMode.MOVING, PowerPolicy.mode(m, false, true, Motion.STILL, 10 * min))
    }

    @Test fun transitionMapping() {
        assertEquals(Motion.STILL, MotionSensor.fromTransition(com.google.android.gms.location.DetectedActivity.STILL, 0))
        assertEquals(Motion.IN_VEHICLE, MotionSensor.fromTransition(com.google.android.gms.location.DetectedActivity.IN_VEHICLE, 0))
        assertEquals(Motion.ON_FOOT, MotionSensor.fromTransition(com.google.android.gms.location.DetectedActivity.WALKING, 0))
        assertEquals(null, MotionSensor.fromTransition(com.google.android.gms.location.DetectedActivity.STILL, 1)) // exit
    }

    @Test fun saverSetting() {
        assertTrue(PowerPolicy.saverOn(SaverSetting.AUTO, 15, charging = false, systemSaver = false))
        assertFalse(PowerPolicy.saverOn(SaverSetting.AUTO, 15, charging = true, systemSaver = false))
        assertTrue(PowerPolicy.saverOn(SaverSetting.AUTO, 80, charging = false, systemSaver = true))
        assertFalse(PowerPolicy.saverOn(SaverSetting.AUTO, 80, charging = false, systemSaver = false))
        assertTrue(PowerPolicy.saverOn(SaverSetting.ON, 90, charging = false, systemSaver = false))
        assertFalse(PowerPolicy.saverOn(SaverSetting.OFF, 5, charging = false, systemSaver = true))
    }

    @Test fun gateFollowsMode() {
        val g = PublishGate()
        g.minMoveM = PowerMode.STILL.minMoveM; g.heartbeatMs = PowerMode.STILL.heartbeatMs
        assertTrue(g.shouldPublish(lat, lng, 0))
        assertFalse(g.shouldPublish(lat, lng, 5 * min))
        assertTrue(g.shouldPublish(lat, lng, 10 * min))
    }
}
