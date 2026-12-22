package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.share.TrackImage
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

/** Kachel-Rahmen für das Mapsforge-Kartenbild („Track als Bild“ auf OpenAndroMaps, Teil 5). */
class TileFrameTest {
    private val w = TrackImage.WIDTH
    private val h = TrackImage.MAP_HEIGHT

    /** Ausschnitt um die Eifel-Runde bei Nürburg, wie TrackImage.region ihn baut. */
    private val eifel = TrackImage.region(listOf(GeoPoint(50.3120, 6.9050), GeoPoint(50.3720, 7.0010)))!!

    @Test
    fun regionFitsCenteredAndFillsOneAxis() {
        val f = TileFrame.fit(eifel, w, h, 512)
        val nw = f.pixelOf(eifel.north, eifel.west)
        val se = f.pixelOf(eifel.south, eifel.east)
        // Im Bild (ganze Bildpunkte gerundet) …
        assertTrue("$nw $se", nw.x >= -1 && nw.y >= -1 && se.x <= w + 1 && se.y <= h + 1)
        // … eine Achse füllt das Bild (Kachelgröße gerundet: < 0,5 %), die Mitte liegt in der Bildmitte.
        val fillX = (se.x - nw.x) / w
        val fillY = (se.y - nw.y) / h
        assertEquals(1.0, max(fillX, fillY).toDouble(), 0.005)
        assertEquals(w / 2.0, (nw.x + se.x) / 2.0, 1.0)
        assertEquals(h / 2.0, (nw.y + se.y) / 2.0, 1.0)
    }

    @Test
    fun tileSizeStaysNearTheBaseForEverySpan() {
        var span = 0.002
        while (span < 8.0) {
            val f = TileFrame.fit(GeoBox(50.0, 7.0, 50.0 + span, 7.0 + span), w, h, 512)
            assertTrue("Spanne $span: ${f.tileSize}", f.tileSize in 362..725)
            span *= 1.37
        }
    }

    @Test
    fun tilesCoverTheWholeImageOnWholePixels() {
        val f = TileFrame.fit(eifel, w, h, 512)
        val tiles = f.tiles()
        assertTrue(tiles.minOf { it.left } <= 0 && tiles.minOf { it.top } <= 0)
        assertTrue(tiles.maxOf { it.left } + f.tileSize >= w && tiles.maxOf { it.top } + f.tileSize >= h)
        // Lückenlos: Nachbarn liegen genau eine Kachel weiter, und jede Kachel berührt das Bild.
        tiles.forEach { t ->
            assertEquals(t.x.toLong() * f.tileSize - f.left, t.left.toLong())
            assertEquals(t.y.toLong() * f.tileSize - f.top, t.top.toLong())
            assertTrue(t.left < w && t.top < h && t.left + f.tileSize > 0 && t.top + f.tileSize > 0)
        }
        val columns = tiles.map { it.x }.distinct().sorted()
        assertEquals((columns.first()..columns.last()).toList(), columns)
        assertEquals(columns.size * tiles.map { it.y }.distinct().size, tiles.size)
    }

    @Test
    fun aPointOnATileCornerLandsOnThatCorner() {
        val f = TileFrame.fit(eifel, w, h, 512)
        val t = f.tiles()[1]
        // Stelle der linken oberen Kachelecke aus der Welt-Koordinate zurückrechnen (Länge linear, Breite per Bisektion).
        val lon = t.x.toDouble() * f.tileSize / f.worldSize * 360.0 - 180.0
        val targetY = t.y.toDouble() * f.tileSize / f.worldSize
        var lo = -85.0
        var hi = 85.0
        repeat(80) { val mid = (lo + hi) / 2; if (WebMercator.y(mid) > targetY) lo = mid else hi = mid }
        val p = f.pixelOf((lo + hi) / 2, lon)
        assertEquals(t.left.toFloat(), p.x, 0.01f)
        assertEquals(t.top.toFloat(), p.y, 0.01f)
    }

    @Test
    fun wholeWorldClampsZoomAndTiles() {
        val f = TileFrame.fit(GeoBox(-85.0, -180.0, 85.0, 180.0), w, h, 512, minZoom = 3, maxZoom = 20)
        assertEquals(3, f.zoom)
        assertEquals(256, f.tileSize) // Zoom unten gedeckelt, Kachel auf ½ × Basis
        f.tiles().forEach { assertTrue(it.x in 0..7 && it.y in 0..7) }
    }

    @Test
    fun tinyRegionClampsAtMaxZoom() {
        val f = TileFrame.fit(GeoBox(50.0, 7.0, 50.00001, 7.00001), w, h, 512, minZoom = 3, maxZoom = 20)
        assertEquals(20, f.zoom)
        assertEquals(1024, f.tileSize)
        val p = f.pixelOf(50.000005, 7.000005)
        assertEquals(w / 2f, p.x, 1f)
        assertEquals(h / 2f, p.y, 1f)
        assertTrue(f.tiles().size in 1..6)
    }
}
