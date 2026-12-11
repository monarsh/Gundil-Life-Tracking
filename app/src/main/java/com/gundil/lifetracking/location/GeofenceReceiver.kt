package com.gundil.lifetracking.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return
        val arrive = event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_ENTER
        val repo = ServiceLocator.repository(context)
        val name = repo.currentUser.value?.name ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                event.triggeringGeofences.orEmpty().forEach { g ->
                    val placeId = g.requestId.substringBefore('|')
                    val place = g.requestId.substringAfter('|')
                    val msg = if (arrive) "$name arrived at $place" else "$name left $place"
                    runCatching { repo.postAlert(if (arrive) AlertType.ARRIVE else AlertType.LEAVE, msg, placeId = placeId) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
