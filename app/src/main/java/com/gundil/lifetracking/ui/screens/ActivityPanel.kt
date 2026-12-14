package com.gundil.lifetracking.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.ActivityKind
import com.gundil.lifetracking.ui.components.DRIVE_COLOR
import com.gundil.lifetracking.ui.components.SPEEDING_COLOR
import com.gundil.lifetracking.ui.components.STAY_COLOR
import com.gundil.lifetracking.ui.components.WALK_COLOR
import com.gundil.lifetracking.ui.components.clock
import com.gundil.lifetracking.ui.components.dayKey
import com.gundil.lifetracking.ui.components.dayLabel
import com.gundil.lifetracking.ui.components.title

/** Days (newest first) that have activity, always with today. Each is (dayKey, a time in it). */
fun activityDays(all: List<Activity>, now: Long = System.currentTimeMillis()): List<Pair<Int, Long>> =
    (all.map { it.endAt } + now).groupBy { dayKey(it) }.map { (k, t) -> k to t.first() }.sortedByDescending { it.first }

/** Activities that touch [day], newest first. */
fun activitiesOn(all: List<Activity>, day: Int): List<Activity> =
    all.filter { dayKey(it.startAt) == day || dayKey(it.endAt) == day }.sortedByDescending { it.endAt }

/**
 * Activity log of one member: day chips, a summary and the list of stays, walks and drives.
 * Tap an entry to select it on the map.
 */
@Composable
fun ActivityPanel(
    memberName: String,
    all: List<Activity>,
    day: Int,
    selected: String?,
    onDay: (Int) -> Unit,
    onSelect: (Activity) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** For example "Live · Driving 72 km/h" while the member moves now; null when not live. */
    live: String? = null,
) {
    val list = activitiesOn(all, day)
    Column(modifier.padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$memberName · activity", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close activity") }
        }
        if (live != null) Text(
            "● $live", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(activityDays(all), key = { it.first }) { (k, t) ->
                FilterChip(selected = k == day, onClick = { onDay(k) }, label = { Text(dayLabel(t)) })
            }
        }
        val moved = list.filter { it.activityKind != ActivityKind.STAY }.sumOf { it.distanceM } / 1000
        val speeding = list.sumOf { it.speedingPoints.size }
        Text(
            "Moved %.1f km · %d stop(s) · %d speeding".format(java.util.Locale.ENGLISH, moved,
                list.count { it.activityKind == ActivityKind.STAY }, speeding),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
            color = if (speeding > 0) Color(SPEEDING_COLOR) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (list.isEmpty()) Text(
            "No activity on this day yet. A stay shows after 5 min in one spot; a trip shows when it ends.",
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
        )
        LazyColumn {
            items(list, key = { it.id }) { a -> ActivityRow(a, a.id == selected) { onSelect(a) } }
        }
    }
}

@Composable
private fun ActivityRow(a: Activity, selected: Boolean, onClick: () -> Unit) {
    val (icon, color) = when (a.activityKind) {
        ActivityKind.STAY -> Icons.Filled.Place to STAY_COLOR
        ActivityKind.WALK -> Icons.AutoMirrored.Filled.DirectionsWalk to WALK_COLOR
        ActivityKind.DRIVE -> Icons.Filled.DirectionsCar to DRIVE_COLOR
    }
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Color(color)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title(), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text("${clock(a.startAt)} – ${clock(a.endAt)}", style = MaterialTheme.typography.bodySmall)
            val s = a.speedingPoints
            if (s.isNotEmpty()) Text(
                "Speeding ${s.size}× · top ${s.maxOf { it.kmh }.toInt()} km/h",
                style = MaterialTheme.typography.bodySmall, color = Color(SPEEDING_COLOR), fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
