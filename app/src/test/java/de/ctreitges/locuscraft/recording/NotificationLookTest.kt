package de.ctreitges.locuscraft.recording

import android.app.NotificationManager
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Benachrichtigung: eigenes Small-Icon (Silhouette), Akzent Türkis (ts_primary), während der Aufnahme Aufnahme-Rot. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NotificationLookTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val notifications = RecordingNotification(context)

    @Test
    fun recordingUsesOwnIconAndRecordingColor() {
        val n = notifications.recording(activeMillis = 1_000, nowMillis = 10_000)
        assertEquals(R.drawable.ic_stat_trailscout, n.smallIcon.resId)
        assertEquals(ContextCompat.getColor(context, R.color.ts_recording), n.color)
    }

    @Test
    fun problemDuringRecordingStaysRecordingRed() {
        // Review PR #18: GPS weg während der Aufnahme → Akzent sprang auf ts_primary, als wäre die Aufnahme beendet.
        val n = notifications.problem(R.string.recording_waiting_gps)
        assertEquals(ContextCompat.getColor(context, R.color.ts_recording), n.color)
    }

    @Test
    fun pausedAndStartingUsePrimary() {
        val primary = ContextCompat.getColor(context, R.color.ts_primary)
        listOf(notifications.paused(), notifications.starting()).forEach { n ->
            assertEquals(R.drawable.ic_stat_trailscout, n.smallIcon.resId)
            assertEquals(primary, n.color)
        }
    }

    /** Befund V1: Der Hinweis auf eine stehende Aufzeichnung kam auf dem leisen Kanal, ohne Ton und Vibration. */
    @Test
    fun interruptedIsLoud() {
        notifications.showInterrupted()
        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = shadowOf(manager).getNotification(RecordingNotification.INTERRUPTED_ID)
        val channel = manager.getNotificationChannel(shown.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertTrue(channel.shouldVibrate())
        assertEquals("Aufzeichnung steht", shown.extras.getCharSequence("android.title").toString())
        assertEquals("Tippen zum Fortsetzen.", shown.extras.getCharSequence("android.text").toString())
    }
}
