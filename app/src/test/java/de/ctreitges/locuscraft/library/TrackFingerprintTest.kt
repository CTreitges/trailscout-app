package de.ctreitges.locuscraft.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Fingerabdruck je Track für die Linien-Dateien (Todo 01a23666-ce34): Zahl der Punkte und letzte Punkt-Id. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TrackFingerprintTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "fingerprint-test.db")
    private val lib = db.libraryDao()

    @After
    fun close() {
        db.close()
        context.deleteDatabase("fingerprint-test.db")
    }

    private fun points(trackId: Long, n: Int) =
        (0 until n).map { TrackPointEntity(trackId = trackId, lat = 50.0, lon = 7.0, timeMillis = it.toLong(), altitudeM = null) }

    @Test
    fun countAndLastIdPerTrackWithPoints() = runBlocking {
        val a = lib.insertTrack(TrackEntity(name = "A", startedAtMillis = 1))
        val b = lib.insertTrack(TrackEntity(name = "B", startedAtMillis = 2))
        lib.insertTrack(TrackEntity(name = "leer", startedAtMillis = 3))
        lib.insertTrackPoints(points(a, 3))
        lib.insertTrackPoints(points(b, 2))
        val prints = lib.trackFingerprints().sortedBy { it.trackId }
        assertEquals(listOf(a to 3, b to 2), prints.map { it.trackId to it.points })
        assertEquals(listOf(3L, 5L), prints.map { it.lastPointId })
        // ein neuer Punkt ändert den Fingerabdruck
        lib.insertTrackPoints(points(a, 1))
        assertEquals(TrackFingerprint(a, 4, 6), lib.trackFingerprints().single { it.trackId == a })
    }
}
