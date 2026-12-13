package com.gundil.lifetracking.smarthome

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.gundil.lifetracking.R
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.location.Notifications
import com.gundil.lifetracking.location.SeenIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runs Smart Life rules when circle alerts arrive. LocationService calls [onAlerts] with every
 * alert list it sees, so this works on the free plan with the app in the background.
 */
object SmartHome {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seen = SeenIds()
    private val lock = Mutex()
    private var client: Pair<TuyaConfig, TuyaClient>? = null
    private val away = EdgeTracker()
    private var allAway: MutableStateFlow<Set<String>>? = null

    /** Circles that have an enabled "All away" rule. LocationService watches members only for these. */
    @Synchronized
    fun allAwayCircles(context: Context): StateFlow<Set<String>> =
        allAway ?: MutableStateFlow(circlesOf(SmartHomeStore(context).rules)).also { allAway = it }

    /** Called when rules are saved. */
    @Synchronized
    fun rulesChanged(rules: List<SmartRule>) { allAway?.value = circlesOf(rules) }

    private fun circlesOf(rules: List<SmartRule>) =
        rules.filter { it.enabled && it.trigger == RuleTrigger.ALL_AWAY }.map { it.circleId }.toSet()

    fun onAlerts(context: Context, circleId: String, alerts: List<Alert>) {
        val store = SmartHomeStore(context)
        if (store.config == null) return
        val rules = store.rules.filter { it.enabled && it.circleId == circleId }
        if (rules.isEmpty()) return
        val now = System.currentTimeMillis()
        alerts.forEach { alert ->
            rules.forEach { rule ->
                if (RuleMatcher.matches(rule, circleId, alert, now, store.lastRunAt(rule.id)) && seen.firstTime("${rule.id}/${alert.id}")) {
                    store.markRun(rule.id, now)
                    val why = alert.message
                    if (rule.ask) askFirst(context, rule, why) else scope.launch { run(context, rule, why) }
                }
            }
        }
    }

    /**
     * ALL_AWAY rules: runs once when the chosen members go from "someone at the place" to
     * "all away". Called with every member location update.
     */
    fun onMembers(context: Context, circleId: String, places: List<Place>, members: List<Member>) {
        val store = SmartHomeStore(context)
        if (store.config == null) return
        val now = System.currentTimeMillis()
        store.rules.filter { it.circleId == circleId && it.trigger == RuleTrigger.ALL_AWAY }.forEach { rule ->
            val place = places.firstOrNull { it.id == rule.placeId }
            if (!rule.enabled || place == null) { away.forget(rule.id); return@forEach }
            val allAway = Presence.allAway(rule, place, members, now)
            if (away.turnedTrue(rule.id, allAway) && now - store.lastRunAt(rule.id) >= RuleMatcher.COOLDOWN_MS) {
                store.markRun(rule.id, now)
                val why = rule.summary
                if (rule.ask) askFirst(context, rule, why) else scope.launch { run(context, rule, why) }
            }
        }
    }

    /** Runs [rule]'s action now and shows the result. Used by rules, the Run button and Test. */
    suspend fun run(context: Context, rule: SmartRule, why: String): Result<Unit> = lock.withLock { withContext(Dispatchers.IO) {
        // Network calls must not run on the main thread ("Test now" is called from the screen).
        val store = SmartHomeStore(context.applicationContext)
        val result = runCatching {
            val cfg = store.config ?: error("Smart Life is not connected")
            val c = client?.takeIf { it.first == cfg }?.second ?: cfg.client().also { client = cfg to it }
            when (rule.action.kind) {
                ActionKind.SCENE -> c.runScene(cfg.homeId, rule.action.targetId)
                ActionKind.SWITCH -> c.sendCommand(rule.action.targetId, rule.action.code, rule.action.value)
            }
        }
        val time = SimpleDateFormat("d MMM HH:mm:ss", Locale.getDefault()).format(Date())
        val line = result.fold({ "$time ✓ ${rule.action.label} · $why" }, { "$time ✗ ${rule.action.label} · ${errorText(it)}" })
        store.log = listOf(line) + store.log
        Notifications.show(context, rule.id.hashCode(), if (result.isSuccess) "Smart Life: done" else "Smart Life: failed",
            if (result.isSuccess) "${rule.action.label}. $why" else "${rule.action.label}: ${result.exceptionOrNull()?.let(::errorText)}")
        result
    } }

    /** Readable error: some Android errors have no message, so show the type then. */
    fun errorText(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "No internet or DNS (could not find the Tuya server)"
        is java.net.SocketTimeoutException -> "Tuya server did not answer in time"
        else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    private fun askFirst(context: Context, rule: SmartRule, why: String) {
        val intent = Intent(context, SmartActionReceiver::class.java)
            .putExtra(SmartActionReceiver.EXTRA_RULE, rule.id).putExtra(SmartActionReceiver.EXTRA_WHY, why)
        val pi = PendingIntent.getBroadcast(context, rule.id.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, Notifications.CHANNEL_SOS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(why)
            .setContentText(rule.action.label + "?")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "Run", pi)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(RuleMatcher.COOLDOWN_MS)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(rule.id.hashCode(), n) }
    }

    /** Called by the notification's Run button. */
    fun runById(context: Context, ruleId: String, why: String, done: () -> Unit) {
        val rule = SmartHomeStore(context).rules.firstOrNull { it.id == ruleId } ?: return done()
        scope.launch { try { run(context, rule, why) } finally { done() } }
    }
}
