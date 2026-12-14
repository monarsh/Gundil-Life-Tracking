package com.gundil.lifetracking.ui.components

import androidx.compose.ui.graphics.Color
import com.gundil.lifetracking.data.Member
import kotlin.math.abs

private val palette = listOf(
    Color(0xFF00897B), Color(0xFFFF7043), Color(0xFF5C6BC0), Color(0xFF8E24AA),
    Color(0xFF43A047), Color(0xFFF9A825), Color(0xFF1E88E5), Color(0xFFD81B60),
)

fun colorFor(uid: String): Color = palette[abs(uid.hashCode()) % palette.size]

fun initials(name: String): String =
    name.trim().split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }

/** Full date and time with seconds, e.g. "13 Dec 2026, 16:22:05". */
fun dateTime(ms: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
    java.text.SimpleDateFormat("d MMM yyyy, HH:mm:ss", java.util.Locale.ENGLISH).apply { timeZone = zone }.format(java.util.Date(ms))

fun timeAgo(ms: Long, now: Long = System.currentTimeMillis()): String {
    if (ms <= 0) return "never"
    val s = (now - ms) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}

fun Member.statusLine(now: Long = System.currentTimeMillis()): String = buildList {
    if (!sharing) add("Location paused")
    else if (!hasLocation) add("Waiting for location")
    else {
        if (isLive(now)) add(liveText())
        else if (isDriving) add("Driving ${(speedMps * 3.6f).toInt()} km/h")
        add(timeAgo(updatedAt, now))
    }
}.joinToString(" · ")

/** "Live · Driving 72 km/h" or "Live · Moving 5 km/h". */
fun Member.liveText(): String =
    "Live · ${if (moving == Member.LIVE_DRIVING) "Driving" else "Moving"} ${(speedMps * 3.6f).toInt()} km/h"

/** Clock time with seconds, e.g. "08:22:10". */
fun clock(ms: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ENGLISH).apply { timeZone = zone }.format(java.util.Date(ms))

/** Length of time, e.g. "1 h 20 min", "25 min", "under 1 min". */
fun duration(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "under 1 min"
        min < 60 -> "$min min"
        min % 60 == 0L -> "${min / 60} h"
        else -> "${min / 60} h ${min % 60} min"
    }
}

/** One-line title of an activity log entry. */
fun com.gundil.lifetracking.data.Activity.title(): String = when (activityKind) {
    com.gundil.lifetracking.data.ActivityKind.STAY -> "At ${placeName.ifBlank { "a spot" }} · ${duration(endAt - startAt)}"
    com.gundil.lifetracking.data.ActivityKind.WALK -> "Walk %.1f km · %s".format(java.util.Locale.ENGLISH, distanceM / 1000, duration(endAt - startAt))
    com.gundil.lifetracking.data.ActivityKind.DRIVE -> "Drive %.1f km · %s · max %d km/h".format(
        java.util.Locale.ENGLISH, distanceM / 1000, duration(endAt - startAt), maxKmh.toInt())
}

/** Day key in [zone], e.g. 20261213. Groups activities by day. */
fun dayKey(ms: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Int =
    java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ENGLISH).apply { timeZone = zone }.format(java.util.Date(ms)).toInt()

/** Day chip label: "Today", "Yesterday" or e.g. "Fri 11 Dec". */
fun dayLabel(ms: Long, now: Long = System.currentTimeMillis(), zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
    when (dayKey(ms, zone)) {
        dayKey(now, zone) -> "Today"
        dayKey(now - 86_400_000L, zone) -> "Yesterday"
        else -> java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.ENGLISH).apply { timeZone = zone }.format(java.util.Date(ms))
    }
