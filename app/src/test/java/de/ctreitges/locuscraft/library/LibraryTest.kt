package de.ctreitges.locuscraft.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private val eifel = FolderEntity(id = 1, name = "Eifel")
    private val mosel = FolderEntity(id = 2, name = "Mosel", visible = false)

    private fun track(id: Long, folderId: Long?) = TrackEntity(id = id, name = "T$id", startedAtMillis = 0, folderId = folderId)
    private fun point(id: Long, folderId: Long?) =
        PointEntity(id = id, name = "P$id", lat = 0.0, lon = 0.0, symbol = "PIN", folderId = folderId, createdAtMillis = 0)

    @Test
    fun shownOnMapNeedsItemAndFolderVisible() {
        assertTrue(Library.shownOnMap(true, eifel))
        assertFalse(Library.shownOnMap(true, mosel))
        assertFalse(Library.shownOnMap(false, eifel))
        assertTrue(Library.shownOnMap(true, null))
        assertFalse(Library.shownOnMap(false, null))
    }

    @Test
    fun groupsKeepFolderOrderAndPutLooseItemsLast() {
        val groups = Library.groups(
            folders = listOf(eifel, mosel),
            tracks = listOf(track(10, 1), track(11, null), track(12, 99)),
            points = listOf(point(20, 2), point(21, null)),
        )
        assertEquals(listOf(eifel, mosel, null), groups.map { it.folder })
        assertEquals(listOf(10L), groups[0].tracks.map { it.id })
        assertEquals(listOf(20L), groups[1].points.map { it.id })
        // ohne Ordner und unbekannter Ordner landen zusammen in „ohne Ordner“ (nichts verschwindet)
        assertEquals(listOf(11L, 12L), groups[2].tracks.map { it.id })
        assertEquals(listOf(21L), groups[2].points.map { it.id })
    }

    @Test
    fun emptyFoldersStayButNoLooseGroupWithoutLooseItems() {
        val groups = Library.groups(listOf(eifel), tracks = emptyList(), points = emptyList())
        assertEquals(1, groups.size)
        assertTrue(groups[0].isEmpty)
        assertNull(Library.groups(emptyList(), emptyList(), emptyList()).firstOrNull())
    }

    @Test
    fun summaryUsesMovingTimeAndSegmentLength() {
        val t = track(1, null).copy(activeMillis = 420_000)
        val pts = listOf(
            TrackPointEntity(trackId = 1, lat = 50.0, lon = 7.0, timeMillis = 0, altitudeM = null, segment = 0),
            TrackPointEntity(trackId = 1, lat = 50.0 + 100 / 111_195.0, lon = 7.0, timeMillis = 60_000, altitudeM = null, segment = 0),
            // nach einer Pause: neuer Abschnitt, Weg dazwischen zählt nicht
            TrackPointEntity(trackId = 1, lat = 50.0 + 500 / 111_195.0, lon = 7.0, timeMillis = 900_000, altitudeM = null, segment = 1),
            TrackPointEntity(trackId = 1, lat = 50.0 + 600 / 111_195.0, lon = 7.0, timeMillis = 960_000, altitudeM = null, segment = 1),
        )
        val s = Library.summary(t, pts)
        assertEquals(200.0, s.lengthM, 0.5)
        assertEquals(420_000L, s.durationMillis)
    }

    @Test
    fun summaryOfOldTrackWithoutMovingTimeUsesTimeSpan() {
        val pts = listOf(
            TrackPointEntity(trackId = 1, lat = 50.0, lon = 7.0, timeMillis = 1_000, altitudeM = null),
            TrackPointEntity(trackId = 1, lat = 50.001, lon = 7.0, timeMillis = 61_000, altitudeM = null),
        )
        assertEquals(60_000L, Library.summary(track(1, null), pts).durationMillis)
        assertEquals(0L, Library.summary(track(1, null), pts.take(1)).durationMillis)
        assertEquals(0.0, Library.summary(track(1, null), emptyList()).lengthM, 0.0)
    }

    /** Review Teil 5: importierter Track, dessen erster Punkt keine Zeit hat (gespeichert als 0) → keine 56 Jahre. */
    @Test
    fun summaryIgnoresUnknownTimesOfImportedTracks() {
        val pts = listOf(
            TrackPointEntity(trackId = 1, lat = 50.0, lon = 7.0, timeMillis = 0, altitudeM = null),
            TrackPointEntity(trackId = 1, lat = 50.001, lon = 7.0, timeMillis = 1_780_000_000_000, altitudeM = null),
            TrackPointEntity(trackId = 1, lat = 50.002, lon = 7.0, timeMillis = 1_780_000_600_000, altitudeM = null),
            TrackPointEntity(trackId = 1, lat = 50.003, lon = 7.0, timeMillis = 0, altitudeM = null),
        )
        assertEquals(600_000L, Library.summary(track(1, null), pts).durationMillis)
        assertEquals(0L, Library.summary(track(1, null), pts.map { it.copy(timeMillis = 0) }).durationMillis)
    }
}
