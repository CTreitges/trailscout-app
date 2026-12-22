package de.ctreitges.locuscraft.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Bibliothek mit echter Room-Datenbank: Sichtbarkeit (Karte zeigt nur sichtbare Objekte in sichtbaren Ordnern) und
 * Löschen (Track samt Trackpunkten, Ordner samt Inhalt, nichts verwaist, laufende Aufzeichnung unberührt).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LibraryDaoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "library-test.db"
    private lateinit var db: AppDatabase
    private lateinit var lib: LibraryDao
    private lateinit var tracks: TrackDao

    @Before
    fun open() {
        context.deleteDatabase(name)
        db = AppDatabase.build(context, name)
        lib = db.libraryDao()
        tracks = db.trackDao()
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(name)
    }

    private suspend fun folder(name: String, visible: Boolean = true): Long =
        lib.insertFolder(FolderEntity(name = name, visible = visible))

    private suspend fun track(folderId: Long?, visible: Boolean = true, state: TrackState = TrackState.SAVED, points: Int = 3): Long {
        val id = tracks.insertTrack(
            TrackEntity(name = "T", startedAtMillis = 1_000, folderId = folderId, visible = visible, state = state),
        )
        repeat(points) { i ->
            tracks.insertPoint(TrackPointEntity(trackId = id, lat = 50.0 + i * 0.001, lon = 7.0, timeMillis = 1_000L + i, altitudeM = null))
        }
        return id
    }

    private suspend fun point(folderId: Long?, visible: Boolean = true, name: String = "P"): Long =
        lib.insertPoint(PointEntity(name = name, lat = 50.0, lon = 7.0, symbol = "STAR", folderId = folderId, visible = visible, createdAtMillis = 1))

    @Test
    fun mapShowsOnlyVisibleItemsInVisibleFolders() = runTest {
        val shown = folder("Eifel")
        val hidden = folder("Mosel", visible = false)
        val pShown = point(shown)
        point(shown, visible = false)
        point(hidden) // sichtbar, aber Ordner ausgeblendet
        val pLoose = point(null)
        point(null, visible = false)

        val tShown = track(shown)
        track(shown, visible = false)
        track(hidden)
        val tLoose = track(null)
        val tOrphan = track(folderId = 9_999) // Ordner gibt es nicht (mehr) → wie „ohne Ordner“
        track(null, state = TrackState.RECORDING) // laufende Aufzeichnung gehört nicht zu den gespeicherten Tracks

        assertEquals(listOf(pShown, pLoose), lib.observeMapPoints().first().map { it.id })
        assertEquals(listOf(tShown, tLoose, tOrphan), lib.observeMapTrackIds().first())

        // Ordner wieder einblenden → sein sichtbarer Inhalt erscheint, ausgeblendete Objekte bleiben weg
        lib.setFolderVisible(hidden, true)
        assertEquals(3, lib.observeMapPoints().first().size)
        assertEquals(4, lib.observeMapTrackIds().first().size)
    }

    @Test
    fun mapQueriesMatchTheVisibilityRule() = runTest {
        // Alle Kombinationen Objekt sichtbar × Ordner sichtbar/ausgeblendet/ohne: DB-Abfrage = Library.shownOnMap
        val folders = listOf(
            FolderEntity(id = folder("A", visible = true), name = "A", visible = true),
            FolderEntity(id = folder("B", visible = false), name = "B", visible = false),
            null,
        )
        val expected = mutableListOf<Long>()
        for (f in folders) {
            for (visible in listOf(true, false)) {
                val id = point(f?.id, visible)
                if (Library.shownOnMap(visible, f)) expected += id
            }
        }
        assertEquals(expected, lib.observeMapPoints().first().map { it.id })
    }

    @Test
    fun deleteTrackRemovesItsPointsOnly() = runTest {
        val keep = track(null)
        val gone = track(null)
        val recording = track(null, state = TrackState.RECORDING)

        lib.deleteSavedTrack(gone)
        lib.deleteSavedTrack(recording) // aus der Bibliothek nie die laufende Aufzeichnung

        assertNull(lib.track(gone))
        assertTrue(lib.trackPoints(gone).isEmpty())
        assertEquals(3, lib.trackPoints(keep).size)
        assertEquals(TrackState.RECORDING, lib.track(recording)?.state)
        assertEquals(3, lib.trackPoints(recording).size)
    }

    @Test
    fun deleteFolderRemovesEverythingInsideAndNothingElse() = runTest {
        val gone = folder("Weg")
        val keep = folder("Bleibt")
        val goneTrack = track(gone)
        val gonePoint = point(gone)
        val keepTrack = track(keep)
        val keepPoint = point(keep)
        val looseTrack = track(null)

        lib.deleteFolder(gone)

        assertNull(lib.folder(gone))
        assertNull(lib.track(goneTrack))
        assertNull(lib.point(gonePoint))
        // nichts verwaist: keine Trackpunkte des gelöschten Tracks mehr
        assertTrue(lib.pointsOf(listOf(goneTrack)).isEmpty())
        // Rest unverändert
        assertEquals(keep, lib.folder(keep)?.id)
        assertEquals(3, lib.trackPoints(keepTrack).size)
        assertEquals(keepPoint, lib.point(keepPoint)?.id)
        assertEquals(3, lib.trackPoints(looseTrack).size)
        assertEquals(listOf(keepTrack, looseTrack), lib.observeSavedTracks().first().map { it.id }.sorted())
    }

    @Test
    fun folderForReusesIgnoringCaseAndEmptyMeansNone() = runTest {
        val eifel = lib.folderFor("Eifel")!!
        assertEquals(eifel, lib.folderFor("  eifel "))
        assertNull(lib.folderFor("   "))
        assertEquals(1, lib.observeFolders().first().size)
    }

    @Test
    fun showTrackMakesTrackAndFolderVisible() = runTest {
        val hidden = folder("Mosel", visible = false)
        val other = point(hidden)
        val t = track(hidden, visible = false)

        lib.showTrack(t)

        assertEquals(listOf(t), lib.observeMapTrackIds().first())
        assertEquals(true, lib.folder(hidden)?.visible)
        // Der Ordner ist jetzt sichtbar — sein (sichtbarer) Punkt also auch.
        assertEquals(listOf(other), lib.observeMapPoints().first().map { it.id })
    }

    @Test
    fun editPointKeepsIdAndPosition() = runTest {
        val id = point(null, name = "Alt")
        val before = lib.point(id)!!
        lib.updatePoint(before.copy(name = "Neu", note = "Quelle", symbol = "WATER"))
        val after = lib.point(id)!!
        assertEquals("Neu", after.name)
        assertEquals("Quelle", after.note)
        assertEquals("WATER", after.symbol)
        assertEquals(before.lat, after.lat, 0.0)
        lib.deletePoint(id)
        assertNull(lib.point(id))
    }

    /**
     * Route speichern (M2a Teil 3): neuer Ordner „Routen“, Track der Art ROUTE mit Linienpunkten, auf der Karte; der
     * Vorbestand bleibt unverändert und die Route zählt nicht als „zuletzt aufgezeichnet“ (Ordner-Vorschlag).
     */
    @Test
    fun saveRouteAddsRouteAndKeepsEverythingElse() = runTest {
        val eifel = folder("Eifel")
        val recorded = tracks.insertTrack(
            TrackEntity(name = "Aufgezeichnet", startedAtMillis = 1_000, folderId = eifel, activeMillis = 60_000),
        )
        val p = point(eifel)
        val before = Triple(lib.track(recorded), lib.trackPoints(recorded), lib.point(p))
        val route = TrackEntity(
            name = "Route Daun", startedAtMillis = 2_000, kind = TrackKind.ROUTE, plannedDurationS = 600, plannedAscentM = 30,
        )
        val line = listOf(
            TrackPointEntity(trackId = 0, lat = 50.38, lon = 6.93, timeMillis = 0, altitudeM = 450.0),
            TrackPointEntity(trackId = 0, lat = 50.20, lon = 6.83, timeMillis = 0, altitudeM = null),
        )

        val id = lib.saveRoute("Routen", route, line)

        val saved = lib.track(id)!!
        assertEquals(TrackKind.ROUTE, saved.kind)
        assertEquals(600, saved.plannedDurationS)
        assertEquals(30, saved.plannedAscentM)
        assertEquals("Routen", lib.folder(saved.folderId!!)?.name)
        assertEquals(2, lib.trackPoints(id).size)
        assertTrue(id in lib.observeMapTrackIds().first())
        assertEquals(before, Triple(lib.track(recorded), lib.trackPoints(recorded), lib.point(p)))
        assertEquals(recorded, lib.observeLastRecordedTrack().first()?.id)
        // Zweite Route in denselben Ordner (Groß-/Kleinschreibung egal): kein zweiter Ordner
        lib.saveRoute("routen", route, line)
        assertEquals(listOf("Eifel", "Routen"), lib.observeFolders().first().map { it.name })
    }
}
