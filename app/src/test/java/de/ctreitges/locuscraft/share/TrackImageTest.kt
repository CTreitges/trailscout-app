package de.ctreitges.locuscraft.share

import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationSample
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Track als Bild (F35): Aufteilung, Ausschnitt, Linie und Werte ohne Android. */
class TrackImageTest {
    private val eifel = listOf(GeoPoint(50.30, 6.90), GeoPoint(50.32, 6.95), GeoPoint(50.34, 6.92))

    @Test
    fun heightDropsProfileStripWithoutElevation() {
        assertEquals(1616, TrackImage.height(withProfile = true))
        assertEquals(1286, TrackImage.height(withProfile = false))
        assertEquals(TrackImage.values.bottom, TrackImage.profile.top)
    }

    @Test
    fun regionHasMarginAroundTrack() {
        val r = TrackImage.region(eifel)!!
        // Spanne 0,04° Breite bzw. 0,05° Länge, je Seite 12 % Rand.
        assertEquals(50.30 - 0.04 * 0.12, r.south, 1e-9)
        assertEquals(50.34 + 0.04 * 0.12, r.north, 1e-9)
        assertEquals(6.90 - 0.05 * 0.12, r.west, 1e-9)
        assertEquals(6.95 + 0.05 * 0.12, r.east, 1e-9)
    }

    @Test
    fun regionOfSinglePointHasMinimumSpan() {
        val r = TrackImage.region(listOf(GeoPoint(50.3, 6.9)))!!
        assertTrue(r.north - r.south >= TrackImage.MIN_SPAN_DEG)
        assertTrue(r.east - r.west >= TrackImage.MIN_SPAN_DEG)
        assertEquals(50.3, (r.north + r.south) / 2, 1e-9)
    }

    @Test
    fun regionOfNothingIsNull() = assertNull(TrackImage.region(emptyList()))

    @Test
    fun thinKeepsEndsAndLimit() {
        val many = (0 until 100_000).toList()
        val thin = TrackImage.thin(many)
        assertEquals(TrackImage.MAX_LINE_POINTS, thin.size)
        assertEquals(0, thin.first())
        assertEquals(99_999, thin.last())
        assertEquals(thin.sorted(), thin)
        assertEquals(listOf(1, 2, 3), TrackImage.thin(listOf(1, 2, 3)))
    }

    @Test
    fun projectionStaysInMapBoxNorthUp() {
        val box = TrackImage.map
        val px = TrackImage.project(eifel, TrackImage.region(eifel)!!, box)
        px.forEach { assertTrue("$it in $box", it.x in box.left..box.right && it.y in box.top..box.bottom) }
        assertTrue("Norden oben", px[2].y < px[0].y)
        assertTrue("Osten rechts", px[1].x > px[0].x)
    }

    @Test
    fun profileLineSpansChartAndPeakIsHighest() {
        val samples = (0..100).map { i ->
            ElevationSample(50.3 + i * 0.0005, 6.9, 400.0 + if (i <= 50) i * 4.0 else (100 - i) * 4.0)
        }
        val profile = Elevation.profile(samples)!!
        val box = ImageBox(100f, 1000f, 1000f, 1300f)
        val line = TrackImage.profileLine(profile, box)
        assertEquals(box.left, line.first().x, 0.01f)
        assertEquals(box.right, line.last().x, 0.01f)
        line.forEach { assertTrue(it.y in box.top - 0.01f..box.bottom + 0.01f) }
        val peak = line.minBy { it.y }
        assertTrue("Gipfel in der Mitte", peak.x in 500f..600f)
    }

    @Test
    fun valuesFromProfileOrPlanOrNone() {
        val profile = Elevation.profile((0..60).map { ElevationSample(50.3 + it * 0.001, 6.9, 400.0 + it * 5.0) })!!
        val v = TrackImage.values(12_340.0, 3_723_000, profile, plannedAscentM = null)
        assertEquals("12,34 km", v.distance)
        assertEquals("1:02:03", v.duration)
        assertEquals("${profile.ascentM.roundToInt()} m", v.ascent)
        assertEquals("0 m", v.descent)

        // Geplante Route: Anstieg wie in der Bibliothek (Engine), Abstieg aus dem Profil.
        val planned = TrackImage.values(12_340.0, 3_723_000, profile, plannedAscentM = 999)
        assertEquals("999 m", planned.ascent)
        assertEquals("0 m", planned.descent)

        val route = TrackImage.values(850.0, 0, null, plannedAscentM = 120)
        assertEquals("850 m", route.distance)
        assertEquals(TrackImage.NONE, route.duration)
        assertEquals("120 m", route.ascent)
        assertEquals(TrackImage.NONE, route.descent)

        // Review PR #32: Routen wie in der Bibliothek (Planer-Format).
        val plan = TrackImage.values(12_340.0, 11_400_000, null, plannedAscentM = 420, route = true)
        assertEquals("12,3 km", plan.distance)
        assertEquals("3 h 10 min", plan.duration)
        assertEquals("420 m", plan.ascent)

        val bare = TrackImage.values(0.0, 0, null, null)
        assertEquals(TrackImage.NONE, bare.ascent)
    }
}
