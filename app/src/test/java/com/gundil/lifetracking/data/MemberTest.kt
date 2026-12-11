package com.gundil.lifetracking.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberTest {
    @Test fun drivingAboveAbout24Kmh() {
        assertFalse(Member(speedMps = 5f).isDriving)
        assertTrue(Member(speedMps = 10f).isDriving)
    }

    @Test fun hasLocationNeedsTimestamp() {
        assertFalse(Member().hasLocation)
        assertTrue(Member(updatedAt = 1L).hasLocation)
    }
}
