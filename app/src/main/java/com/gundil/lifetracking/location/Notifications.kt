package com.gundil.lifetracking.location

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.gundil.lifetracking.MainActivity
import com.gundil.lifetracking.R

object Notifications {
    const val CHANNEL_SHARING = "sharing"
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_SOS = "sos"
    const val CHANNEL_CHAT = "chat"

    private val seen = SeenIds()

    /** Shows a notification once per [key] (alert or message id), from push or on-device. */
    fun showOnce(context: Context, key: String, title: String, text: String, sos: Boolean = false, channel: String? = null) {
        if (seen.firstTime(key)) show(context, key.hashCode(), title, text, sos, channel)
    }

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_SHARING, "Location sharing", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_ALERTS, "Place & battery alerts", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_SOS, "SOS emergencies", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_CHAT, "Circle chat", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun show(context: Context, id: Int, title: String, text: String, sos: Boolean = false, channel: String? = null) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) return
        val n = NotificationCompat.Builder(context, channel ?: if (sos) CHANNEL_SOS else CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (sos) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (sos) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }
}
