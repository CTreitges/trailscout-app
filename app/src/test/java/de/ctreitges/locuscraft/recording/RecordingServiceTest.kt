package de.ctreitges.locuscraft.recording

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.TrackDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/**
 * Dienst mit echter Datenbank und Vorbestand (TF-REC, Befunde V1, M1, V13, S5): verweigerter Neustart → laute
 * Benachrichtigung und „unterbrochen“ in der DB; Öffnen der App → läuft weiter, neuer Abschnitt, Lücke gemeldet.
 * Gespeicherte Tracks und vorhandene Punkte bleiben, wie sie sind.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RecordingServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val locationManager = app.getSystemService(LocationManager::class.java)
    private val lastPoint = System.currentTimeMillis() - 30 * 60_000L
    private val started = lastPoint - 10 * 60_000L
    private lateinit var dao: TrackDao
    private var trackId = 0L
    private var savedId = 0L

    @Before
    fun recordingWithStock() {
        forgetDatabase()
        RecordingHub.clear()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        location(on = true)
        dao = AppDatabase.get(app).trackDao()
        runBlocking {
            savedId = dao.insertTrack(TrackEntity(name = "Gespeichert", startedAtMillis = 1_000, endedAtMillis = 9_000))
            dao.insertPoint(TrackPointEntity(trackId = savedId, lat = 50.1, lon = 7.1, timeMillis = 2_000, altitudeM = null, segment = 0))
            trackId = dao.insertTrack(RecordingRules.start(started, RecordingProfile.WALK, "Runde"))
            dao.insertPoint(TrackPointEntity(trackId = trackId, lat = 50.0, lon = 7.0, timeMillis = lastPoint, altitudeM = 300.0, segment = 0))
        }
    }

    @After
    fun cleanup() {
        RecordingHub.clear()
        AppDatabase.get(app).close()
        forgetDatabase()
        app.deleteDatabase(AppDatabase.NAME)
    }

    /** Eine Datenbank je Prozess: Jeder Test beginnt wie ein neuer Prozess. */
    private fun forgetDatabase() {
        AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    private fun location(on: Boolean) {
        shadowOf(locationManager).setLocationEnabled(on)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, on)
    }

    private fun service(): ServiceController<RecordingService> = Robolectric.buildService(
        RecordingService::class.java,
        Intent(app, RecordingService::class.java).setAction(RecordingService.ACTION_RESTORE),
    ).create()

    private fun track(): TrackEntity = runBlocking { dao.activeTrack()!! }

    /** Room antwortet aus eigenen Threads: Haupt-Thread weiterlaufen lassen, bis [done] gilt. */
    private fun await(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!done()) {
            assertTrue("Zeit um: $what", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun notification(id: Int) = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(id)

    private fun interrupted() = notification(RecordingNotification.INTERRUPTED_ID)

    @Test
    fun refusedRestartIsLoudAndOpeningTheAppContinues() {
        val refused = service()
        shadowOf(refused.get()).setThrowInStartForeground(IllegalStateException("aus dem Hintergrund nicht erlaubt"))
        refused.startCommand(0, 1)
        await("Unterbrechung gemeldet") { interrupted() != null }
        refused.destroy()
        assertEquals(TrackState.PAUSED, track().state)
        assertEquals(lastPoint, RecordingRules.interruptedSince(track()))
        assertEquals(RecordingNotification.INTERRUPTED_CHANNEL_ID, interrupted().channelId)

        val reopened = service().startCommand(0, 2)
        await("Lücke gemeldet") { RecordingHub.status.value.gap != null }
        assertEquals(TrackState.RECORDING, track().state)
        assertEquals(lastPoint, RecordingHub.status.value.gap!!.fromMillis)
        assertNull(interrupted())
        val last = runBlocking { dao.lastPoint(trackId)!! }
        assertEquals(1, RecordingRules.restore(track(), last).segment)
        reopened.destroy()

        // Vorbestand unverändert: gespeicherter Track, sein Punkt und der Punkt vor der Lücke.
        val library = AppDatabase.get(app).libraryDao()
        runBlocking {
            assertEquals(TrackEntity(savedId, "Gespeichert", 1_000, endedAtMillis = 9_000), library.track(savedId))
            assertEquals(1, library.trackPoints(savedId).size)
            assertEquals(1, library.trackPoints(trackId).size)
        }
    }

    @Test
    fun ownPauseStaysPausedAfterReopening() {
        runBlocking { dao.updateTrack(RecordingRules.pause(track(), lastPoint)) }
        val paused = track()
        val service = service().startCommand(0, 1)
        val text = app.getString(R.string.recording_notification_paused)
        await("Pause angezeigt") {
            notification(RecordingNotification.ID)?.extras?.getCharSequence("android.text")?.toString() == text
        }
        assertEquals(paused, track())
        assertEquals(RecordingStatus(), RecordingHub.status.value)
        service.destroy()
    }

    @Test
    fun onlyApproximateLocationInterruptsInsteadOfRecordingNothing() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val service = service().startCommand(0, 1)
        await("Unterbrechung gemeldet") { interrupted() != null }
        assertEquals(lastPoint, RecordingRules.interruptedSince(track()))
        service.destroy()
    }

    @Test
    fun locationSwitchedOffAndOnReachesTheMap() {
        val service = service().startCommand(0, 1)
        await("läuft weiter") { RecordingHub.status.value.gap != null }
        assertNull(RecordingHub.status.value.problem)
        location(on = false)
        await("Standort aus gemeldet") { RecordingHub.status.value.problem == RecordingProblem.LOCATION_OFF }
        location(on = true)
        await("Standort wieder an") { RecordingHub.status.value.problem == null }
        service.destroy()
    }

    @Test
    fun failedWakeUpDoesNotStopARunningRecording() {
        val service = service().startCommand(0, 1)
        await("Dienst läuft") { RecordingHub.status.value.gap != null }
        RecordingHub.resumeFailed()
        assertNull(RecordingHub.status.value.problem)
        service.destroy()
        RecordingHub.resumeFailed()
        assertEquals(RecordingProblem.INTERRUPTED, RecordingHub.status.value.problem)
    }

    @Test
    fun databaseErrorOnRestoreIsReportedInsteadOfCrashing() {
        AppDatabase.get(app).close()
        val service = service().startCommand(0, 1)
        await("Fehler gemeldet") { RecordingHub.status.value.problem == RecordingProblem.STANDS }
        assertNotNull(interrupted())
        service.destroy()
    }

    @Test
    fun stopAfterProcessDeathDoesNotCountTheDeadTime() {
        // Der Dienst zeichnet nicht selbst auf (neuer Prozess), „Stopp“ kommt vor dem Fortsetzen an.
        val service = service()
        service.get().onStartCommand(Intent(app, RecordingService::class.java).setAction(RecordingService.ACTION_STOP), 0, 1)
        await("gestoppt") { track().state == TrackState.STOPPED }
        assertEquals(lastPoint - started, track().activeMillis)
        service.destroy()
    }
}
