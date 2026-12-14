package com.gundil.lifetracking.data.pocketbase

import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.Drive
import com.gundil.lifetracking.data.LocationPoint
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.Place
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** JSON records of the Gundil PocketBase collections to and from app models. Pure, unit tested. */
object PbMapping {
    /** Member row id, the same as the server's `memberId`: first 15 hex of sha256("circle:user"). */
    fun memberId(circleId: String, userId: String): String =
        MessageDigest.getInstance("SHA-256").digest("$circleId:$userId".toByteArray())
            .joinToString("") { "%02x".format(it) }.substring(0, 15)

    private fun JSONObject.str(k: String) = optString(k, "")
    private fun JSONObject.num(k: String) = optDouble(k, 0.0).let { if (it.isNaN()) 0.0 else it }
    private fun JSONObject.long(k: String) = num(k).toLong()
    fun doubles(a: JSONArray?): List<Double> = if (a == null) emptyList() else (0 until a.length()).map { a.optDouble(it, 0.0) }
    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    fun circle(j: JSONObject) = Circle(j.str("id"), j.str("name"), j.str("inviteCode"), j.str("owner"), strings(j.optJSONArray("members")))

    fun member(j: JSONObject) = Member(
        uid = j.str("user"), name = j.str("name"), lat = j.num("lat"), lng = j.num("lng"),
        accuracy = j.num("accuracy").toFloat(), speedMps = j.num("speedMps").toFloat(),
        battery = if (j.has("battery") && j.long("updatedAt") > 0) j.num("battery").toInt() else -1,
        charging = j.optBoolean("charging"), sharing = j.optBoolean("sharing", true),
        updatedAt = j.long("updatedAt"), moving = j.str("moving"), trail = doubles(j.optJSONArray("trail")),
    )

    fun place(j: JSONObject) = Place(j.str("id"), j.str("name"), j.num("lat"), j.num("lng"), j.num("radiusM").toFloat())

    fun placeJson(circleId: String?, p: Place) = JSONObject().apply {
        if (circleId != null) put("circle", circleId)
        put("name", p.name); put("lat", p.lat); put("lng", p.lng); put("radiusM", p.radiusM.toDouble())
    }

    fun alert(j: JSONObject): Alert {
        val loc = j.optBoolean("hasLocation")
        return Alert(j.str("id"), j.str("type"), j.str("message"), j.str("user"), j.str("fromName"), j.long("createdAt"),
            if (loc) j.num("lat") else null, if (loc) j.num("lng") else null, j.str("placeId").ifEmpty { null })
    }

    fun alertJson(circleId: String, a: Alert) = JSONObject().apply {
        put("circle", circleId); put("user", a.fromUid); put("type", a.type); put("message", a.message.take(500))
        put("fromName", a.fromName); put("createdAt", a.createdAt)
        put("hasLocation", a.lat != null && a.lng != null); put("lat", a.lat ?: 0.0); put("lng", a.lng ?: 0.0)
        put("placeId", a.placeId ?: "")
    }

    fun message(j: JSONObject) = ChatMessage(j.str("id"), j.str("text"), j.str("user"), j.str("fromName"), j.long("createdAt"))

    fun drive(j: JSONObject) = Drive(j.str("id"), j.str("user"), j.str("name"), j.long("startAt"), j.long("endAt"), j.num("distanceKm"), j.num("maxKmh"))

    fun driveJson(circleId: String, d: Drive) = JSONObject().apply {
        put("circle", circleId); put("user", d.uid); put("name", d.name); put("startAt", d.startAt); put("endAt", d.endAt)
        put("distanceKm", d.distanceKm); put("maxKmh", d.maxKmh)
    }

    fun activity(j: JSONObject) = Activity(
        j.str("id"), j.str("user"), j.str("name"), j.str("kind").ifEmpty { "STAY" }, j.long("startAt"), j.long("endAt"),
        j.num("lat"), j.num("lng"), j.str("placeName"), j.num("distanceM"), j.num("maxKmh"),
        doubles(j.optJSONArray("path")), doubles(j.optJSONArray("speeding")),
    )

    fun activityJson(circleId: String, a: Activity) = JSONObject().apply {
        put("circle", circleId); put("user", a.uid); put("name", a.name); put("kind", a.kind)
        put("startAt", a.startAt); put("endAt", a.endAt); put("lat", a.lat); put("lng", a.lng); put("placeName", a.placeName)
        put("distanceM", a.distanceM); put("maxKmh", a.maxKmh); put("path", JSONArray(a.path)); put("speeding", JSONArray(a.speeding))
    }

    fun point(j: JSONObject) = LocationPoint(j.num("lat"), j.num("lng"), j.long("time"))
}
