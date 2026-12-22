package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Linien-Cache der Mapsforge-Ebenen (Teil 3): liest nur Neues, vergisst Verstecktes, Abschnitte trennen die Linie. */
class TrackShapeCacheTest {
    private fun track(id: Long, n: Int, segment: (Int) -> Int = { 0 }) =
        (0 until n).map { TrackPointEntity(trackId = id, lat = 50.0 + it * 1e-4, lon = 7.0 + it * 1e-4, timeMillis = it * 1000L, altitudeM = null, segment = segment(it)) }

    private val all = mapOf(1L to track(1, 3), 2L to track(2, 5), 3L to track(3, 1), 4L to emptyList())

    private fun TrackShapeCache.show(ids: List<Long>): Pair<List<LineShape>, List<Long>> {
        val missing = missing(ids)
        return update(ids, missing.flatMap { all.getValue(it) }) to missing
    }

    @Test
    fun readsOnlyNewTracksAndKeepsOrder() {
        val cache = TrackShapeCache()
        val (first, read1) = cache.show(listOf(2L, 1L))
        assertEquals(listOf(2L, 1L), read1)
        assertEquals(listOf(5, 3), first.map { it.pointCount })
        val (second, read2) = cache.show(listOf(1L, 2L, 3L, 4L))
        assertEquals(listOf(3L, 4L), read2) // 1 und 2 kennt der Cache schon
        assertSame(first[1], second[0])
        // 3 (ein Punkt) ergibt eine leere Linie wie bei MapLibre ein Feature ohne Koordinaten, 4 (ohne Punkte) keine;
        // beide werden nicht erneut gelesen.
        assertEquals(listOf(3, 5, 0), second.map { it.pointCount })
        assertEquals(emptyList<Long>(), cache.show(listOf(1L, 2L, 3L, 4L)).second)
    }

    @Test
    fun hiddenTracksAreForgotten() {
        val cache = TrackShapeCache()
        cache.show(listOf(1L, 2L))
        assertEquals(2, cache.size)
        cache.show(listOf(2L))
        assertEquals(1, cache.size)
        assertEquals(listOf(1L), cache.show(listOf(1L, 2L)).second) // wieder sichtbar → neu lesen
        assertEquals(emptyList<LineShape>(), cache.show(emptyList()).first)
        assertEquals(0, cache.size)
    }

    @Test
    fun pausesSplitTheLine() {
        // Abschnitte 0,0,0 | 1 | 2,2: der Abschnitt mit einem Punkt fällt weg wie bei MapLibre (TrackGeoJson).
        val points = track(9, 6) { listOf(0, 0, 0, 1, 2, 2)[it] }
        val shape = TrackShapeCache.shapeOf(points)
        assertEquals(2, shape.pieces.size)
        assertEquals(5, shape.pointCount)
    }

    // --- Datei-Cache (Teil 5: Kaltstart auf OpenAndroMaps ohne Lesen der Trackpunkte) ---

    @get:Rule
    val tmp = TemporaryFolder()

    private val prints = listOf(TrackFingerprint(1, 3, 102), TrackFingerprint(2, 5, 204))

    /** Wie MapsforgeLayers.showSavedTracks: Dateien laden, Fehlendes lesen; liefert Linien und gelesene Ids. */
    private fun TrackShapeCache.start(ids: List<Long>, current: List<TrackFingerprint> = prints): Pair<List<LineShape>, List<Long>> {
        loadFiles(ids, current)
        return show(ids)
    }

    @Test
    fun secondStartReadsNoPointsAndShowsTheSameLines() {
        val dir = tmp.newFolder("shapes")
        val (first, read1) = TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(1L, 2L))
        assertEquals(listOf(1L, 2L), read1)
        // neuer Prozess bzw. Motorwechsel: neuer Cache, gleiche Dateien
        val (second, read2) = TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(1L, 2L))
        assertEquals(emptyList<Long>(), read2)
        first.zip(second).forEach { (a, b) -> assertArrayEquals(a.pieces.single().xy, b.pieces.single().xy, 0.0) }
    }

    @Test
    fun changedOrDeletedTrackIsReadAgainAndItsFileRemoved() {
        val dir = tmp.newFolder("shapes")
        TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(1L, 2L))
        // Track 2 hat jetzt 6 Punkte (anderer Fingerabdruck), Track 1 ist gelöscht.
        val changed = listOf(TrackFingerprint(2, 6, 205))
        val (_, read) = TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(2L), changed)
        assertEquals(listOf(2L), read)
        assertEquals(emptyList<String>(), dir.list()!!.filter { it.startsWith("1-") })
    }

    @Test
    fun brokenFileIsReadAgain() {
        val dir = tmp.newFolder("shapes")
        TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(1L))
        dir.listFiles()!!.single().writeBytes(byteArrayOf(0, 0, 0, 1))
        assertEquals(listOf(1L), TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(1L)).second)
    }

    @Test
    fun writeFailureStillShowsTheLines() {
        // Todo 01a24412: Ordner nicht anlegbar (wie Speicher voll) — Linien kommen trotzdem, nichts stürzt ab.
        val notADir = tmp.newFile("shapes")
        val (lines, read) = TrackShapeCache(TrackLineFiles(notADir, ".bin")).start(listOf(1L, 2L))
        assertEquals(listOf(1L, 2L), read)
        assertEquals(listOf(3, 5), lines.map { it.pointCount })
    }

    @Test
    fun lineIsNotStoredWhenPointsDoNotMatchTheFingerprint() {
        val dir = tmp.newFolder("shapes")
        // Fingerabdruck sagt 4 Punkte, gelesen werden 3 (inzwischen kam einer dazu): nicht ablegen.
        TrackShapeCache(TrackLineFiles(dir, ".bin")).start(listOf(1L), listOf(TrackFingerprint(1, 4, 103)))
        assertEquals(0, dir.list()!!.size)
    }
}
