package com.gundil.lifetracking.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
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
import com.google.android.gms.tasks.CancellationTokenSource
import com.gundil.lifetracking.R
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.MyLocation
import com.gundil.lifetracking.data.ServiceLocator
import com.gundil.lifetracking.smarthome.SmartHome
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
    private val gate = PublishGate()
    private var lastFix: Location? = null
    private var knownCircleIds: Set<String>? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { onFix(it, force = false) }
        }
    }

    private fun onFix(loc: Location, force: Boolean) {
        lastFix = loc
        LocationStatus.update { it.copy(lastFixAt = System.currentTimeMillis(), lastAccuracyM = loc.accuracy) }
        val now = System.currentTimeMillis()
        lifecycleScope.launch {
            runCatching {
                driveTracker.onFix(loc.latitude, loc.longitude, loc.speed, loc.time)?.let { repo.recordDrive(it) }
                if (!gate.shouldPublish(loc.latitude, loc.longitude, now, force)) return@runCatching
                val (battery, charging) = Battery.read(this@LocationService)
                repo.publishLocation(MyLocation(loc.latitude, loc.longitude, loc.accuracy, loc.speed, battery, charging))
                LocationStatus.update { it.copy(lastSentAt = System.currentTimeMillis(), lastError = null) }
                if (battery in 0..15 && !charging && !lowBatteryReported) {
                    lowBatteryReported = true
                    repo.postAlert(AlertType.LOW_BATTERY, "${repo.currentUser.value?.name}'s battery is at $battery%")
                } else if (battery > 20 || charging) lowBatteryReported = false
            }.onFailure { e -> LocationStatus.update { it.copy(lastError = e.message ?: e.toString()) } }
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
        LocationStatus.update { it.copy(running = true) }
        requestUpdates()
        watchCircles()
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        if (!hasLocationPermission(this)) {
            LocationStatus.update { it.copy(lastError = "Location permission not granted") }
            stopSelf(); return
        }
        // No minimum distance: a phone that stays at home must still report (PublishGate sends
        // at least every 2 min). Balanced power uses Wi-Fi and cell towers, so it works indoors.
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 30_000L)
            .setMinUpdateIntervalMillis(15_000L)
            .setWaitForAccurateLocation(false)
            .build()
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
        // Fix right away, do not wait for the first interval.
        fused.lastLocation.addOnSuccessListener { it?.let { l -> onFix(l, force = true) } }
        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { it?.let { l -> onFix(l, force = true) } }
            .addOnFailureListener { e -> LocationStatus.update { s -> s.copy(lastError = "No fix: ${e.message}") } }
    }

    private class CircleFeed(val circle: Circle, val places: List<Place>, val alerts: List<Alert>, val messages: List<ChatMessage>, val members: List<Member>)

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
                    combine(repo.places(c.id), repo.alerts(c.id), repo.messages(c.id), repo.members(c.id)) { p, a, m, ms -> CircleFeed(c, p, a, m, ms) }
                }) { it.toList() }
            }.collect { feeds ->
                GeofenceSync.sync(this@LocationService, feeds.flatMap { it.places })
                // Joined or created a circle: send the last fix now so members see us at once.
                val ids = feeds.map { it.circle.id }.toSet()
                if (knownCircleIds != null && ids != knownCircleIds) lastFix?.let { onFix(it, force = true) }
                knownCircleIds = ids
                val me = repo.currentUser.value?.uid
                feeds.forEach { f ->
                    // Smart Life rules see every new alert, also this phone's own arrivals.
                    SmartHome.onAlerts(this@LocationService, f.circle.id, f.alerts)
                    SmartHome.onMembers(this@LocationService, f.circle.id, f.places, f.members)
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

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_REFRESH && hasLocationPermission(this)) {
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { it?.let { l -> onFix(l, force = true) } }
                .addOnFailureListener { e -> LocationStatus.update { s -> s.copy(lastError = "No fix: ${e.message}") } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        LocationStatus.update { it.copy(running = false) }
        fused.removeLocationUpdates(callback)
        super.onDestroy()
    }

    companion object {
        private const val ACTION_REFRESH = "com.gundil.lifetracking.REFRESH_LOCATION"

        /** Gets a fresh fix and sends it now (starts the service if needed). */
        fun refresh(context: Context) {
            if (hasLocationPermission(context)) ContextCompat.startForegroundService(
                context, Intent(context, LocationService::class.java).setAction(ACTION_REFRESH))
        }

        fun hasLocationPermission(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(context: Context) {
            if (hasLocationPermission(context)) ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))
        }

        fun stop(context: Context) = context.stopService(Intent(context, LocationService::class.java))
    }
}
