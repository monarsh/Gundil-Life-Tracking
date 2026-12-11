package com.gundil.lifetracking.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.gundil.lifetracking.R
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.MyLocation
import com.gundil.lifetracking.data.ServiceLocator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Foreground service that shares this phone's location with every circle, keeps geofences
 * in sync with circle places and raises notifications for alerts from other members.
 */
class LocationService : LifecycleService() {
    private val repo by lazy { ServiceLocator.repository(this) }
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val startedAt = System.currentTimeMillis()
    private var lowBatteryReported = false
    private val driveTracker = DriveTracker()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val (battery, charging) = Battery.read(this@LocationService)
            lifecycleScope.launch {
                runCatching {
                    repo.publishLocation(MyLocation(loc.latitude, loc.longitude, loc.accuracy, loc.speed, battery, charging))
                    driveTracker.onFix(loc.latitude, loc.longitude, loc.speed, loc.time)?.let { repo.recordDrive(it) }
                    if (battery in 0..15 && !charging && !lowBatteryReported) {
                        lowBatteryReported = true
                        repo.postAlert(AlertType.LOW_BATTERY, "${repo.currentUser.value?.name}'s battery is at $battery%")
                    } else if (battery > 20 || charging) lowBatteryReported = false
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val notification = NotificationCompat.Builder(this, Notifications.CHANNEL_SHARING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.sharing_notification))
            .setOngoing(true)
            .setContentIntent(Notifications.openAppIntent(this))
            .build()
        ServiceCompat.startForeground(this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        requestUpdates()
        watchCircles()
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        if (!hasLocationPermission(this)) { stopSelf(); return }
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 30_000L)
            .setMinUpdateIntervalMillis(10_000L)
            .setMinUpdateDistanceMeters(15f)
            .build()
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private class CircleFeed(val circle: Circle, val places: List<Place>, val alerts: List<Alert>, val messages: List<ChatMessage>)

    /**
     * Keeps geofences in sync and shows alert and chat notifications on the device.
     * This is the fallback for the free Spark plan (no Cloud Functions, no push). On Blaze,
     * push may show the same item first; [Notifications.showOnce] stops the second copy.
     */
    private fun watchCircles() {
        lifecycleScope.launch {
            repo.circles().flatMapLatest { circles ->
                if (circles.isEmpty()) flowOf(emptyList())
                else combine(circles.map { c ->
                    combine(repo.places(c.id), repo.alerts(c.id), repo.messages(c.id)) { p, a, m -> CircleFeed(c, p, a, m) }
                }) { it.toList() }
            }.collect { feeds ->
                GeofenceSync.sync(this@LocationService, feeds.flatMap { it.places })
                val me = repo.currentUser.value?.uid
                feeds.forEach { f ->
                    f.alerts.filter { it.createdAt >= startedAt && it.fromUid != me }.forEach { a ->
                        val sos = a.type == AlertType.SOS.name
                        Notifications.showOnce(this@LocationService, a.id,
                            if (sos) "SOS from ${a.fromName}" else a.fromName.ifBlank { getString(R.string.app_name) }, a.message, sos)
                    }
                    f.messages.filter { it.createdAt >= startedAt && it.fromUid != me }.forEach { m ->
                        Notifications.showOnce(this@LocationService, m.id, "${m.fromName} · ${f.circle.name}", m.text,
                            channel = Notifications.CHANNEL_CHAT)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        fused.removeLocationUpdates(callback)
        super.onDestroy()
    }

    companion object {
        fun hasLocationPermission(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(context: Context) {
            if (hasLocationPermission(context)) ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))
        }

        fun stop(context: Context) = context.stopService(Intent(context, LocationService::class.java))
    }
}
