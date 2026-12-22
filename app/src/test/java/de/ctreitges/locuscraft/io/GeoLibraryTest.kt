package de.ctreitges.locuscraft.io

import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Umwandlung Datei ↔ Bibliothek ohne Datenbank. */
class GeoLibraryTest {
    private val doc = GeoDocument(
        name = "D",
        tracks = listOf(
            GeoTrack("", "", null, listOf(listOf(GeoPosition(1.0, 2.0)), listOf(GeoPosition(1.1, 2.1, 7_000, 5.0)))),
            GeoTrack("Rad", "b", TrackActivity.BIKE, listOf(listOf(GeoPosition(3.0, 4.0, 9_000), GeoPosition(3.1, 4.1, 9_500)))),
        ),
        waypoints = listOf(GeoWaypoint("", 5.0, 6.0, 100.0, "n", "STAR"), GeoWaypoint("W", 7.0, 8.0, null, "", "Flag, Blue")),
    )

    private val plan = GeoLibrary.plan(doc, "  Ordner ", nowMillis = 1_000, trackName = { "Track $it" }, pointName = { "Punkt $it" })

    @Test
    fun planFillsNamesTimesAndSymbols() {
        assertEquals("Ordner", plan.folderName)
        val (t1, t2) = plan.tracks
        assertEquals("Track 1", t1.track.name)
        assertEquals(TrackActivity.WALK, t1.track.activity) // unbekannt → Wandern
        assertEquals(7_000, t1.track.startedAtMillis) // erste bekannte Zeit
        assertEquals(listOf(0L, 7_000L), t1.points.map { it.timeMillis }) // ohne Zeit → 0
        assertEquals(listOf(0, 1), t1.points.map { it.segment })
        assertEquals("Rad", t2.track.name)
        assertEquals(9_500L, t2.track.endedAtMillis)
        assertEquals(listOf("Punkt 1", "W"), plan.points.map { it.name })
        assertEquals(listOf("STAR", "PIN"), plan.points.map { it.symbol })
        assertEquals(listOf(1_000L, 1_000L), plan.points.map { it.createdAtMillis })
    }

    @Test
    fun trackWithoutAnyTimeStartsNow() {
        val p = GeoLibrary.plan(GeoDocument(null, listOf(GeoTrack("x", "", null, listOf(listOf(GeoPosition(1.0, 2.0))))), emptyList()), "", 42, { "" }, { "" })
        assertEquals(42, p.tracks.single().track.startedAtMillis)
        assertEquals(null, p.tracks.single().track.endedAtMillis)
    }

    @Test
    fun documentFromLibraryHasSegmentsAndNoZeroTimes() {
        val track = TrackEntity(id = 3, name = "T", startedAtMillis = 0, activity = TrackActivity.BIKE)
        val points = listOf(
            TrackPointEntity(1, 3, 1.0, 2.0, 0, null, 0),
            TrackPointEntity(2, 3, 1.1, 2.1, 5_000, 12.0, 0),
            TrackPointEntity(3, 3, 1.2, 2.2, 6_000, null, 1),
        )
        val d = GeoLibrary.document("Name", listOf(track to points), emptyList())
        assertEquals(
            listOf(listOf(GeoPosition(1.0, 2.0, null, null), GeoPosition(1.1, 2.1, 5_000, 12.0)), listOf(GeoPosition(1.2, 2.2, 6_000, null))),
            d.tracks.single().segments,
        )
        assertEquals(TrackActivity.BIKE, d.tracks.single().activity)
    }
}
