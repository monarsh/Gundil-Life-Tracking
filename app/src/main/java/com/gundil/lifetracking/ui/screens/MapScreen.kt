package com.gundil.lifetracking.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WhereToVote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.components.MapController
import com.gundil.lifetracking.ui.components.OsmMap
import com.gundil.lifetracking.ui.components.colorFor
import com.gundil.lifetracking.ui.components.dayKey
import com.gundil.lifetracking.ui.components.initials
import com.gundil.lifetracking.ui.components.liveText
import com.gundil.lifetracking.ui.components.statusLine
import com.gundil.lifetracking.ui.theme.SosRed

@Composable
fun MapScreen(vm: MainViewModel, mapController: MapController, wide: Boolean = false, onSettings: () -> Unit = {}) {
    val members by vm.members.collectAsState()
    val places by vm.places.collectAsState()
    val history by vm.history.collectAsState()
    val circles by vm.circles.collectAsState()
    val circle by vm.circle.collectAsState()
    val focused by vm.focusedMember.collectAsState()
    val me by vm.user.collectAsState()
    val emergency by vm.emergencyNumber.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var sosDialog by remember { mutableStateOf(false) }
    val allActivities by vm.activities.collectAsState()
    val memberActivities = remember(allActivities, focused) { allActivities.filter { it.uid == focused } }
    var day by remember(focused) { mutableStateOf(dayKey(System.currentTimeMillis())) }
    var picked by remember(focused) { mutableStateOf<String?>(null) }
    val dayActivities = remember(memberActivities, day) { activitiesOn(memberActivities, day) }
    val context = LocalContext.current

    // Clock for "live" labels: a member stops being live 2 min after the last fix.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    // Follow mode: the map keeps the focused member in the centre as new positions arrive.
    var follow by remember { mutableStateOf(false) }

    fun focus(m: Member) {
        vm.focusedMember.value = m.uid
        follow = m.isLive()
        if (m.hasLocation) mapController.animateTo(m.lat, m.lng)
    }
    val followed = members.firstOrNull { it.uid == focused }
    LaunchedEffect(follow, followed?.lat, followed?.lng) {
        if (follow && followed != null && followed.hasLocation) mapController.follow(followed.lat, followed.lng)
    }

    Box(Modifier.fillMaxSize()) {
        OsmMap(
            members, places, history, mapController, ::focus, Modifier.fillMaxSize(),
            activities = dayActivities, selectedActivity = picked,
            onActivityClick = { picked = it.id; follow = false },
            now = now,
        )

        // Circle switcher
        Surface(
            Modifier.align(Alignment.TopCenter).padding(12.dp),
            shape = RoundedCornerShape(24.dp), shadowElevation = 4.dp,
        ) {
            Row(Modifier.clickable { menu = true }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(circle?.name ?: "No circle yet", fontWeight = FontWeight.SemiBold)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(menu, { menu = false }) {
                circles.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, onClick = { vm.selectCircle(c.id); menu = false }) }
                if (circles.isEmpty()) DropdownMenuItem(text = { Text("Create or join in the Circle tab") }, onClick = { menu = false })
            }
        }

        Column(Modifier.align(Alignment.TopEnd).padding(top = 64.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallFloatingActionButton(onClick = {
                members.firstOrNull { it.uid == me?.uid && it.hasLocation }?.let { focus(it) }
            }) { Icon(Icons.Filled.MyLocation, "My location") }
            SmallFloatingActionButton(onClick = { vm.checkIn() }) { Icon(Icons.Filled.WhereToVote, "Check in") }
            MapStyleButton()
            SmallFloatingActionButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Settings") }
            if (focused != null) SmallFloatingActionButton(
                onClick = { follow = !follow },
                containerColor = if (follow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (follow) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
            ) { Icon(Icons.Filled.Navigation, if (follow) "Stop following" else "Follow member") }
            if (focused != null) SmallFloatingActionButton(onClick = { vm.focusedMember.value = null; follow = false }) {
                Icon(Icons.Filled.Timeline, "Hide history")
            }
        }

        val focusedMember = members.firstOrNull { it.uid == focused }
        val memberList: @Composable (Modifier) -> Unit = { mod ->
            if (focused != null) Surface(mod, shape = RoundedCornerShape(20.dp), shadowElevation = 8.dp) {
                ActivityPanel(
                    memberName = focusedMember?.name ?: memberActivities.firstOrNull()?.name ?: "Member",
                    all = memberActivities, day = day, selected = picked,
                    onDay = { k ->
                        day = k; picked = null; follow = false
                        mapController.fit(activitiesOn(memberActivities, k).flatMap { a -> a.points.ifEmpty { listOf(a.lat to a.lng) } })
                    },
                    live = focusedMember?.takeIf { it.isLive(now) }?.liveText(),
                    onSelect = { a -> picked = a.id; follow = false; mapController.fit(a.points.ifEmpty { listOf(a.lat to a.lng) }) },
                    onClose = { vm.focusedMember.value = null; follow = false },
                )
            } else Surface(mod, shape = RoundedCornerShape(20.dp), shadowElevation = 8.dp) {
                LazyColumn(Modifier.padding(vertical = 8.dp)) {
                    item {
                        Text("${members.size} member(s)", Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge)
                    }
                    items(members.sortedBy { if (it.uid == me?.uid) "" else it.name }, key = { it.uid }) { m ->
                        MemberRow(m, isMe = m.uid == me?.uid, selected = m.uid == focused, now = now) { focus(m) }
                    }
                }
            }
        }
        val sosButton: @Composable (Modifier) -> Unit = { mod ->
            ExtendedFloatingActionButton(
                onClick = { sosDialog = true },
                containerColor = SosRed, contentColor = Color.White, modifier = mod,
            ) { Text("SOS", fontWeight = FontWeight.Black) }
        }

        if (wide) {
            // Tablet / landscape: member panel floats on the left, SOS bottom-right.
            memberList(Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 64.dp, bottom = 12.dp)
                .width(340.dp).heightIn(max = 520.dp))
            sosButton(Modifier.align(Alignment.BottomEnd).padding(16.dp))
        } else {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                sosButton(Modifier.align(Alignment.End).padding(12.dp))
                memberList(Modifier.fillMaxWidth().heightIn(max = if (focused != null) 340.dp else 280.dp))
            }
        }
    }

    if (sosDialog) AlertDialog(
        onDismissRequest = { sosDialog = false },
        title = { Text("Send SOS?") },
        text = {
            Text(
                if (emergency.isNotBlank()) "Your circle gets an emergency alert with your location. You can also call $emergency."
                else "Your circle gets an emergency alert with your location. To call someone too, set an emergency number in Settings.",
            )
        },
        confirmButton = {
            Button(onClick = { vm.sendSos(); sosDialog = false }, colors = ButtonDefaults.buttonColors(containerColor = SosRed)) {
                Text("Send SOS")
            }
        },
        dismissButton = {
            Row {
                if (emergency.isNotBlank()) TextButton(onClick = {
                    vm.sendSos(); sosDialog = false
                    // Tablets without a phone radio have no dialer: SOS alert still goes out.
                    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$emergency"))) }
                }) { Text("SOS + call") }
                TextButton(onClick = { sosDialog = false }) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun MemberRow(m: Member, isMe: Boolean, selected: Boolean, now: Long, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(colorFor(m.uid)), contentAlignment = Alignment.Center) {
            Text(initials(m.name), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (isMe) "${m.name} (you)" else m.name, fontWeight = FontWeight.SemiBold)
            val live = m.isLive(now)
            Text(
                m.statusLine(now), style = MaterialTheme.typography.bodySmall,
                color = if (live) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified,
                fontWeight = if (live) FontWeight.SemiBold else null,
            )
        }
        if (m.battery >= 0) {
            val icon = when {
                m.charging -> Icons.Filled.BatteryChargingFull
                m.battery <= 20 -> Icons.Filled.Battery2Bar
                else -> Icons.Filled.BatteryFull
            }
            Icon(icon, null, tint = if (m.battery <= 20 && !m.charging) SosRed else MaterialTheme.colorScheme.primary)
            Text("${m.battery}%", style = MaterialTheme.typography.labelMedium)
        }
    }
}


/** Map button that switches the map style (same setting as Settings > Map). */
@Composable
internal fun MapStyleButton() {
    val context = LocalContext.current
    val style by com.gundil.lifetracking.ui.components.MapStyle.current.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        SmallFloatingActionButton(onClick = { open = true }) { Icon(Icons.Filled.Layers, "Map style") }
        DropdownMenu(open, { open = false }) {
            com.gundil.lifetracking.ui.components.MapStyle.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label, fontWeight = if (s == style) FontWeight.Bold else null) },
                    leadingIcon = { if (s == style) Icon(Icons.Filled.Check, null) },
                    onClick = { com.gundil.lifetracking.ui.components.MapStyle.set(context, s); open = false },
                )
            }
        }
    }
}
