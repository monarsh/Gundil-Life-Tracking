package com.gundil.lifetracking.data.supabase

import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.Drive
import com.gundil.lifetracking.data.LocationPoint
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.MyLocation
import com.gundil.lifetracking.data.Place
import org.json.JSONArray
import org.json.JSONObject

/** Rows of the Gundil Supabase tables (server/supabase/gundil.sql) to and from app models. Pure, unit tested. */
object SbMapping {
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k, "")
    private fun JSONObject.num(k: String) = if (isNull(k)) 0.0 else optDouble(k, 0.0).let { if (it.isNaN()) 0.0 else it }
    private fun JSONObject.long(k: String) = num(k).toLong()
    private fun JSONObject.numOrNull(k: String) = if (isNull(k)) null else optDouble(k).takeUnless { it.isNaN() }
    private fun doubles(a: JSONArray?): List<Double> = if (a == null) emptyList() else (0 until a.length()).map { a.optDouble(it, 0.0) }

    /** Key of a row in a live list: members have no id column. */
    fun key(table: String, j: JSONObject): String =
        if (table == "members") j.str("circle_id") + ":" + j.str("user_id") else j.str("id")

    /** Circle row with embedded members(user_id), as REST and the circle functions return it. */
    fun circle(j: JSONObject): Circle {
        val m = j.optJSONArray("members") ?: JSONArray()
        val ids = (0 until m.length()).map { i -> m.optJSONObject(i)?.str("user_id") ?: m.optString(i) }
        return Circle(j.str("id"), j.str("name"), j.str("invite_code"), j.str("owner"), ids)
    }

    fun member(j: JSONObject) = Member(
        uid = j.str("user_id"), name = j.str("name"), lat = j.num("lat"), lng = j.num("lng"),
        accuracy = j.num("accuracy").toFloat(), speedMps = j.num("speed_mps").toFloat(),
        battery = if (j.long("updated_at") > 0) j.num("battery").toInt() else -1,
        charging = j.optBoolean("charging"), sharing = j.optBoolean("sharing", true),
        updatedAt = j.long("updated_at"), moving = j.str("moving"), trail = doubles(j.optJSONArray("trail")),
    )

    /** My member columns for a location update. A null trail is left out, so the stored trail stays. */
    fun locationJson(name: String, l: MyLocation, now: Long) = JSONObject().apply {
        put("name", name); put("lat", l.lat); put("lng", l.lng); put("accuracy", l.accuracy.toDouble())
        put("speed_mps", l.speedMps.toDouble()); put("battery", l.battery); put("charging", l.charging)
        put("sharing", true); put("updated_at", now); put("moving", l.moving)
        l.trail?.let { put("trail", JSONArray(it)) }
    }

    fun place(j: JSONObject) = Place(j.str("id"), j.str("name"), j.num("lat"), j.num("lng"), j.num("radius_m").toFloat())

    fun placeJson(circleId: String?, p: Place) = JSONObject().apply {
        if (circleId != null) put("circle_id", circleId)
        put("name", p.name); put("lat", p.lat); put("lng", p.lng); put("radius_m", p.radiusM.toDouble())
    }

    fun alert(j: JSONObject) = Alert(j.str("id"), j.str("type"), j.str("message"), j.str("user_id"), j.str("from_name"),
        j.long("created_at"), j.numOrNull("lat"), j.numOrNull("lng"), j.str("place_id").ifEmpty { null })

    fun alertJson(circleId: String, a: Alert) = JSONObject().apply {
        put("circle_id", circleId); put("user_id", a.fromUid); put("type", a.type); put("message", a.message.take(500))
        put("from_name", a.fromName); put("created_at", a.createdAt)
        put("lat", a.lat ?: JSONObject.NULL); put("lng", a.lng ?: JSONObject.NULL); put("place_id", a.placeId ?: JSONObject.NULL)
    }

    fun message(j: JSONObject) = ChatMessage(j.str("id"), j.str("text"), j.str("user_id"), j.str("from_name"), j.long("created_at"))

    fun drive(j: JSONObject) = Drive(j.str("id"), j.str("user_id"), j.str("name"), j.long("start_at"), j.long("end_at"), j.num("distance_km"), j.num("max_kmh"))

    fun driveJson(circleId: String, d: Drive) = JSONObject().apply {
        put("circle_id", circleId); put("user_id", d.uid); put("name", d.name); put("start_at", d.startAt); put("end_at", d.endAt)
        put("distance_km", d.distanceKm); put("max_kmh", d.maxKmh)
    }

    fun activity(j: JSONObject) = Activity(
        j.str("id"), j.str("user_id"), j.str("name"), j.str("kind").ifEmpty { "STAY" }, j.long("start_at"), j.long("end_at"),
        j.num("lat"), j.num("lng"), j.str("place_name"), j.num("distance_m"), j.num("max_kmh"),
        doubles(j.optJSONArray("path")), doubles(j.optJSONArray("speeding")),
    )

    fun activityJson(circleId: String, a: Activity) = JSONObject().apply {
        put("circle_id", circleId); put("user_id", a.uid); put("name", a.name); put("kind", a.kind)
        put("start_at", a.startAt); put("end_at", a.endAt); put("lat", a.lat); put("lng", a.lng); put("place_name", a.placeName)
        put("distance_m", a.distanceM); put("max_kmh", a.maxKmh); put("path", JSONArray(a.path)); put("speeding", JSONArray(a.speeding))
    }

    fun point(j: JSONObject) = LocationPoint(j.num("lat"), j.num("lng"), j.long("time"))
}
