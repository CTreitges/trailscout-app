package de.ctreitges.locuscraft.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.minutes

/**
 * Track bearbeiten und kopieren (M3a Teil 2, F29) mit echter Room-Datenbank: Bearbeiten ändert nur Name,
 * Beschreibung, Aktivität und Ordner dieses Tracks; Kopieren legt einen neuen Track mit gleichen Trackpunkten an und
 * lässt das Original unverändert. Dazu der Mengentest mit dem Container-Bestand (Sortieren ≤ 300 ms).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TrackEditDaoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "track-edit-test.db"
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

    private fun line(trackId: Long, n: Int) = List(n) { i ->
        TrackPointEntity(
            trackId = trackId,
            lat = 50.0 + i * 0.0001,
            lon = 7.0 + (i % 7) * 0.00001,
            timeMillis = 1_000L + i * 1_000,
            altitudeM = if (i % 5 == 0) null else 400.0 + i % 50,
            segment = i / 1_000,
        )
    }

    private suspend fun savedTrack(name: String, folderId: Long?, n: Int = 5, state: TrackState = TrackState.SAVED): Long {
        val id = lib.insertTrack(
            TrackEntity(
                name = name, startedAtMillis = 5_000, description = "alt", folderId = folderId, state = state,
                activeMillis = 60_000, endedAtMillis = 70_000, visible = false,
            ),
        )
        lib.insertTrackPoints(line(id, n))
        return id
    }

    /** Alles außer der Zeilen-Id: so vergleichen sich Trackpunkte von Original und Kopie. */
    private fun content(points: List<TrackPointEntity>) = points.map { listOf(it.lat, it.lon, it.timeMillis, it.altitudeM, it.segment) }

    /** Ordner, Punkte, gespeicherte Tracks und die genannten Tracks samt Trackpunkten. */
    private suspend fun snapshot(vararg trackIds: Long) = listOf(
        lib.observeFolders().first(),
        lib.observePoints().first(),
        lib.observeSavedTracks().first(),
        trackIds.map { lib.track(it) to lib.trackPoints(it) },
    )

    @Test
    fun editChangesOnlyTheFourFieldsOfThatTrack() = runTest {
        val eifel = lib.insertFolder(FolderEntity(name = "Eifel"))
        val id = savedTrack("Runde", eifel)
        val other = savedTrack("Andere", eifel)
        lib.insertPoint(PointEntity(name = "P", lat = 50.0, lon = 7.0, symbol = "PIN", folderId = eifel, createdAtMillis = 1))
        val before = lib.track(id)!!
        val pointsBefore = lib.trackPoints(id)
        val otherBefore = lib.track(other) to lib.trackPoints(other)

        assertTrue(lib.editTrack(id, "  Neue Runde ", " schön ", TrackActivity.BIKE, "Mosel"))

        val after = lib.track(id)!!
        val mosel = lib.folderId("Mosel")!!
        assertEquals(
            before.copy(name = "Neue Runde", description = "schön", activity = TrackActivity.BIKE, folderId = mosel),
            after,
        )
        assertEquals(pointsBefore, lib.trackPoints(id))
        assertEquals(otherBefore, lib.track(other) to lib.trackPoints(other))
        // alter Ordner bleibt (auch wenn er Punkte/Tracks behält), neuer Ordner sichtbar
        assertEquals(listOf("Eifel", "Mosel"), lib.observeFolders().first().map { it.name })
        assertTrue(lib.folder(mosel)!!.visible)
    }

    @Test
    fun editEmptyNameKeepsNameAndEmptyFolderMeansNoFolder() = runTest {
        val eifel = lib.insertFolder(FolderEntity(name = "Eifel"))
        val id = savedTrack("Runde", eifel)
        assertTrue(lib.editTrack(id, "   ", "", TrackActivity.WALK, ""))
        val after = lib.track(id)!!
        assertEquals("Runde", after.name)
        assertNull(after.folderId)
        // vorhandenen Ordner unabhängig von Groß-/Kleinschreibung wiederverwenden
        assertTrue(lib.editTrack(id, "Runde", "", TrackActivity.WALK, "eifel"))
        assertEquals(eifel, lib.track(id)!!.folderId)
        assertEquals(1, lib.observeFolders().first().size)
    }

    @Test
    fun editOfMissingOrRunningTrackChangesNothing() = runTest {
        val running = savedTrack("Läuft", null, state = TrackState.RECORDING)
        val before = snapshot(running)
        assertFalse(lib.editTrack(running, "X", "", TrackActivity.BIKE, "Neuer Ordner"))
        assertFalse(lib.editTrack(9_999, "X", "", TrackActivity.BIKE, "Neuer Ordner"))
        assertEquals(before, snapshot(running))
    }

    @Test
    fun copyHasSamePointsAndLeavesOriginalAlone() = runTest {
        val eifel = lib.insertFolder(FolderEntity(name = "Eifel"))
        val id = savedTrack("Runde", eifel, n = 2_500)
        val original = lib.track(id)!!
        val originalPoints = lib.trackPoints(id)

        val copyId = lib.copyTrack(id, "Runde (Kopie)")!!

        assertNotEquals(id, copyId)
        assertEquals(original, lib.track(id))
        assertEquals(originalPoints, lib.trackPoints(id))
        val copy = lib.track(copyId)!!
        assertEquals(original.copy(id = copyId, name = "Runde (Kopie)"), copy)
        val copyPoints = lib.trackPoints(copyId)
        assertEquals(2_500, copyPoints.size)
        assertEquals(content(originalPoints), content(copyPoints))
        assertTrue(copyPoints.all { it.trackId == copyId })
        assertEquals(listOf(id, copyId).sorted(), lib.observeSavedTracks().first().map { it.id }.sorted())
    }

    @Test
    fun copyOfMissingOrRunningTrackDoesNothing() = runTest {
        val running = savedTrack("Läuft", null, state = TrackState.RECORDING)
        val before = snapshot(running)
        assertNull(lib.copyTrack(running, "x"))
        assertNull(lib.copyTrack(9_999, "x"))
        assertEquals(before, snapshot(running))
    }

    /** Container-Bestand: 11 Tracks (≈ 100 000 Trackpunkte), 4012 Punkte, 6 Ordner. */
    @Test
    fun containerSizedLibrarySortsFast() = runTest(timeout = 5.minutes) {
        val folders = List(6) { lib.insertFolder(FolderEntity(name = "Ordner $it")) }
        repeat(11) { i ->
            val id = lib.insertTrack(
                TrackEntity(name = "Tour ${(i * 7) % 11}", startedAtMillis = i * 1_000L, folderId = folders[i % 6], activity = TrackActivity.entries[i % 2]),
            )
            lib.insertTrackPoints(line(id, 9_091 + i))
        }
        lib.insertPoints(List(4012) { PointEntity(name = "P ${4012 - it}", lat = 50.0, lon = 7.0, symbol = "PIN", note = "Notiz zu Punkt $it", folderId = folders[it % 6], createdAtMillis = it.toLong()) })
        val tracks = lib.observeSavedTracks().first()
        val summaries = tracks.associate { it.id to Library.summary(it, lib.trackPoints(it.id)) }
        val groups = Library.groups(lib.observeFolders().first(), tracks, lib.observePoints().first())

        val times = TrackSort.entries.associateWith { sort ->
            val t0 = System.nanoTime()
            val result = LibraryView.apply(groups, summaries, LibraryQuery(sort = sort))
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            assertEquals(11, result.sumOf { it.tracks.size })
            assertEquals(4012, result.sumOf { it.points.size })
            ms
        }
        val longest = LibraryView.apply(groups, summaries, LibraryQuery(sort = TrackSort.LENGTH)).flatMap { it.tracks }
        val t0 = System.nanoTime()
        val copyId = lib.copyTrack(longest.first().id, "Kopie")!!
        val copyMs = (System.nanoTime() - t0) / 1_000_000
        assertEquals(content(lib.trackPoints(longest.first().id)), content(lib.trackPoints(copyId)))
        val searchT0 = System.nanoTime()
        val hits = LibraryView.apply(groups, summaries, LibraryQuery(text = "tour 3"))
        val searchMs = (System.nanoTime() - searchT0) / 1_000_000.0
        assertEquals(1, hits.sumOf { it.tracks.size })

        println(
            "MENGENTEST Bibliothek: 11 Tracks, ${summaries.size} Längen, 4012 Punkte; Sortieren " +
                times.entries.joinToString { "${it.key} %.1f ms".format(java.util.Locale.ROOT, it.value) } +
                "; Suche %.1f ms; Kopie ${lib.trackPoints(copyId).size} Trackpunkte in $copyMs ms".format(java.util.Locale.ROOT, searchMs),
        )
        times.forEach { (sort, ms) -> assertTrue("Sortieren $sort dauerte $ms ms", ms <= 300) }
        // Review PR #26: Suche läuft bei jedem Tastendruck über alle Namen und Notizen — gleiche Grenze wie Sortieren.
        assertTrue("Suche dauerte $searchMs ms", searchMs <= 300)
    }
}
