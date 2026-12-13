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
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.Repository
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Export and import of this phone's settings as one JSON file:
 * app settings (emergency number, sharing, battery saver, updates, selected circle),
 * places of every circle, and Smart Life (keys, devices, scenes, rules).
 * Circles, members and chat stay in Firebase: sign in to get them.
 * Version 2 adds places; version 1 files still import.
 */
object SettingsBackup {
    const val FORMAT = "gundil-settings"
    const val VERSION = 2

    data class Summary(val rules: Int, val hasKeys: Boolean, val placesAdded: Int = 0, val placesKept: Int = 0)

    /** Places of every circle the user is in: [{circleId, circleName, places:[...]}]. */
    suspend fun exportPlaces(repo: Repository): JSONArray = JSONArray(repo.circles().first().map { c ->
        JSONObject().put("circleId", c.id).put("circleName", c.name).put("places", JSONArray(repo.places(c.id).first().map { p ->
            JSONObject().put("id", p.id).put("name", p.name).put("lat", p.lat).put("lng", p.lng).put("radiusM", p.radiusM.toDouble())
        }))
    })

    suspend fun export(context: Context, repo: Repository, includeKeys: Boolean, now: Long = System.currentTimeMillis()): JSONObject =
        export(context, includeKeys, now).put("places", exportPlaces(repo))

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
     * Restores places, then settings and rules. A circle the user is still in gets its own
     * places back; other circles' places go to [fallbackCircleId] (the selected circle).
     * Existing places (same id, or same name in that circle) are kept, not doubled.
     * Smart Life rules are pointed at the restored place ids.
     */
    suspend fun import(context: Context, repo: Repository, json: JSONObject, fallbackCircleId: String?): Summary {
        checkFile(json)
        val mine = repo.circles().first().map { it.id }.toSet()
        val idMap = HashMap<String, Pair<String, String>>() // old place id -> (circle id, place id)
        var added = 0; var kept = 0
        json.optJSONArray("places")?.let { circles ->
            for (c in objects(circles)) {
                val target = c.optString("circleId").takeIf { it in mine } ?: fallbackCircleId?.takeIf { it in mine } ?: continue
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
        val summary = import(context, json)
        if (idMap.isNotEmpty()) {
            val sh = SmartHomeStore(context)
            sh.rules = sh.rules.map { r -> idMap[r.placeId]?.let { (cid, pid) -> r.copy(circleId = cid, placeId = pid) } ?: r }
        }
        return summary.copy(placesAdded = added, placesKept = kept)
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
