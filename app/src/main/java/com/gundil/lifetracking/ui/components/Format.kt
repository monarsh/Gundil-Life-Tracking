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

fun Member.statusLine(): String = buildList {
    if (!sharing) add("Location paused")
    else if (!hasLocation) add("Waiting for location")
    else {
        if (isDriving) add("Driving ${(speedMps * 3.6f).toInt()} km/h")
        add(timeAgo(updatedAt))
    }
}.joinToString(" · ")
