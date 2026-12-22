package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Treffer-Test der eigenen Ebenen auf Mapsforge (Teil 3): Radius, nächster Treffer, drehfest, Zoom. */
class MapHitTestTest {
    @Test
    fun hitWithinRadiusMissOutside() {
        val xs = doubleArrayOf(100.0)
        val ys = doubleArrayOf(100.0)
        val r = doubleArrayOf(20.0)
        assertEquals(0, MapHitTest.nearest(112.0, 116.0, xs, ys, r)) // Abstand 20 = Rand zählt
        assertNull(MapHitTest.nearest(113.0, 116.0, xs, ys, r)) // knapp außerhalb
        assertNull(MapHitTest.nearest(0.0, 0.0, DoubleArray(0), DoubleArray(0), DoubleArray(0)))
    }

    @Test
    fun nearestOfOverlappingTargetsWins() {
        val xs = doubleArrayOf(100.0, 110.0, 130.0)
        val ys = doubleArrayOf(100.0, 100.0, 100.0)
        val r = doubleArrayOf(40.0, 40.0, 40.0)
        assertEquals(1, MapHitTest.nearest(112.0, 100.0, xs, ys, r))
        assertEquals(2, MapHitTest.nearest(125.0, 100.0, xs, ys, r))
    }

    @Test
    fun ownRadiusPerTarget() {
        // Gewählter Planerpunkt ist größer: trifft weiter draußen als ein kleiner, obwohl der kleine näher liegt.
        val xs = doubleArrayOf(100.0, 160.0)
        val ys = doubleArrayOf(100.0, 100.0)
        val r = doubleArrayOf(20.0, 50.0)
        assertEquals(1, MapHitTest.nearest(125.0, 100.0, xs, ys, r))
    }

    /** Drehen der Karte dreht alle Stellen und die getippte Stelle gleich: das Ergebnis bleibt (für jede Drehung). */
    @Test
    fun resultDoesNotDependOnRotation() {
        val xs = doubleArrayOf(500.0, 540.0, 470.0, 610.0)
        val ys = doubleArrayOf(800.0, 812.0, 845.0, 790.0)
        val r = doubleArrayOf(38.0, 38.0, 38.0, 38.0)
        val taps = listOf(530.0 to 808.0, 478.0 to 835.0, 600.0 to 760.0, 700.0 to 700.0, 505.0 to 803.0)
        val expected = taps.map { (x, y) -> MapHitTest.nearest(x, y, xs, ys, r) }
        assertEquals(listOf(1, 2, 3, null, 0), expected)
        for (deg in 0 until 360 step 7) {
            val a = Math.toRadians(deg.toDouble())
            val px = 540.0
            val py = 1100.0
            fun rx(x: Double, y: Double) = px + (x - px) * cos(a) - (y - py) * sin(a)
            fun ry(x: Double, y: Double) = py + (x - px) * sin(a) + (y - py) * cos(a)
            val rxs = DoubleArray(xs.size) { rx(xs[it], ys[it]) }
            val rys = DoubleArray(xs.size) { ry(xs[it], ys[it]) }
            val got = taps.map { (x, y) -> MapHitTest.nearest(rx(x, y), ry(x, y), rxs, rys, r) }
            assertEquals("Drehung $deg°", expected, got)
        }
    }

    /**
     * Namen stehen aufrecht unter dem Punkt (Rechteck −20…20 × 24…44 Bildpunkte). Ohne Drehung trifft ein Tippen 30 px
     * südlich der Stelle; ist das Kartenbild um 90° im Uhrzeigersinn gedreht, liegt „unter dem Punkt“ auf dem
     * Bildschirm in der Welt östlich davon (Weltvektor = Bildschirmvektor um −90° gedreht).
     */
    @Test
    fun screenBoxFollowsTheRotationOfTheImage() {
        fun hit(dx: Double, dy: Double, degrees: Double) = MapHitTest.inScreenBox(dx, dy, degrees, MapHitTest.labelBox(36.0, 26.0, 16.0, 2.0))
        assertTrue(hit(0.0, 30.0, 0.0))
        assertFalse(hit(0.0, -30.0, 0.0)) // über dem Punkt
        assertFalse(hit(25.0, 30.0, 0.0)) // seitlich daneben
        assertTrue(hit(30.0, 0.0, 90.0))
        assertFalse(hit(0.0, 30.0, 90.0))
        assertTrue(hit(-30.0, 0.0, -90.0))
        assertTrue(hit(0.0, -30.0, 180.0))
        // Symbol-Quadrat ±20: Ecke trifft, knapp daneben nicht; bei 45° ragt die Ecke weiter hinaus.
        val icon = MapHitTest.iconBox(40.0)
        assertTrue(MapHitTest.inScreenBox(19.0, 19.0, 0.0, icon))
        assertFalse(MapHitTest.inScreenBox(21.0, 0.0, 0.0, icon))
        assertTrue(MapHitTest.inScreenBox(27.0, 0.0, 45.0, icon))
    }

