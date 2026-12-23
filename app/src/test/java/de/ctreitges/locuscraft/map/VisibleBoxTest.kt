package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.area.AreaFinder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** P2-AREASHEET: Das Rechteck umfasst genau, was auf dem Bildschirm zu sehen ist, auch bei gedrehter und geneigter Karte. */
class VisibleBoxTest {
    private val here = GeoPoint(50.3356, 6.9475)
    private val width = 1080
    private val height = 1900
    private val world = 256 * 2.0.pow(12)

    private fun box(bearing: Double, center: GeoPoint = here, worldPx: Double = world) = VisibleBox.of(center, width, height, bearing, worldPx)!!

    /** Welche Stelle in einer Bildschirmecke liegt: Abstand zur Mitte in Bildpunkten, zurückgedreht. */
    private fun corners(bearing: Double): List<GeoPoint> {
        val turn = bearing * PI / 180
        return listOf(-width / 2.0 to -height / 2.0, width / 2.0 to -height / 2.0, width / 2.0 to height / 2.0, -width / 2.0 to height / 2.0).map { (right, down) ->
            val east = right * cos(turn) - down * sin(turn)
            val south = right * sin(turn) + down * cos(turn)
            GeoPoint(WebMercator.lat(WebMercator.y(here.lat) + south / world), WebMercator.lon(WebMercator.x(here.lon) + east / world))
        }
    }

    @Test
    fun theBoxEnclosesTheScreenAtEveryBearingAndNotMore() {
        for (bearing in listOf(0.0, 30.0, 90.0, 135.0, 200.0, 359.0)) {
            val box = box(bearing)
            val corners = corners(bearing)
            assertEquals("Norden bei $bearing°", corners.maxOf { it.lat }, box.north, 1e-9)
            assertEquals("Süden bei $bearing°", corners.minOf { it.lat }, box.south, 1e-9)
            assertEquals("Westen bei $bearing°", corners.minOf { it.lon }, box.west, 1e-9)
            assertEquals("Osten bei $bearing°", corners.maxOf { it.lon }, box.east, 1e-9)
        }
    }

    @Test
    fun northUpTheWidthIsTheScreenWidth() {
        val box = box(0.0)
        assertEquals(360.0 * width / world, box.east - box.west, 1e-9)
        assertTrue("quer gelegt breiter", box(90.0).run { east - west } > box.east - box.west)
    }

    @Test
    fun withoutASizeThereIsNoBox() {
        assertNull(VisibleBox.of(here, 0, height, 0.0, world))
        assertNull(VisibleBox.of(here, width, 0, 0.0, world))
    }

    @Test
    fun theWholeWorldAndTheDateLineStayUsable() {
        assertEquals(GeoBox(-85.051, -180.0, 85.051, 180.0), box(0.0, worldPx = 256.0).run { copy(south = south.cut(), north = north.cut()) })
        val region = AreaRegion.visible(box(0.0, GeoPoint(-17.0, 179.99)))
        assertEquals(listOf("S17E179", "S17W180", "S18E179", "S18W180").sorted(), region.elevation.sorted())
    }

    /** Geneigte Ansicht wie bei MapLibre gerechnet: Das Auge steht 1,5 Bildschirmhöhen vor der Mitte. */
    private inner class Tilted(val tilt: Double, val bearing: Double, val center: GeoPoint = here, val worldPx: Double = world) {
        val flat = box(bearing, center, worldPx)
        private val lean = tilt * PI / 180

        /** Was an einer Bildschirmstelle liegt, in Bildpunkten von der Mitte. Am Himmel wie MapLibre: die Stelle unter der Kamera. */
        fun spot(right: Double, up: Double): GeoPoint {
            val eye = 1.5 * height
            val depth = eye * cos(lean) - up * sin(lean)
            val ahead = if (depth > 0) eye * up / depth else -eye * sin(lean)
            val side = if (depth > 0) eye * cos(lean) * right / depth else 0.0
            val turn = bearing * PI / 180
            val lon = WebMercator.lon(WebMercator.x(center.lon) + (side * cos(turn) + ahead * sin(turn)) / worldPx)
            return GeoPoint(
                WebMercator.lat(WebMercator.y(center.lat) - (ahead * cos(turn) - side * sin(turn)) / worldPx),
                if (lon > 180) lon - 360 else if (lon < -180) lon + 360 else lon,
            )
        }

        fun box(): GeoBox = VisibleBox.tilted(
            flat, center, bearing, top = listOf(-1, 1).map { spot(it * width / 2.0, height / 2.0) }, bottom = listOf(-1, 1).map { spot(it * width / 2.0, -height / 2.0) },
        )
    }

