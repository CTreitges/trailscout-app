package de.ctreitges.locuscraft.guide

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.RecordingNotification

/**
 * Benachrichtigung des Navigationsdienstes: nächste Abbiegung bzw. Warnung und Rest, Knopf „Beenden“. Eigener Kanal
 * neben der Aufzeichnung (beide können gleichzeitig laufen); leise, die Ansagen kommen über die Sprachausgabe.
 * Auf dem Sperrbildschirm sichtbar: sie enthält nur Richtung und Entfernung.
 */
class NavigationNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.nav_channel), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun build(title: String, text: String, warning: Boolean = false): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_trailscout)
            .setColor(ContextCompat.getColor(context, if (warning) R.color.ts_warning else R.color.ts_primary))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    REQUEST_OPEN,
                    RecordingNotification.openAppIntent(context),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .addAction(
                0,
                context.getString(R.string.nav_stop),
                PendingIntent.getService(
                    context,
                    REQUEST_STOP,
                    Intent(context, NavigationService::class.java).setAction(NavigationService.ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    fun update(notification: Notification) = manager.notify(ID, notification)

    companion object {
        const val ID = 3 // 1 und 2 gehören der Aufzeichnung
        private const val CHANNEL_ID = "navigation"
        private const val REQUEST_OPEN = 10
        private const val REQUEST_STOP = 11
    }
}
