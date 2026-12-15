package com.gundil.lifetracking.location

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Place enter/exit from Android. Filters jitter with [PlaceState]: no repeated "arrived",
 * and "left" only when a good location shows the phone is really outside.
 */
class GeofenceReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return
        val arrive = event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_ENTER
        val repo = ServiceLocator.repository(context)
        val name = repo.currentUser.value?.name ?: return
        val state = PlaceState(PlaceState.prefs(context))
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                event.triggeringGeofences.orEmpty().forEach { g ->
                    val placeId = g.requestId.substringBefore('|')
                    val placeName = g.requestId.substringAfter('|')
                    if (arrive) {
                        if (state.onEnter(placeId)) runCatching {
                            repo.postAlert(AlertType.ARRIVE, "$name arrived at $placeName", placeId = placeId)
                        }.onFailure { state.undo(placeId, inside = true) }
                    } else {
                        val place = GeofenceSync.place(context, placeId) ?: return@forEach
                        // Use the fix that triggered the exit; if it is fuzzy, ask for a fresh one (max 8 s).
                        var loc = event.triggeringLocation
                        if (loc == null || !PlaceState.clearlyOutside(place, loc.latitude, loc.longitude, loc.accuracy)) {
                            loc = runCatching {
                                Tasks.await(LocationServices.getFusedLocationProviderClient(context)
                                    .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token), 8, TimeUnit.SECONDS)
                            }.getOrNull() ?: loc
                        }
                        if (state.onExit(place, loc?.latitude, loc?.longitude, loc?.accuracy)) runCatching {
                            repo.postAlert(AlertType.LEAVE, "$name left $placeName", placeId = placeId)
                        }.onFailure { state.undo(placeId, inside = false) }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
