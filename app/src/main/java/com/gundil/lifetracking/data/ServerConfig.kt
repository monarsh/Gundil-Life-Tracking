package com.gundil.lifetracking.data

import android.content.Context

/** Which backend the app uses. Read once at app start ([ServiceLocator]); a change restarts the app. */
enum class Backend { FIREBASE, POCKETBASE }

class ServerConfig(context: Context) {
    private val prefs = context.getSharedPreferences("gundil_server", Context.MODE_PRIVATE)

    var backend: Backend
        get() = runCatching { Backend.valueOf(prefs.getString("backend", null)!!) }.getOrDefault(Backend.FIREBASE)
        set(v) { prefs.edit().putString("backend", v.name).commit() }

    /** PocketBase address, e.g. https://gundil.tail1234.ts.net */
    var url: String
        get() = prefs.getString("url", "") ?: ""
        set(v) { prefs.edit().putString("url", v).commit() }

    companion object {
        /**
         * Cleans and checks a PocketBase address. Returns the address without a trailing slash,
         * or throws with a message for the user. Plain http is allowed only for Tailscale
         * addresses (100.64.0.0/10 or *.ts.net): Tailscale encrypts that traffic.
         */
        fun normalizeUrl(input: String): String {
            var u = input.trim().trimEnd('/')
            require(u.isNotEmpty()) { "Enter the server address." }
            if (!u.contains("://")) u = "https://$u"
            val uri = runCatching { java.net.URI(u) }.getOrNull()
            val host = uri?.host
            require(uri != null && host != null && (uri.scheme == "https" || uri.scheme == "http")) { "Address is not valid." }
            require(uri.path.isNullOrEmpty()) { "Enter only the address, without a path." }
            if (uri.scheme == "http") require(isTailscaleHost(host)) {
                "Use https, or a Tailscale address (100.x.y.z or name.ts.net). Plain http on other networks is not safe."
            }
            return u
        }

        fun isTailscaleHost(host: String): Boolean {
            if (host.endsWith(".ts.net")) return true
            val p = host.split('.').map { it.toIntOrNull() ?: return false }
            return p.size == 4 && p[0] == 100 && p[1] in 64..127 && p.all { it in 0..255 }
        }
    }
}
