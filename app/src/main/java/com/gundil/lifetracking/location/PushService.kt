package com.gundil.lifetracking.location

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.PushTokens

/**
 * Receives data-only push messages sent by the `onAlertCreated` Cloud Function
 * and shows them as notifications, even when the app is closed.
 */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        if (PushTokens.firebaseActive(this)) PushTokens.save(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // A push from Firebase while another server is in use is stale: ignore it.
        if (!PushTokens.firebaseActive(this)) return
        val d = message.data
        val type = d["type"] ?: AlertType.INFO.name
        val title = d["title"] ?: getString(com.gundil.lifetracking.R.string.app_name)
        val body = d["body"] ?: return
        val key = d["alertId"] ?: System.currentTimeMillis().toString()
        val channel = if (type == "CHAT") Notifications.CHANNEL_CHAT else null
        Notifications.showOnce(this, key, title, body, sos = type == AlertType.SOS.name, channel = channel)
    }
}
