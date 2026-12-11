package com.gundil.lifetracking.smarthome

import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.AlertType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleMatcherTest {
    private val now = 10_000_000L
    private val rule = SmartRule("r1", "c1", "home", "Home", setOf("dad"), listOf("Dad"),
        action = SmartAction(ActionKind.SCENE, "s1", "Open gate"))
    private fun arrive(from: String = "dad", place: String? = "home", at: Long = now - 1000, type: AlertType = AlertType.ARRIVE) =
        Alert("a1", type.name, "Dad arrived at Home", from, "Dad", at, placeId = place)

    @Test fun matchesChosenMemberAtPlace() = assertTrue(RuleMatcher.matches(rule, "c1", arrive(), now, 0))
    @Test fun otherMemberIgnored() = assertFalse(RuleMatcher.matches(rule, "c1", arrive(from = "kid"), now, 0))
    @Test fun anyoneWhenNoMembers() = assertTrue(RuleMatcher.matches(rule.copy(memberUids = emptySet()), "c1", arrive(from = "kid"), now, 0))
    @Test fun otherPlaceIgnored() = assertFalse(RuleMatcher.matches(rule, "c1", arrive(place = "school"), now, 0))
    @Test fun otherCircleIgnored() = assertFalse(RuleMatcher.matches(rule, "c2", arrive(), now, 0))
    @Test fun leaveDoesNotFireArriveRule() = assertFalse(RuleMatcher.matches(rule, "c1", arrive(type = AlertType.LEAVE), now, 0))
    @Test fun oldAlertIgnored() = assertFalse(RuleMatcher.matches(rule, "c1", arrive(at = now - RuleMatcher.MAX_AGE_MS - 1), now, 0))
    @Test fun cooldown() {
        assertFalse(RuleMatcher.matches(rule, "c1", arrive(), now, now - 60_000))
        assertTrue(RuleMatcher.matches(rule, "c1", arrive(), now, now - RuleMatcher.COOLDOWN_MS))
    }
    @Test fun disabledRule() = assertFalse(RuleMatcher.matches(rule.copy(enabled = false), "c1", arrive(), now, 0))
    @Test fun oldAppVersionMatchesByMessage() {
        assertTrue(RuleMatcher.matches(rule, "c1", arrive(place = null), now, 0))
        val other = Alert("a2", "ARRIVE", "Dad arrived at Home 2", "dad", "Dad", now, placeId = null)
        assertFalse(RuleMatcher.matches(rule, "c1", other, now, 0))
    }
}
