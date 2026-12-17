package com.gundil.lifetracking.data.pocketbase

import android.content.Context
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.Drive
import com.gundil.lifetracking.data.LocationPoint
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.MyLocation
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.Repository
import com.gundil.lifetracking.data.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Backend on your own PocketBase server (server/pocketbase), reached over Tailscale.
 *
 * Collections: circles, members (one row per circle and user, id from [PbMapping.memberId]),
 * places, alerts, messages, drives, activity, history. Circle create, join and leave go through
 * the /api/gundil/ routes. Lists are live: loaded over REST, then kept up to date by
 * [PbRealtime] events.
 */
class PocketBaseRepository(context: Context, url: String) : Repository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = PbClient(url, context.getSharedPreferences("gundil_pocketbase", Context.MODE_PRIVATE))
    private val realtime = PbRealtime(client, scope)
    private val _user = MutableStateFlow(client.authRecord?.toProfile())

    override val isDemo = false
    override val backendLabel = "Live (own server: $url)"
    override val currentUser: StateFlow<UserProfile?> = _user

    private var sharing = true
    private var lastHistoryLat = Double.NaN
    private var lastHistoryLng = Double.NaN
    private var lastHistoryAt = 0L
    private var circleCache: Pair<Long, List<String>>? = null

    init {
        if (client.token != null) scope.launch { refreshAuth() }
    }

    private fun JSONObject.toProfile() = UserProfile(
        optString("id"), optString("name").ifBlank { optString("email").substringBefore('@').ifBlank { "Me" } }, optString("email"),
    )

    private fun me(): String = client.userId ?: error("Not signed in")

    /** Renews the token. A 401 means the account or token is gone: sign out. */
    private suspend fun refreshAuth() {
        try {
            client.call("POST", "/api/collections/users/auth-refresh")?.let { client.saveAuth(it); _user.value = client.authRecord?.toProfile() }
        } catch (e: PbException) {
            if (e.status == 401 || e.status == 404) { client.clearAuth(); _user.value = null; realtime.restart() }
        }
    }

    private suspend fun ensureFreshToken() { if (client.tokenOld) refreshAuth() }

    override suspend fun signIn(email: String, password: String) {
        val res = client.call("POST", "/api/collections/users/auth-with-password",
            JSONObject().put("identity", email.trim()).put("password", password)) ?: error("No answer from server")
        client.saveAuth(res)
        circleCache = null
        _user.value = client.authRecord?.toProfile()
        realtime.restart()
    }

    override suspend fun signUp(name: String, email: String, password: String) {
        client.call("POST", "/api/collections/users/records", JSONObject()
            .put("email", email.trim()).put("password", password).put("passwordConfirm", password).put("name", name.trim()))
        signIn(email, password)
    }

    override suspend fun signOut() {
        client.clearAuth()
        circleCache = null
        _user.value = null
        realtime.restart()
    }

    override suspend fun updateName(name: String) {
        val uid = me()
        client.call("PATCH", "/api/collections/users/records/$uid", JSONObject().put("name", name.trim()))?.let { client.updateRecord(it) }
        circleIds().forEach { cid ->
            runCatching { client.call("PATCH", "/api/collections/members/records/${PbMapping.memberId(cid, uid)}", JSONObject().put("name", name.trim())) }
        }
        _user.value = client.authRecord?.toProfile()
    }

    /** My circle ids, cached for a minute (location updates run every few seconds while driving). */
    private suspend fun circleIds(): List<String> {
        circleCache?.let { (at, ids) -> if (System.currentTimeMillis() - at < 60_000L) return ids }
        ensureFreshToken()
        val ids = client.list("circles", perPage = 200).map { it.getString("id") }
        circleCache = System.currentTimeMillis() to ids
        return ids
    }

    /**
     * Live list of one collection: loads with [filter] and [sort], then applies realtime changes
     * for records that pass [belongs]. Emits after each change.
     */
    private fun <T> liveList(
        collection: String, filter: String, sort: String, limit: Int,
        belongs: (JSONObject) -> Boolean, parse: (JSONObject) -> T, order: Comparator<T>,
    ): Flow<List<T>> = channelFlow {
        val rows = LinkedHashMap<String, JSONObject>()
        suspend fun emitRows() = send(rows.values.mapNotNull { runCatching { parse(it) }.getOrNull() }.sortedWith(order).take(limit))
        realtime.events(collection).collect { ev ->
            when (ev) {
                PbEvent.Reset -> runCatching { client.list(collection, filter, sort, limit) }.onSuccess { list ->
                    rows.clear(); list.forEach { rows[it.getString("id")] = it }; emitRows()
                }
                is PbEvent.Change -> {
                    val id = ev.record.optString("id")
                    if (ev.action == "delete" || !belongs(ev.record)) { if (rows.remove(id) != null) emitRows() }
                    else { rows[id] = ev.record; emitRows() }
                }
            }
        }
    }

    private fun inCircle(circleId: String): (JSONObject) -> Boolean = { it.optString("circle") == circleId }

    override fun circles(): Flow<List<Circle>> {
        val uid = client.userId ?: return emptyFlow()
        return liveList("circles", "", "name", 200,
            { r -> (0 until (r.optJSONArray("members")?.length() ?: 0)).any { r.getJSONArray("members").optString(it) == uid } },
            PbMapping::circle, compareBy { it.name.lowercase() })
    }

    override suspend fun createCircle(name: String): Circle {
        val res = client.call("POST", "/api/gundil/circles", JSONObject().put("name", name.trim())) ?: error("No answer from server")
        circleCache = null
        realtime.reset("circles")
        return PbMapping.circle(res)
    }

    override suspend fun joinCircle(inviteCode: String): Circle {
        val res = client.call("POST", "/api/gundil/join", JSONObject().put("code", inviteCode)) ?: error("No answer from server")
        circleCache = null
        realtime.reset("circles")
        return PbMapping.circle(res)
    }

    override suspend fun leaveCircle(circleId: String) {
        client.call("POST", "/api/gundil/leave", JSONObject().put("circleId", circleId))
        circleCache = null
        realtime.reset("circles")
    }

    override fun members(circleId: String) = liveList("members", "circle='$circleId'", "name", 500,
        inCircle(circleId), PbMapping::member, compareBy<Member> { it.name.lowercase() })

    override fun places(circleId: String) = liveList("places", "circle='$circleId'", "name", 500,
        inCircle(circleId), PbMapping::place, compareBy<Place> { it.name.lowercase() })

    override fun alerts(circleId: String) = liveList("alerts", "circle='$circleId'", "-createdAt", 100,
        inCircle(circleId), PbMapping::alert, compareByDescending<Alert> { it.createdAt })

    override suspend fun addPlace(circleId: String, place: Place): String =
        client.call("POST", "/api/collections/places/records", PbMapping.placeJson(circleId, place))!!.getString("id")

    override suspend fun updatePlace(circleId: String, place: Place) {
        client.call("PATCH", "/api/collections/places/records/${place.id}", PbMapping.placeJson(null, place))
    }

    override suspend fun removePlace(circleId: String, placeId: String) {
        client.call("DELETE", "/api/collections/places/records/$placeId")
    }

    /** Updates my row in each circle; makes the row if it is missing. */
    private suspend fun writeMember(cid: String, data: JSONObject) {
        val uid = me()
        val id = PbMapping.memberId(cid, uid)
        try {
            client.call("PATCH", "/api/collections/members/records/$id", data)
        } catch (e: PbException) {
            if (e.status != 404) throw e
            val full = JSONObject(data.toString()).put("id", id).put("circle", cid).put("user", uid)
                .put("name", currentUser.value?.name ?: "Me")
            if (!full.has("sharing")) full.put("sharing", sharing)
            client.call("POST", "/api/collections/members/records", full)
        }
    }

    override suspend fun publishLocation(location: MyLocation) {
        val me = currentUser.value ?: return
        if (!sharing) return
        val now = System.currentTimeMillis()
        val data = JSONObject()
            .put("name", me.name).put("lat", location.lat).put("lng", location.lng).put("accuracy", location.accuracy.toDouble())
            .put("speedMps", location.speedMps.toDouble()).put("battery", location.battery).put("charging", location.charging)
            .put("sharing", true).put("updatedAt", now).put("moving", location.moving)
        location.trail?.let { data.put("trail", JSONArray(it)) }
        val circles = circleIds()
        circles.forEach { writeMember(it, data) }
        // History: at most every 5 min, and only after a 50 m move (as in the Firebase backend).
        val moved = lastHistoryLat.isNaN() ||
            com.gundil.lifetracking.car.distanceM(lastHistoryLat, lastHistoryLng, location.lat, location.lng) >= 50.0
        if (now - lastHistoryAt > 5 * 60_000 && moved) {
            lastHistoryAt = now; lastHistoryLat = location.lat; lastHistoryLng = location.lng
            circles.forEach { cid ->
                client.call("POST", "/api/collections/history/records", JSONObject()
                    .put("circle", cid).put("user", me.uid).put("lat", location.lat).put("lng", location.lng).put("time", now))
            }
        }
    }

    override suspend fun setSharing(enabled: Boolean) {
        sharing = enabled
        circleIds().forEach { writeMember(it, JSONObject().put("sharing", enabled)) }
    }

    override suspend fun postAlert(type: AlertType, message: String, lat: Double?, lng: Double?, placeId: String?) {
        val me = currentUser.value ?: return
        val alert = Alert("", type.name, message, me.uid, me.name, System.currentTimeMillis(), lat, lng, placeId)
        circleIds().forEach { client.call("POST", "/api/collections/alerts/records", PbMapping.alertJson(it, alert)) }
    }

    override fun messages(circleId: String): Flow<List<ChatMessage>> =
        liveList("messages", "circle='$circleId'", "-createdAt", 200, inCircle(circleId), PbMapping::message,
            compareByDescending<ChatMessage> { it.createdAt }).map { it.reversed() }

    override suspend fun sendMessage(circleId: String, text: String) {
        val me = currentUser.value ?: return
        client.call("POST", "/api/collections/messages/records", JSONObject().put("circle", circleId).put("user", me.uid)
            .put("text", text.trim().take(2000)).put("fromName", me.name).put("createdAt", System.currentTimeMillis()))
    }

    override suspend fun importMessage(circleId: String, message: ChatMessage) {
        val me = currentUser.value ?: return
        client.call("POST", "/api/collections/messages/records", JSONObject().put("circle", circleId).put("user", me.uid)
            .put("text", message.text.take(2000)).put("fromName", message.fromName).put("createdAt", message.createdAt))
    }

    override suspend fun importAlert(circleId: String, alert: Alert) {
        val me = currentUser.value ?: return
        client.call("POST", "/api/collections/alerts/records", PbMapping.alertJson(circleId, alert.copy(fromUid = me.uid)))
    }

    private fun weekAgo() = System.currentTimeMillis() - 7 * 86_400_000L

    override fun drives(circleId: String): Flow<List<Drive>> {
        val since = weekAgo()
        return liveList("drives", "circle='$circleId' && endAt > $since", "-endAt", 500,
            { inCircle(circleId)(it) && it.optLong("endAt") > since }, PbMapping::drive, compareByDescending { it.endAt })
    }

    override suspend fun recordDrive(drive: Drive) {
        val me = currentUser.value ?: return
        val d = drive.copy(uid = me.uid, name = me.name)
        circleIds().forEach { client.call("POST", "/api/collections/drives/records", PbMapping.driveJson(it, d)) }
    }

    override fun activities(circleId: String): Flow<List<Activity>> {
        val since = weekAgo()
        return liveList("activity", "circle='$circleId' && endAt > $since", "-endAt", 500,
            { inCircle(circleId)(it) && it.optLong("endAt") > since }, PbMapping::activity, compareByDescending { it.endAt })
    }

    override suspend fun recordActivity(activity: Activity) {
        val me = currentUser.value ?: return
        val a = activity.copy(uid = me.uid, name = me.name)
        circleIds().forEach { client.call("POST", "/api/collections/activity/records", PbMapping.activityJson(it, a)) }
    }

    override fun history(circleId: String, uid: String): Flow<List<LocationPoint>> {
        val since = System.currentTimeMillis() - 24 * 3600_000L
        return liveList("history", "circle='$circleId' && user='$uid' && time > $since", "time", 1000,
            { inCircle(circleId)(it) && it.optString("user") == uid && it.optLong("time") > since },
            PbMapping::point, compareBy { it.time })
    }

    companion object {
        /** Checks that [url] is a Gundil PocketBase server. Returns null when it is, else a message. */
        suspend fun check(context: Context, url: String): String? = try {
            val c = PbClient(url, context.getSharedPreferences("gundil_pocketbase_check", Context.MODE_PRIVATE))
            c.call("GET", "/api/health")
            // The join route exists only with the Gundil hooks; without auth it answers 401.
            try { c.call("POST", "/api/gundil/join", JSONObject()); null } catch (e: PbException) {
                when (e.status) { 401 -> null; 404 -> "PocketBase runs, but the Gundil server files are missing. Run scripts/pocketbase.sh update."; else -> e.message }
            }
        } catch (e: PbException) { e.message }
    }
}
