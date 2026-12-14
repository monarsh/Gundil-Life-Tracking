package com.gundil.lifetracking.data.pocketbase

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Error from the PocketBase server, or a network error with [status] 0. */
class PbException(val status: Int, message: String) : Exception(message)

/**
 * Small PocketBase REST client on HttpURLConnection (no extra libraries).
 * Keeps the sign-in token and user record in [prefs].
 */
class PbClient(val baseUrl: String, private val prefs: SharedPreferences) {
    @Volatile var token: String? = prefs.getString("token", null)
        private set
    @Volatile var authRecord: JSONObject? = prefs.getString("record", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        private set
    private var tokenAt: Long = prefs.getLong("token_at", 0L)

    val userId: String? get() = authRecord?.optString("id")?.takeIf { it.isNotEmpty() }

    fun saveAuth(json: JSONObject) {
        token = json.getString("token")
        authRecord = json.getJSONObject("record")
        tokenAt = System.currentTimeMillis()
        prefs.edit().putString("token", token).putString("record", authRecord.toString()).putLong("token_at", tokenAt).apply()
    }

    fun updateRecord(record: JSONObject) {
        authRecord = record
        prefs.edit().putString("record", record.toString()).apply()
    }

    fun clearAuth() {
        token = null; authRecord = null; tokenAt = 0
        prefs.edit().remove("token").remove("record").remove("token_at").apply()
    }

    /** True when the token is older than a day: refresh it (tokens last 7 days by default). */
    val tokenOld: Boolean get() = token != null && System.currentTimeMillis() - tokenAt > 86_400_000L

    suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject? =
        withContext(Dispatchers.IO) { request(method, path, body) }

    /** Blocking request. Returns the JSON body, or null for an empty body (204). */
    fun request(method: String, path: String, body: JSONObject? = null): JSONObject? {
        val conn = open(path)
        try {
            setMethod(conn, method)
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            token?.let { conn.setRequestProperty("Authorization", it) }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code >= 400) throw PbException(code, errorText(code, text))
            return if (text.isBlank()) null else JSONObject(text)
        } catch (e: IOException) {
            throw PbException(0, "Cannot reach the server at $baseUrl. At home, check Wi-Fi; away, check that Tailscale is on. (${e.javaClass.simpleName})")
        } finally {
            conn.disconnect()
        }
    }

    fun open(path: String): HttpURLConnection = URL(baseUrl + path).openConnection() as HttpURLConnection

    /** All records of a list query (one page of up to [perPage]). */
    suspend fun list(collection: String, filter: String = "", sort: String = "", perPage: Int = 500): List<JSONObject> {
        val q = buildString {
            append("/api/collections/$collection/records?perPage=$perPage&skipTotal=1")
            if (filter.isNotEmpty()) append("&filter=").append(enc(filter))
            if (sort.isNotEmpty()) append("&sort=").append(enc(sort))
        }
        val items = call("GET", q)?.optJSONArray("items") ?: JSONArray()
        return (0 until items.length()).map { items.getJSONObject(it) }
    }

    companion object {
        /** Android supports PATCH; the desktop JVM (unit tests) does not, so set it directly there. */
        private fun setMethod(conn: HttpURLConnection, method: String) {
            try { conn.requestMethod = method } catch (e: java.net.ProtocolException) {
                HttpURLConnection::class.java.getDeclaredField("method").apply { isAccessible = true }.set(conn, method)
            }
        }

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

        /** Short message for the user from a PocketBase error body. */
        fun errorText(code: Int, body: String): String {
            val json = runCatching { JSONObject(body) }.getOrNull()
            val msg = json?.optString("message").orEmpty()
            val data = json?.optJSONObject("data")
            val field = data?.keys()?.asSequence()?.firstOrNull()
            val fieldMsg = field?.let { data.optJSONObject(it)?.optString("message") }
            return when {
                msg.startsWith("Failed to authenticate") -> "Wrong email or password."
                field == "email" && fieldMsg != null && fieldMsg.contains("unique", true) -> "This email already has an account."
                field == "password" && fieldMsg != null -> "Password: $fieldMsg"
                code == 401 -> "Signed out by the server. Sign in again."
                fieldMsg != null -> "$field: $fieldMsg"
                msg.isNotEmpty() -> msg
                else -> "Server error $code"
            }
        }
    }
}
