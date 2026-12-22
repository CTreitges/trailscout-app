package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.recording.TrackGeoJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Todo 01a23196-ddfd: Cache je Track liefert dieselbe Karte wie das frühere Neu-Lesen, liest aber nur Neues. */
class TrackFeatureCacheTest {
    private fun track(id: Long, n: Int, lat0: Double = 50.0) =
        (0 until n).map { TrackPointEntity(trackId = id, lat = lat0 + it * 1e-4, lon = 7.0 + it * 1e-4, timeMillis = it * 1000L, altitudeM = null) }

    private val all = mapOf(1L to track(1, 3), 2L to track(2, 5, 51.0), 3L to track(3, 1), 4L to emptyList(), 5L to track(5, 4, 49.0))

    /** Frühere Ausgabe: alle Punkte der sichtbaren Tracks lesen, nach Track gruppieren (Abfrage sortiert nach trackId). */
    private fun before(ids: List<Long>) = TrackGeoJson.collection(ids.flatMap { all.getValue(it) }.groupBy { it.trackId }.values)

    /** Wie MapOverlays.sync: nur fehlende Tracks lesen; zählt die gelesenen Punkte. */
    private fun TrackFeatureCache.show(ids: List<Long>): Pair<String, Int> {
        val read = missing(ids).flatMap { all.getValue(it) }
        return collection(ids, read) to read.size
    }

    @Test
    fun sameMapAsReadingEverything() {
        val cache = TrackFeatureCache()
        for (ids in listOf(listOf(1L, 2L, 3L, 4L, 5L), listOf(1L, 5L), listOf(2L, 3L, 5L), emptyList(), listOf(1L, 2L, 3L, 4L, 5L))) {
            assertEquals("ids $ids", before(ids), cache.show(ids).first)
        }
    }

    @Test
    fun togglingReadsOnlyTheNewlyVisibleTrack() {
        val cache = TrackFeatureCache()
        assertEquals(13, cache.show(listOf(1L, 2L, 3L, 4L, 5L)).second)
        assertEquals("ausblenden liest nichts", 0, cache.show(listOf(1L, 3L, 4L, 5L)).second)
        assertEquals("einblenden liest nur Track 2", 5, cache.show(listOf(1L, 2L, 3L, 4L, 5L)).second)
        // Track ohne Punkte wird gemerkt und nicht bei jedem Umschalten neu gefragt
        assertTrue(4L !in cache.missing(listOf(4L)))
    }

    @Test
    fun hiddenTracksAreForgotten() {
        val cache = TrackFeatureCache()
        cache.show(listOf(1L, 2L, 5L))
        cache.show(listOf(2L))
        assertEquals(1, cache.size)
        assertEquals(listOf(1L, 5L), cache.missing(listOf(1L, 2L, 5L)))
    }

    /** Mengentest wie im Container: 2 × 50 000 Punkte und 8 kleine Tracks; Umschalten eines kleinen Tracks ohne Neu-Lesen. */
    @Test
    fun containerSizedTogglingIsFast() {
        val big = mapOf(1L to track(1, 50_000), 2L to track(2, 50_000, 51.0)) + (3L..10L).associateWith { track(it, 30, 49.0 + it) }
        val cache = TrackFeatureCache()
        val ids = (1L..10L).toList()
        cache.collection(ids, ids.flatMap { big.getValue(it) })
        val start = System.nanoTime()
        repeat(10) { i ->
            val shown = if (i % 2 == 0) ids - 4L else ids
            cache.collection(shown, cache.missing(shown).flatMap { big.getValue(it) })
        }
        val ms = (System.nanoTime() - start) / 1_000_000 / 10
        println("MENGENTEST Neu-Lesen Cache: 10 Tracks, 100240 Punkte, $ms ms je Umschalten (JVM)")
        assertTrue("$ms ms", ms < 300)
    }
}
