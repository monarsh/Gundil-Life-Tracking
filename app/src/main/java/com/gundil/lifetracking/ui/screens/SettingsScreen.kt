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

@Composable
fun SettingsScreen(vm: MainViewModel) {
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
        Text("Emergency", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(emergency, { vm.setEmergencyNumber(it.filter { c -> c.isDigit() || c == '+' }) }, Modifier.fillMaxWidth(),
            label = { Text("Number to call with SOS") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))

        HorizontalDivider()
        Text(if (vm.repo.isDemo) "Mode: Demo (offline, simulated circle)" else "Mode: Live (Firebase)", style = MaterialTheme.typography.bodySmall)
        Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { vm.signOut() }, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
    }
}