    @Test
    fun labelBoxSurroundsTheNameBelowThePoint() {
        val box = MapHitTest.labelBox(widthPx = 100.0, offsetPx = 63.0, heightPx = 47.0, haloPx = 5.0)
        assertEquals(-55.0, box.left, 0.0)
        assertEquals(55.0, box.right, 0.0)
        assertEquals(58.0, box.top, 0.0)
        assertEquals(115.0, box.bottom, 0.0)
    }

    /** Symbol vor Name: nächstes Ziel, dessen Rechteck die Stelle enthält; leere Liste und Fehlgriff = null. */
    @Test
    fun nearestInBoxPicksTheClosestContainingTarget() {
        val xs = doubleArrayOf(100.0, 130.0, 400.0)
        val ys = doubleArrayOf(100.0, 100.0, 100.0)
        val icon = MapHitTest.iconBox(40.0)
        assertEquals(1, MapHitTest.nearestInBox(118.0, 105.0, xs, ys, 0.0) { icon }) // in beiden Quadraten, näher an 1
        assertEquals(0, MapHitTest.nearestInBox(110.0, 105.0, xs, ys, 0.0) { icon })
        assertNull(MapHitTest.nearestInBox(250.0, 100.0, xs, ys, 0.0) { icon })
        assertNull(MapHitTest.nearestInBox(0.0, 0.0, DoubleArray(0), DoubleArray(0), 0.0) { icon })
        // Eigenes Rechteck je Ziel: nur Ziel 2 hat einen breiten Namen unter sich.
        val boxes = listOf(icon, icon, MapHitTest.labelBox(300.0, 26.0, 16.0, 2.0))
        assertEquals(2, MapHitTest.nearestInBox(300.0, 135.0, xs, ys, 0.0) { boxes[it] })
    }

    /** Mit Stellen: derselbe Abstand auf der Erde ist eine Zoomstufe höher doppelt so viele Bildpunkte. */
    @Test
    fun geoVersionScalesWithZoom() {
        val target = GeoPoint(50.3861, 7.0111)
        val mapSize14 = 512.0 * 2.625 * (1 shl 14)
        // 30 Bildpunkte östlich bei Zoom 14.
        val tap = GeoPoint(target.lat, target.lon + 30.0 / mapSize14 * 360.0)
        val xs = doubleArrayOf(WebMercator.x(target.lon))
        val ys = doubleArrayOf(WebMercator.y(target.lat))
        val r = doubleArrayOf(40.0)
        assertEquals(0, MapHitTest.nearest(tap, xs, ys, r, mapSize14))
        assertNull(MapHitTest.nearest(tap, xs, ys, r, mapSize14 * 2))
        assertNull(MapHitTest.nearest(tap, DoubleArray(0), DoubleArray(0), DoubleArray(0), mapSize14))
    }

    @Test
    fun webMercatorMatchesSlippyTiles() {
        // OSM-Kachel z10 für 50,0° N / 7,01111° O: x 531, y 347 (Formel der OSM-Kachelnamen).
        assertEquals(531.0, floor(WebMercator.x(7.01111) * 1024), 0.0)
        assertEquals(347.0, floor(WebMercator.y(50.0) * 1024), 0.0)
        assertEquals(0.5, WebMercator.y(0.0), 1e-12)
        assertEquals(0.0, WebMercator.x(-180.0), 0.0)
        assertEquals(1.0, WebMercator.x(180.0), 0.0)
        assertEquals(0.0, WebMercator.y(90.0), 1e-9) // abgeschnitten wie Web-Mercator
    }
}
