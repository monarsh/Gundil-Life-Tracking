package com.gundil.lifetracking.smarthome

import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceTest {
    private val now = 100_000_000L
    private val home = Place("home", "Home", 3.0, 101.0, 150f)
    // 0.001 deg latitude is about 111 m.
    private fun m(uid: String, dLat: Double, at: Long = now, sharing: Boolean = true) =
        Member(uid, uid, 3.0 + dLat, 101.0, accuracy = 20f, sharing = sharing, updatedAt = at)
    private val rule = SmartRule("r", "c", "home", "Home", setOf("a", "b"), listOf("A", "B"), RuleTrigger.ALL_AWAY,
        SmartAction(ActionKind.SCENE, "s", "Close gate"))

    @Test fun states() {
        assertEquals(Presence.State.HOME, Presence.state(m("a", 0.0005), home, now))   // ~55 m
        assertEquals(Presence.State.EDGE, Presence.state(m("a", 0.0016), home, now))   // ~178 m, inside margin
        assertEquals(Presence.State.AWAY, Presence.state(m("a", 0.003), home, now))    // ~333 m
        assertEquals(Presence.State.AWAY, Presence.state(m("a", 0.0, at = now - Presence.STALE_MS - 1), home, now))
        assertEquals(Presence.State.AWAY, Presence.state(m("a", 0.0, sharing = false), home, now))
    }

    @Test fun allAwayOnlyCountsChosenMembers() {
        assertEquals(true, Presence.allAway(rule, home, listOf(m("a", 0.01), m("b", 0.01), m("kid", 0.0)), now))
        assertEquals(false, Presence.allAway(rule, home, listOf(m("a", 0.01), m("b", 0.0)), now))
        assertNull(Presence.allAway(rule, home, listOf(m("a", 0.01), m("b", 0.0016)), now))
    }

    @Test fun noMembersChosenMeansEveryone() {
        val everyone = rule.copy(memberUids = emptySet(), memberNames = emptyList())
        assertEquals(false, Presence.allAway(everyone, home, listOf(m("a", 0.01), m("kid", 0.0)), now))
        assertEquals("Everyone is away from Home", everyone.summary)
    }

    @Test fun edgeFiresOnceOnTurnToAway() {
        val e = EdgeTracker()
        assertFalse(e.turnedTrue("r", true))   // first value: start state only, no run after app start
        assertFalse(e.turnedTrue("r", false))
        assertFalse(e.turnedTrue("r", null))   // edge: keep last
        assertTrue(e.turnedTrue("r", true))
        assertFalse(e.turnedTrue("r", true))
    }

    @Test fun arriveAlertsDoNotFireAllAwayRule() {
        val a = com.gundil.lifetracking.data.Alert("1", "LEAVE", "A left Home", "a", "A", now, placeId = "home")
        assertFalse(RuleMatcher.matches(rule, "c", a, now, 0))
    }
}
