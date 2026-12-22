package de.ctreitges.locuscraft.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.ctreitges.locuscraft.MainActivity
import de.ctreitges.locuscraft.R

/**
 * Benachrichtigung des Aufzeichnungsdienstes: Laufzeit als Stoppuhr, Knöpfe Pause/Weiter und Stopp. Small-Icon
 * ic_stat_trailscout (Silhouette), Akzent ts_primary, während der Aufnahme ts_recording (docs/design/ux-spec.md §5).
 */
class RecordingNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.recording_channel), NotificationManager.IMPORTANCE_LOW),
        )
        // Eigener, lauter Kanal: Eine stehende Aufzeichnung muss auch in der Hosentasche auffallen (Befund V1).
        manager.createNotificationChannel(
            NotificationChannel(INTERRUPTED_CHANNEL_ID, context.getString(R.string.rec_channel_interrupted), NotificationManager.IMPORTANCE_HIGH)
                .apply { enableVibration(true) },
        )
    }

    fun starting(): Notification = base(context.getString(R.string.recording_notification_starting)).build()

    /** [activeMillis] = bisherige Bewegungszeit; die Stoppuhr läuft ab dort selbst weiter (keine Updates nötig). */
    fun recording(activeMillis: Long, nowMillis: Long): Notification =
        base(context.getString(R.string.recording_notification_running))
            .setWhen(nowMillis - activeMillis)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setColor(ContextCompat.getColor(context, R.color.ts_recording))
            .addAction(0, context.getString(R.string.recording_pause), service(RecordingService.ACTION_PAUSE))
            .addAction(0, context.getString(R.string.recording_stop), service(RecordingService.ACTION_STOP))
            .build()

    /** [problemRes] = Hinweis, z. B. „Weiter“ ließ sich nicht speichern. */
    fun paused(problemRes: Int? = null): Notification = base(context.getString(problemRes ?: R.string.recording_notification_paused))
        .addAction(0, context.getString(R.string.recording_resume), service(RecordingService.ACTION_RESUME))
        .addAction(0, context.getString(R.string.recording_stop), service(RecordingService.ACTION_STOP))
        .build()

    /** Aufzeichnung läuft, aber mit Hinweis [textRes] (Schreibfehler, kein GPS). */
    fun problem(textRes: Int): Notification = base(context.getString(textRes))
        .setColor(ContextCompat.getColor(context, R.color.ts_recording))
        .addAction(0, context.getString(R.string.recording_pause), service(RecordingService.ACTION_PAUSE))
        .addAction(0, context.getString(R.string.recording_stop), service(RecordingService.ACTION_STOP))
        .build()

    /** Dienst durfte nach einem Prozessende nicht neu starten: Tippen öffnet die App, die setzt fort. */
    fun showInterrupted() = manager.notify(
        INTERRUPTED_ID,
        NotificationCompat.Builder(context, INTERRUPTED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_trailscout)
            .setColor(ContextCompat.getColor(context, R.color.ts_primary))
            .setContentTitle(context.getString(R.string.recording_notification_interrupted))
            .setContentText(context.getString(R.string.recording_notification_interrupted_hint))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setOnlyAlertOnce(true)
            .build(),
    )

    fun clearInterrupted() = manager.cancel(INTERRUPTED_ID)

    fun update(notification: Notification) = manager.notify(ID, notification)

    private fun base(text: String) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_trailscout)
        .setColor(ContextCompat.getColor(context, R.color.ts_primary))
        .setContentTitle(context.getString(R.string.recording_notification_title))
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)) // Hinweise sind länger als eine Zeile
        .setContentIntent(openApp())
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        openAppIntent(context),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun service(action: String): PendingIntent = PendingIntent.getService(
        context,
        action.hashCode(),
        Intent(context, RecordingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        /**
         * Tippen auf die Benachrichtigung: die vorhandene Karte nach vorn holen, Bildschirme darüber (Import) schließen —
         * wie „Zur Karte“. Nur SINGLE_TOP öffnete eine zweite Karte, wenn der Import-Bildschirm oben lag.
         */
        fun openAppIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        const val ID = 1
        internal const val INTERRUPTED_ID = 2
        private const val CHANNEL_ID = "recording"
        internal const val INTERRUPTED_CHANNEL_ID = "recording_interrupted"
    }
}
