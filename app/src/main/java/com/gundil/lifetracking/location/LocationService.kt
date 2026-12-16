package com.gundil.lifetracking.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.PowerManager
import com.gundil.lifetracking.data.Settings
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
    private val liveTrail = LiveTrail()
    /** Live state last sent; a change is sent at once, so maps show start and stop quickly. */
    private var sentMoving: String? = null
    private val activityTracker = ActivityTracker(placeAt = { lat, lng ->
        GeofenceSync.places().filter { com.gundil.lifetracking.car.distanceM(it.lat, it.lng, lat, lng) <= it.radiusM }
            .minByOrNull { com.gundil.lifetracking.car.distanceM(it.lat, it.lng, lat, lng) }?.name
    })
    private val gate = PublishGate()
    private val trailGate = TrailGate()
    private val motion = MotionState()
    private val settings by lazy { Settings(this) }
    private var mode: PowerMode? = null
    private var lastFix: Location? = null
    private val placeState by lazy { PlaceState(PlaceState.prefs(this)) }
    /** Best recent fix while still: rough cell fixes are sent at this position, so pins do not jump. */
    private var bestStill: Location? = null
    private var knownCircleIds: Set<String>? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { onFix(it, force = false) }
        }
    }

    private fun onFix(loc: Location, force: Boolean) {
        lastFix = loc
        motion.onFix(loc.latitude, loc.longitude, loc.accuracy, loc.speed, System.currentTimeMillis())
        applyPowerMode()
        LocationStatus.update { it.copy(lastFixAt = System.currentTimeMillis(), lastAccuracyM = loc.accuracy) }
        val now = System.currentTimeMillis()
        // Trackers run here, in fix order; only the writes run in the coroutine.
        val drive = driveTracker.onFix(loc.latitude, loc.longitude, loc.speed, loc.time)
        val done = activityTracker.onFix(loc.latitude, loc.longitude, loc.accuracy, loc.speed, loc.time)
        liveTrail.onFix(loc.latitude, loc.longitude, loc.accuracy, loc.speed, mode == PowerMode.DRIVING, activityTracker.isStaying)
        val liveMoving = liveTrail.moving
        val liveTrailNow = liveTrail.trail
        lifecycleScope.launch {
            runCatching {
                drive?.let { repo.recordDrive(it) }
                done.forEach { repo.recordActivity(it) }
                // A real departure that Android's exit event missed or that was too fuzzy to trust.
                val me = repo.currentUser.value?.name
                val fresh = System.currentTimeMillis() - loc.time < 2 * 60_000L // not an old cached fix
                // Arrivals too: the geofence ENTER can come late, or never on a car unit that sleeps after parking.
                if (me != null && fresh) {
                    val changes = placeState.onFix(GeofenceSync.places(), loc.latitude, loc.longitude, loc.accuracy, loc.speed)
                    changes.arrived.forEach { p ->
                        runCatching { repo.postAlert(AlertType.ARRIVE, "$me arrived at ${p.name}", placeId = p.id) }
                            .onFailure { placeState.undo(p.id, inside = true) }
                    }
                    changes.left.forEach { p ->
                        runCatching { repo.postAlert(AlertType.LEAVE, "$me left ${p.name}", placeId = p.id) }
                            .onFailure { placeState.undo(p.id, inside = false) }
                    }
                }
                val shown = steady(loc)
                if (!gate.shouldPublish(shown.latitude, shown.longitude, now, force || liveMoving != sentMoving)) return@runCatching
                sentMoving = liveMoving
                val trail = if (trailGate.shouldSend(liveTrailNow, liveMoving, now)) liveTrailNow else null
                val (battery, charging) = Battery.read(this@LocationService)
                repo.publishLocation(MyLocation(shown.latitude, shown.longitude, shown.accuracy, loc.speed, battery, charging,
                    liveMoving, trail))
                LocationStatus.update { it.copy(lastSentAt = System.currentTimeMillis(), lastError = null) }
                if (battery in 0..15 && !charging && !lowBatteryReported) {
                    lowBatteryReported = true
                    repo.postAlert(AlertType.LOW_BATTERY, "${repo.currentUser.value?.name}'s battery is at $battery%")
                } else if (battery > 20 || charging) lowBatteryReported = false
            }.onFailure { e -> LocationStatus.update { it.copy(lastError = e.message ?: e.toString()) } }
        }
    }

    /**
     * While the phone is still, a rough fix (cell tower, hundreds of metres) that agrees with
     * the best recent fix is sent as that best fix. Members then do not see the pin jump.
     */
    private fun steady(loc: Location): Location {
        val m = mode
        val still = m == PowerMode.STILL || m == PowerMode.RESTING || m == PowerMode.SAVER_STILL
        val best = bestStill
        if (!still || best == null) { bestStill = loc; return loc }
        val agrees = best.distanceTo(loc) <= loc.accuracy + best.accuracy
        return when {
            !agrees -> { bestStill = loc; loc }                 // really moved
            loc.accuracy <= best.accuracy -> { bestStill = loc; loc }
            else -> best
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
        ContextCompat.registerReceiver(this, powerReceiver, IntentFilter().apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        requestUpdates()
        watchCircles()
        watchMotion()
    }

    /**
     * Motion sensor: when the phone starts moving, leave the resting mode at once and get a
     * fresh fix; when it stops, let GPS rest. Without the permission, location-only rules apply.
     */
    @SuppressLint("MissingPermission")
    private fun watchMotion() {
        MotionSensor.start(this)
        lifecycleScope.launch {
            var last: Motion? = MotionSensor.motion.value
            MotionSensor.motion.collect { m ->
                val woke = last == Motion.STILL && m != null && m != Motion.STILL
                last = m
                applyPowerMode()
                if (woke && hasLocationPermission(this@LocationService)) {
                    fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, CancellationTokenSource().token)
                        .addOnSuccessListener { it?.let { l -> onFix(l, force = false) } }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        if (!hasLocationPermission(this)) {
            LocationStatus.update { it.copy(lastError = "Location permission not granted") }
            stopSelf(); return
        }
        applyPowerMode(forceRequest = true)
        // Fix right away, do not wait for the first interval.
        fused.lastLocation.addOnSuccessListener { it?.let { l -> onFix(l, force = true) } }
        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { it?.let { l -> onFix(l, force = true) } }
            .addOnFailureListener { e -> LocationStatus.update { s -> s.copy(lastError = "No fix: ${e.message}") } }
    }

    /**
     * Picks the power mode (still, moving, driving, battery saver) and re-requests location
     * updates only when it changes. Still phones read location every 3 min instead of 30 s.
     */
    @SuppressLint("MissingPermission")
    private fun applyPowerMode(forceRequest: Boolean = false) {
        if (!hasLocationPermission(this)) return
        val (battery, charging) = Battery.read(this)
        val systemSaver = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val saver = PowerPolicy.saverOn(settings.batterySaver, battery, charging, systemSaver)
        val next = PowerPolicy.mode(motion, saver, charging, MotionSensor.motion.value, System.currentTimeMillis())
        if (next == mode && !forceRequest) return
        mode = next
        gate.minMoveM = next.minMoveM
        gate.heartbeatMs = next.heartbeatMs
        gate.minIntervalMs = next.publishEveryMs
        LocationStatus.update { it.copy(powerMode = next.label) }
        // No minimum distance: a phone that stays at home must still report (heartbeat).
        // Balanced power uses Wi-Fi and cell towers, so it works indoors and saves battery.
        val request = LocationRequest.Builder(
            when (next.accuracy) {
                Accuracy.HIGH -> Priority.PRIORITY_HIGH_ACCURACY
                Accuracy.BALANCED -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
                Accuracy.LOW -> Priority.PRIORITY_LOW_POWER
            }, next.intervalMs)
            .setMinUpdateIntervalMillis(next.minIntervalMs)
            .setMaxUpdateDelayMillis(if (next.batched) next.intervalMs * 2 else 0L) // batch fixes, fewer wake-ups
            .setWaitForAccurateLocation(false)
            .build()
        fused.removeLocationUpdates(callback)
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
    }

    /** Re-checks the power mode when charging or the system battery saver changes. */
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = applyPowerMode()
    }

    private class CircleFeed(val circle: Circle, val places: List<Place>, val alerts: List<Alert>, val messages: List<ChatMessage>, val members: List<Member>)

    /**
     * Keeps geofences in sync and shows alert and chat notifications on the device.
     * This is the fallback for the free Spark plan (no Cloud Functions, no push). On Blaze,
     * push may show the same item first; [Notifications.showOnce] stops the second copy.
     */
    private fun watchCircles() {
        lifecycleScope.launch {
            // Members are watched only for circles with an "All away" rule: each member update
            // wakes the phone, so skip it when nothing needs it.
            combine(repo.circles(), SmartHome.allAwayCircles(this@LocationService)) { c, aw -> c to aw }.flatMapLatest { (circles, allAway) ->
                if (circles.isEmpty()) flowOf(emptyList())
                else combine(circles.map { c ->
                    val members = if (c.id in allAway) repo.members(c.id) else flowOf(emptyList())
                    combine(repo.places(c.id), repo.alerts(c.id), repo.messages(c.id), members) { p, a, m, ms -> CircleFeed(c, p, a, m, ms) }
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
        if (intent?.action == ACTION_POWER) { MotionSensor.start(this); applyPowerMode() }
        if (intent?.action == ACTION_REFRESH && hasLocationPermission(this)) {
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { it?.let { l -> onFix(l, force = true) } }
                .addOnFailureListener { e -> LocationStatus.update { s -> s.copy(lastError = "No fix: ${e.message}") } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        LocationStatus.update { it.copy(running = false) }
        runCatching { unregisterReceiver(powerReceiver) }
        MotionSensor.stop(this)
        fused.removeLocationUpdates(callback)
        super.onDestroy()
    }

    companion object {
        private const val ACTION_REFRESH = "com.gundil.lifetracking.REFRESH_LOCATION"
        private const val ACTION_POWER = "com.gundil.lifetracking.POWER_SETTING"

        /** Applies a changed battery saver setting now (if the service runs). */
        fun powerSettingChanged(context: Context) {
            if (LocationStatus.state.value.running) ContextCompat.startForegroundService(
                context, Intent(context, LocationService::class.java).setAction(ACTION_POWER))
        }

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
