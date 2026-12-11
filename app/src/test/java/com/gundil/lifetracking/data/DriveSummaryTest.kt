package com.gundil.lifetracking.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveSummaryTest {
    @Test fun groupsByMemberAndSkipsOldDrives() {
        val drives = listOf(
            Drive(uid = "a", name = "Ayah", startAt = 0, endAt = 3_600_000, distanceKm = 60.0, maxKmh = 100.0),
            Drive(uid = "a", name = "Ayah", startAt = 0, endAt = 7_200_000, distanceKm = 10.0, maxKmh = 70.0),
            Drive(uid = "b", name = "Ibu", startAt = 0, endAt = 7_200_000, distanceKm = 5.0, maxKmh = 50.0),
            Drive(uid = "b", name = "Ibu", startAt = 0, endAt = 100, distanceKm = 99.0, maxKmh = 140.0),
        )
        val s = drives.summaries(sinceMs = 1_000)
        assertEquals(listOf("a", "b"), s.map { it.uid })
        assertEquals(2, s[0].trips)
        assertEquals(70.0, s[0].km, 0.0)
        assertEquals(100.0, s[0].topKmh, 0.0)
        assertEquals(1, s[1].trips)
    }

    @Test fun averageSpeed() {
        assertEquals(60.0, Drive(startAt = 0, endAt = 3_600_000, distanceKm = 60.0).avgKmh, 0.001)
        assertEquals(0.0, Drive().avgKmh, 0.0)
    }
}
