package com.gundil.lifetracking.ui

import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.ui.components.colorFor
import com.gundil.lifetracking.ui.components.initials
import com.gundil.lifetracking.ui.components.statusLine
import com.gundil.lifetracking.ui.components.timeAgo
import com.gundil.lifetracking.ui.components.title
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

    @Test fun durationText() {
        val d: (Long) -> String = { com.gundil.lifetracking.ui.components.duration(it) }
        assertEquals("under 1 min", d(30_000))
        assertEquals("25 min", d(25 * 60_000L))
        assertEquals("2 h", d(120 * 60_000L))
        assertEquals("1 h 20 min", d(80 * 60_000L))
    }

    @Test fun activityTitles() {
        val now = 1_797_150_125_000L
        val stay = com.gundil.lifetracking.data.Activity(kind = "STAY", startAt = now, endAt = now + 80 * 60_000L, placeName = "Home")
        val drive = com.gundil.lifetracking.data.Activity(kind = "DRIVE", startAt = now, endAt = now + 25 * 60_000L, distanceM = 5_240.0, maxKmh = 118.4)
        assertEquals("At Home · 1 h 20 min", stay.title())
        assertEquals("At a spot · 1 h 20 min", stay.copy(placeName = "").title())
        assertEquals("Drive 5.2 km · 25 min · max 118 km/h", drive.title())
        assertEquals("Walk 0.4 km · 25 min", drive.copy(kind = "WALK", distanceM = 420.0).title())
        assertEquals(com.gundil.lifetracking.data.ActivityKind.STAY, drive.copy(kind = "bad").activityKind)
    }

    @Test fun dayLabels() {
        val kl = java.util.TimeZone.getTimeZone("Asia/Kuala_Lumpur")
        val now = 1_797_150_125_000L // Sun 13 Dec 2026, 16:22 in Malaysia
        val day = 86_400_000L
        assertEquals("Today", com.gundil.lifetracking.ui.components.dayLabel(now - 3_600_000L, now, kl))
        assertEquals("Yesterday", com.gundil.lifetracking.ui.components.dayLabel(now - day, now, kl))
        assertEquals("Fri 11 Dec", com.gundil.lifetracking.ui.components.dayLabel(now - 2 * day, now, kl))
        assertEquals(20261213, com.gundil.lifetracking.ui.components.dayKey(now, kl))
    }

    @Test fun liveStatus() {
        val now = 1_797_150_125_000L
        val m = Member("u1", "Ayah", 3.1, 101.6, 5f, 20f, 80, false, true, now - 10_000, moving = Member.LIVE_DRIVING)
        assertEquals(true, m.isLive(now))
        assertEquals("Live · Driving 72 km/h · just now", m.statusLine(now))
        assertEquals("Live · Moving 5 km/h · just now", m.copy(moving = Member.LIVE_MOVING, speedMps = 1.5f).statusLine(now))
        // Old fix: not live any more.
        val old = m.copy(updatedAt = now - 3 * 60_000)
        assertEquals(false, old.isLive(now))
        assertEquals("Driving 72 km/h · 3 min ago", old.statusLine(now))
        assertEquals(false, m.copy(moving = "").isLive(now))
        assertEquals(false, m.copy(sharing = false).isLive(now))
    }
}
