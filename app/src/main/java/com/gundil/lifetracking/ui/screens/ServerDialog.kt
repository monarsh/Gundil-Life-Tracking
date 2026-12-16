package com.gundil.lifetracking.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.data.Backend
import com.gundil.lifetracking.data.ServerConfig
import com.gundil.lifetracking.data.pocketbase.PocketBaseRepository
import com.gundil.lifetracking.data.supabase.SupabaseRepository
import kotlinx.coroutines.launch

/** Button that shows the current server and opens [ServerDialog]. */
@Composable
fun ServerButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val config = remember { ServerConfig(context) }
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = modifier) { Text(config.label) }
    if (open) ServerDialog(config) { open = false }
}

/**
 * Choose Firebase, Supabase or your own PocketBase server. Save checks the server, then restarts the app,
 * because the backend is picked at start. You sign in again on the new server.
 */
@Composable
fun ServerDialog(config: ServerConfig, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backend by remember { mutableStateOf(config.backend) }
    var url by remember { mutableStateOf(config.url) }
    var sbUrl by remember { mutableStateOf(config.supabaseUrl) }
    var sbKey by remember { mutableStateOf(config.supabaseKey) }
    var status by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun test(then: (String) -> Unit = {}) {
        val clean = runCatching { ServerConfig.normalizeUrl(url) }.getOrElse { status = it.message; ok = false; return }
        busy = true; status = "Checking $clean ..."
        scope.launch {
            val error = PocketBaseRepository.check(context, clean)
            busy = false; ok = error == null
            status = error ?: "Server OK."
            if (ok) then(clean)
        }
    }

    fun testSupabase(then: (String, String) -> Unit = { _, _ -> }) {
        val cleanUrl = runCatching { ServerConfig.normalizeUrl(sbUrl) }.getOrElse { status = it.message; ok = false; return }
        val cleanKey = runCatching { ServerConfig.normalizeKey(sbKey) }.getOrElse { status = it.message; ok = false; return }
        busy = true; status = "Checking $cleanUrl ..."
        scope.launch {
            val error = SupabaseRepository.check(context, cleanUrl, cleanKey)
            busy = false; ok = error == null
            status = error ?: "Supabase OK."
            if (ok) then(cleanUrl, cleanKey)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Firebase (Google)", backend == Backend.FIREBASE) { backend = Backend.FIREBASE }
                Choice("Supabase (free cloud)", backend == Backend.SUPABASE) { backend = Backend.SUPABASE }
                Choice("Own server (PocketBase)", backend == Backend.POCKETBASE) { backend = Backend.POCKETBASE }
                if (backend == Backend.SUPABASE) {
                    OutlinedTextField(sbUrl, { sbUrl = it; status = null; ok = false }, Modifier.fillMaxWidth(),
                        label = { Text("Project URL") }, placeholder = { Text("https://abcdefgh.supabase.co") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    OutlinedTextField(sbKey, { sbKey = it; status = null; ok = false }, Modifier.fillMaxWidth(),
                        label = { Text("Publishable key") }, placeholder = { Text("sb_publishable_...") }, singleLine = true)
                    Text("Supabase dashboard: Project Settings > Data API (URL) and API Keys (publishable key). Run server/supabase/gundil.sql once first.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { testSupabase() }, enabled = !busy) { Text("Test connection") }
                }
                if (backend == Backend.POCKETBASE) {
                    OutlinedTextField(url, { url = it; status = null; ok = false }, Modifier.fillMaxWidth(),
                        label = { Text("Server address") }, placeholder = { Text("http://192.168.1.10:8090") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Text("At home use Wi-Fi; away, turn on Tailscale (subnet route to home). scripts/pocketbase.sh prints the address.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { test() }, enabled = !busy) { Text("Test connection") }
                }
                status?.let { Text(it, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
                Text("Save restarts the app. Then sign in, or create an account, on the new server.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                when (backend) {
                    Backend.FIREBASE -> { config.backend = Backend.FIREBASE; restartApp(context) }
                    Backend.SUPABASE -> testSupabase { u, k ->
                        config.supabaseUrl = u; config.supabaseKey = k; config.backend = Backend.SUPABASE; restartApp(context)
                    }
                    Backend.POCKETBASE -> test { clean -> config.url = clean; config.backend = Backend.POCKETBASE; restartApp(context) }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick)
        Text(label)
    }
}

/** Starts the app again in a new process, so [com.gundil.lifetracking.data.ServiceLocator] picks the new backend. */
fun restartApp(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    if (intent != null) context.startActivity(intent)
    Runtime.getRuntime().exit(0)
}
