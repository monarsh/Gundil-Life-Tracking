package com.gundil.lifetracking.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.components.MapController

/** Where a new or edited place gets its position. */
private enum class PlaceSpot(val label: String) { KEEP("Keep"), ME("My location"), MAP("Map centre") }

@Composable
fun PlacesScreen(vm: MainViewModel, mapController: MapController) {
    val places by vm.places.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Place?>(null) }
    var deleting by remember { mutableStateOf<Place?>(null) }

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
                    modifier = Modifier.clickable { editing = p },
                    headlineContent = { Text(p.name) },
                    supportingContent = { Text("Radius ${p.radiusM.toInt()} m · %.4f, %.4f".format(p.lat, p.lng)) },
                    leadingContent = { Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { editing = p }) { Icon(Icons.Filled.Edit, "Edit ${p.name}") }
                            IconButton(onClick = { deleting = p }) { Icon(Icons.Filled.Delete, "Delete ${p.name}") }
                        }
                    },
                )
            }
        }
    }

    if (adding) PlaceDialog(vm, mapController, null, onDismiss = { adding = false }) { name, lat, lng, r ->
        vm.addPlace(name, lat, lng, r); adding = false
    }
    editing?.let { p ->
        PlaceDialog(vm, mapController, p, onDismiss = { editing = null }) { name, lat, lng, r ->
            vm.updatePlace(p.copy(name = name, lat = lat, lng = lng, radiusM = r)); editing = null
        }
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${p.name}?") },
            text = { Text("Arrive and leave alerts for this place stop for the whole circle.") },
            confirmButton = { TextButton(onClick = { vm.removePlace(p.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** Add a place ([place] null) or edit one: name, radius and position. */
@Composable
private fun PlaceDialog(
    vm: MainViewModel,
    mapController: MapController,
    place: Place?,
    onDismiss: () -> Unit,
    onSave: (String, Double, Double, Float) -> Unit,
) {
    var name by remember { mutableStateOf(place?.name.orEmpty()) }
    var radius by remember { mutableFloatStateOf(place?.radiusM ?: 150f) }
    val me = vm.members.value.firstOrNull { it.uid == vm.user.value?.uid && it.hasLocation }
    val center = mapController.center()
    val spots = buildList {
        if (place != null) add(PlaceSpot.KEEP)
        if (me != null) add(PlaceSpot.ME)
        if (center != null) add(PlaceSpot.MAP)
    }
    var spot by remember { mutableStateOf(spots.firstOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (place == null) "New place" else "Edit place") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (e.g. Home)") }, singleLine = true)
                Text("Radius: ${radius.toInt()} m")
                Slider(radius, { radius = it }, valueRange = 100f..1000f)
                Text("Position", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    spots.forEach { s -> FilterChip(spot == s, { spot = s }, { Text(s.label) }) }
                }
                Text(when (spot) {
                    PlaceSpot.KEEP -> "Stays at %.4f, %.4f.".format(place?.lat, place?.lng)
                    PlaceSpot.ME -> "Moves to your current location."
                    PlaceSpot.MAP -> "Moves to the centre of the Map tab. Pan the map there first."
                    null -> "No position: turn on location or open the map first."
                }, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && spot != null, onClick = {
                val (lat, lng) = when (spot!!) {
                    PlaceSpot.KEEP -> place!!.lat to place.lng
                    PlaceSpot.ME -> me!!.lat to me.lng
                    PlaceSpot.MAP -> center!!.latitude to center.longitude
                }
                onSave(name.trim(), lat, lng, radius)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
