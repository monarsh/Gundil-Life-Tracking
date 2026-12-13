package com.gundil.lifetracking.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WhereToVote
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.components.MapController
import com.gundil.lifetracking.ui.components.timeAgo
import com.gundil.lifetracking.ui.components.dateTime
import com.gundil.lifetracking.ui.theme.SosRed

@Composable
fun AlertsScreen(vm: MainViewModel, mapController: MapController, openMap: () -> Unit) {
    val alerts by vm.alerts.collectAsState()
    if (alerts.isEmpty()) {
        Text("No alerts yet. Arrivals, departures, low battery and SOS appear here.",
            Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(alerts, key = { it.id }) { a ->
            val type = runCatching { AlertType.valueOf(a.type) }.getOrDefault(AlertType.INFO)
            val (icon, tint) = when (type) {
                AlertType.SOS -> Icons.Filled.Warning to SosRed
                AlertType.ARRIVE -> Icons.AutoMirrored.Filled.Login to MaterialTheme.colorScheme.primary
                AlertType.LEAVE -> Icons.AutoMirrored.Filled.Logout to MaterialTheme.colorScheme.secondary
                AlertType.LOW_BATTERY -> Icons.Filled.BatteryAlert to SosRed
                AlertType.CHECK_IN -> Icons.Filled.WhereToVote to MaterialTheme.colorScheme.primary
                AlertType.INFO -> Icons.Filled.Info to MaterialTheme.colorScheme.onSurfaceVariant
            }
            ListItem(
                headlineContent = { Text(a.message) },
                supportingContent = { Text("${dateTime(a.createdAt)} · ${timeAgo(a.createdAt)}") },
                leadingContent = { Icon(icon, null, tint = tint) },
                modifier = if (a.lat != null && a.lng != null) Modifier.clickable {
                    openMap(); mapController.animateTo(a.lat, a.lng)
                } else Modifier,
            )
        }
    }
}
