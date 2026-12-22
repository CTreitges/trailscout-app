package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

class MapSwitchTest {
    // Grenzen wie in den echten Dateien aus dem Container (Eifel-Karte, Nürburg-Probe).
    private val eifel = MapBounds(west = 5.85, south = 49.85, east = 7.45, north = 50.85)
    private val probe = MapBounds(west = 6.88, south = 50.30, east = 7.02, north = 50.38)

    // Kartenansicht eines Pixel 9 hochkant (ohne Statuszeile und Knopfleiste), in dp.
    private fun view(center: GeoPoint, zoom: Double) = CameraView(center, zoom, widthDp = 411.0, heightDp = 650.0)

    private val inProbe = GeoPoint(50.34, 6.95)
    private val badMuenstereifel = GeoPoint(50.55, 6.76) // in der Eifel, außerhalb der Probe

    @Test
    fun viewOutsideNewMapJumpsToMapAreaWithoutGrayEdge() {
        val result = MapSwitch.camera(probe, view(GeoPoint(eifel.centerLat, eifel.centerLon), 9.0), following = false, location = null)
        val jump = result as SwitchCamera.Jump
        assertEquals(probe.centerLat, jump.center.lat, 1e-3) // Mercator-Mitte, weicht um ~2e-5° vom Mittelwert ab
        assertEquals(probe.centerLon, jump.center.lon, 1e-9)
        assertEquals(false, jump.stopFollowing)
        assertFillsScreen(probe, jump)
    }

    /** Todo 01a23189-9c40, im Container rot reproduziert (Hamburg, Eifel-Karte → grau): Start folgt nicht ins Graue. */
    @Test
    fun startFollowOutsideMapStaysOnMapArea() {
        assertEquals(StartFollow.STAY, MapSwitch.startFollow(eifel, GeoPoint(53.5511, 9.9937)))
        assertEquals(StartFollow.STAY, MapSwitch.startFollow(probe, badMuenstereifel))
    }

    @Test
    fun startFollowInsideMapFollows() {
        assertEquals(StartFollow.FOLLOW, MapSwitch.startFollow(eifel, inProbe))
        assertEquals(StartFollow.FOLLOW, MapSwitch.startFollow(probe, inProbe))
    }

    @Test
    fun startFollowWithoutPositionWaitsWithoutBoundsFollows() {
        assertEquals(StartFollow.WAIT, MapSwitch.startFollow(eifel, null))
        // Karte ohne Gebiet im Kopf: wie vorher sofort folgen (nichts zu schützen)
        assertEquals(StartFollow.FOLLOW, MapSwitch.startFollow(null, null))
        assertEquals(StartFollow.FOLLOW, MapSwitch.startFollow(null, GeoPoint(53.5511, 9.9937)))
    }

    @Test
    fun startFollowAcrossDateLine() {
        val pacific = MapBounds(west = 170.0, south = -20.0, east = -170.0, north = 0.0)
        assertEquals(StartFollow.FOLLOW, MapSwitch.startFollow(pacific, GeoPoint(-10.0, 179.5)))
        assertEquals(StartFollow.STAY, MapSwitch.startFollow(pacific, GeoPoint(-10.0, 160.0)))
    }

    @Test
    fun followingWithLocationInsideNewMapStays() {
        val result = MapSwitch.camera(probe, view(inProbe, 15.0), following = true, location = inProbe)
        assertEquals(SwitchCamera.Stay, result)
    }

    @Test
    fun followingWithLocationOutsideJumpsAndStopsFollowing() {
        val result = MapSwitch.camera(probe, view(badMuenstereifel, 15.0), following = true, location = badMuenstereifel)
        val jump = result as SwitchCamera.Jump
        assertEquals(true, jump.stopFollowing)
        assertFillsScreen(probe, jump)
    }

    @Test
    fun followingWithoutPositionJumpsAndStopsFollowing() {
        val result = MapSwitch.camera(probe, view(badMuenstereifel, 15.0), following = true, location = null)
        assertEquals(true, (result as SwitchCamera.Jump).stopFollowing)
    }

    @Test
    fun viewAlreadyInsideNewMapStays() {
        val result = MapSwitch.camera(eifel, view(inProbe, 13.0), following = false, location = null)
        assertEquals(SwitchCamera.Stay, result)
    }

    @Test
    fun centerInsideButNewMapSmallerThanViewJumps() {
        // Mitte liegt in der Probe, bei Zoom 9 ist die Probe aber viel kleiner als der Bildschirm: sonst grauer Rand.
        val result = MapSwitch.camera(probe, view(inProbe, 9.0), following = false, location = null)
        assertFillsScreen(probe, result as SwitchCamera.Jump)
    }

    @Test
    fun tinyMapIsCappedAtMaxZoom() {
        val tiny = MapBounds(west = 6.95, south = 50.34, east = 6.9501, north = 50.3401)
        assertEquals(MapSwitch.MAX_ZOOM, MapSwitch.fillZoom(tiny, 411.0, 650.0), 1e-9)
    }

    @Test
    fun worldMapJumpsToEquatorNotToPole() {
        // Grenzen bis ±90°: Web-Mercator endet bei ±85,05°, sonst landete die Mitte am Pol (Review-Befund).
        val world = MapBounds(west = -180.0, south = -90.0, east = 180.0, north = 90.0)
        // „Folgen“ ohne Position springt immer — so prüft der Test nur die Sprungmitte.
        val jump = MapSwitch.camera(world, view(badMuenstereifel, 15.0), following = true, location = null) as SwitchCamera.Jump
        assertEquals(0.0, jump.center.lat, 1e-6)
        assertTrue(jump.zoom.isFinite())
    }

    @Test
    fun mapAcrossDateLineContainsViewNearIt() {
        val fiji = MapBounds(west = 170.0, south = -20.0, east = -170.0, north = -10.0)
        val result = MapSwitch.camera(fiji, view(GeoPoint(-15.0, 179.5), 10.0), following = false, location = null)
        assertEquals(SwitchCamera.Stay, result)
    }

    /** Sichtbares Rechteck nach dem Sprung (512-dp-Kacheln, Web-Mercator) liegt ganz in der Karte: kein grauer Rand. */
    private fun assertFillsScreen(map: MapBounds, jump: SwitchCamera.Jump) {
        val worldDp = 512.0 * 2.0.pow(jump.zoom)
        val halfLon = 180.0 * 411.0 / worldDp
        val centerY = ln(tan(PI / 4 + Math.toRadians(jump.center.lat) / 2))
        val halfY = PI * 650.0 / worldDp
        fun lat(y: Double) = Math.toDegrees(atan(sinh(y)))
        val eps = 1e-9
        assertTrue("west ${jump.center.lon - halfLon}", jump.center.lon - halfLon >= map.west - eps)
        assertTrue("ost ${jump.center.lon + halfLon}", jump.center.lon + halfLon <= map.east + eps)
        assertTrue("süd ${lat(centerY - halfY)}", lat(centerY - halfY) >= map.south - eps)
        assertTrue("nord ${lat(centerY + halfY)}", lat(centerY + halfY) <= map.north + eps)
    }
}
