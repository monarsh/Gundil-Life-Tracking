package com.gundil.lifetracking.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.BuildConfig
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.MainViewModel.UpdateState
import com.gundil.lifetracking.update.UpdateInstaller

/** Dialog for an available update, download progress and the install permission step. */
@Composable
fun UpdateDialog(vm: MainViewModel) {
    val state by vm.update.collectAsState()
    val context = LocalContext.current
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("Update available") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text("Version ${s.release.version} is ready. You have ${BuildConfig.VERSION_NAME}.")
                    Text("Size: %.1f MB".format(s.release.sizeBytes / 1_048_576.0), style = MaterialTheme.typography.bodySmall)
                    if (s.release.notes.isNotBlank()) {
                        Text(s.release.notes.take(1500), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { Button(onClick = { vm.downloadAndInstall(s.release) }) { Text("Update") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.skipUpdate(s.release) }) { Text("Skip this version") }
                    TextButton(onClick = { vm.dismissUpdate() }) { Text("Later") }
                }
            },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading ${s.release.version}") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(s.progress * 100).toInt()}%", Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {},
        )
        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("Allow app updates") },
            text = { Text("Android needs your OK once: allow Gundil Life Tracking to install apps. Then come back and tap Install.") },
            confirmButton = {
                Button(onClick = {
                    if (UpdateInstaller.canInstall(context)) vm.installOrAsk(s.release, s.apk)
                    else UpdateInstaller.openInstallPermissionSettings(context)
                }) { Text(if (UpdateInstaller.canInstall(context)) "Install" else "Open setting") }
            },
            dismissButton = { TextButton(onClick = { vm.installOrAsk(s.release, s.apk) }) { Text("Install") } },
        )
        is UpdateState.Error -> AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("Update failed") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { vm.dismissUpdate() }) { Text("OK") } },
        )
        else -> Unit
    }
}
