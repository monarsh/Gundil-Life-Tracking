package com.gundil.lifetracking.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Offline repository used when Firebase is not configured. Simulates a family circle
 * whose members move around the user so every screen can be tried without a backend.
 */
class DemoRepository : Repository {
    override val isDemo = true
    override val backendLabel = "Demo (offline, simulated circle)"
    private val _user = MutableStateFlow<UserProfile?>(null)
    override val currentUser: StateFlow<UserProfile?> = _user

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val circles = MutableStateFlow<List<Circle>>(emptyList())
    private val members = MutableStateFlow<Map<String, List<Member>>>(emptyMap())
    private val places = MutableStateFlow<Map<String, List<Place>>>(emptyMap())
    private val alerts = MutableStateFlow<Map<String, List<Alert>>>(emptyMap())
    private val messages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    private val drives = MutableStateFlow<List<Drive>>(emptyList())
    private val activities = MutableStateFlow<List<Activity>>(emptyList())
    private val historyPoints = MutableStateFlow<List<LocationPoint>>(emptyList())
    private var sharing = true
    private var centerLat = 3.1390   // Kuala Lumpur until a real fix arrives
    private var centerLng = 101.6869

    private fun me() = _user.value ?: error("Not signed in")

    override suspend fun signIn(email: String, password: String) {
        start(email.substringBefore('@').replaceFirstChar { it.uppercase() }.ifBlank { "Me" }, email)
    }

    override suspend fun signUp(name: String, email: String, password: String) = start(name.ifBlank { "Me" }, email)

    private fun start(name: String, email: String) {
        _user.value = UserProfile("me", name, email)
        if (circles.value.isEmpty()) seedFamily()
    }

    private fun seedFamily() {
        val cid = "family"
        circles.value = listOf(Circle(cid, "Family", "GUNDIL", "me", listOf("me", "u1", "u2", "u3")))
        val now = System.currentTimeMillis()
        members.value = mapOf(
            cid to listOf(
                Member("u1", "Ayah", centerLat + 0.010, centerLng + 0.006, 12f, 0f, 78, false, true, now),
                Member("u2", "Ibu", centerLat - 0.006, centerLng + 0.012, 8f, 0f, 41, true, true, now),
                Member("u3", "Adik", centerLat + 0.004, centerLng - 0.010, 20f, 0f, 15, false, true, now),
            ),
        )
        places.value = mapOf(
            cid to listOf(
                Place("p1", "Home", centerLat, centerLng, 150f),
                Place("p2", "School", centerLat + 0.004, centerLng - 0.010, 200f),
            ),
        )
        alerts.value = mapOf(cid to listOf(Alert("a1", AlertType.ARRIVE.name, "Adik arrived at School", "u3", "Adik", now - 3600_000)))
        messages.value = mapOf(cid to listOf(
            ChatMessage("m1", "Dinner at 8 tonight?", "u2", "Ibu", now - 50 * 60_000),
            ChatMessage("m2", "OK, on my way home after work", "u1", "Ayah", now - 45 * 60_000),
        ))
        drives.value = listOf(
            Drive("d1", "u1", "Ayah", now - 26 * 3600_000L, now - 25 * 3600_000L, 32.4, 96.0),
            Drive("d2", "u1", "Ayah", now - 3 * 3600_000L, now - 2 * 3600_000L - 20 * 60_000, 18.7, 84.0),
            Drive("d3", "u2", "Ibu", now - 50 * 3600_000L, now - 49 * 3600_000L - 30 * 60_000, 9.2, 62.0),
        )
        activities.value = demoActivities(now, centerLat, centerLng)
        scope.launch { simulate(cid) }
    }

    private suspend fun simulate(cid: String) {
        var t = 0.0
        while (true) {
            delay(3000)
            t += 0.05
            members.update { all ->
                all + (cid to all[cid].orEmpty().map { m ->
                    if (m.uid == "me") return@map m
                    val i = m.uid.last().digitToIntOrNull() ?: 1
                    val r = 0.004 * i
                    val driving = i == 1
                    val lat = centerLat + r * sin(t * i)
                    val lng = centerLng + r * cos(t * i)
                    m.copy(
                        lat = lat, lng = lng,
                        moving = if (driving) Member.LIVE_DRIVING else "",
                        trail = if (driving) (m.trail + listOf(lat, lng)).takeLast(40) else emptyList(),
                        speedMps = if (driving) 12f + Random.nextFloat() * 4 else Random.nextFloat() * 1.5f,
                        battery = if (m.charging) minOf(100, m.battery + 1) else maxOf(1, m.battery - if (Random.nextInt(10) == 0) 1 else 0),
                        updatedAt = System.currentTimeMillis(),
                    )
                })
            }
        }
    }

    override suspend fun signOut() { _user.value = null }

    override suspend fun updateName(name: String) {
        _user.update { it?.copy(name = name) }
        members.update { all -> all.mapValues { (_, l) -> l.map { if (it.uid == "me") it.copy(name = name) else it } } }
    }

    override fun circles(): Flow<List<Circle>> = circles

    override suspend fun createCircle(name: String): Circle {
        val c = Circle(UUID.randomUUID().toString(), name, InviteCodes.generate(), "me", listOf("me"))
        circles.update { it + c }
        members.update { it + (c.id to listOf(Member("me", me().name))) }
        return c
    }

    override suspend fun joinCircle(inviteCode: String): Circle {
        val code = InviteCodes.normalize(inviteCode)
        return circles.value.firstOrNull { it.inviteCode == code } ?: error("Demo mode: try code GUNDIL")
    }

    override suspend fun leaveCircle(circleId: String) {
        circles.update { l -> l.filterNot { it.id == circleId } }
    }

