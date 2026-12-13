package com.gundil.lifetracking.ui

import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.ui.components.colorFor
import com.gundil.lifetracking.ui.components.initials
import com.gundil.lifetracking.ui.components.statusLine
import com.gundil.lifetracking.ui.components.timeAgo
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun initialsFromName() {
        assertEquals("SA", initials("Siti Aminah"))
        assertEquals("A", initials("adik"))
        assertEquals("?", initials("  "))
    }

    @Test fun dateTimeHasSeconds() {
        // 2026-12-13 08:22:05 UTC = 16:22:05 in Malaysia (UTC+8).
        val ms = 1_797_150_125_000L
        assertEquals("13 Dec 2026, 16:22:05", com.gundil.lifetracking.ui.components.dateTime(ms, java.util.TimeZone.getTimeZone("Asia/Kuala_Lumpur")))
    }

    @Test fun timeAgoBuckets() {
        val now = 10_000_000_000L
        assertEquals("never", timeAgo(0, now))
        assertEquals("just now", timeAgo(now - 30_000, now))
        assertEquals("5 min ago", timeAgo(now - 5 * 60_000, now))
        assertEquals("2 h ago", timeAgo(now - 2 * 3_600_000, now))
        assertEquals("3 d ago", timeAgo(now - 3 * 86_400_000L, now))
    }

    @Test fun statusLineStates() {
        assertEquals("Location paused", Member(sharing = false, updatedAt = 1).statusLine())
        assertEquals("Waiting for location", Member().statusLine())
        val driving = Member(speedMps = 20f, updatedAt = System.currentTimeMillis()).statusLine()
        assertEquals("Driving 72 km/h · just now", driving)
    }

    @Test fun colorIsStablePerUser() {
        assertEquals(colorFor("abc"), colorFor("abc"))
    }
}
