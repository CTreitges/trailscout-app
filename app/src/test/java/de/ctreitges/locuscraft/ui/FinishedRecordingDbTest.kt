package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** [RoomFinishedRecordings] auf der echten Datenbank mit Vorbestand: Nur die eine Aufzeichnung ändert sich. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class FinishedRecordingDbTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "finished-test.db")
    private val dao = db.trackDao()
    private val lib = db.libraryDao()
    private val store = RoomFinishedRecordings(dao, lib, "Meine Tracks")

    @After
    fun close() {
        db.close()
        context.deleteDatabase("finished-test.db")
    }

    @Test
    fun saveContinueSaveAndDiscardKeepEverythingElse() = runBlocking {
        val oldId = lib.insertTrack(TrackEntity(name = "Alt", startedAtMillis = 0, folderId = lib.folderFor("Eifel"), activeMillis = 5))
        dao.insertPoint(TrackPointEntity(trackId = oldId, lat = 50.3, lon = 6.9, timeMillis = 1, altitudeM = null, segment = 0))
        val old = lib.track(oldId)
        val id = dao.insertTrack(TrackEntity(name = "Neu", startedAtMillis = 10, state = TrackState.STOPPED, activeMillis = 90, endedAtMillis = 100))
        dao.insertPoint(TrackPointEntity(trackId = id, lat = 50.4, lon = 6.9, timeMillis = 20, altitudeM = null, segment = 0))

        store.save(dao.activeTrack()!!)
        assertNull(dao.activeTrack())
        assertEquals("Ordner der letzten Aufzeichnung", "Eifel", lib.folder(lib.track(id)!!.folderId!!)?.name)
        assertEquals("Neu", store.saved(id).first()?.track?.name)

        assertTrue(store.reopen(id))
        assertEquals(TrackState.PAUSED, dao.activeTrack()?.state)
        assertNull(store.saved(id).first())
        assertFalse("nie zwei offene Aufzeichnungen", store.reopen(oldId))

        store.delete(lib.track(id)!!)
        assertNull(lib.track(id))
        assertEquals(old, lib.track(oldId))
        assertEquals(1, lib.trackPoints(oldId).size)
    }
}
