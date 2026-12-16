package com.gundil.lifetracking.data.supabase

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** A realtime event: [Reset] means "load the list again"; [Change] is one row change. */
sealed interface SbEvent {
    data object Reset : SbEvent
    /** [type] is INSERT, UPDATE or DELETE. [old] holds at least the primary key on DELETE. */
    data class Change(val type: String, val record: JSONObject, val old: JSONObject) : SbEvent
}

/**
 * One Supabase Realtime WebSocket (Phoenix protocol) shared by all live lists.
 * Each [events] call joins its own channel with one "postgres_changes" listener on one table
 * and one filter. Supabase checks the table rules for each row, so a member gets only rows of
 * their circles. Reconnects with backoff; after each join the listener gets [SbEvent.Reset].
 * Each row change sent to each listener counts as one Realtime message in Supabase's quota.
 */
class SbRealtime(private val client: SbClient, private val scope: CoroutineScope) {
    private class Sub(val table: String, val listens: List<Pair<String, String?>>, val channel: SendChannel<SbEvent>, val topic: String) {
        @Volatile var joinRef: String? = null
    }

    private val subs = ConcurrentHashMap<String, Sub>()
    private val refs = AtomicInteger(0)
    private val topics = AtomicInteger(0)
    @Volatile private var socket: WebSocket? = null
    @Volatile private var open = false
    private var heartbeat: Job? = null
    private var reconnect: Job? = null
    private var stopJob: Job? = null
    private var backoff = 1_000L
    @Volatile private var sentToken: String? = null

    /**
     * Row changes of [table]. [listens] pairs an event ("*", INSERT, UPDATE or DELETE) with a filter
     * such as "circle_id=eq.X" (or null). Supabase does not filter DELETE events (the old row holds
     * only the key), so a filtered "*" gets no deletes: add ("DELETE", null) for them.
     */
    fun events(table: String, listens: List<Pair<String, String?>>): Flow<SbEvent> = callbackFlow {
        val sub = Sub(table, listens, channel, "realtime:gundil-${topics.incrementAndGet()}")
        subs[sub.topic] = sub
        synchronized(this@SbRealtime) {
            stopJob?.cancel(); stopJob = null
            if (open) scope.launch { join(sub) } else connect()
        }
        awaitClose {
            subs.remove(sub.topic)
            if (open) push(sub.topic, "phx_leave", JSONObject())
            synchronized(this@SbRealtime) {
                if (subs.isEmpty()) {
                    // Screens often swap lists: wait a little before closing the socket.
                    stopJob?.cancel()
                    stopJob = scope.launch { delay(5_000); synchronized(this@SbRealtime) { if (subs.isEmpty()) close() } }
                }
            }
        }
    }

    /** Tells listeners of [table] to reload (after a change the server does not send to us). */
    fun reset(table: String) { subs.values.filter { it.table == table }.forEach { it.channel.trySend(SbEvent.Reset) } }

    /** Reconnects, for example after sign-in, so channels use the new token. */
    @Synchronized fun restart() {
        close()
        if (subs.isNotEmpty()) connect()
    }

    @Synchronized private fun connect() {
        if (socket != null || client.accessToken == null) return
        reconnect?.cancel(); reconnect = null
        val url = client.baseUrl.replaceFirst("http", "ws") + "/realtime/v1/websocket?apikey=${client.apiKey}&vsn=1.0.0"
        socket = SbClient.http.newWebSocket(Request.Builder().url(url).build(), Listener())
    }

    @Synchronized private fun close() {
        heartbeat?.cancel(); heartbeat = null
        reconnect?.cancel(); reconnect = null
        open = false
        socket?.close(1000, null)
        socket = null
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (webSocket !== socket) return
            open = true
            backoff = 1_000L
            heartbeat?.cancel()
            heartbeat = scope.launch {
                while (isActive) {
                    delay(25_000)
                    push("phoenix", "heartbeat", JSONObject())
                    refreshToken()
                }
            }
            scope.launch { subs.values.forEach { join(it) } }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket === socket) dispatch(text)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost(webSocket)
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(webSocket)
    }

    private fun lost(ws: WebSocket) {
        synchronized(this) {
            if (ws !== socket) return
            socket = null; open = false
            heartbeat?.cancel(); heartbeat = null
            if (subs.isEmpty()) return
            val wait = backoff
            backoff = (backoff * 2).coerceAtMost(30_000L)
            reconnect = scope.launch { delay(wait); connect() }
        }
    }

    private suspend fun join(sub: Sub) {
        val token = runCatching { client.freshToken() }.getOrNull() ?: return
        sentToken = token
        val changes = JSONArray()
        sub.listens.forEach { (kind, filter) ->
            val change = JSONObject().put("event", kind).put("schema", "public").put("table", sub.table)
            filter?.let { change.put("filter", it) }
            changes.put(change)
        }
        val config = JSONObject()
            .put("broadcast", JSONObject().put("self", false).put("ack", false))
            .put("presence", JSONObject().put("key", "").put("enabled", false))
            .put("postgres_changes", changes)
            .put("private", false)
        val ref = refs.incrementAndGet().toString()
        sub.joinRef = ref
        send(JSONObject().put("topic", sub.topic).put("event", "phx_join").put("ref", ref).put("join_ref", ref)
            .put("payload", JSONObject().put("config", config).put("access_token", token)))
    }

    /** Sends a renewed access token to all channels, so they stay open past the token's hour. */
    private suspend fun refreshToken() {
        val token = runCatching { client.freshToken() }.getOrNull() ?: return
        if (token == sentToken) return
        sentToken = token
        subs.values.forEach { push(it.topic, "access_token", JSONObject().put("access_token", token)) }
    }

    private fun push(topic: String, event: String, payload: JSONObject) {
        send(JSONObject().put("topic", topic).put("event", event).put("payload", payload).put("ref", refs.incrementAndGet().toString()))
    }

    private fun send(json: JSONObject) { socket?.send(json.toString()) }

    private fun dispatch(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        val sub = subs[json.optString("topic")] ?: return
        val payload = json.optJSONObject("payload") ?: JSONObject()
        when (json.optString("event")) {
            "phx_reply" -> if (json.optString("ref") == sub.joinRef) {
                if (payload.optString("status") == "ok") sub.channel.trySend(SbEvent.Reset) else rejoinLater(sub)
            }
            // "Subscribed to PostgreSQL": changes flow from now on, so load again to miss nothing.
            "system" -> if (payload.optString("status") == "ok") sub.channel.trySend(SbEvent.Reset)
                else if (payload.optString("status") == "error") rejoinLater(sub)
            "postgres_changes" -> {
                val d = payload.optJSONObject("data") ?: return
                sub.channel.trySend(SbEvent.Change(d.optString("type"), d.optJSONObject("record") ?: JSONObject(), d.optJSONObject("old_record") ?: JSONObject()))
            }
            "phx_error", "phx_close" -> rejoinLater(sub)
        }
    }

    private fun rejoinLater(sub: Sub) {
        sub.joinRef = null
        scope.launch { delay(5_000); if (open && subs[sub.topic] === sub) join(sub) }
    }
}
