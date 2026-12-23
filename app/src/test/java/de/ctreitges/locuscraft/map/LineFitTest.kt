package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** P2-ROUTEFIT: Eine Linie liegt ganz im freien Teil der Karte, in beiden Kartenarten und bei jeder Drehung. */
class LineFitTest {
    /** MapLibre bei Dichte 2,625: Welt 512 dp, beliebige Stufen. Mapsforge: Kacheln von 256 px, nur ganze Stufen. */
    private class Kind(val name: String, val worldPx: Double, val whole: Boolean, val zooms: ClosedFloatingPointRange<Double>)

    private val kinds = listOf(Kind("MapLibre", 512 * 2.625, false, 0.0..16.0), Kind("Mapsforge", 256.0, true, 2.0..18.0))
    private val portrait = 1080 to 1900
    private val landscape = 2300 to 600

    private val loop = listOf(GeoPoint(50.34, 6.95), GeoPoint(50.38, 6.93), GeoPoint(50.39, 7.02), GeoPoint(50.35, 7.05), GeoPoint(50.34, 6.95))

    private fun fit(kind: Kind, points: List<GeoPoint>, area: MapArea, view: Pair<Int, Int>, bearing: Double) =
        LineFit.view(points, area, view.first, view.second, bearing, kind.worldPx, kind.zooms, kind.whole)

    /** Wo [point] auf dem Bildschirm liegt, unabhängig von [LineFit] gerechnet: Abstand zur Mitte, dann gedreht. */
    private fun onScreen(point: GeoPoint, view: FittedView, size: Pair<Int, Int>, bearing: Double, worldPx: Double): Pair<Double, Double> {
        val world = worldPx * 2.0.pow(view.zoom)
        val east = (WebMercator.x(point.lon) - WebMercator.x(view.center.lon)) * world
        val south = (WebMercator.y(point.lat) - WebMercator.y(view.center.lat)) * world
        val a = -bearing * PI / 180
        return size.first / 2.0 + east * cos(a) - south * sin(a) to size.second / 2.0 + east * sin(a) + south * cos(a)
    }

    @Test
    fun theWholeLineLiesInTheFreeArea() {
        for (kind in kinds) for (bearing in listOf(0.0, 37.0, 90.0, 215.0)) {
            for ((view, area) in listOf(portrait to MapArea(63, 300, 870, 1690), landscape to MapArea(210, 90, 2090, 560))) {
                val shown = fit(kind, loop, area, view, bearing)
                val spots = loop.map { onScreen(it, shown, view, bearing, kind.worldPx) }
                val name = "${kind.name}, $bearing°, $view: $spots"
                assertTrue(name, spots.all { (x, y) -> x > area.left - 1 && x < area.right + 1 && y > area.top - 1 && y < area.bottom + 1 })
                // Nicht nur irgendwo klein darin: Eine Stufe näher passte sie nicht mehr.
                val used = maxOf(
                    (spots.maxOf { it.first } - spots.minOf { it.first }) / (area.right - area.left),
                    (spots.maxOf { it.second } - spots.minOf { it.second }) / (area.bottom - area.top),
                )
                assertTrue("$name nutzt $used", used > if (kind.whole) 0.5 else 0.999)
                assertEquals(name, (area.left + area.right) / 2.0, (spots.maxOf { it.first } + spots.minOf { it.first }) / 2, 1.0)
                assertEquals(name, (area.top + area.bottom) / 2.0, (spots.maxOf { it.second } + spots.minOf { it.second }) / 2, 1.0)
            }
        }
    }

    /** 90° = Osten oben: Was im Osten liegt, steht oben. */
    @Test
    fun theBearingPointsUp() {
        val west = GeoPoint(50.35, 6.90)
        val east = GeoPoint(50.35, 7.00)
        val shown = fit(kinds[0], listOf(west, east), MapArea(0, 0, 1080, 1900), portrait, 90.0)
        val (x, y) = onScreen(east, shown, portrait, 90.0, kinds[0].worldPx)
        assertEquals(540.0, x, 1.0)
        assertEquals(0.0, y, 1.0)
    }

    @Test
    fun aShortLineIsNotShownCloserThanAllowed() {
        val short = listOf(GeoPoint(50.34, 6.95), GeoPoint(50.3401, 6.9501))
        for (kind in kinds) {
            val area = MapArea(63, 300, 870, 1690)
            val shown = fit(kind, short, area, portrait, 0.0)
            assertEquals(kind.name, kind.zooms.endInclusive, shown.zoom, 1e-9)
            val spots = short.map { onScreen(it, shown, portrait, 0.0, kind.worldPx) }
            assertEquals("mitten im freien Teil", 995.0, spots.map { it.second }.average(), 1.0)
        }
    }

    /** Weniger Platz als nichts, eine Linie genau nach Norden: Es kommt trotzdem eine gültige Ansicht heraus. */
    @Test
    fun noRoomAndAStraightLineStillGiveAView() {
        val north = listOf(GeoPoint(50.30, 6.95), GeoPoint(50.40, 6.95))
        for (kind in kinds) {
            assertEquals(6.95, fit(kind, north, MapArea(0, 0, 1080, 1900), portrait, 0.0).center.lon, 1e-6)
            val none = fit(kind, north, MapArea(200, 80, 100, 40), landscape, 0.0)
            assertTrue("$none", none.zoom in kind.zooms && none.center.lat.isFinite() && abs(none.center.lat) < 85)
        }
    }

    @Test
    fun mercatorGoesBackAndForth() {
        for (point in loop + GeoPoint(-33.9, 151.2)) {
            assertEquals(point.lat, WebMercator.lat(WebMercator.y(point.lat)), 1e-9)
            assertEquals(point.lon, WebMercator.lon(WebMercator.x(point.lon)), 1e-9)
        }
    }
}
