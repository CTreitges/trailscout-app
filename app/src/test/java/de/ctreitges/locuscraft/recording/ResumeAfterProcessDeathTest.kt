package de.ctreitges.locuscraft.recording

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import android.content.Context

/**
 * Fortsetzen nach Prozessende mit echter Datenbankdatei: Aufzeichnung schreiben, Datenbank schließen (= Prozess weg),
 * neu öffnen und genau so weitermachen, wie es der Dienst nach START_STICKY tut — keine Punkte verloren, gleiche
 * Bewegungszeit, Filter misst gegen den letzten gespeicherten Punkt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ResumeAfterProcessDeathTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "resume-test.db"
    private val t0 = 1_700_000_000_000L

    // 0,00001° Breite ≈ 1,11 m
    private fun sample(northM: Double, timeMs: Long) = Sample(50.0 + northM / 111_195.0, 7.0, timeMs, 5f)

    @After
    fun cleanup() {
        context.deleteDatabase(name)
    }

    @Test
    fun recordingSurvivesProcessDeath() = runTest {
        // Vor dem Prozessende: Start, drei Punkte im Abstand von 10 m / 5 s
        val first = AppDatabase.build(context, name)
        val dao1 = first.trackDao()
        val started = RecordingRules.start(t0, RecordingProfile.WALK, "Test")
        val id = dao1.insertTrack(started)
        var state = RecordingRules.restore(started.copy(id = id), null)
        for (i in 0..2) {
            val s = sample(i * 10.0, t0 + i * 5_000L)
            assertTrue(PointFilter.accept(state.last, s, state.profile))
            dao1.insertPoint(RecordingRules.point(state, s))
            state = state.copy(last = s)
        }
        first.close()

        // Nach dem Neustart: alles aus der Datei
        val second = AppDatabase.build(context, name)
        val dao2 = second.trackDao()
        val lib2 = second.libraryDao() // Ordner und gespeicherte Tracks: nur LibraryDao (TrackDao ohne Doppel)
        val active = dao2.activeTrack()!!
        assertEquals(id, active.id)
        assertEquals(RestartAction.RESUME_RECORDING, RecordingRules.restartAction(active))
        assertEquals(3, lib2.trackPoints(id).size)
        // Bewegungszeit läuft über das Prozessende weiter (kein Pausieren durch den Absturz)
        assertEquals(60_000L, RecordingRules.activeMillis(active, t0 + 60_000))

        val restored = RecordingRules.restore(active, dao2.lastPoint(id))
        assertEquals(0, restored.segment)
        // 3 m neben dem letzten Punkt: Filter misst gegen den gespeicherten Punkt → verworfen
        assertFalse(PointFilter.accept(restored.last, sample(23.0, t0 + 60_000), restored.profile))
        val next = sample(30.0, t0 + 60_000)
        assertTrue(PointFilter.accept(restored.last, next, restored.profile))
        dao2.insertPoint(RecordingRules.point(restored, next))

        // Stopp und Speichern mit Ordner
        val stopped = RecordingRules.stop(active, t0 + 61_000)
        dao2.updateTrack(stopped)
        assertEquals(RestartAction.STOP_SERVICE, RecordingRules.restartAction(dao2.activeTrack()))
        val folderId = lib2.insertFolder(FolderEntity(name = "Eifel"))
        assertEquals(-1L, lib2.insertFolder(FolderEntity(name = "Eifel"))) // Ordnername eindeutig
        assertEquals(folderId, lib2.folderId("Eifel"))
        assertEquals("Groß-/Kleinschreibung egal", folderId, lib2.folderId("eifel"))
        dao2.updateTrack(RecordingRules.save(stopped, RecordingRules.saveForm(stopped, "Eifel"), folderId))
        assertNull(dao2.activeTrack())
        val saved = lib2.track(id)!!
        assertEquals(TrackState.SAVED, saved.state)
        assertEquals(folderId, saved.folderId)
        assertEquals(61_000L, saved.activeMillis)
        assertEquals(4, lib2.trackPoints(id).size)
        second.close()
    }
}
