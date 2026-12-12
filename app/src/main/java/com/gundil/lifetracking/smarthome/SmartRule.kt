package com.gundil.lifetracking.smarthome

import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.car.distanceM

enum class ActionKind { SCENE, SWITCH }

/**
 * ARRIVE and LEAVE: one chosen member enters or leaves the place (geofence alert).
 * ALL_AWAY: every chosen member is out of the place (checked from member locations).
 */
enum class RuleTrigger { ARRIVE, LEAVE, ALL_AWAY }

/** What to run in Smart Life: a Tap-to-Run scene, or one switch code set to on or off. */
data class SmartAction(
    val kind: ActionKind,
    val targetId: String,
    val targetName: String,
    val code: String = "switch_1",
    val value: Boolean = true,
    /** Readable switch name, e.g. "Gate" or "Switch 1". Empty: device has one switch. */
    val switchName: String = "",
) {
    val label: String get() = when (kind) {
        ActionKind.SCENE -> "Run scene \"$targetName\""
        ActionKind.SWITCH -> "Turn ${if (value) "on" else "off"} $targetName" + if (switchName.isNotBlank()) " · $switchName" else ""
    }
}

/**
 * When members of [circleId] arrive at, leave, or are all away from [placeId], run [action].
 * [memberUids] empty means any member (ALL_AWAY: every member of the circle). [ask] true shows a notification with a Run button first.
 */
data class SmartRule(
    val id: String,
    val circleId: String,
    val placeId: String,
    val placeName: String,
    val memberUids: Set<String>,
    val memberNames: List<String>,
    val trigger: RuleTrigger = RuleTrigger.ARRIVE,
    val action: SmartAction,
    val ask: Boolean = false,
    val enabled: Boolean = true,
) {
    val summary: String get() {
        val names = memberNames.joinToString(", ")
        return when (trigger) {
            RuleTrigger.ARRIVE -> "${names.ifEmpty { "Anyone" }} arrives at $placeName"
            RuleTrigger.LEAVE -> "${names.ifEmpty { "Anyone" }} leaves $placeName"
            RuleTrigger.ALL_AWAY -> if (memberNames.isEmpty()) "Everyone is away from $placeName" else "$names: all away from $placeName"
        }
    }
}

object RuleMatcher {
    /** Ignore old alerts, for example ones loaded after the app restarts. */
    const val MAX_AGE_MS = 3 * 60_000L
    /** One run per rule in this time. Stops a gate from opening and closing on GPS jitter. */
    const val COOLDOWN_MS = 5 * 60_000L

    fun matches(rule: SmartRule, circleId: String, alert: Alert, now: Long, lastRunAt: Long): Boolean {
        if (!rule.enabled || rule.circleId != circleId) return false
        if (rule.trigger == RuleTrigger.ALL_AWAY || alert.type != rule.trigger.name) return false
        val samePlace = if (alert.placeId != null) alert.placeId == rule.placeId
        else alert.message.endsWith(if (rule.trigger == RuleTrigger.LEAVE) " left ${rule.placeName}" else " arrived at ${rule.placeName}")
        if (!samePlace) return false
        if (rule.memberUids.isNotEmpty() && alert.fromUid !in rule.memberUids) return false
        if (now - alert.createdAt > MAX_AGE_MS || alert.createdAt - now > MAX_AGE_MS) return false
        return now - lastRunAt >= COOLDOWN_MS
    }
}

/** Who is at a place, from the member locations in Firestore. */
object Presence {
    /** A location older than this is unknown. */
    const val STALE_MS = 30 * 60_000L
    /** Extra distance before "away", so GPS jitter at the edge does not flip the state. */
    const val MIN_MARGIN_M = 50.0

    enum class State { HOME, AWAY, EDGE }

    /** Unknown location (none, paused, or stale) counts as AWAY, so one dead phone does not block the rule. */
    fun state(m: Member, place: Place, now: Long): State {
        if (!m.hasLocation || !m.sharing || now - m.updatedAt > STALE_MS) return State.AWAY
        val d = distanceM(m.lat, m.lng, place.lat, place.lng)
        val margin = maxOf(MIN_MARGIN_M, m.accuracy.toDouble())
        return when {
            d <= place.radiusM -> State.HOME
            d > place.radiusM + margin -> State.AWAY
            else -> State.EDGE
        }
    }

    /** True: all chosen members away. False: someone is home. Null: someone is at the edge (keep last value). */
    fun allAway(rule: SmartRule, place: Place, members: List<Member>, now: Long): Boolean? {
        val chosen = if (rule.memberUids.isEmpty()) members else members.filter { it.uid in rule.memberUids }
        if (chosen.isEmpty()) return null
        val states = chosen.map { state(it, place, now) }
        return when {
            State.HOME in states -> false
            State.EDGE in states -> null
            else -> true
        }
    }
}

/** Fires once when the value turns from false to true. The first value only sets the start state. */
class EdgeTracker {
    private val last = HashMap<String, Boolean>()

    @Synchronized
    fun turnedTrue(key: String, value: Boolean?): Boolean {
        if (value == null) return false
        val prev = last.put(key, value)
        return prev == false && value
    }

    @Synchronized
    fun forget(key: String) { last.remove(key) }
}
