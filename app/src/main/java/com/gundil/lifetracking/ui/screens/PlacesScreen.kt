package com.gundil.lifetracking.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.components.MapController

@Composable
fun PlacesScreen(vm: MainViewModel, mapController: MapController) {
    val places by vm.places.collectAsState()
    var adding by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add place") })
        },
    ) { pad ->
        if (places.isEmpty()) {
            Text("No places yet. Add Home, School or Work to get arrive and leave alerts.",
                Modifier.padding(pad).padding(24.dp), style = MaterialTheme.typography.bodyLarge)
        }
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            items(places, key = { it.id }) { p ->
                ListItem(
                    headlineContent = { Text(p.name) },
                    supportingContent = { Text("Radius ${p.radiusM.toInt()} m · %.4f, %.4f".format(p.lat, p.lng)) },
                    leadingContent = { Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { IconButton(onClick = { vm.removePlace(p.id) }) { Icon(Icons.Filled.Delete, "Delete") } },
                )
            }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var radius by remember { mutableFloatStateOf(150f) }
        val me = vm.members.value.firstOrNull { it.uid == vm.user.value?.uid && it.hasLocation }
        val center = mapController.center()
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New place") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (e.g. Home)") }, singleLine = true)
                    Text("Radius: ${radius.toInt()} m", Modifier.padding(top = 12.dp))
                    Slider(radius, { radius = it }, valueRange = 100f..1000f)
                    Text(
                        if (me != null) "Uses your current location." else "Uses the centre of the map.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank() && (me != null || center != null), onClick = {
                    val lat = me?.lat ?: center!!.latitude
                    val lng = me?.lng ?: center!!.longitude
                    vm.addPlace(name.trim(), lat, lng, radius)
                    adding = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}