    private val bearings = listOf(0.0, 40.0, 90.0, 200.0)

    @Test
    fun theTiltedBoxHoldsEverythingOnTheScreenAndHardlyMore() {
        for (tilt in listOf(0.0, 20.0, 40.0, 60.0)) for (bearing in bearings) {
            val view = Tilted(tilt, bearing)
            val box = view.box()
            val name = "Neigung $tilt°, Drehung $bearing°"
            val spots = (-10..10).flatMap { x -> (-10..10).map { y -> view.spot(x * width / 20.0, y * height / 20.0) } }
            spots.forEach { assertTrue("$name: $it fehlt in $box", it.lat in box.south - 1e-9..box.north + 1e-9 && it.lon in box.west - 1e-9..box.east + 1e-9) }
            val seen = (spots.maxOf { it.lat } - spots.minOf { it.lat }) * (spots.maxOf { it.lon } - spots.minOf { it.lon })
            assertEquals("$name: Fläche gegen das, was zu sehen ist", 1.0, (box.north - box.south) * (box.east - box.west) / seen, 0.12)
        }
    }

    @Test
    fun withoutTiltNothingChanges() = bearings.forEach { bearing ->
        val (flat, box) = Tilted(0.0, bearing).run { flat to box() }
        assertEquals(flat.north, box.north, 1e-9)
        assertEquals(flat.south, box.south, 1e-9)
        assertEquals(flat.west, box.west, 1e-9)
        assertEquals(flat.east, box.east, 1e-9)
    }

    @Test
    fun theSheetNamesTheAreasFarAheadOnATiltedMap() {
        val north = Tilted(40.0, 0.0, GeoPoint(50.7, 6.9475))
        assertEquals("flach gerechnet fehlte der Norden", listOf("N50E006", "N50E007"), AreaRegion.visible(north.flat).elevation)
        assertEquals(listOf("N51E006", "N51E007", "N50E006", "N50E007"), AreaRegion.visible(north.box()).elevation)

        val overTheDateLine = Tilted(40.0, 90.0, GeoPoint(-17.5, 179.6))
        assertEquals(listOf("S18E179"), AreaRegion.visible(overTheDateLine.flat).elevation)
        assertEquals(listOf("S18E179", "S18W180"), AreaRegion.visible(overTheDateLine.box()).elevation)
    }

    @Test
    fun aViewThatReachesTooFarAsksToComeCloserAndCloserEnds() = runTest {
        for (bearing in bearings) {
            var at = MapPosition(here, 12.0, bearing)
            fun box() = Tilted(60.0, at.bearing, at.center!!, 256 * 2.0.pow(at.zoom)).box()
            assertFalse("flach gerechnet reichte es", AreaRegion.visible(Tilted(60.0, bearing).flat).isTooLarge)
            val finder = AreaFinder({ true }, { true }, ::box, { at }, { at = it }, here = { null })
            val before = finder.find()!!
            assertTrue("Drehung $bearing°: ${before.box}", before.isTooLarge)

            val region = finder.closer(before)

            assertFalse("Drehung $bearing°: ${region.box}", region.isTooLarge)
            assertEquals("Drehung $bearing°: das Blatt meint, was die Karte zeigt", AreaRegion.visible(box()).box, region.box)
            assertTrue("Drehung $bearing°: unnötig nah", maxOf(region.box.north - region.box.south, region.box.lonSpan) > 0.9)
        }
    }

    @Test
    fun aViewIntoTheSkyIsTooLargeNeverSmall() {
        for (bearing in bearings) {
            val view = Tilted(75.0, bearing)
            assertFalse(AreaRegion.visible(view.flat).isTooLarge)
            assertTrue("Drehung $bearing°: ${view.box()}", AreaRegion.visible(view.box()).isTooLarge)
        }
    }

    private fun Double.cut() = (this * 1000).toInt() / 1000.0
}
