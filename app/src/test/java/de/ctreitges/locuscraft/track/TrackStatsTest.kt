package de.ctreitges.locuscraft.track

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackStatsTest {
    // Ein Breitengrad auf dem Meridian: 2 * PI * 6 371 008,8 m / 360 = 111 195,08 m
    private val oneDegreeLat = 111_195.08

    @Test
    fun oneDegreeAlongMeridian() {
        val d = TrackStats.distanceMeters(GeoPoint(50.0, 7.0), GeoPoint(51.0, 7.0))
        assertEquals(oneDegreeLat, d, 0.5)
    }

    @Test
    fun lengthSumsAllSegments() {
        val points = listOf(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0), GeoPoint(2.0, 0.0))
        assertEquals(2 * oneDegreeLat, TrackStats.lengthMeters(points), 1.0)
    }

    @Test
    fun samePointIsZero() {
        assertEquals(0.0, TrackStats.distanceMeters(GeoPoint(50.9, 6.9), GeoPoint(50.9, 6.9)), 0.0)
    }

    @Test
    fun emptyAndSinglePointTracksHaveZeroLength() {
        assertEquals(0.0, TrackStats.lengthMeters(emptyList()), 0.0)
        assertEquals(0.0, TrackStats.lengthMeters(listOf(GeoPoint(50.9, 6.9))), 0.0)
    }

    @Test
    fun crossingDateLineTakesShortWay() {
        // 179,5° O nach 179,5° W am Äquator: 1 Längengrad, nicht 359
        val d = TrackStats.distanceMeters(GeoPoint(0.0, 179.5), GeoPoint(0.0, -179.5))
        assertEquals(oneDegreeLat, d, 0.5)
    }

    // N1-Verdacht: Gegenpunkte der Erde (z. B. 50° N 7° O und 50° S 173° W) könnten durch Rundung NaN liefern.
    // Nicht reproduzierbar: h liegt dort höchstens einen Rundungsschritt über 1, sqrt rundet auf 1,0 zurück
    // (0 NaN in 21 Mio. Paaren, JVM und glibc). Der Test bleibt als Schutz. Erwartet: halber Erdumfang.
    @Test
    fun antipodesGiveHalfCircumferenceNotNaN() {
        val half = Math.PI * 6_371_008.8
        for (latTenths in -890..890 step 7) {
            for (lonTenths in -1790..1790 step 13) {
                val lat = latTenths / 10.0
                val lon = lonTenths / 10.0
                val other = GeoPoint(-lat, if (lon <= 0) lon + 180 else lon - 180)
                val d = TrackStats.distanceMeters(GeoPoint(lat, lon), other)
                assertEquals("Abstand $lat,$lon zu $other", half, d, 1.0)
            }
        }
    }
}
