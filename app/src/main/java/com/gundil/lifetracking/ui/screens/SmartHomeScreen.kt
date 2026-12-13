package com.gundil.lifetracking.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.smarthome.ActionKind
import com.gundil.lifetracking.smarthome.SmartAction
import com.gundil.lifetracking.smarthome.SmartHome
import com.gundil.lifetracking.smarthome.SmartHomeStore
import com.gundil.lifetracking.smarthome.RuleTrigger
import com.gundil.lifetracking.smarthome.SmartRule
import com.gundil.lifetracking.smarthome.TuyaClient
import com.gundil.lifetracking.smarthome.TuyaConfig
import com.gundil.lifetracking.smarthome.TuyaSwitch
import com.gundil.lifetracking.smarthome.TuyaRegion
import com.gundil.lifetracking.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Smart Life (Tuya) link: open a gate or turn on switches when a member arrives at a place. */
@Composable
fun SmartHomeScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val store = remember { SmartHomeStore(context) }
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(store.config) }
    var rules by remember { mutableStateOf(store.rules) }
    var log by remember { mutableStateOf(store.log) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SmartRule?>(null) }
    fun saveRules(r: List<SmartRule>) { store.rules = r; rules = r }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Smart Life", style = MaterialTheme.typography.titleMedium)
        Text("Open an autogate or turn on switches when a circle member arrives at a place. " +
            "Rules run on this phone only. Set them up on one phone only, or the gate gets two commands.",
            style = MaterialTheme.typography.bodySmall)

        val cfg = config
        if (cfg == null) {
            ConnectForm(busy) { region, id, secret, deviceId ->
                busy = true; status = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { TuyaConfig(region, id, secret, "").client().loadHome(deviceId) } }
                    r.onSuccess { home ->
                        val c = TuyaConfig(region, id, secret, home.homeId)
                        store.config = c; store.devices = home.devices; store.scenes = home.scenes
                        config = c
                        status = "Connected: ${home.devices.size} devices, ${home.scenes.size} Tap-to-Run scenes"
                    }.onFailure { status = "Not connected: ${SmartHome.errorText(it)}" }
                    busy = false
                }
            }
        } else {
            Text("Connected · ${cfg.region.label} · ${store.devices.size} devices · ${store.scenes.size} scenes",
                style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true; status = null
                    scope.launch {
                        val anyDevice = store.devices.firstOrNull()?.id.orEmpty()
                        withContext(Dispatchers.IO) { runCatching {
                            val client = cfg.client()
                            val home = client.loadHome(anyDevice)
                            // Keep switch names in rules in step with Smart Life.
                            val names = rules.filter { it.action.kind == ActionKind.SWITCH }.map { it.action.targetId }.distinct()
                                .associateWith { id -> runCatching { client.switches(id) }.getOrNull() }
                            home to names
                        } }
                            .onSuccess { (home, names) ->
                                store.devices = home.devices; store.scenes = home.scenes
                                val byId = home.devices.associateBy { it.id }
                                saveRules(rules.map { r ->
                                    if (r.action.kind != ActionKind.SWITCH) return@map r
                                    val list = names[r.action.targetId] ?: return@map r
                                    r.copy(action = r.action.copy(switchName = TuyaClient.ruleSwitchName(list, r.action.code),
                                        targetName = byId[r.action.targetId]?.name ?: r.action.targetName))
                                })
                                status = "Refreshed devices, scenes and switch names"
                            }
                            .onFailure { status = "Refresh failed: ${SmartHome.errorText(it)}" }
                        busy = false
                    }
                }) { Text("Refresh devices") }
                OutlinedButton(onClick = { store.config = null; config = null; status = null }) { Text("Disconnect") }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

        HorizontalDivider()
        Text("Rules", style = MaterialTheme.typography.titleMedium)
        if (rules.isEmpty()) Text("No rules yet.", style = MaterialTheme.typography.bodySmall)
        rules.forEach { rule ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.summary, style = MaterialTheme.typography.titleSmall)
                            Text(rule.action.label, style = MaterialTheme.typography.bodySmall)
                            Text(if (rule.ask) "Asks first with a notification" else "Runs automatically", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(rule.enabled, { on -> saveRules(rules.map { if (it.id == rule.id) it.copy(enabled = on) else it }) })
                    }
                    Row {
                        TextButton(enabled = config != null, onClick = {
                            scope.launch {
                                SmartHome.run(context, rule, "Test from Settings")
                                log = store.log
                            }
                        }) { Text("Test now") }
                        TextButton(onClick = { editing = rule }) { Text("Edit") }
                        TextButton(onClick = { saveRules(rules.filterNot { it.id == rule.id }) }) { Text("Delete") }
                    }
                }
            }
        }
        Button(onClick = { adding = true }, enabled = config != null) { Text("Add rule") }
        if (config == null) Text("Connect Smart Life first.", style = MaterialTheme.typography.bodySmall)

        if (log.isNotEmpty()) {
            HorizontalDivider()
            Text("Recent runs", style = MaterialTheme.typography.titleMedium)
            log.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }

    if (adding) RuleDialog(vm, store, null, onDismiss = { adding = false }) { rule ->
        saveRules(rules + rule); adding = false
    }
    editing?.let { old ->
        RuleDialog(vm, store, old, onDismiss = { editing = null }) { rule ->
            saveRules(rules.map { if (it.id == old.id) rule else it }); editing = null
        }
    }
}