    override fun members(circleId: String): Flow<List<Member>> = members.map { it[circleId].orEmpty() }
    override fun places(circleId: String): Flow<List<Place>> = places.map { it[circleId].orEmpty() }
    override fun alerts(circleId: String): Flow<List<Alert>> = alerts.map { it[circleId].orEmpty().sortedByDescending { a -> a.createdAt } }

    override suspend fun addPlace(circleId: String, place: Place): String {
        val id = UUID.randomUUID().toString()
        places.update { it + (circleId to it[circleId].orEmpty() + place.copy(id = id)) }
        return id
    }

    override suspend fun updatePlace(circleId: String, place: Place) {
        places.update { it + (circleId to it[circleId].orEmpty().map { p -> if (p.id == place.id) place else p }) }
    }

    override suspend fun removePlace(circleId: String, placeId: String) {
        places.update { it + (circleId to it[circleId].orEmpty().filterNot { p -> p.id == placeId }) }
    }

    override suspend fun publishLocation(location: MyLocation) {
        val user = _user.value ?: return
        if (!sharing) return
        if (historyPoints.value.isEmpty()) { centerLat = location.lat; centerLng = location.lng }
        val now = System.currentTimeMillis()
        val self = Member("me", user.name, location.lat, location.lng, location.accuracy, location.speedMps,
            location.battery, location.charging, true, now, location.moving,
            location.trail ?: members.value.values.flatten().firstOrNull { it.uid == "me" }?.trail.orEmpty())
        members.update { all -> all.mapValues { (_, l) -> l.filterNot { it.uid == "me" } + self } }
        historyPoints.update { (it + LocationPoint(location.lat, location.lng, now)).takeLast(500) }
    }

    override suspend fun setSharing(enabled: Boolean) {
        sharing = enabled
        members.update { all -> all.mapValues { (_, l) -> l.map { if (it.uid == "me") it.copy(sharing = enabled) else it } } }
    }

    override suspend fun postAlert(type: AlertType, message: String, lat: Double?, lng: Double?, placeId: String?) {
        val a = Alert(UUID.randomUUID().toString(), type.name, message, "me", me().name, System.currentTimeMillis(), lat, lng, placeId)
        alerts.update { all -> all.mapValues { (_, l) -> l + a } }
    }

    override fun messages(circleId: String): Flow<List<ChatMessage>> = messages.map { it[circleId].orEmpty() }

    override suspend fun sendMessage(circleId: String, text: String) {
        val m = ChatMessage(UUID.randomUUID().toString(), text.trim(), "me", me().name, System.currentTimeMillis())
        messages.update { it + (circleId to it[circleId].orEmpty() + m) }
    }

    override suspend fun importMessage(circleId: String, message: ChatMessage) {
        val m = message.copy(id = UUID.randomUUID().toString(), fromUid = "me")
        messages.update { it + (circleId to (it[circleId].orEmpty() + m).sortedBy { x -> x.createdAt }) }
    }

    override suspend fun importAlert(circleId: String, alert: Alert) {
        val a = alert.copy(id = UUID.randomUUID().toString(), fromUid = "me")
        alerts.update { it + (circleId to (it[circleId].orEmpty() + a)) }
    }

    override fun drives(circleId: String): Flow<List<Drive>> =
        drives.map { all -> all.sortedByDescending { it.endAt } }

    override fun activities(circleId: String): Flow<List<Activity>> =
        activities.map { all -> all.sortedByDescending { it.endAt } }

    override suspend fun recordActivity(activity: Activity) {
        activities.update { it + activity.copy(id = UUID.randomUUID().toString(), uid = "me", name = me().name) }
    }

    override suspend fun recordDrive(drive: Drive) {
        drives.update { it + drive.copy(id = UUID.randomUUID().toString(), uid = "me", name = me().name) }
    }

    override fun history(circleId: String, uid: String): Flow<List<LocationPoint>> =
        if (uid == "me") historyPoints else members.map { all ->
            val m = all.values.flatten().firstOrNull { it.uid == uid } ?: return@map emptyList()
            (0 until 24).map { h -> LocationPoint(m.lat + sin(h / 3.0) * 0.004, m.lng + cos(h / 3.0) * 0.004, m.updatedAt - h * 3600_000L) }.reversed()
        }
}

/** Sample activity log for Ayah (u1): home, drive to work with one speeding point, work, walk. */
internal fun demoActivities(now: Long, lat: Double, lng: Double): List<Activity> {
    val h = 3_600_000L
    val m = 60_000L
    val drivePath = (0..20).flatMap { i -> listOf(lat + i * 0.0012, lng + i * 0.0018 + (if (i % 4 == 0) 0.0004 else 0.0)) }
    val work = drivePath.takeLast(2)
    val walkPath = (0..6).flatMap { i -> listOf(work[0] + i * 0.0004, work[1] - i * 0.0002) }
    return listOf(
        Activity("act1", "u1", "Ayah", ActivityKind.STAY.name, now - 10 * h, now - 4 * h, lat, lng, "Home"),
        Activity("act2", "u1", "Ayah", ActivityKind.DRIVE.name, now - 4 * h, now - 4 * h + 25 * m, work[0], work[1], "",
            5_200.0, 118.0, drivePath, listOf(drivePath[20], drivePath[21], 118.0, (now - 4 * h + 12 * m).toDouble())),
        Activity("act3", "u1", "Ayah", ActivityKind.STAY.name, now - 4 * h + 25 * m, now - h, work[0], work[1], ""),
        Activity("act4", "u1", "Ayah", ActivityKind.WALK.name, now - h, now - h + 15 * m, walkPath[12], walkPath[13], "",
            420.0, 6.0, walkPath),
    )
}
