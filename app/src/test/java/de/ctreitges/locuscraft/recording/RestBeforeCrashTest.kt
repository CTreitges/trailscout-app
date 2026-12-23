package de.ctreitges.locuscraft.recording

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.ui.RecordingUi
import de.ctreitges.locuscraft.ui.recordingUi
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/**
 * Der echte Dienst stürzt nach einer Rast ab (F19). Der Merker liegt als Text auf dem Handy, deshalb schreiben und lesen
 * ihn die Tests auch so. Die Systemuhr läuft echt, die Uhr des Haupt-Threads stellt [pass] vor.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RestBeforeCrashTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val locationManager = app.getSystemService(LocationManager::class.java)
    private val markFile = File(app.noBackupFilesDir, "recording-alive.txt")
    private val minute = 60_000L
    private val now = System.currentTimeMillis()
    private val started = now - 40 * minute
    private val db = FakeTrackDb()
    private val dao = db.trackDao()
    private var trackId = 0L
    private var starts = 0

    @Before
    fun setUp() {
        FakeTrackDb.use(db)
        RecordingHub.clear()
        RecordingHub.serviceActive = false // bleibt stehen, wenn ein Test davor scheitert, und verfälscht sonst den nächsten
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(locationManager).setLocationEnabled(true)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        trackId = runBlocking { dao.insertTrack(RecordingRules.start(started, RecordingProfile.WALK, "Runde")) }
    }

    @After
    fun tearDown() {
        RecordingHub.clear()
        FakeTrackDb.use(null)
    }

    private fun point(atMillis: Long) = runBlocking {
        dao.insertPoint(TrackPointEntity(trackId = trackId, lat = 50.0, lon = 7.0, timeMillis = atMillis, altitudeM = null, segment = 0))
    }

    private fun track(): TrackEntity = runBlocking { dao.activeTrack()!! }

    private fun counted(atMillis: Long = System.currentTimeMillis()) = RecordingRules.activeMillis(track(), atMillis)

    private fun waitFor(done: () -> Boolean): Boolean {
        val end = System.nanoTime() + 3_000_000_000L
        while (!done() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return done()
    }

    private fun await(what: String, done: () -> Boolean) = assertTrue("Zeit um: $what", waitFor(done))

    private fun send(service: ServiceController<RecordingService>, action: String) {
        service.get().onStartCommand(Intent(app, RecordingService::class.java).setAction(action), 0, ++starts)
    }

    private fun create(): ServiceController<RecordingService> = Robolectric.buildService(RecordingService::class.java).create()

    /** Android startet den Dienst (neu); er zeichnet auf. */
    private fun running(): ServiceController<RecordingService> = create().also {
        send(it, RecordingService.ACTION_RESTORE)
        await("Dienst zeichnet auf") { RecordingHub.serviceActive }
    }

    /** Wie ein Absturz: Der Dienst ist weg, ohne etwas in die Datenbank zu schreiben. */
    private fun crash(service: ServiceController<RecordingService>) {
        val before = track()
        service.destroy()
        RecordingHub.clear()
        assertEquals(before, track())
    }

    /** [seconds] vergehen; mit [fix] kommt jede Sekunde eine Position [northM] weiter nördlich als die vorige. */
    private fun pass(seconds: Int, fix: Boolean = false, northM: Double = 0.0) = repeat(seconds) { n ->
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        if (fix) {
            shadowOf(locationManager).simulateLocation(Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 50.0 + (n + 1) * northM / 111_195.0
                longitude = 7.0
                accuracy = 5f
                time = now + (n + 1) * 1_000L
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            })
        }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }

    private fun mark(atMillis: Long, id: Long = trackId, section: Long = started) = markFile.writeText("$id $section $atMillis")

    // 1. Zeit bis zum Abbruch zählt mit

    @Test
    fun restCountsWhenTheAppCrashes() {
        point(now - 1_000)
        val first = running()
        point(now - 5 * minute) // Rast: Der letzte Punkt ist 5 min alt.
        pass(61) // kein GPS-Empfang, der Dienst lebt weiter
        waitFor { markFile.isFile }
        crash(first)

        val second = running()
        assertEquals("Minuten seit dem Start", 40.0, counted() / minute.toDouble(), 0.5)
        assertNull("keine Lücke zu melden", RecordingHub.status.value.gap)
        second.destroy()
    }

    // 2. Zeit ohne App zählt nicht, überall dieselbe Zeit

    @Test
    fun theGapStartsAtTheCrashNotAtTheLastPoint() {
        point(now - 25 * minute)
        mark(now - 20 * minute)
        val service = running()
        assertEquals(now - 20 * minute, RecordingHub.status.value.gap?.fromMillis)
        assertEquals(20 * minute, track().activeMillis)
        assertEquals("20 min ohne App zählen nicht", 20.0, counted() / minute.toDouble(), 0.5)
        service.destroy()
    }

    @Test
    fun shownPausedAndStoppedTimeAreTheSame() {
        point(now - 25 * minute)
        mark(now - 20 * minute)
        db.writeError = IllegalStateException("database or disk is full")
        val stands = create()
        send(stands, RecordingService.ACTION_RESTORE)
        await("steht") { RecordingHub.status.value.problem == RecordingProblem.STANDS }
        assertEquals(20 * minute, shownMillis())
        stands.destroy()

        // Der Dienst kommt gar nicht erst hoch: Die Karte liest den Merker selbst.
        RecordingHub.resumeFailed(runBlocking { AliveMarkFile.of(app).read() })
        assertEquals(20 * minute, shownMillis())

        db.writeError = null
        for ((action, state) in listOf(RecordingService.ACTION_PAUSE to TrackState.PAUSED, RecordingService.ACTION_STOP to TrackState.STOPPED)) {
            val before = track()
            val service = create()
            send(service, action)
            await(action) { track().state == state }
            assertEquals(action, 20 * minute, track().activeMillis)
            service.destroy()
            runBlocking { dao.updateTrack(before) }
        }
    }

    private fun shownMillis(): Long {
        val ui = recordingUi(track(), db.points.value, now, RecordingHub.status.value, precise = true, locationOn = true, freshFix = false)
        return (ui as RecordingUi.Active).values.durationMillis
    }

    @Test
    fun withoutPreciseLocationTheRecordingEndsAtTheCrash() {
        point(now - 25 * minute)
        mark(now - 20 * minute)
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val service = create()
        send(service, RecordingService.ACTION_RESTORE)
        await("unterbrochen") { track().state == TrackState.PAUSED }
        assertEquals(now - 20 * minute, RecordingRules.interruptedSince(track()))
        assertEquals(20 * minute, track().activeMillis)
        service.destroy()
    }

    // 3. Der Merker kann nichts verfälschen

    @Test
    fun aForeignDamagedOrFutureMarkCountsLikeNone() {
        point(now - 25 * minute)
        val before = track()
        val wrong = listOf<Pair<String, () -> Unit>>(
            "fehlt" to { markFile.delete() },
            "leer" to { markFile.writeText("") },
            "beschädigt" to { markFile.writeText("$trackId $started 17a") },
            "andere Aufzeichnung" to { mark(now - 20 * minute, id = trackId + 1) },
            "früherer Abschnitt" to { mark(now - 20 * minute, section = started - 60 * minute) },
            "Zukunft" to { mark(now + 60 * minute) },
        )
        for ((name, write) in wrong) {
            write()
            val service = running()
            assertEquals(name, now - 25 * minute, RecordingHub.status.value.gap?.fromMillis)
            assertEquals(name, 15 * minute, track().activeMillis)
            waitFor { markFile.isFile && markFile.readText().startsWith("$trackId ${track().resumedAtMillis} ") } // sein eigener Merker
            crash(service)
            runBlocking { dao.updateTrack(before) }
        }
    }

    @Test
    fun anOwnPauseStaysOut() {
        point(now - 1_000)
        val first = running()
        await("Merker geschrieben") { markFile.isFile }
        send(first, RecordingService.ACTION_PAUSE)
        await("Pause") { track().state == TrackState.PAUSED }
        val paused = track()
        pass(120, fix = true)
        crash(first)

        val second = create()
        send(second, RecordingService.ACTION_RESTORE)
        await("Pause angezeigt") { RecordingHub.serviceActive }
        assertEquals("Pause bleibt Pause", paused, track())
        second.destroy()
    }

    // 4. Kaum Aufwand, ein Fehler stört nicht

    @Test
    fun oneWritePerHalfMinuteAndNoneWhilePaused() {
        point(now - 1_000)
        val service = running()
        await("erster Merker") { markFile.isFile }
        markFile.delete()
        pass(25, fix = true)
        assertFalse("nach 25 s noch kein zweites Schreiben", waitForShort { markFile.exists() })
        pass(10, fix = true)
        await("zweiter Merker nach 30 s") { markFile.isFile }

        send(service, RecordingService.ACTION_PAUSE)
        await("Pause") { track().state == TrackState.PAUSED }
        markFile.delete()
        pass(120, fix = true)
        assertFalse("in der Pause kein Schreiben", waitForShort { markFile.exists() })

        assertTrue("kein Wecker", shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
        assertNull("kein WakeLock", ShadowPowerManager.getLatestWakeLock())
        service.destroy()
    }

    /** Bildschirm aus: Der Merker weckt das Handy nicht, die nächste Position bringt ihn mit. */
    @Test
    fun aSleepingPhoneMarksWithTheNextPosition() {
        point(now - 1_000)
        val service = running()
        await("erster Merker") { markFile.isFile }
        markFile.delete()
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(5))
        assertFalse("weckt nicht", waitForShort { markFile.exists() })
        pass(1, fix = true)
        await("Merker mit der Position") { markFile.isFile }
        service.destroy()
    }

    /** Lange genug für ein Schreiben im Hintergrund, das nicht kommen darf. */
    private fun waitForShort(done: () -> Boolean): Boolean {
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return done()
    }

    @Test
    fun aFailedWriteDoesNotDisturbTheRecording() {
        File(markFile.path + ".part/x").mkdirs() // hier kann keine Datei entstehen
        point(now - 1_000)
        val service = running()
        pass(70, fix = true, northM = 10.0)
        await("Punkte kommen weiter an") { db.points.value.size > 15 }
        assertFalse(markFile.exists())
        assertEquals(RecordingStatus(), RecordingHub.status.value)
        assertEquals(TrackState.RECORDING, track().state)
        service.destroy()
    }
}
