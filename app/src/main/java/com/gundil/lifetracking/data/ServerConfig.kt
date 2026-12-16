package com.gundil.lifetracking.data

import android.content.Context

/** Which backend the app uses. Read once at app start ([ServiceLocator]); a change restarts the app. */
enum class Backend { FIREBASE, POCKETBASE, SUPABASE }

class ServerConfig(context: Context) {
    private val prefs = context.getSharedPreferences("gundil_server", Context.MODE_PRIVATE)

    var backend: Backend
        get() = runCatching { Backend.valueOf(prefs.getString("backend", null)!!) }.getOrDefault(Backend.FIREBASE)
        set(v) { prefs.edit().putString("backend", v.name).commit() }

    /** PocketBase address, e.g. http://192.168.1.10:8090 */
    var url: String
        get() = prefs.getString("url", "") ?: ""
        set(v) { prefs.edit().putString("url", v).commit() }

    /** Supabase project URL, e.g. https://abcdefgh.supabase.co */
    var supabaseUrl: String
        get() = prefs.getString("supabase_url", "") ?: ""
        set(v) { prefs.edit().putString("supabase_url", v).commit() }

    /** Supabase publishable (or legacy anon) key. Public by design: the table rules protect the data. */
    var supabaseKey: String
        get() = prefs.getString("supabase_key", "") ?: ""
        set(v) { prefs.edit().putString("supabase_key", v).commit() }

    /** Short text for the Server button. */
    val label: String get() = when {
        backend == Backend.POCKETBASE && url.isNotBlank() -> "Server: $url"
        backend == Backend.SUPABASE && supabaseUrl.isNotBlank() -> "Server: Supabase (${supabaseUrl.substringAfter("://")})"
        else -> "Server: Firebase"
    }

    companion object {
        /**
         * Cleans and checks a PocketBase address. Returns the address without a trailing slash,
         * or throws with a message for the user. Plain http is allowed only for private
         * addresses (home LAN, reached at home or through a Tailscale subnet router), never for
         * internet servers.
         */
        fun normalizeUrl(input: String): String {
            var u = input.trim().trimEnd('/')
            require(u.isNotEmpty()) { "Enter the server address." }
            if (!u.contains("://")) u = "https://$u"
            val uri = runCatching { java.net.URI(u) }.getOrNull()
            val host = uri?.host
            require(uri != null && host != null && (uri.scheme == "https" || uri.scheme == "http")) { "Address is not valid." }
            require(uri.path.isNullOrEmpty()) { "Enter only the address, without a path." }
            if (uri.scheme == "http") require(isPrivateHost(host)) {
                "Plain http works only for a LAN address (192.168.x.x, 10.x.x.x, 172.16-31.x.x) or Tailscale. Use https for internet servers."
            }
            return u
        }

        /** Checks a Supabase key: a publishable key (sb_publishable_...) or a legacy anon key (a JWT). Never the secret key. */
        fun normalizeKey(input: String): String {
            val k = input.trim()
            require(k.isNotEmpty()) { "Enter the publishable key (Project Settings > API Keys)." }
            require(!k.startsWith("sb_secret_")) { "This is the secret key. Use the publishable key: the app is public, the secret key is not." }
            require(k.startsWith("sb_publishable_") || k.count { it == '.' } == 2) { "Key is not valid. Copy the publishable key (sb_publishable_...)." }
            if (k.count { it == '.' } == 2) {
                val payload = runCatching {
                    String(java.util.Base64.getUrlDecoder().decode(k.split('.')[1].padEnd((k.split('.')[1].length + 3) / 4 * 4, '=')))
                }.getOrDefault("")
                require(!payload.contains("service_role")) { "This is the service_role key. Use the anon or publishable key." }
            }
            return k
        }

        /** LAN or Tailscale address: 10/8, 172.16/12, 192.168/16, 100.64/10, or a .ts.net, .lan, .local or .home.arpa name. */
        fun isPrivateHost(host: String): Boolean {
            val h = host.lowercase()
            if (listOf(".ts.net", ".lan", ".local", ".home.arpa").any { h.endsWith(it) }) return true
            val p = h.split('.').map { it.toIntOrNull() ?: return false }
            if (p.size != 4 || p.any { it !in 0..255 }) return false
            return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) ||
                (p[0] == 100 && p[1] in 64..127)
        }
    }
}
