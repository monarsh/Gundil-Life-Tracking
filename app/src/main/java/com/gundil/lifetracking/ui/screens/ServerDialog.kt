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
import androidx.compose.runtime.collectAsState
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
import com.gundil.lifetracking.backup.ServerMove
import com.gundil.lifetracking.data.ServiceLocator
import kotlinx.coroutines.withTimeout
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
    var moveFailed by remember { mutableStateOf(false) }

    /**
     * Applies the new server and restarts. When the server really changes and someone is signed
     * in, first saves places, chat and alerts for "Move to new server" ([ServerMove]).
     * A saved move that was not used yet is kept (it is the data from the first server).
     */
    fun switchTo(skipMove: Boolean, apply: () -> Unit) {
        val changed = backend != config.backend ||
            (backend == Backend.POCKETBASE && url.trim().trimEnd('/') != config.url) ||
            (backend == Backend.SUPABASE && (sbUrl.trim().trimEnd('/') != config.supabaseUrl || sbKey.trim() != config.supabaseKey))
        val repo = ServiceLocator.repository(context)
        if (skipMove || !changed || repo.isDemo || repo.currentUser.value == null || ServerMove.pending(context) != null) {
            apply(); restartApp(context); return
        }
        busy = true; status = "Saving places, chat and alerts for the move ..."
        scope.launch {
            val error = runCatching { withTimeout(30_000) { ServerMove.save(context, repo, repo.backendLabel) } }.exceptionOrNull()
            busy = false
            if (error == null) { apply(); restartApp(context) }
            else {
                ok = false; moveFailed = true
                status = "Could not save your data for the move (${error.message ?: "timeout"}). Check the connection and try again, or switch without moving."
            }
        }
    }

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

    fun save(skipMove: Boolean) = when (backend) {
        Backend.FIREBASE -> switchTo(skipMove) { config.backend = Backend.FIREBASE }
        Backend.SUPABASE -> testSupabase { u, k ->
            switchTo(skipMove) { config.supabaseUrl = u; config.supabaseKey = k; config.backend = Backend.SUPABASE }
        }
        Backend.POCKETBASE -> test { clean -> switchTo(skipMove) { config.url = clean; config.backend = Backend.POCKETBASE } }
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
                Text("Save restarts the app. Then sign in, or create an account, on the new server. " +
                    "Your places, chat and alerts (last 30 days) are saved first; the app offers to copy them into your circle there.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                save(skipMove = false)
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (moveFailed) TextButton(enabled = !busy, onClick = { save(skipMove = true) }) { Text("Switch without moving") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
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

/**
 * After a server switch: offers to copy the places, chat and alerts saved on the old server
 * into the selected circle here. Needs a circle: create one, or join with the invite code first.
 */
@Composable
fun MoveDialog(vm: com.gundil.lifetracking.ui.MainViewModel) {
    val pending by vm.pendingMove.collectAsState()
    val later by vm.moveLater.collectAsState()
    val circle by vm.circle.collectAsState()
    val busy by vm.busy.collectAsState()
    val p = pending ?: return
    if (later) return
    var confirmDiscard by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { vm.moveLater.value = true },
        title = { Text("Move to new server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Saved from ${p.from}: ${p.places} places, ${p.messages} chat messages, ${p.alerts} alerts.")
                val c = circle
                if (c == null) Text("First create a circle, or join one with the invite code (Circle tab). Then tap Move.",
                    color = MaterialTheme.colorScheme.error)
                else Text("Copy them into circle \"${c.name}\"? Places and messages already there are not doubled. " +
                    "Smart Life rules follow the new places.")
                Text("Copied messages and alerts are stored as sent by you, with the original name and time.",
                    style = MaterialTheme.typography.bodySmall)
                if (confirmDiscard) Text("Tap Discard again to delete the saved data. It cannot be undone.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(enabled = circle != null && !busy, onClick = { vm.moveData() }) { Text("Move") } },
        dismissButton = {
            Row {
                TextButton(onClick = { if (confirmDiscard) vm.discardMove() else confirmDiscard = true }) { Text("Discard") }
                TextButton(onClick = { vm.moveLater.value = true }) { Text("Later") }
            }
        },
    )
}
