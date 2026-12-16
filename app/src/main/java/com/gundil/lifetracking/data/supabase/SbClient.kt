package com.gundil.lifetracking.data.supabase

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Error from Supabase, or a network error with [status] 0. */
class SbException(val status: Int, message: String) : Exception(message)

/**
 * Small Supabase client: Auth (GoTrue) and REST (PostgREST) over OkHttp.
 * [apiKey] is the project's publishable (or legacy anon) key. The session (access token,
 * refresh token, user) is kept in [prefs]; the access token lasts 1 hour and is renewed
 * 5 minutes before it ends.
 */
class SbClient(val baseUrl: String, val apiKey: String, private val prefs: SharedPreferences) {
    @Volatile var accessToken: String? = prefs.getString("access", null)
        private set
    @Volatile private var refreshToken: String? = prefs.getString("refresh", null)
    @Volatile private var expiresAt: Long = prefs.getLong("expires_at", 0L) // seconds
    @Volatile var user: JSONObject? = prefs.getString("user", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        private set
    private val refreshLock = Mutex()

    /** Called when the server ends the session (refresh token gone): the user is signed out. */
    var onSignedOut: () -> Unit = {}

    val userId: String? get() = user?.optString("id")?.takeIf { it.isNotEmpty() }

    fun saveSession(json: JSONObject) {
        accessToken = json.getString("access_token")
        refreshToken = json.optString("refresh_token").ifEmpty { refreshToken }
        expiresAt = json.optLong("expires_at").takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000 + json.optLong("expires_in", 3600))
        json.optJSONObject("user")?.let { user = it }
        prefs.edit().putString("access", accessToken).putString("refresh", refreshToken).putLong("expires_at", expiresAt)
            .putString("user", user?.toString()).apply()
    }

    fun saveUser(u: JSONObject) {
        user = u
        prefs.edit().putString("user", u.toString()).apply()
    }

    fun clear() {
        accessToken = null; refreshToken = null; expiresAt = 0; user = null
        prefs.edit().clear().apply()
    }

    /** A valid access token, renewed when it ends within 5 minutes. Null when signed out. */
    suspend fun freshToken(): String? {
        if (accessToken == null) return null
        if (expiresAt - System.currentTimeMillis() / 1000 > 300) return accessToken
        return refreshLock.withLock {
            if (expiresAt - System.currentTimeMillis() / 1000 > 300) return@withLock accessToken
            val rt = refreshToken ?: return@withLock accessToken
            try {
                val res = call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", rt), auth = false)
                saveSession(JSONObject(res))
            } catch (e: SbException) {
                // 400/401: refresh token used up or revoked. Network errors keep the old token.
                if (e.status in 400..499) { clear(); onSignedOut(); throw SbException(401, "Signed out by the server. Sign in again.") }
            }
            accessToken
        }
    }

    /** Sends a request. [body] is a JSONObject, a JSONArray or null. Returns the response text. */
    suspend fun call(method: String, path: String, body: Any? = null, prefer: String? = null, auth: Boolean = true): String {
        val token = if (auth) freshToken() else null
        return withContext(Dispatchers.IO) {
            val b = Request.Builder().url(baseUrl + path).header("apikey", apiKey).header("Accept", "application/json")
            if (token != null) b.header("Authorization", "Bearer $token")
            if (prefer != null) b.header("Prefer", prefer)
            val rb = body?.toString()?.toRequestBody(JSON)
            b.method(method, rb ?: if (method == "POST" || method == "PATCH" || method == "PUT") "".toRequestBody(JSON) else null)
            try {
                http.newCall(b.build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw SbException(r.code, errorText(r.code, text))
                    text
                }
            } catch (e: IOException) {
                throw SbException(0, "Cannot reach Supabase at $baseUrl. Check the internet connection. (${e.javaClass.simpleName})")
            }
        }
    }

    /** GET of REST rows, e.g. rows("members?circle_id=eq.X&order=name"). */
    suspend fun rows(query: String): List<JSONObject> = parseRows(call("GET", "/rest/v1/$query"))

    /** Calls a database function. Returns its JSON text. */
    suspend fun rpc(name: String, args: JSONObject): String = call("POST", "/rest/v1/rpc/$name", args)

    companion object {
        private val JSON = "application/json".toMediaType()

        /** One client for the app: shares connections and threads with the realtime socket. */
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS).build()
        }

        fun parseRows(text: String): List<JSONObject> {
            if (text.isBlank()) return emptyList()
            val a = JSONArray(text)
            return (0 until a.length()).map { a.getJSONObject(it) }
        }

        /** Short message for the user from a Supabase error body (Auth or REST). */
        fun errorText(code: Int, body: String): String {
            val j = runCatching { JSONObject(body) }.getOrNull()
            fun s(k: String) = j?.optString(k)?.takeIf { it.isNotEmpty() && it != "null" }
            val errorCode = s("error_code") ?: s("error") ?: s("code")
            val msg = s("msg") ?: s("error_description") ?: s("message")
            return when {
                errorCode == "invalid_credentials" || errorCode == "invalid_grant" && msg?.contains("credentials", true) == true -> "Wrong email or password."
                errorCode == "user_already_exists" || errorCode == "email_exists" -> "This email already has an account."
                errorCode == "email_not_confirmed" -> "Confirm your email first (link in the email from Supabase), then sign in."
                errorCode == "weak_password" -> "Password: ${msg ?: "too weak"}"
                errorCode == "PGRST301" || errorCode == "bad_jwt" || code == 401 && msg?.contains("JWT", true) == true -> "Signed out by the server. Sign in again."
                code == 401 && msg?.contains("API key", true) == true -> "The API key is wrong."
                code == 404 && errorCode == "PGRST202" -> "The Gundil tables are missing. Run server/supabase/gundil.sql in the Supabase SQL Editor."
                errorCode == "42501" -> "Not allowed."
                msg != null -> msg
                else -> "Server error $code"
            }
        }
    }
}
