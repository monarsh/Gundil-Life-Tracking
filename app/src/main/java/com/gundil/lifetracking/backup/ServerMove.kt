package com.gundil.lifetracking.backup

import android.content.Context
import com.gundil.lifetracking.data.Repository
import org.json.JSONObject
import java.io.File

/**
 * "Move to new server": before a server switch, [save] keeps this phone's places, chat and
 * alerts (last 30 days) and settings in a private file. After the restart and sign-in on the
 * new server, [run] copies them into a circle there and points Smart Life rules at the new
 * places. Accounts and circles cannot move: each person signs up again and joins the circle.
 * The file stays in the app's private storage (it may hold Smart Life keys, as the phone does).
 */
object ServerMove {
    private fun file(context: Context) = File(context.filesDir, "server_move.json")

    /** What a saved move holds, for the question to the user. */
    data class Pending(val from: String, val savedAt: Long, val places: Int, val messages: Int, val alerts: Int)

    suspend fun save(context: Context, repo: Repository, from: String, now: Long = System.currentTimeMillis()) {
        val data = SettingsBackup.export(context, repo, includeKeys = true, now = now, withChat = true)
        file(context).writeText(JSONObject().put("from", from).put("savedAt", now).put("data", data).toString())
    }

    fun pending(context: Context): Pending? = runCatching {
        val f = file(context)
        if (!f.exists()) return null
        val j = JSONObject(f.readText())
        val circles = j.getJSONObject("data").optJSONArray("places")
        var places = 0; var messages = 0; var alerts = 0
        for (i in 0 until (circles?.length() ?: 0)) {
            val c = circles!!.getJSONObject(i)
            places += c.optJSONArray("places")?.length() ?: 0
            messages += c.optJSONArray("messages")?.length() ?: 0
            alerts += c.optJSONArray("alerts")?.length() ?: 0
        }
        Pending(j.optString("from"), j.optLong("savedAt"), places, messages, alerts)
    }.getOrNull()

    /** Copies the saved data into [circleId] (and same-name circles) on the current server, then deletes the file. */
    suspend fun run(context: Context, repo: Repository, circleId: String): SettingsBackup.Summary {
        val j = JSONObject(file(context).readText())
        val summary = SettingsBackup.import(context, repo, j.getJSONObject("data"), circleId)
        discard(context)
        return summary
    }

    fun discard(context: Context) { file(context).delete() }
}
