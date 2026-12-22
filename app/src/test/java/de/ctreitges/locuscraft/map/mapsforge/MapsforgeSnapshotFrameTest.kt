package de.ctreitges.locuscraft.map.mapsforge

import de.ctreitges.locuscraft.map.TileFrame
import de.ctreitges.locuscraft.share.GeoBox
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mapsforge.core.model.Tile
import org.mapsforge.core.util.MercatorProjection

/**
 * Das Mapsforge-Kartenbild legt Mapsforge-Kacheln nach [TileFrame] ins Bild und zeichnet die Linie nach
 * [TileFrame.pixelOf]. Beides muss zu Mapsforges eigener Rechnung passen: Kachel-Ursprung und Stelle → Bildpunkt.
 */
class MapsforgeSnapshotFrameTest {
    private val region = GeoBox(south = 50.2995, west = 6.8820, north = 50.3845, east = 7.0240)

    @Test
    fun pixelOfMatchesMapsforgeProjection() {
        val f = TileFrame.fit(region, 1080, 810, 512, 3, 20)
        val mapSize = MercatorProjection.getMapSize(f.zoom.toByte(), f.tileSize)
        for ((lat, lon) in listOf(50.3120 to 6.9050, 50.3434 to 6.9524, 50.3720 to 7.0010)) {
            val p = f.pixelOf(lat, lon)
            assertEquals(MercatorProjection.longitudeToPixelX(lon, mapSize) - f.left, p.x.toDouble(), 0.01)
            assertEquals(MercatorProjection.latitudeToPixelY(lat, mapSize) - f.top, p.y.toDouble(), 0.01)
        }
    }

    @Test
    fun tilePlacementMatchesMapsforgeTileOrigin() {
        val f = TileFrame.fit(region, 1080, 810, 512, 3, 20)
        f.tiles().forEach { t ->
            val origin = Tile(t.x, t.y, f.zoom.toByte(), f.tileSize).origin
            assertEquals(origin.x - f.left, t.left.toDouble(), 0.0)
            assertEquals(origin.y - f.top, t.top.toDouble(), 0.0)
        }
    }
}
