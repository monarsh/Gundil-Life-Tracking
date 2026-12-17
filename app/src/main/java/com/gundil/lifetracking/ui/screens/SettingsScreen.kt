package com.gundil.lifetracking.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.BuildConfig
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.location.LocationChecks
import com.gundil.lifetracking.location.LocationService
import com.gundil.lifetracking.location.LocationStatus
import com.gundil.lifetracking.location.PowerPolicy
import com.gundil.lifetracking.location.SaverSetting
import androidx.compose.material3.FilterChip
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Checkbox
import com.gundil.lifetracking.ui.components.timeAgo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(vm: MainViewModel, onSmartHome: () -> Unit = {}) {
    val user by vm.user.collectAsState()
    val sharing by vm.sharing.collectAsState()
    val emergency by vm.emergencyNumber.collectAsState()
    var name by rememberSaveable(user?.name) { mutableStateOf(user?.name.orEmpty()) }
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Profile", style = MaterialTheme.typography.titleMedium)
        Text(user?.email.orEmpty(), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
        Button(onClick = { vm.updateName(name) }, enabled = name.isNotBlank() && name != user?.name) { Text("Save name") }

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Share my location", style = MaterialTheme.typography.titleMedium)
                Text("Pausing hides you from your circles.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(sharing, { vm.setSharing(it) })
        }
        OutlinedButton(onClick = {
            context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }) { Text("Allow location \"All the time\"") }
        Text("Background location lets your circle see you when the app is closed.", style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        LocationStatusSection()

        HorizontalDivider()
        val version by vm.settingsVersion.collectAsState()
        androidx.compose.runtime.key(version) { BatterySaverSection() }

        HorizontalDivider()
        Text("Emergency", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(emergency, { vm.setEmergencyNumber(it.filter { c -> c.isDigit() || c == '+' }) }, Modifier.fillMaxWidth(),
            label = { Text("Number to call with SOS") }, placeholder = { Text("Not set") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        Text("Optional. Empty: SOS only alerts your circle. Set a family member or your local emergency number.",
            style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        MapSection()

        HorizontalDivider()
        Text("Smart Life", style = MaterialTheme.typography.titleMedium)
        Text("Open an autogate or turn on switches when someone arrives at a place.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = onSmartHome) { Text("Smart Life automation") }

        HorizontalDivider()
        Text("Mode: ${vm.repo.backendLabel}", style = MaterialTheme.typography.bodySmall)
        ServerButton()
        val pendingMove by vm.pendingMove.collectAsState()
        if (pendingMove != null) OutlinedButton(onClick = { vm.moveLater.value = false }) { Text("Move data from old server") }
        HorizontalDivider()
        BackupSection(vm)

        HorizontalDivider()
        UpdateSection(vm)
        OutlinedButton(onClick = { vm.signOut() }, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
    }
}

@Composable
private fun LocationStatusSection() {
    val context = LocalContext.current
    val status by LocationStatus.state.collectAsState()
    // Re-read permission and GPS state every 5 s while this screen is open.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
    val checks = remember(tick) { LocationChecks.read(context) }

    Text("Location status", style = MaterialTheme.typography.titleMedium)
    StatusLine("Precise location permission", checks.fine)
    StatusLine("Background location (\"All the time\")", checks.background)
    StatusLine("Phone location turned on", checks.locationOn)
    StatusLine("Notifications allowed", checks.notifications)
    StatusLine("Battery optimisation off", checks.batteryUnrestricted)
    StatusLine("Motion sensor (saves battery when still)", checks.motion)
    StatusLine("Sharing service running", status.running)
    Text("Last location: " + (if (status.lastFixAt > 0) "${timeAgo(status.lastFixAt)}, ±${status.lastAccuracyM.toInt()} m" else "none yet"),
        style = MaterialTheme.typography.bodySmall)
    Text("Last sent to circle: " + (if (status.lastSentAt > 0) timeAgo(status.lastSentAt) else "not yet"),
        style = MaterialTheme.typography.bodySmall)
    if (status.powerMode.isNotEmpty()) Text("Power mode: ${status.powerMode}", style = MaterialTheme.typography.bodySmall)
    status.lastError?.let { Text("Problem: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { LocationService.refresh(context) }) { Text("Send my location now") }
        if (!checks.batteryUnrestricted) OutlinedButton(onClick = { LocationChecks.openBatterySettings(context) }) { Text("Battery settings") }
    }
    if (!checks.motion) {
        val motionPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) LocationService.powerSettingChanged(context) // restarts the sensor in the service
        }
        OutlinedButton(onClick = { if (android.os.Build.VERSION.SDK_INT >= 29) motionPerm.launch(android.Manifest.permission.ACTIVITY_RECOGNITION) }) {
            Text("Allow motion sensor")
        }
    }
}

@Composable
private fun BackupSection(vm: MainViewModel) {
    var includeKeys by remember { mutableStateOf(true) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { vm.exportSettings(it, includeKeys) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importSettings(it) }
    }
    Text("Backup", style = MaterialTheme.typography.titleMedium)
    Text("Export all settings to a file, or import them on a new or reset phone. " +
        "Includes places of all your circles, emergency number, sharing, battery saver, updates, " +
        "and Smart Life settings and rules. Import adds missing places and keeps existing ones. " +
        "Circles and chat are in your account: sign in to get them.", style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(includeKeys, { includeKeys = it })
        Text("Include Smart Life keys (keep the file private)", style = MaterialTheme.typography.bodyMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
            exporter.launch("gundil-lifetracking-settings-$day.json")
        }) { Text("Export settings") }
        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
            Text("Import settings")
        }
    }
}

@Composable
private fun BatterySaverSection() {
    val context = LocalContext.current
    val prefs = remember { com.gundil.lifetracking.data.Settings(context) }
    var saver by remember { mutableStateOf(prefs.batterySaver) }
    Text("Battery saver", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SaverSetting.entries.forEach { s ->
            FilterChip(saver == s, {
                saver = s; prefs.batterySaver = s
                LocationService.powerSettingChanged(context)
            }, { Text(s.label) })
        }
    }
    Text(when (saver) {
        SaverSetting.AUTO -> "Turns on at ${PowerPolicy.LOW_BATTERY}% battery or with the phone's battery saver. Off while charging."
        SaverSetting.ON -> "Location every 2–10 min. Your circle sees you less often."
        SaverSetting.OFF -> "Full updates. Uses more battery."
    } + " A phone that stays still always checks location less often.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun StatusLine(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "✗", color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(end = 8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun UpdateSection(vm: MainViewModel) {
    val state by vm.update.collectAsState()
    val pre by vm.includePreReleases.collectAsState()
    Text("App updates", style = MaterialTheme.typography.titleMedium)
    Text("Installed: ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Include pre-releases")
            Text("Test versions such as 1.0.0-alpha.17", style = MaterialTheme.typography.bodySmall)
        }
        Switch(pre, { vm.setIncludePreReleases(it) })
    }
    OutlinedButton(onClick = { vm.checkForUpdates(manual = true) }, enabled = state !is MainViewModel.UpdateState.Checking) {
        Text(if (state is MainViewModel.UpdateState.Checking) "Checking..." else "Check for updates")
    }
    if (state is MainViewModel.UpdateState.UpToDate) Text("You have the newest version.", style = MaterialTheme.typography.bodySmall)
}


/** Map style and tile refresh. Map data is OpenStreetMap, which mappers update every day. */
@Composable
private fun MapSection() {
    val context = LocalContext.current
    val style by com.gundil.lifetracking.ui.components.MapStyle.current.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    Text("Map", style = MaterialTheme.typography.titleMedium)
    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        com.gundil.lifetracking.ui.components.MapStyle.entries.forEach { s ->
            androidx.compose.material3.FilterChip(
                selected = s == style,
                onClick = { com.gundil.lifetracking.ui.components.MapStyle.set(context, s) },
                label = { Text(s.label) },
            )
        }
    }
    Text("${style.note}. Map data from OpenStreetMap, updated daily. Saved map tiles refresh every 7 days.",
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val cache = org.osmdroid.tileprovider.modules.SqlTileWriter()
                    try { cache.purgeCache() } finally { cache.onDetach() }
                }.getOrDefault(false)
            }
            note = if (ok) "Saved map tiles cleared. The map downloads the latest tiles." else "Could not clear saved map tiles."
        }
    }) { Text("Refresh map now") }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
