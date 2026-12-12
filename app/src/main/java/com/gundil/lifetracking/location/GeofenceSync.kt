package com.gundil.lifetracking.location

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.gundil.lifetracking.data.Place

/** Registers one geofence per circle place so arrive/leave alerts work in the background. */
object GeofenceSync {
    private var lastKey: String? = null

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, GeofenceReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    @SuppressLint("MissingPermission")
    fun sync(context: Context, places: List<Place>) {
        // Name is in the geofence id (used in alert text), so a rename must re-register too.
        val key = places.joinToString { "${it.id}:${it.name}:${it.lat}:${it.lng}:${it.radiusM}" }
        if (key == lastKey) return
        lastKey = key
        val client = LocationServices.getGeofencingClient(context)
        val pi = pendingIntent(context)
        client.removeGeofences(pi).addOnCompleteListener {
            if (places.isEmpty() || !LocationService.hasLocationPermission(context)) return@addOnCompleteListener
            val fences = places.take(100).map {
                Geofence.Builder()
                    .setRequestId("${it.id}|${it.name}")
                    .setCircularRegion(it.lat, it.lng, it.radiusM.coerceAtLeast(100f))
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                    .build()
            }
            val request = GeofencingRequest.Builder()
                .setInitialTrigger(0)
                .addGeofences(fences)
                .build()
            runCatching { client.addGeofences(request, pi) }
        }
    }
}
