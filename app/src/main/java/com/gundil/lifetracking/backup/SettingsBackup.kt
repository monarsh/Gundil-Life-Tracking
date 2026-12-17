package com.gundil.lifetracking.backup

import android.content.Context
import com.gundil.lifetracking.BuildConfig
import com.gundil.lifetracking.data.Settings
import com.gundil.lifetracking.location.SaverSetting
import com.gundil.lifetracking.smarthome.SmartHomeStore
import com.gundil.lifetracking.smarthome.TuyaConfig
import com.gundil.lifetracking.smarthome.TuyaDevice
import com.gundil.lifetracking.smarthome.TuyaRegion
import com.gundil.lifetracking.smarthome.TuyaScene
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.ChatMessage
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.Repository
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Export and import of this phone's settings as one JSON file:
 * app settings (emergency number, sharing, battery saver, updates, selected circle),
 * places of every circle, and Smart Life (keys, devices, scenes, rules).
 * Circles and members stay on the server: sign in to get them.
 * Version 2 adds places. Version 3 can add chat and alerts of the last 30 days per circle
 * ("Move to new server", [ServerMove]). Older files still import.
 */
object SettingsBackup {
    const val FORMAT = "gundil-settings"
    const val VERSION = 3
    /** Chat and alerts older than this are not moved. */
    const val CHAT_DAYS = 30
    /** Alerts newer than this are not moved: a fresh "arrived" copy could run Smart Life rules again. */
    const val ALERT_MIN_AGE_MS = 10 * 60_000L

    data class Summary(
        val rules: Int, val hasKeys: Boolean, val placesAdded: Int = 0, val placesKept: Int = 0,
        val messagesAdded: Int = 0, val alertsAdded: Int = 0,
    )

    /**
     * Places of every circle the user is in: [{circleId, circleName, places:[...]}].
     * With [withChat], each circle also gets its messages and alerts of the last [CHAT_DAYS] days.
     */
    suspend fun exportPlaces(repo: Repository, withChat: Boolean = false, now: Long = System.currentTimeMillis()): JSONArray =
        JSONArray(repo.circles().first().map { c ->
            val o = JSONObject().put("circleId", c.id).put("circleName", c.name).put("places", JSONArray(repo.places(c.id).first().map { p ->
                JSONObject().put("id", p.id).put("name", p.name).put("lat", p.lat).put("lng", p.lng).put("radiusM", p.radiusM.toDouble())
            }))
            if (withChat) {
                val since = now - CHAT_DAYS * 86_400_000L
                o.put("messages", JSONArray(repo.messages(c.id).first().filter { it.createdAt >= since }.map { m ->
                    JSONObject().put("text", m.text).put("fromName", m.fromName).put("createdAt", m.createdAt)
                }))
                o.put("alerts", JSONArray(repo.alerts(c.id).first().filter { it.createdAt >= since }.map { a ->
                    JSONObject().put("type", a.type).put("message", a.message).put("fromName", a.fromName).put("createdAt", a.createdAt)
                        .put("lat", a.lat ?: JSONObject.NULL).put("lng", a.lng ?: JSONObject.NULL).put("placeId", a.placeId ?: JSONObject.NULL)
                }))
            }
            o
        })

    suspend fun export(context: Context, repo: Repository, includeKeys: Boolean, now: Long = System.currentTimeMillis(), withChat: Boolean = false): JSONObject =
        export(context, includeKeys, now).put("places", exportPlaces(repo, withChat, now))

    fun export(context: Context, includeKeys: Boolean, now: Long = System.currentTimeMillis()): JSONObject {
        val s = Settings(context)
        val sh = SmartHomeStore(context)
        val app = JSONObject()
            .put("emergencyNumber", s.emergencyNumber)
            .put("sharingEnabled", s.sharingEnabled)
            .put("includePreReleases", s.includePreReleases)
            .put("batterySaver", s.batterySaver.name)
            .put("selectedCircleId", s.selectedCircleId ?: JSONObject.NULL)
        val smart = JSONObject()
            .put("rules", JSONArray(sh.rules.map(SmartHomeStore::ruleTo)))
            .put("devices", JSONArray(sh.devices.map { JSONObject().put("id", it.id).put("name", it.name).put("online", it.online) }))
            .put("scenes", JSONArray(sh.scenes.map { JSONObject().put("id", it.id).put("name", it.name) }))
        sh.config?.let { c ->
            val cfg = JSONObject().put("region", c.region.name).put("homeId", c.homeId)
            if (includeKeys) cfg.put("accessId", c.accessId).put("secret", c.secret)
            smart.put("config", cfg)
        }
        return JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("appVersion", BuildConfig.VERSION_NAME).put("exportedAt", now)
            .put("settings", app).put("smartLife", smart)
    }

