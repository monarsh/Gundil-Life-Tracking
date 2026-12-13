package com.gundil.lifetracking.smarthome

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** One Tuya data center. The Smart Life account and the cloud project must use the same one. */
enum class TuyaRegion(val label: String, val baseUrl: String) {
    SINGAPORE("Singapore", "https://openapi-sg.iotbing.com"),
    CENTRAL_EUROPE("Central Europe", "https://openapi.tuyaeu.com"),
    WESTERN_EUROPE("Western Europe", "https://openapi-weaz.tuyaeu.com"),
    WESTERN_AMERICA("Western America", "https://openapi.tuyaus.com"),
    EASTERN_AMERICA("Eastern America", "https://openapi-ueaz.tuyaus.com"),
    INDIA("India", "https://openapi.tuyain.com"),
    CHINA("China", "https://openapi.tuyacn.com"),
}

class TuyaException(val code: Int, message: String) : Exception(message)

data class TuyaDevice(val id: String, val name: String, val online: Boolean)
data class TuyaScene(val id: String, val name: String)
/** One on/off channel of a device. [name] is the name set in Smart Life when there is one. */
data class TuyaSwitch(val code: String, val name: String, val custom: Boolean = false)
data class TuyaHome(val homeId: String, val devices: List<TuyaDevice>, val scenes: List<TuyaScene>)

/**
 * Small Tuya Cloud OpenAPI client. It runs on this phone only: the Access ID and Secret stay in
 * the app's private storage and go only to the Tuya server. Calls block: use a background thread.
 */
