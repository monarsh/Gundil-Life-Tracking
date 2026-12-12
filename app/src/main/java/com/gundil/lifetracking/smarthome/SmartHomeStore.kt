package com.gundil.lifetracking.smarthome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class TuyaConfig(val region: TuyaRegion, val accessId: String, val secret: String, val homeId: String) {
    fun client() = TuyaClient(region.baseUrl, accessId, secret)
}

/** Smart Life keys, home cache, rules and run log. Kept on this phone only, never in Firebase. */
class SmartHomeStore(context: Context) {
    private val prefs = context.getSharedPreferences("gundil_smarthome", Context.MODE_PRIVATE)

    var config: TuyaConfig?
        get() {
            val id = prefs.getString("access_id", null) ?: return null
            val region = runCatching { TuyaRegion.valueOf(prefs.getString("region", "")!!) }.getOrDefault(TuyaRegion.SINGAPORE)
            return TuyaConfig(region, id, prefs.getString("secret", "")!!, prefs.getString("home_id", "")!!)
        }
        set(c) {
            prefs.edit().apply {
                if (c == null) listOf("access_id", "secret", "home_id", "region", "devices", "scenes").forEach { remove(it) }
                else putString("access_id", c.accessId).putString("secret", c.secret).putString("home_id", c.homeId).putString("region", c.region.name)
            }.apply()
        }

    var devices: List<TuyaDevice>
        get() = array("devices").map { TuyaDevice(it.getString("id"), it.getString("name"), it.optBoolean("online")) }
        set(v) = prefs.edit().putString("devices", JSONArray(v.map { JSONObject().put("id", it.id).put("name", it.name).put("online", it.online) }).toString()).apply()

    var scenes: List<TuyaScene>
        get() = array("scenes").map { TuyaScene(it.getString("id"), it.getString("name")) }
        set(v) = prefs.edit().putString("scenes", JSONArray(v.map { JSONObject().put("id", it.id).put("name", it.name) }).toString()).apply()

    var rules: List<SmartRule>
        get() = array("rules").mapNotNull { runCatching { ruleFrom(it) }.getOrNull() }
        set(v) {
            prefs.edit().putString("rules", JSONArray(v.map(::ruleTo)).toString()).apply()
            SmartHome.rulesChanged(v)
        }

    fun lastRunAt(ruleId: String): Long = prefs.getLong("last_$ruleId", 0L)
    fun markRun(ruleId: String, at: Long) = prefs.edit().putLong("last_$ruleId", at).apply()

    /** Newest first, max 20 lines. */
    var log: List<String>
        get() = array("log").map { it.getString("l") }
        set(v) = prefs.edit().putString("log", JSONArray(v.take(20).map { JSONObject().put("l", it) }).toString()).apply()

    private fun array(key: String): List<JSONObject> {
        val a = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    companion object {
        fun ruleTo(r: SmartRule): JSONObject = JSONObject()
            .put("id", r.id).put("circleId", r.circleId).put("placeId", r.placeId).put("placeName", r.placeName)
            .put("memberUids", JSONArray(r.memberUids.toList())).put("memberNames", JSONArray(r.memberNames))
            .put("trigger", r.trigger.name).put("ask", r.ask).put("enabled", r.enabled)
            .put("action", JSONObject().put("kind", r.action.kind.name).put("targetId", r.action.targetId)
                .put("targetName", r.action.targetName).put("code", r.action.code).put("value", r.action.value)
                .put("switchName", r.action.switchName))

        fun ruleFrom(o: JSONObject): SmartRule {
            val a = o.getJSONObject("action")
            fun strings(key: String) = o.optJSONArray(key)?.let { arr -> (0 until arr.length()).map { arr.getString(it) } }.orEmpty()
            return SmartRule(
                id = o.getString("id"), circleId = o.getString("circleId"), placeId = o.getString("placeId"),
                placeName = o.getString("placeName"), memberUids = strings("memberUids").toSet(), memberNames = strings("memberNames"),
                trigger = RuleTrigger.valueOf(o.optString("trigger", RuleTrigger.ARRIVE.name)), ask = o.optBoolean("ask"),
                enabled = o.optBoolean("enabled", true),
                action = SmartAction(ActionKind.valueOf(a.getString("kind")), a.getString("targetId"), a.getString("targetName"),
                    a.optString("code", "switch_1"), a.optBoolean("value", true),
                    // Rules from alpha.19-22 have no name: show the code made readable.
                    a.optString("switchName").ifBlank { TuyaClient.switchName(a.optString("code", "switch_1"), null, null) }),
            )
        }
    }
}