    /**
     * Restores places, chat and alerts, then settings and rules. Each saved circle goes to the
     * same circle if the user is still in it, else to a circle with the same name, else to
     * [fallbackCircleId] (the selected circle; on a new server, circle ids are new).
     * Existing places (same id, or same name in that circle) are kept, not doubled; chat and
     * alerts already there (same time and text) are skipped. Smart Life rules are pointed at
     * the restored place ids.
     */
    suspend fun import(context: Context, repo: Repository, json: JSONObject, fallbackCircleId: String?, now: Long = System.currentTimeMillis()): Summary {
        checkFile(json)
        val circlesNow = repo.circles().first()
        val mine = circlesNow.map { it.id }.toSet()
        val idMap = HashMap<String, Pair<String, String>>() // old place id -> (circle id, place id)
        val chatTargets = ArrayList<Pair<String, JSONObject>>()
        var added = 0; var kept = 0
        json.optJSONArray("places")?.let { circles ->
            for (c in objects(circles)) {
                val target = c.optString("circleId").takeIf { it in mine }
                    ?: circlesNow.firstOrNull { it.name.equals(c.optString("circleName").trim(), ignoreCase = true) }?.id
                    ?: fallbackCircleId?.takeIf { it in mine } ?: continue
                chatTargets += target to c
                val existing = repo.places(target).first()
                for (p in c.optJSONArray("places")?.let(::objects).orEmpty()) {
                    val oldId = p.optString("id"); val name = p.optString("name").trim()
                    if (name.isEmpty()) continue
                    val same = existing.firstOrNull { it.id == oldId } ?: existing.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    val newId = if (same != null) { kept++; same.id } else {
                        added++
                        repo.addPlace(target, Place(name = name, lat = p.optDouble("lat"), lng = p.optDouble("lng"),
                            radiusM = p.optDouble("radiusM", 150.0).toFloat().coerceIn(100f, 5000f)))
                    }
                    idMap[oldId] = target to newId
                }
            }
        }
        var messages = 0; var alerts = 0
        for ((target, c) in chatTargets) {
            c.optJSONArray("messages")?.let(::objects)?.takeIf { it.isNotEmpty() }?.let { list ->
                val have = repo.messages(target).first().map { it.createdAt to it.text }.toHashSet()
                for (m in list.sortedBy { it.optLong("createdAt") }) {
                    val text = m.optString("text").trim()
                    val key = m.optLong("createdAt") to text
                    if (text.isEmpty() || key in have) continue
                    repo.importMessage(target, ChatMessage("", text, "", m.optString("fromName"), key.first))
                    have += key; messages++
                }
            }
            c.optJSONArray("alerts")?.let(::objects)?.takeIf { it.isNotEmpty() }?.let { list ->
                val have = repo.alerts(target).first().map { it.createdAt to it.message }.toHashSet()
                for (a in list.sortedBy { it.optLong("createdAt") }) {
                    val key = a.optLong("createdAt") to a.optString("message")
                    if (key.second.isEmpty() || key in have || now - key.first < ALERT_MIN_AGE_MS) continue
                    val placeId = a.optString("placeId").takeIf { !a.isNull("placeId") && it.isNotEmpty() }
                    repo.importAlert(target, Alert("", a.optString("type"), key.second, "", a.optString("fromName"), key.first,
                        a.optDouble("lat").takeUnless { a.isNull("lat") || it.isNaN() }, a.optDouble("lng").takeUnless { a.isNull("lng") || it.isNaN() },
                        placeId?.let { idMap[it]?.second ?: it }))
                    have += key; alerts++
                }
            }
        }
        val summary = import(context, json)
        if (idMap.isNotEmpty()) {
            val sh = SmartHomeStore(context)
            sh.rules = sh.rules.map { r -> idMap[r.placeId]?.let { (cid, pid) -> r.copy(circleId = cid, placeId = pid) } ?: r }
        }
        // A circle id from another server means nothing here.
        val s = Settings(context)
        if (s.selectedCircleId !in mine) s.selectedCircleId = fallbackCircleId?.takeIf { it in mine } ?: circlesNow.firstOrNull()?.id
        return summary.copy(placesAdded = added, placesKept = kept, messagesAdded = messages, alertsAdded = alerts)
    }

    private fun checkFile(json: JSONObject) {
        require(json.optString("format") == FORMAT) { "Not a Gundil settings file" }
        require(json.optInt("version") in 1..VERSION) { "Settings file is from a newer app version. Update the app first." }
    }

    /** Checks the file and applies settings and Smart Life (not places). */
    fun import(context: Context, json: JSONObject): Summary {
        checkFile(json)
        val s = Settings(context)
        json.optJSONObject("settings")?.let { a ->
            if (a.has("emergencyNumber")) s.emergencyNumber = a.optString("emergencyNumber").filter { it.isDigit() || it == '+' }
            if (a.has("sharingEnabled")) s.sharingEnabled = a.optBoolean("sharingEnabled", true)
            if (a.has("includePreReleases")) s.includePreReleases = a.optBoolean("includePreReleases", true)
            runCatching { SaverSetting.valueOf(a.optString("batterySaver")) }.onSuccess { s.batterySaver = it }
            if (a.has("selectedCircleId") && !a.isNull("selectedCircleId")) s.selectedCircleId = a.optString("selectedCircleId")
        }
        val sh = SmartHomeStore(context)
        var hasKeys = sh.config != null
        val smart = json.optJSONObject("smartLife")
        smart?.optJSONObject("config")?.let { c ->
            val region = runCatching { TuyaRegion.valueOf(c.optString("region")) }.getOrDefault(TuyaRegion.SINGAPORE)
            val id = c.optString("accessId"); val secret = c.optString("secret")
            if (id.isNotBlank() && secret.isNotBlank()) {
                sh.config = TuyaConfig(region, id, secret, c.optString("homeId"))
                hasKeys = true
            } else sh.config?.let { old -> sh.config = old.copy(region = region, homeId = c.optString("homeId", old.homeId)) }
        }
        smart?.optJSONArray("devices")?.let { a ->
            sh.devices = objects(a).map { TuyaDevice(it.getString("id"), it.optString("name"), it.optBoolean("online")) }
        }
        smart?.optJSONArray("scenes")?.let { a -> sh.scenes = objects(a).map { TuyaScene(it.getString("id"), it.optString("name")) } }
        val rules = smart?.optJSONArray("rules")?.let { a -> objects(a).mapNotNull { runCatching { SmartHomeStore.ruleFrom(it) }.getOrNull() } }
        if (rules != null) sh.rules = rules
        return Summary(rules?.size ?: sh.rules.size, hasKeys)
    }

    private fun objects(a: JSONArray) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}
