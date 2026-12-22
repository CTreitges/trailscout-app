package de.ctreitges.locuscraft.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.minutes

/** Löschen mit Rückgängig und Ordner umbenennen: gleiche Fälle für die echte Datenbank und den Speicher-Nachbau. */
abstract class UndoDeleteCases {
    protected abstract val lib: LibraryDao

    private suspend fun trackWithPoints(name: String, folderId: Long?, count: Int, state: TrackState = TrackState.SAVED): Long {
        val id = lib.insertTrack(
            TrackEntity(
                name = name, startedAtMillis = 5_000, description = "schön", activity = TrackActivity.BIKE, state = state,
                folderId = folderId, activeMillis = 60_000, endedAtMillis = 70_000, visible = false,
            ),
        )
        lib.insertTrackPoints(
            List(count) { i ->
                TrackPointEntity(
                    trackId = id, lat = 50.0 + i * 0.0001, lon = 7.0, timeMillis = 1_000L + i,
                    altitudeM = if (i % 5 == 0) null else 400.0 + i % 50, segment = i / 1_000,
                )
            },
        )
        return id
    }

    private fun aPoint(name: String, folderId: Long?) =
        PointEntity(name = name, lat = 50.1, lon = 7.1, symbol = "FLAG", note = "n", folderId = folderId, createdAtMillis = 9, photo = "a.jpg")

    @Test
    fun undoBringsBackTrackWithAllPointsAndLeavesTheRestAlone() = runTest(timeout = 2.minutes) {
        val folder = lib.folderFor("Eifel")
        val other = trackWithPoints("Andere", folder, 3)
        val id = trackWithPoints("Runde", folder, 7)
        lib.insertPoint(aPoint("Bank", folder))
        val before = lib.stock()
        val points = lib.trackPoints(id)

        val deleted = lib.takeTrack(id)!!
        assertNull(lib.track(id))
        assertEquals(emptyList<TrackPointEntity>(), lib.trackPoints(id))
        assertEquals(3, lib.trackPoints(other).size)

        lib.putBackTrack(deleted)
        assertEquals(before, lib.stock())
        assertEquals(points, lib.trackPoints(id))
        lib.putBackTrack(deleted) // zweites Tippen ändert nichts
        assertEquals(before, lib.stock())
    }

    @Test
    fun undoWorksForTheRealStock() = runTest(timeout = 5.minutes) {
        val ids = List(11) { trackWithPoints("Track $it", null, if (it == 0) 100_000 else 50) }
        val before = lib.trackPoints(ids[0])
        lib.putBackTrack(lib.takeTrack(ids[0])!!)
        assertEquals(before, lib.trackPoints(ids[0]))
        assertEquals(11, lib.allSavedTracks().size)
    }

    @Test
    fun undoAfterTheFolderIsGonePutsTheTrackAndPointWithoutFolder() = runTest {
        val folder = lib.folderFor("Eifel")!!
        val track = lib.takeTrack(trackWithPoints("Runde", folder, 2))!!
        val point = lib.takePoint(lib.insertPoint(aPoint("Bank", folder)))!!
        lib.deleteFolder(folder)
        lib.putBackTrack(track)
        lib.putBackPoint(point)
        assertNull(lib.track(track.track.id)!!.folderId)
        assertEquals(point.copy(folderId = null), lib.point(point.id))
        assertEquals(2, lib.trackPoints(track.track.id).size)
    }

    @Test
    fun runningRecordingCannotBeDeleted() = runTest {
        val id = trackWithPoints("Läuft", null, 4, TrackState.RECORDING)
        assertNull(lib.takeTrack(id))
        assertEquals(4, lib.trackPoints(id).size)
    }

    @Test
    fun undoBringsBackAPointWithItsPhotoName() = runTest {
        val id = lib.insertPoint(aPoint("Bank", null))
        val point = lib.takePoint(id)!!
        assertNull(lib.point(id))
        lib.putBackPoint(point)
        assertEquals("a.jpg", lib.point(id)!!.photo)
    }

    @Test
    fun renameKeepsContentsAndRefusesATakenName() = runTest {
        val eifel = lib.folderFor("Eifel")!!
        val oefen = lib.folderFor("Öfen")!!
        val track = trackWithPoints("Runde", eifel, 2)
        lib.setFolderVisible(eifel, false)

        assertEquals(FolderRename.TAKEN, lib.renameFolder(eifel, " öfen "))
        assertEquals(FolderRename.EMPTY, lib.renameFolder(eifel, "  "))
        assertEquals("Eifel", lib.folder(eifel)!!.name)

        assertEquals(FolderRename.DONE, lib.renameFolder(eifel, " Hohe Acht "))
        assertEquals(FolderEntity(eifel, "Hohe Acht", visible = false), lib.folder(eifel))
        assertEquals(eifel, lib.track(track)!!.folderId)
        assertEquals(FolderRename.DONE, lib.renameFolder(oefen, "ÖFEN")) // nur anders geschrieben: derselbe Ordner
        assertEquals(FolderRename.GONE, lib.renameFolder(999, "Neu"))
    }

    @Test
    fun fingerprintChangesWhenTheTrackGrows() = runTest {
        val id = trackWithPoints("Runde", null, 2)
        val before = lib.trackFingerprint(id)
        lib.insertTrackPoints(listOf(TrackPointEntity(trackId = id, lat = 50.5, lon = 7.0, timeMillis = 9_000, altitudeM = null)))
        assertEquals(3, lib.trackFingerprint(id)!!.points)
        assertEquals(2, before!!.points)
        assertNull(lib.trackFingerprint(999))
    }
}

/** Mit echter Room-Datenbank. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UndoDeleteTest : UndoDeleteCases() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "undo-delete-test.db"
    private lateinit var db: AppDatabase
    override val lib: LibraryDao get() = db.libraryDao()

    @Before
    fun open() {
        context.deleteDatabase(name)
        db = AppDatabase.build(context, name)
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(name)
    }
}

/** Dieselben Regeln ohne Datenbank (läuft auch, wo Room nicht erzeugt wird). */
class UndoDeleteMemoryTest : UndoDeleteCases() {
    override val lib = MemoryLibraryDao()
}