class TuyaClient(
    private val baseUrl: String,
    private val clientId: String,
    private val secret: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    private var token: String? = null
    private var tokenExpiresAt = 0L

    private fun accessToken(): String {
        token?.let { if (now() < tokenExpiresAt - 60_000) return it }
        // callOnce: the caller's retry loop already covers the token request.
        val r = callOnce("GET", "/v1.0/token?grant_type=1", null, withToken = false) as JSONObject
        token = r.getString("access_token")
        tokenExpiresAt = now() + r.optLong("expire_time", 3600) * 1000
        return token!!
    }

    /**
     * Network faults (no DNS, timeout, dropped connection) are retried: 4 tries over about
     * 20 s, so a phone that is just waking up or changing network still opens the gate.
     * Tuya errors (wrong key, offline device) are not retried.
     */
    private fun call(method: String, path: String, body: JSONObject?, withToken: Boolean = true): Any? {
        var wait = 0L
        for (attempt in 1..RETRIES) {
            if (wait > 0) sleep(wait)
            try {
                return callOnce(method, path, body, withToken)
            } catch (e: java.io.IOException) {
                if (attempt == RETRIES) throw e
                wait = RETRY_WAIT_MS[attempt - 1]
            }
        }
        error("unreachable")
    }

    private fun callOnce(method: String, path: String, body: JSONObject?, withToken: Boolean): Any? {
        val bodyText = body?.toString() ?: ""
        val tok = if (withToken) accessToken() else ""
        val t = now().toString()
        val nonce = UUID.randomUUID().toString()
        val conn = URL(baseUrl + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("client_id", clientId)
            conn.setRequestProperty("t", t)
            conn.setRequestProperty("nonce", nonce)
            conn.setRequestProperty("sign_method", "HMAC-SHA256")
            conn.setRequestProperty("Connection", "close") // no stale kept-alive sockets after sleep
            conn.setRequestProperty("sign", TuyaSign.sign(clientId, secret, tok, t, nonce, method, path, bodyText))
            if (withToken) conn.setRequestProperty("access_token", tok)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(bodyText.toByteArray()) }
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { throw TuyaException(conn.responseCode, "HTTP ${conn.responseCode}") }
            if (!json.optBoolean("success")) {
                val code = json.optInt("code")
                if (code == 1010 || code == 1011) token = null // token expired or invalid: get a new one next time
                throw TuyaException(code, explain(code, json.optString("msg")))
            }
            return json.opt("result")
        } finally {
            conn.disconnect()
        }
    }

    /** Checks the keys and reads the home of [deviceId]: its devices and Tap-to-Run scenes. */
    fun loadHome(deviceId: String): TuyaHome {
        val dev = call("GET", "/v1.0/devices/${deviceId.trim()}", null) as JSONObject
        val homeId = dev.optString("owner_id").ifBlank { throw TuyaException(0, "Device has no home") }
        val devices = (call("GET", "/v1.0/homes/$homeId/devices", null) as? JSONArray).orEmpty().map {
            TuyaDevice(it.getString("id"), it.optString("name", it.getString("id")), it.optBoolean("online"))
        }
        val scenes = runCatching { call("GET", "/v1.1/homes/$homeId/scenes", null) as? JSONArray }.getOrNull().orEmpty().map {
            TuyaScene(it.getString("scene_id"), it.optString("name", it.getString("scene_id")))
        }
        return TuyaHome(homeId, devices.sortedBy { it.name.lowercase() }, scenes.sortedBy { it.name.lowercase() })
    }

    /** Runs a Tap-to-Run scene from the Smart Life app. */
    fun runScene(homeId: String, sceneId: String) {
        call("POST", "/v1.0/homes/$homeId/scenes/$sceneId/trigger", JSONObject())
    }

    /** Sends one command, for example switch_1 = true. */
    fun sendCommand(deviceId: String, code: String, value: Any) {
        val cmd = JSONObject().put("code", code).put("value", value)
        call("POST", "/v1.0/devices/$deviceId/commands", JSONObject().put("commands", JSONArray().put(cmd)))
    }

    /**
     * On/off channels of a device with readable names. Name order: the custom name from the
     * device shadow, then the multi-outlet names, then Tuya's function name, then the code.
     */
    fun switches(deviceId: String): List<TuyaSwitch> {
        val r = call("GET", "/v1.0/devices/$deviceId/functions", null) as? JSONObject ?: return emptyList()
        val shadow = runCatching { call("GET", "/v2.0/cloud/thing/$deviceId/shadow/properties", null) }.getOrNull()
        val multi = runCatching { call("GET", "/v1.0/devices/$deviceId/multiple-names", null) }.getOrNull()
        val custom = customNames(shadow, multi)
        return r.optJSONArray("functions").orEmpty().filter { it.optString("type").equals("Boolean", true) }.map {
            val code = it.getString("code")
            TuyaSwitch(code, switchName(code, custom[code], it.optString("name")), custom[code] != null)
        }
    }

    private fun JSONArray?.orEmpty(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    companion object {
        const val RETRIES = 4
        val RETRY_WAIT_MS = longArrayOf(2_000, 5_000, 12_000)

        /**
         * Custom channel names by code. [shadow]: result of shadow/properties
         * ({"properties":[{"code","custom_name"}]}). [multi]: result of multiple-names
         * ([{"identifier","name"}]). Shadow wins. Blank names and "main" are skipped.
         */
        fun customNames(shadow: Any?, multi: Any?): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            (multi as? JSONArray)?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val id = o.optString("identifier"); val n = o.optString("name").trim()
                    if (id.isNotBlank() && id != "main" && n.isNotBlank()) out[id] = n
                }
            }
            (shadow as? JSONObject)?.optJSONArray("properties")?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val n = if (o.isNull("custom_name")) "" else o.optString("custom_name").trim()
                    if (n.isNotBlank()) out[o.optString("code")] = n
                }
            }
            return out
        }

        /**
         * Switch name to keep in a rule: the channel name when the device has a custom name or
         * several switches; empty for a one-switch device (the device name is enough).
         */
        fun ruleSwitchName(list: List<TuyaSwitch>, code: String): String {
            val sw = list.firstOrNull { it.code == code }
            return when {
                sw == null -> if (list.isEmpty()) switchName(code.trim(), null, null) else ""
                sw.custom || list.size > 1 -> sw.name
                else -> ""
            }
        }

        /** "switch_1" -> "Switch 1" when Tuya has no better name. */
        fun switchName(code: String, custom: String?, functionName: String?): String =
            custom?.takeIf { it.isNotBlank() } ?: functionName?.takeIf { it.isNotBlank() }
                ?: code.split('_').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

        fun explain(code: Int, msg: String): String = when (code) {
            1004 -> "Wrong Access Secret (sign invalid)"
            2009 -> "Wrong Access ID"
            1106 -> "No permission. Link your Smart Life account to the cloud project, and check the data center."
            2001 -> "Device is offline"
            2008 -> "Command not supported by this device"
            else -> "Tuya error $code: $msg"
        }
    }
}
