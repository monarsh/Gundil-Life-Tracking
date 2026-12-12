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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.gundil.lifetracking.ui.components.PlacePreviewMap
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.ui.MainViewModel
import com.gundil.lifetracking.ui.components.MapController

/** Android geofences need about 100 m to work well. */
private const val MIN_RADIUS = 100
private const val SLIDER_MAX = 1000
private const val MAX_RADIUS = 5000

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

/** Centre for the preview map, from the chosen position option. */
private fun previewPoint(spot: PlaceSpot?, place: Place?, meLat: Double?, meLng: Double?, mapLat: Double?, mapLng: Double?): Pair<Double, Double>? =
    when (spot) {
        PlaceSpot.KEEP -> place?.let { it.lat to it.lng }
        PlaceSpot.ME -> if (meLat != null && meLng != null) meLat to meLng else null
        PlaceSpot.MAP -> if (mapLat != null && mapLng != null) mapLat to mapLng else null
        null -> null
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
    var radiusText by remember { mutableStateOf(radius.toInt().toString()) }
    val typed = radiusText.toIntOrNull()
    val radiusOk = typed != null && typed in MIN_RADIUS..MAX_RADIUS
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Slider(radius.coerceIn(MIN_RADIUS.toFloat(), SLIDER_MAX.toFloat()),
                        { radius = (it / 10).roundToInt() * 10f; radiusText = radius.toInt().toString() },
                        Modifier.weight(1f), valueRange = MIN_RADIUS.toFloat()..SLIDER_MAX.toFloat())
                    OutlinedTextField(radiusText, { t ->
                        radiusText = t.filter { it.isDigit() }.take(4)
                        radiusText.toIntOrNull()?.takeIf { it in MIN_RADIUS..MAX_RADIUS }?.let { radius = it.toFloat() }
                    }, Modifier.width(110.dp), label = { Text("Radius") }, suffix = { Text("m") }, singleLine = true,
                        isError = !radiusOk, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Text(if (radiusOk) "Slider: $MIN_RADIUS–$SLIDER_MAX m. Type up to $MAX_RADIUS m."
                    else "Enter $MIN_RADIUS–$MAX_RADIUS m.", style = MaterialTheme.typography.bodySmall,
                    color = if (radiusOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                // Live preview of the place and its radius.
                previewPoint(spot, place, me?.lat, me?.lng, center?.latitude, center?.longitude)?.let { (pLat, pLng) ->
                    PlacePreviewMap(pLat, pLng, radius, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)))
                }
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
            Button(enabled = name.isNotBlank() && spot != null && radiusOk, onClick = {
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
