package de.ctreitges.locuscraft.io

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.minutes

/**
 * Import und Export mit echter Room-Datenbank: Vorbestand bleibt (T9), Fehler rollt alles zurück (T8), Mengentest
 * (50 000 Trackpunkte, 2 000 Punkte) mit Laufzeit im Test-Log, Export aus der Datenbank liest sich wieder gleich.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ImportDbTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "import-test.db"
    private lateinit var db: AppDatabase
    private lateinit var lib: LibraryDao

    @Before
    fun open() {
        context.deleteDatabase(name)
        db = AppDatabase.build(context, name)
        lib = db.libraryDao()
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun plan(doc: GeoDocument, folder: String) =
        GeoLibrary.plan(doc, folder, nowMillis = 5_000, trackName = { "Track $it" }, pointName = { "Punkt $it" })

    /** Vorbestand: Ordner „Eifel“ mit Track (3 Trackpunkte) und Punkt, dazu ein Punkt ohne Ordner. */
    private suspend fun existing(): Snapshot {
        val folder = lib.insertFolder(FolderEntity(name = "Eifel", visible = false))
        val track = lib.insertTrack(TrackEntity(name = "Alt", startedAtMillis = 1, folderId = folder, description = "d"))
        lib.insertTrackPoints(List(3) { TrackPointEntity(trackId = track, lat = 50.0 + it, lon = 7.0, timeMillis = it.toLong(), altitudeM = 1.0) })
        lib.insertPoint(PointEntity(name = "Quelle", lat = 50.0, lon = 7.0, symbol = "WATER", note = "n", folderId = folder, createdAtMillis = 1))
        lib.insertPoint(PointEntity(name = "Lose", lat = 51.0, lon = 7.0, symbol = "PIN", createdAtMillis = 2))
        return snapshot()
    }

    private data class Snapshot(
        val folders: List<FolderEntity>,
        val tracks: List<TrackEntity>,
        val trackPoints: Map<Long, List<TrackPointEntity>>,
        val points: List<PointEntity>,
    )

    private suspend fun snapshot(): Snapshot {
        val tracks = lib.observeSavedTracks().first()
        return Snapshot(lib.observeFolders().first(), tracks, tracks.associate { it.id to lib.trackPoints(it.id) }, lib.observePoints().first())
    }

    @Test
    fun existingDataStaysUnchanged() = runTest {
        val before = existing()
        // Gleicher Ordnername (andere Schreibweise): vorhandener Ordner wird mitbenutzt, sein Inhalt bleibt.
        val counts = lib.importAll(plan(GeoFixtures.ok(GeoFixtures.FOREIGN_GPX).document, "eifel"))
        assertEquals(ImportCounts(tracks = 1, trackPoints = 4, points = 1), counts)
        val after = snapshot()
        assertEquals(before.folders, after.folders) // kein neuer Ordner, Sichtbarkeit unverändert
        before.tracks.forEach { t -> assertEquals(t, after.tracks.single { it.id == t.id }) }
        before.trackPoints.forEach { (id, pts) -> assertEquals(pts, after.trackPoints[id]) }
        before.points.forEach { p -> assertEquals(p, after.points.single { it.id == p.id }) }
        assertEquals(before.tracks.size + 1, after.tracks.size)
        assertEquals(before.points.size + 1, after.points.size)
        val imported = after.tracks.single { it.name == "Rotweinwanderweg" }
        assertEquals(before.folders.single().id, imported.folderId)
        assertEquals(TrackState.SAVED, imported.state)
        assertEquals(listOf(0, 0, 1, 1), lib.trackPoints(imported.id).map { it.segment })
    }

    @Test
    fun failureInsideTransactionLeavesNothing() = runTest {
        val before = existing()
        val good = plan(GeoFixtures.ok(GeoFixtures.FOREIGN_KML).document, "Neu")
        // Zwei Punkte mit derselben Id: der zweite Insert scheitert, nachdem Ordner und Track schon geschrieben sind.
        val broken = good.copy(points = good.points.map { it.copy(id = 4242) })
        try {
            lib.importAll(broken)
            fail("Import hätte scheitern müssen")
        } catch (e: RuntimeException) {
            // erwartet
        }
        assertEquals(before, snapshot())
    }

    @Test
    fun emptyFolderNameImportsWithoutFolder() = runTest {
        lib.importAll(plan(GeoFixtures.ok(GeoFixtures.FOREIGN_KML).document, "  "))
        assertTrue(lib.observeFolders().first().isEmpty())
        assertEquals(2, lib.pointsIn(null).size)
        assertEquals(1, lib.savedTracksIn(null).size)
    }

    @Test
    fun bulkImportOf50000TrackPointsAnd2000Points() = runTest(timeout = 5.minutes) {
        val before = existing()
        val bytes = GeoFixtures.bigGpx(trackPoints = 50_000, waypoints = 2_000)
        val t0 = System.nanoTime()
        val read = GeoFixtures.ok(bytes)
        val t1 = System.nanoTime()
        val counts = lib.importAll(plan(read.document, "Menge"))
        val t2 = System.nanoTime()
        println(
            "MENGENTEST ${bytes.size / 1024} KB: lesen ${(t1 - t0) / 1_000_000} ms, " +
                "übernehmen ${(t2 - t1) / 1_000_000} ms, Tracks ${counts.tracks}, Trackpunkte ${counts.trackPoints}, Punkte ${counts.points}",
        )
        assertEquals(ImportCounts(1, 50_000, 2_000), counts)
        val folderId = lib.folderId("Menge")!!
        val track = lib.savedTracksIn(folderId).single()
        val points = lib.trackPoints(track.id)
        assertEquals(50_000, points.size)
        assertEquals(1_780_000_000_000, track.startedAtMillis)
        assertEquals(1_780_000_000_000 + 49_999_000L, track.endedAtMillis)
        assertEquals(2_000, lib.pointsIn(folderId).size)
        val after = snapshot()
        before.tracks.forEach { t -> assertEquals(t, after.tracks.single { it.id == t.id }) }
        before.points.forEach { p -> assertEquals(p, after.points.single { it.id == p.id }) }
    }

    @Test
    fun exportFromDatabaseReadsBackTheSame() = runTest {
        lib.importAll(plan(GeoFixtures.ok(GeoFixtures.FOREIGN_GPX).document, "Ahr"))
        val folderId = lib.folderId("Ahr")
        val tracks = lib.savedTracksIn(folderId).map { it to lib.trackPoints(it.id) }
        val points = lib.pointsIn(folderId)
        val doc = GeoLibrary.document("Ahr", tracks, points)
        val back = GeoFixtures.ok(GeoFixtures.write(doc, GeoFormat.GPX)).document
        assertEquals(doc, back)
        assertEquals("PIN", back.waypoints.single().symbol) // unbekanntes Symbol „Bridge“ wurde Stecknadel
        // Erneuter Import des Exports legt nur neu an: jetzt zwei gleiche Tracks.
        lib.importAll(plan(back, "Ahr"))
        assertEquals(2, lib.savedTracksIn(folderId).size)
    }
}
