package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** TF-MAPCORE A3: Maßstabsbalken mit runden Werten, auf beiden Karten gleich. Bildschirm wie Pixel 9 (Dichte 2,625). */
class ScaleBarTest {
    private val density = 2.625
    private val maxPx = 120 * density

    /** Meter je Bildpunkt bei App-Zoom [zoom] (Welt = 512 dp · 2^z) in der Vulkaneifel. */
    private fun scale(zoom: Double, lat: Double = 50.3356) = MapScale.metersPerPixel(lat, 512 * density * 2.0.pow(zoom))

    private fun labelAt(zoom: Double) = ScaleBar.of(scale(zoom), maxPx)?.label

    @Test
    fun hikingZoomShowsRoundDistances() {
        assertEquals("100 m", labelAt(15.0))
        assertEquals("200 m", labelAt(14.0))
        assertEquals("5 km", labelAt(9.5))
        assertEquals("50 km", labelAt(6.0))
    }

    /** Der Nutzer liest die Entfernung am Balken ab: Balkenlänge × Maßstab ergibt die Beschriftung, auf jeder Stufe. */
    @Test
    fun barLengthMatchesItsLabelOnEveryZoomLevelOfTheApp() {
        var zoom = 4.0
        while (zoom <= MapZoom.MAX) {
            val bar = ScaleBar.of(scale(zoom), maxPx)
            assertNotNull("Zoom $zoom", bar)
            assertEquals("Zoom $zoom", bar!!.meters.toDouble(), bar.lengthPx * scale(zoom), 1e-6)
            assertTrue("Zoom $zoom: ${bar.lengthPx} px zu lang", bar.lengthPx <= maxPx)
            assertTrue("Zoom $zoom: ${bar.lengthPx} px zu kurz zum Ablesen", bar.lengthPx >= maxPx * 0.39)
            zoom += 0.1
        }
    }

    /** Gegenprobe mit der Streckenrechnung der App: 1000 Bildpunkte nach Osten sind so viele Meter, wie der Maßstab sagt. */
    @Test
    fun scaleAgreesWithTheDistanceCalculationOfTheApp() {
        val worldPx = 512 * density * 2.0.pow(14)
        val from = GeoPoint(50.3356, 6.9475)
        val to = GeoPoint(from.lat, from.lon + 1000 / worldPx * 360)
        val meters = TrackStats.distanceMeters(from, to)
        assertEquals(meters, 1000 * MapScale.metersPerPixel(from.lat, worldPx), meters * 0.003)
    }

    @Test
    fun noBarForTheWorldViewOrWithoutAScale() {
        assertNull(labelAt(1.0))
        assertNull(ScaleBar.of(Double.NaN, maxPx))
        assertNull(ScaleBar.of(0.0, maxPx))
        assertNull(ScaleBar.of(1.0, 0.0))
        assertNull(ScaleBar.of(0.01, 100.0)) // nur 1 m im Balken
    }

    @Test
    fun boundaryUsesTheRoundValueThatJustFits() {
        assertEquals(ScaleBar(1_000, 100.0), ScaleBar.of(10.0, 100.0))
        assertEquals("1 km", ScaleBar.of(10.0, 100.0)?.label)
        assertEquals("500 m", ScaleBar.of(9.99, 100.0)?.label)
    }

    @Test
    fun reporterSkipsInvisibleChanges() {
        val seen = mutableListOf<Double>()
        val reporter = ScaleReporter { seen += it }
        listOf(2.0, 2.0001, 1.9999, 1.0, 1.0).forEach(reporter::report)
        assertEquals(listOf(2.0, 1.0), seen)
    }
}
