package com.gundil.lifetracking.data.pocketbase

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap

/** A realtime event: [Reset] means "load the list again"; [Change] is one record change. */
sealed interface PbEvent {
    data object Reset : PbEvent
    data class Change(val action: String, val record: JSONObject) : PbEvent
}

/**
 * One PocketBase realtime (server-sent events) connection shared by all live lists.
 * Subscribes to whole collections; the server sends only records the user may read.
 * Reconnects with backoff. After each connect, every listener gets [PbEvent.Reset], so it
 * reloads and misses nothing while the connection was down.
 */
class PbRealtime(private val client: PbClient, private val scope: CoroutineScope) {
    private val listeners = ConcurrentHashMap<String, MutableSet<SendChannel<PbEvent>>>()
    private var job: Job? = null
    @Volatile private var conn: HttpURLConnection? = null
    @Volatile private var clientId: String? = null

    fun events(collection: String): Flow<PbEvent> = callbackFlow {
        listeners.getOrPut(collection) { ConcurrentHashMap.newKeySet() }.add(channel)
        trySend(PbEvent.Reset)
        topicsChanged()
        awaitClose {
            listeners[collection]?.remove(channel)
            topicsChanged()
        }
    }

    /** Tells listeners of [collection] to reload (for changes the server does not send, such as leaving). */
    fun reset(collection: String) { listeners[collection]?.forEach { it.trySend(PbEvent.Reset) } }

    /** Reconnects, for example after sign-in, so subscriptions use the new token. */
    @Synchronized fun restart() {
        stop()
        topicsChanged()
    }

    /**
     * Ends the stream. The close runs on a background thread: closing a connection that another
     * thread reads can block until the server ends the stream (up to 5 min).
     */
    private fun stop() {
        job?.cancel(); job = null
        clientId = null
        val c = conn ?: return
        conn = null
        scope.launch(Dispatchers.IO) { runCatching { c.disconnect() } }
    }

    private var stopJob: Job? = null

    private fun topics(): List<String> = listeners.filterValues { it.isNotEmpty() }.keys.sorted()

    @Synchronized private fun topicsChanged() {
        stopJob?.cancel(); stopJob = null
        if (client.token == null) { stop(); return }
        if (topics().isEmpty()) {
            // Screens often swap lists: wait a little before closing the stream.
            stopJob = scope.launch { delay(5_000); synchronized(this@PbRealtime) { if (topics().isEmpty()) stop() } }
            return
        }
        if (job?.isActive == true) {
            val id = clientId ?: return
            scope.launch(Dispatchers.IO) { runCatching { subscribe(id) } }
            return
        }
        job = scope.launch(Dispatchers.IO) { loop() }
    }

    private suspend fun loop() {
        var backoff = 1_000L
        while (scope.isActive && topics().isNotEmpty() && client.token != null) {
            val ok = runCatching { readStream { backoff = 1_000L } }.isSuccess
            clientId = null
            if (!scope.isActive) return
            delay(if (ok) 500 else backoff)
            if (!ok) backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }

    /** Reads the event stream until it closes. Calls [onConnected] after a working connect. */
    private fun readStream(onConnected: () -> Unit) {
        val c = client.open("/api/realtime")
        conn = c
        c.connectTimeout = 15_000
        c.readTimeout = 6 * 60_000 // the server closes idle streams after 5 min
        c.setRequestProperty("Accept", "text/event-stream")
        try {
            c.inputStream.bufferedReader().use { r ->
                var event = ""
                val data = StringBuilder()
                while (true) {
                    val line = r.readLine() ?: break
                    when {
                        line.startsWith("event:") -> event = line.substringAfter(':').trim()
                        line.startsWith("data:") -> data.append(line.substringAfter(':').trim())
                        line.isEmpty() -> {
                            if (event.isNotEmpty()) dispatch(event, data.toString(), onConnected)
                            event = ""; data.setLength(0)
                        }
                    }
                }
            }
        } finally {
            if (conn === c) conn = null
            runCatching { c.disconnect() }
        }
    }

    private fun dispatch(event: String, data: String, onConnected: () -> Unit) {
        val json = runCatching { JSONObject(data) }.getOrNull() ?: return
        if (event == "PB_CONNECT") {
            val id = json.optString("clientId")
            clientId = id
            subscribe(id)
            onConnected()
            listeners.values.forEach { set -> set.forEach { it.trySend(PbEvent.Reset) } }
            return
        }
        val record = json.optJSONObject("record") ?: return
        val collection = record.optString("collectionName").ifEmpty { event.substringBefore('/') }
        val change = PbEvent.Change(json.optString("action"), record)
        listeners[collection]?.forEach { it.trySend(change) }
    }

    private fun subscribe(id: String) {
        val body = JSONObject().put("clientId", id).put("subscriptions", JSONArray(topics()))
        client.request("POST", "/api/realtime", body)
    }
}
