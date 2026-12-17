package com.gundil.lifetracking.data.supabase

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
import java.net.URLEncoder

/**
 * Backend on Supabase (hosted Postgres): tables, rules and functions from server/supabase/gundil.sql.
 * Lists are live: loaded over REST, then kept up to date by [SbRealtime] row changes.
 * Location updates change my row in all my circles with one request.
 */
class SupabaseRepository(context: Context, url: String, key: String, prefsName: String = "gundil_supabase") : Repository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = SbClient(url, key, context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
    private val realtime = SbRealtime(client, scope)
    private val _user = MutableStateFlow(client.user?.toProfile())

    override val isDemo = false
    override val backendLabel = "Live (Supabase: ${url.substringAfter("://")})"
    override val currentUser: StateFlow<UserProfile?> = _user

    private var sharing = true
    private var lastHistoryLat = Double.NaN
    private var lastHistoryLng = Double.NaN
    private var lastHistoryAt = 0L
    private var circleCache: Pair<Long, List<String>>? = null

    init {
        client.onSignedOut = { _user.value = null; circleCache = null }
        if (client.accessToken != null) scope.launch { runCatching { client.freshToken() } }
    }

    private fun JSONObject.toProfile(): UserProfile {
        val email = optString("email")
        val name = optJSONObject("user_metadata")?.optString("name").orEmpty()
        return UserProfile(optString("id"), name.ifBlank { email.substringBefore('@').ifBlank { "Me" } }, email)
    }

    private fun me(): String = client.userId ?: error("Not signed in")

    override suspend fun signIn(email: String, password: String) {
        val res = client.call("POST", "/auth/v1/token?grant_type=password",
            JSONObject().put("email", email.trim()).put("password", password), auth = false)
        client.saveSession(JSONObject(res))
        circleCache = null
        _user.value = client.user?.toProfile()
        realtime.restart()
    }

    override suspend fun signUp(name: String, email: String, password: String) {
        val res = JSONObject(client.call("POST", "/auth/v1/signup", JSONObject().put("email", email.trim()).put("password", password)
            .put("data", JSONObject().put("name", name.trim())), auth = false))
        if (!res.has("access_token")) {
            // "Confirm email" is on in the Supabase project: no session until the link is opened.
            throw SbException(200, "Account made. Open the link in the email from Supabase, then sign in. " +
                "(To skip this, turn off Confirm email in Supabase: Authentication > Sign In / Providers > Email.)")
        }
        client.saveSession(res)
        circleCache = null
        _user.value = client.user?.toProfile()
        realtime.restart()
    }

    override suspend fun signOut() {
        runCatching { client.call("POST", "/auth/v1/logout") }
        client.clear()
        circleCache = null
        _user.value = null
        realtime.restart()
    }

    override suspend fun updateName(name: String) {
        val uid = me()
        val u = JSONObject(client.call("PUT", "/auth/v1/user", JSONObject().put("data", JSONObject().put("name", name.trim()))))
        client.saveUser(u)
        client.call("PATCH", "/rest/v1/members?user_id=eq.$uid", JSONObject().put("name", name.trim()), prefer = "return=minimal")
        _user.value = client.user?.toProfile()
    }

    /** My circle ids, cached for a minute (history and alert writes need them). */
    private suspend fun circleIds(): List<String> {
        circleCache?.let { (at, ids) -> if (System.currentTimeMillis() - at < 60_000L) return ids }
        val ids = client.rows("members?select=circle_id&user_id=eq.${me()}").map { it.getString("circle_id") }
        circleCache = System.currentTimeMillis() to ids
        return ids
    }

    /**
     * Live list of one table: loads [query] over REST, then applies realtime changes of rows that
     * pass [belongs] (the realtime filter takes one condition only). Emits after each change.
     */
    private fun <T> liveList(
        table: String, filter: String, query: String, limit: Int,
        belongs: (JSONObject) -> Boolean, parse: (JSONObject) -> T, order: Comparator<T>,
    ): Flow<List<T>> = channelFlow {
        val rows = LinkedHashMap<String, JSONObject>()
        suspend fun emitRows() = send(rows.values.mapNotNull { runCatching { parse(it) }.getOrNull() }.sortedWith(order).take(limit))
        // Deletes come unfiltered (key only): removing an unknown key does nothing.
        realtime.events(table, listOf("*" to filter, "DELETE" to null)).collect { ev ->
            when (ev) {
                SbEvent.Reset -> runCatching { client.rows("$table?$query&limit=$limit") }.onSuccess { list ->
                    rows.clear(); list.forEach { rows[SbMapping.key(table, it)] = it }; emitRows()
                }
                is SbEvent.Change -> {
                    if (ev.type == "DELETE") { if (rows.remove(SbMapping.key(table, ev.old)) != null) emitRows() }
                    else {
                        val k = SbMapping.key(table, ev.record)
                        if (belongs(ev.record)) { rows[k] = ev.record; emitRows() } else if (rows.remove(k) != null) emitRows()
                    }
                }
            }
        }
    }

    private fun inCircle(circleId: String): (JSONObject) -> Boolean = { it.optString("circle_id") == circleId }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** My circles: reloaded when my membership rows change (create, join, leave, removed). */
    override fun circles(): Flow<List<Circle>> {
        val uid = client.userId ?: return emptyFlow()
        return channelFlow {
            // Membership only: my location updates (UPDATE) would cost a Realtime message each.
            realtime.events("members", listOf("INSERT" to "user_id=eq.$uid", "DELETE" to null)).collect {
                runCatching { client.rows("circles?select=id,name,invite_code,owner,members(user_id)&order=name") }
                    .onSuccess { list -> send(list.map(SbMapping::circle).sortedBy { it.name.lowercase() }) }
            }
        }
    }

    private fun circleChanged() { circleCache = null; realtime.reset("members") }

    override suspend fun createCircle(name: String): Circle =
        SbMapping.circle(JSONObject(client.rpc("create_circle", JSONObject().put("p_name", name.trim())))).also { circleChanged() }

    override suspend fun joinCircle(inviteCode: String): Circle =
        SbMapping.circle(JSONObject(client.rpc("join_circle", JSONObject().put("p_code", inviteCode)))).also { circleChanged() }

    override suspend fun leaveCircle(circleId: String) {
        client.rpc("leave_circle", JSONObject().put("p_circle", circleId))
        circleChanged()
    }

    override fun members(circleId: String) = liveList("members", "circle_id=eq.$circleId", "circle_id=eq.$circleId&order=name", 500,
        inCircle(circleId), SbMapping::member, compareBy<Member> { it.name.lowercase() })

    override fun places(circleId: String) = liveList("places", "circle_id=eq.$circleId", "circle_id=eq.$circleId&order=name", 500,
        inCircle(circleId), SbMapping::place, compareBy<Place> { it.name.lowercase() })

    override fun alerts(circleId: String) = liveList("alerts", "circle_id=eq.$circleId", "circle_id=eq.$circleId&order=created_at.desc", 100,
        inCircle(circleId), SbMapping::alert, compareByDescending<Alert> { it.createdAt })

    override suspend fun addPlace(circleId: String, place: Place): String {
        val res = client.call("POST", "/rest/v1/places", SbMapping.placeJson(circleId, place), prefer = "return=representation")
        realtime.reset("places")
        return SbClient.parseRows(res).first().getString("id")
    }

    override suspend fun updatePlace(circleId: String, place: Place) {
        client.call("PATCH", "/rest/v1/places?id=eq.${place.id}", SbMapping.placeJson(null, place), prefer = "return=minimal")
    }

    override suspend fun removePlace(circleId: String, placeId: String) {
        client.call("DELETE", "/rest/v1/places?id=eq.$placeId", prefer = "return=minimal")
        realtime.reset("places")
    }

    override suspend fun publishLocation(location: MyLocation) {
        val me = currentUser.value ?: return
        if (!sharing) return
        val now = System.currentTimeMillis()
        // One request updates my row in every circle.
        client.call("PATCH", "/rest/v1/members?user_id=eq.${me.uid}", SbMapping.locationJson(me.name, location, now), prefer = "return=minimal")
        // History: at most every 5 min, and only after a 50 m move (as in the other backends).
        val moved = lastHistoryLat.isNaN() ||
            com.gundil.lifetracking.car.distanceM(lastHistoryLat, lastHistoryLng, location.lat, location.lng) >= 50.0
        if (now - lastHistoryAt > 5 * 60_000 && moved) {
            lastHistoryAt = now; lastHistoryLat = location.lat; lastHistoryLng = location.lng
            val rows = JSONArray()
            circleIds().forEach { cid ->
                rows.put(JSONObject().put("circle_id", cid).put("user_id", me.uid).put("lat", location.lat).put("lng", location.lng).put("time", now))
            }
            if (rows.length() > 0) client.call("POST", "/rest/v1/history", rows, prefer = "return=minimal")
        }
    }

    override suspend fun setSharing(enabled: Boolean) {
        sharing = enabled
        client.call("PATCH", "/rest/v1/members?user_id=eq.${me()}", JSONObject().put("sharing", enabled), prefer = "return=minimal")
    }

    /** Adds one row per circle I am in, in one request. */
    private suspend fun insertAll(table: String, row: (String) -> JSONObject) {
        val rows = JSONArray()
        circleIds().forEach { rows.put(row(it)) }
        if (rows.length() > 0) client.call("POST", "/rest/v1/$table", rows, prefer = "return=minimal")
    }

    override suspend fun postAlert(type: AlertType, message: String, lat: Double?, lng: Double?, placeId: String?) {
        val me = currentUser.value ?: return
        val alert = Alert("", type.name, message, me.uid, me.name, System.currentTimeMillis(), lat, lng, placeId)
        insertAll("alerts") { SbMapping.alertJson(it, alert) }
    }

    override fun messages(circleId: String): Flow<List<ChatMessage>> =
        liveList("messages", "circle_id=eq.$circleId", "circle_id=eq.$circleId&order=created_at.desc", 200, inCircle(circleId),
            SbMapping::message, compareByDescending<ChatMessage> { it.createdAt }).map { it.reversed() }

    override suspend fun sendMessage(circleId: String, text: String) {
        val me = currentUser.value ?: return
        client.call("POST", "/rest/v1/messages", JSONObject().put("circle_id", circleId).put("user_id", me.uid)
            .put("text", text.trim().take(2000)).put("from_name", me.name).put("created_at", System.currentTimeMillis()), prefer = "return=minimal")
    }

    override suspend fun importMessage(circleId: String, message: ChatMessage) {
        val me = currentUser.value ?: return
        client.call("POST", "/rest/v1/messages", JSONObject().put("circle_id", circleId).put("user_id", me.uid)
            .put("text", message.text.take(2000)).put("from_name", message.fromName).put("created_at", message.createdAt), prefer = "return=minimal")
    }

    override suspend fun importAlert(circleId: String, alert: Alert) {
        val me = currentUser.value ?: return
        client.call("POST", "/rest/v1/alerts", SbMapping.alertJson(circleId, alert.copy(fromUid = me.uid)), prefer = "return=minimal")
    }

    private fun weekAgo() = System.currentTimeMillis() - 7 * 86_400_000L

    override fun drives(circleId: String): Flow<List<Drive>> {
        val since = weekAgo()
        return liveList("drives", "circle_id=eq.$circleId", "circle_id=eq.$circleId&end_at=gt.$since&order=end_at.desc", 500,
            { inCircle(circleId)(it) && it.optLong("end_at") > since }, SbMapping::drive, compareByDescending { it.endAt })
    }

    override suspend fun recordDrive(drive: Drive) {
        val me = currentUser.value ?: return
        val d = drive.copy(uid = me.uid, name = me.name)
        insertAll("drives") { SbMapping.driveJson(it, d) }
    }

    override fun activities(circleId: String): Flow<List<Activity>> {
        val since = weekAgo()
        return liveList("activity", "circle_id=eq.$circleId", "circle_id=eq.$circleId&end_at=gt.$since&order=end_at.desc", 500,
            { inCircle(circleId)(it) && it.optLong("end_at") > since }, SbMapping::activity, compareByDescending { it.endAt })
    }

    override suspend fun recordActivity(activity: Activity) {
        val me = currentUser.value ?: return
        val a = activity.copy(uid = me.uid, name = me.name)
        insertAll("activity") { SbMapping.activityJson(it, a) }
    }

    override fun history(circleId: String, uid: String): Flow<List<LocationPoint>> {
        val since = System.currentTimeMillis() - 24 * 3600_000L
        return liveList("history", "circle_id=eq.$circleId", "circle_id=eq.$circleId&user_id=eq.${enc(uid)}&time=gt.$since&order=time", 1000,
            { inCircle(circleId)(it) && it.optString("user_id") == uid && it.optLong("time") > since },
            SbMapping::point, compareBy { it.time })
    }

    companion object {
        /** Checks the Supabase project at [url] with [key]. Returns null when it is ready, else a message. */
        suspend fun check(context: Context, url: String, key: String): String? = try {
            val c = SbClient(url, key, context.getSharedPreferences("gundil_supabase_check", Context.MODE_PRIVATE))
            c.call("GET", "/auth/v1/health", auth = false)
            c.rpc("gundil_version", JSONObject())
            null
        } catch (e: SbException) {
            if (e.status == 404) "Supabase works, but the Gundil tables are missing. Run server/supabase/gundil.sql in the SQL Editor."
            else e.message
        }
    }
}
