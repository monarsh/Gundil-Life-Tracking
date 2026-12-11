package com.gundil.lifetracking.smarthome

import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.AlertType

enum class ActionKind { SCENE, SWITCH }

/** What to run in Smart Life: a Tap-to-Run scene, or one switch code set to on or off. */
data class SmartAction(
    val kind: ActionKind,
    val targetId: String,
    val targetName: String,
    val code: String = "switch_1",
    val value: Boolean = true,
) {
    val label: String get() = when (kind) {
        ActionKind.SCENE -> "Run scene \"$targetName\""
        ActionKind.SWITCH -> "Turn ${if (value) "on" else "off"} $targetName ($code)"
    }
}

/**
 * When a member of [circleId] arrives at (or leaves) [placeId], run [action].
 * [memberUids] empty means any member. [ask] true shows a notification with a Run button first.
 */
data class SmartRule(
    val id: String,
    val circleId: String,
    val placeId: String,
    val placeName: String,
    val memberUids: Set<String>,
    val memberNames: List<String>,
    val trigger: AlertType = AlertType.ARRIVE,
    val action: SmartAction,
    val ask: Boolean = false,
    val enabled: Boolean = true,
) {
    val summary: String get() {
        val who = if (memberNames.isEmpty()) "Anyone" else memberNames.joinToString(", ")
        val verb = if (trigger == AlertType.LEAVE) "leaves" else "arrives at"
        return "$who $verb $placeName"
    }
}

object RuleMatcher {
    /** Ignore old alerts, for example ones loaded after the app restarts. */
    const val MAX_AGE_MS = 3 * 60_000L
    /** One run per rule in this time. Stops a gate from opening and closing on GPS jitter. */
    const val COOLDOWN_MS = 5 * 60_000L

    fun matches(rule: SmartRule, circleId: String, alert: Alert, now: Long, lastRunAt: Long): Boolean {
        if (!rule.enabled || rule.circleId != circleId) return false
        if (alert.type != rule.trigger.name) return false
        val samePlace = if (alert.placeId != null) alert.placeId == rule.placeId
        else alert.message.endsWith(if (rule.trigger == AlertType.LEAVE) " left ${rule.placeName}" else " arrived at ${rule.placeName}")
        if (!samePlace) return false
        if (rule.memberUids.isNotEmpty() && alert.fromUid !in rule.memberUids) return false
        if (now - alert.createdAt > MAX_AGE_MS || alert.createdAt - now > MAX_AGE_MS) return false
        return now - lastRunAt >= COOLDOWN_MS
    }
}