@Composable
private fun ConnectForm(busy: Boolean, onConnect: (TuyaRegion, String, String, String) -> Unit) {
    var region by remember { mutableStateOf(TuyaRegion.SINGAPORE) }
    var id by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var device by remember { mutableStateOf("") }
    Text("1. On iot.tuya.com, create a Cloud project (Smart Home). Pick the data center of your Smart Life account.\n" +
        "2. In the project: Devices > Link App Account > scan the QR code with the Smart Life app.\n" +
        "3. Copy the Access ID and Access Secret from the project Overview.\n" +
        "4. Device ID: Smart Life app > any device > edit (pencil) > Device Information > Virtual ID.",
        style = MaterialTheme.typography.bodySmall)
    Picker("Data center", TuyaRegion.entries, region, { it.label }) { region = it }
    OutlinedTextField(id, { id = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Access ID") }, singleLine = true)
    OutlinedTextField(secret, { secret = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Access Secret") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    OutlinedTextField(device, { device = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Device ID of any device in your home") }, singleLine = true)
    Button(onClick = { onConnect(region, id, secret, device) }, enabled = !busy && id.isNotBlank() && secret.isNotBlank() && device.isNotBlank()) {
        Text(if (busy) "Connecting…" else "Connect")
    }
}

@Composable
private fun RuleDialog(vm: MainViewModel, store: SmartHomeStore, rule: SmartRule?, onDismiss: () -> Unit, onSave: (SmartRule) -> Unit) {
    val circle by vm.circle.collectAsState()
    val places by vm.places.collectAsState()
    val members by vm.members.collectAsState()
    val devices = remember { store.devices }
    val scenes = remember { store.scenes }
    val a0 = rule?.action
    var placeId by remember { mutableStateOf(rule?.placeId ?: places.firstOrNull()?.id) }
    var trigger by remember { mutableStateOf(rule?.trigger ?: RuleTrigger.ARRIVE) }
    var who by remember { mutableStateOf(rule?.memberUids ?: setOf()) }
    var kind by remember { mutableStateOf(a0?.kind ?: if (scenes.isNotEmpty()) ActionKind.SCENE else ActionKind.SWITCH) }
    var sceneId by remember { mutableStateOf(a0?.takeIf { it.kind == ActionKind.SCENE }?.targetId ?: scenes.firstOrNull()?.id) }
    var deviceId by remember { mutableStateOf(a0?.takeIf { it.kind == ActionKind.SWITCH }?.targetId ?: devices.firstOrNull()?.id) }
    var code by remember { mutableStateOf(a0?.takeIf { it.kind == ActionKind.SWITCH }?.code ?: "switch_1") }
    // Switch name from Smart Life (not editable here). Kept from the rule until the list loads.
    var switchName by remember { mutableStateOf(a0?.switchName.orEmpty()) }
    var switches by remember { mutableStateOf<List<TuyaSwitch>>(emptyList()) }
    var loadingSwitches by remember { mutableStateOf(false) }
    var switchRetry by remember { mutableStateOf(0) }
    var on by remember { mutableStateOf(a0?.value ?: true) }
    var ask by remember { mutableStateOf(rule?.ask ?: false) }
    fun suggestName(list: List<TuyaSwitch>, c: String) = TuyaClient.ruleSwitchName(list, c)

    LaunchedEffect(deviceId, kind, switchRetry) {
        switches = emptyList()
        val d = deviceId ?: return@LaunchedEffect
        val cfg = store.config ?: return@LaunchedEffect
        if (kind != ActionKind.SWITCH) return@LaunchedEffect
        loadingSwitches = true
        switches = withContext(Dispatchers.IO) { runCatching { cfg.client().switches(d) }.getOrDefault(emptyList()) }
        loadingSwitches = false
        if (switches.isNotEmpty() && switches.none { it.code == code }) code = switches.first().code
        if (switches.isNotEmpty()) switchName = suggestName(switches, code)
    }

    val place = places.firstOrNull { it.id == placeId }
    val action = when (kind) {
        ActionKind.SCENE -> scenes.firstOrNull { it.id == sceneId }?.let { SmartAction(ActionKind.SCENE, it.id, it.name) }
        ActionKind.SWITCH -> devices.firstOrNull { it.id == deviceId }?.let { d ->
            SmartAction(ActionKind.SWITCH, d.id, d.name, code.trim(), on, switchName.trim())
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (rule == null) "New Smart Life rule" else "Edit Smart Life rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (places.isEmpty()) Text("Add a place in the Places tab first.", color = MaterialTheme.colorScheme.error)
                Text("Circle: ${circle?.name.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                if (rule != null && rule.circleId != circle?.id) Text("This rule is for another circle. Select that circle on the Circle tab first.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(trigger == RuleTrigger.ARRIVE, { trigger = RuleTrigger.ARRIVE }, { Text("Arrives") })
                    FilterChip(trigger == RuleTrigger.LEAVE, { trigger = RuleTrigger.LEAVE }, { Text("Leaves") })
                    FilterChip(trigger == RuleTrigger.ALL_AWAY, { trigger = RuleTrigger.ALL_AWAY }, { Text("All away") })
                }
                Text(when (trigger) {
                    RuleTrigger.ARRIVE -> "Runs when one chosen member enters the place."
                    RuleTrigger.LEAVE -> "Runs when one chosen member leaves the place."
                    RuleTrigger.ALL_AWAY -> "Runs once when the last chosen member leaves, so none of them is at the place. " +
                        "A phone with no recent location counts as away."
                }, style = MaterialTheme.typography.bodySmall)
                Picker("Place", places, place, { it.name }) { placeId = it.id }
                Text(if (trigger == RuleTrigger.ALL_AWAY) "Who (none selected = every member)" else "Who (none selected = anyone)", style = MaterialTheme.typography.labelLarge)
                members.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(m.uid in who, { c -> who = if (c) who + m.uid else who - m.uid })
                        Text(m.name)
                    }
                }
                Text("Then", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(kind == ActionKind.SCENE, { kind = ActionKind.SCENE }, { Text("Run scene") })
                    FilterChip(kind == ActionKind.SWITCH, { kind = ActionKind.SWITCH }, { Text("Switch") })
                }
                if (kind == ActionKind.SCENE) {
                    if (scenes.isEmpty()) Text("No Tap-to-Run scenes. Make one in the Smart Life app, then Refresh devices.",
                        style = MaterialTheme.typography.bodySmall)
                    else Picker("Scene", scenes, scenes.firstOrNull { it.id == sceneId }, { it.name }) { sceneId = it.id }
                    Text("Best for an autogate: make a Tap-to-Run scene \"Open gate\" in Smart Life.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Picker("Device", devices, devices.firstOrNull { it.id == deviceId }, { it.name + if (it.online) "" else " (offline)" }) { deviceId = it.id }
                    when {
                        loadingSwitches -> Text("Loading switches…", style = MaterialTheme.typography.bodySmall)
                        switches.size > 1 -> Picker("Switch", switches, switches.firstOrNull { it.code == code }, { it.name }) {
                            code = it.code
                            switchName = suggestName(switches, it.code)
                        }
                        switches.size == 1 -> Text("Switch: ${switches.first().name}", style = MaterialTheme.typography.bodySmall)
                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Could not load switches." + if (switchName.isNotBlank()) " Saved: $switchName." else "",
                                Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { switchRetry++ }) { Text("Retry") }
                        }
                    }
                    Text("Device and switch names come from the Smart Life app. Rename them there.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(on, { on = true }, { Text("Turn on") })
                        FilterChip(!on, { on = false }, { Text("Turn off") })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ask, { ask = it })
                    Text("Ask first (notification with Run button)")
                }
            }
        },
        confirmButton = {
            val sameCircle = rule == null || rule.circleId == circle?.id
            val switchKnown = kind != ActionKind.SWITCH || switches.any { it.code == code } ||
                (!loadingSwitches && a0?.kind == ActionKind.SWITCH && a0.targetId == deviceId)
            TextButton(enabled = place != null && action != null && circle != null && sameCircle && switchKnown, onClick = {
                val c = circle ?: return@TextButton
                val p = place ?: return@TextButton
                val a = action ?: return@TextButton
                onSave(SmartRule(rule?.id ?: UUID.randomUUID().toString(), c.id, p.id, p.name, who,
                    members.filter { it.uid in who }.map { it.name }, trigger, a, ask, rule?.enabled ?: true))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun <T> Picker(label: String, options: List<T>, selected: T?, name: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = options.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${selected?.let(name) ?: "choose"}")
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(name(o)) }, onClick = { onSelect(o); open = false }) }
        }
    }
}
