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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Export and import of this phone's settings as one JSON file:
 * app settings (emergency number, sharing, battery saver, updates, selected circle) and
 * Smart Life (keys, devices, scenes, rules). Circles, places and chat are in Firebase,
 * so they are not in the file: sign in with the same account to get them back.
 */
object SettingsBackup {
    const val FORMAT = "gundil-settings"
    const val VERSION = 1

    data class Summary(val rules: Int, val hasKeys: Boolean)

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

    /** Checks the file and applies it. Throws IllegalArgumentException with a clear message. */
    fun import(context: Context, json: JSONObject): Summary {
        require(json.optString("format") == FORMAT) { "Not a Gundil settings file" }
        require(json.optInt("version") in 1..VERSION) { "Settings file is from a newer app version. Update the app first." }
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
