package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.share.GeoBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Welche Gebiete, welcher Kartenteil und welche Größe zu einem Ausschnitt gehören (data-and-guides.md A.2, A.5). */
class AreaRegionTest {
    private fun visible(south: Double, west: Double, north: Double, east: Double) = AreaRegion.visible(GeoBox(south, west, north, east))

    @Test
    fun oneAreaOfEachKindWhenTheViewLiesInside() {
        val trier = visible(49.6, 6.4, 49.9, 6.8)
        assertEquals(listOf("N49E006"), trier.elevation)
        assertEquals(listOf("E5_N45"), trier.routing)
        assertEquals(LoadSize(254_655_971), AreaSizes.routing(trier.routing))
        assertEquals(LoadSize(5_000_000, 10_000_000), AreaSizes.elevation(trier.elevation))
        assertFalse(trier.isTooLarge)
    }

    @Test
    fun fourAreasAtACorner() {
        val corner = visible(49.5, 9.5, 50.5, 10.5) // hier stoßen vier Höhengebiete und vier Routing-Kacheln zusammen
        assertEquals(listOf("N50E009", "N50E010", "N49E009", "N49E010"), corner.elevation)
        assertEquals(listOf("E5_N50", "E10_N50", "E5_N45", "E10_N45"), corner.routing)
        assertEquals(LoadSize(182_938_623L + 125_807_560 + 254_655_971 + 200_137_953), AreaSizes.routing(corner.routing))
        assertEquals(LoadSize(20_000_000, 40_000_000), AreaSizes.elevation(corner.elevation))
    }

    @Test
    fun aViewThatOnlyTouchesTheLineNeedsNoNeighbour() {
        val exact = visible(50.0, 6.0, 51.0, 7.0)
        assertFalse("genau 1,0 Grad gilt noch, so groß ist der Ausschnitt nach „Näher heran“", exact.isTooLarge)
        assertEquals(listOf("N50E006"), exact.elevation)
        assertEquals(listOf("E5_N50"), exact.routing)
    }

    @Test
    fun neverMoreThanFourAreasInAnAllowedView() {
        var lat = -89.9
        while (lat < 89) {
            var lon = -180.0
            while (lon < 180) {
                val region = visible(lat, lon, lat + 1, lon + 1)
                assertFalse("$lat $lon", region.isTooLarge)
                assertTrue("$lat $lon ${region.elevation}", region.elevation.size in 1..4)
                assertTrue("$lat $lon ${region.routing}", region.routing.size in 1..4)
                lon += 0.35
            }
            lat += 0.35
        }
    }

    @Test
    fun aViewOverOneDegreeOffersNothing() {
        for (region in listOf(visible(50.0, 6.0, 51.01, 6.5), visible(50.0, 6.0, 50.5, 7.01), visible(-90.0, -180.0, 90.0, 180.0), visible(10.0, -200.0, 20.0, 200.0))) {
            assertTrue(region.isTooLarge)
            assertEquals(emptyList<String>(), region.elevation + region.routing)
        }
    }

    @Test
    fun theDateLineSplitsNothingWrong() {
        val expected = listOf("S17E179", "S17W180")
        for (region in listOf(visible(-16.8, 179.6, -16.2, 180.4), visible(-16.8, 179.6, -16.2, -179.6), visible(-16.8, -180.4, -16.2, -179.6))) {
            assertFalse(region.isTooLarge)
            assertEquals(expected, region.elevation)
            assertEquals(listOf("E175_S20", "W180_S20"), region.routing)
            assertEquals(180.0, Math.abs(region.centerLon), 1e-9)
            assertTrue(region.samplePoints.all { it.lon in -180.0..180.0 && Math.abs(it.lon) > 179.5 })
        }
        assertEquals(listOf("N50E179"), visible(50.2, 179.2, 50.8, 180.0).elevation)
        assertEquals(listOf("N89E010"), visible(89.5, 10.2, 90.0, 10.8).elevation)
    }

    @Test
    fun theCenterDecidesTheMapPart() {
        assertEquals(MapPart.NORTH, MapPart.forCenter(51.2))
        assertEquals(MapPart.MID, MapPart.forCenter(51.199))
        assertEquals(MapPart.MID, MapPart.forCenter(49.6))
        assertEquals(MapPart.SOUTH, MapPart.forCenter(49.599))
    }

    @Test
    fun everyGermanViewFitsIntoOnePart() {
        var lat = 47.7
        while (lat < 54.6) {
            val box = MapPart.forCenter(lat).bounds
            assertTrue("$lat", lat - 0.5 >= box.south && lat + 0.5 <= box.north)
            lat += 0.01
        }
    }

    @Test
    fun withoutAMapTheFieldAroundTheLocationCounts() {
        val here = AreaRegion.around(50.1, 6.9)
        assertEquals(0.5, here.box.north - here.box.south, 1e-9)
        assertEquals(0.5, here.box.lonSpan, 1e-9)
        assertEquals(listOf("N50E006", "N50E007", "N49E006", "N49E007"), here.elevation)
        for (part in MapPart.entries) { // ohne Standort: der angetippte Teil
            assertEquals(part, MapPart.forCenter(AreaRegion.around(part.bounds.centerLat, part.bounds.centerLon).centerLat))
        }
    }

    @Test
    fun sizesOfUnknownTilesAreARange() {
        assertEquals(LoadSize(100_000_000, 450_000_000), AreaSizes.routing(listOf("W5_N40")))
        assertEquals(LoadSize(282_938_623, 632_938_623), AreaSizes.routing(listOf("E5_N50", "W5_N40")))
        assertEquals(LoadSize.NONE, AreaSizes.routing(emptyList()))
    }

    @Test
    fun theFileNameTellsThePart() {
        assertEquals(MapPart.MID, MapPart.ofFile("Germany-Mid.map"))
        assertEquals(MapPart.MID, MapPart.ofFile("germany-mid.MAP"))
        assertNull(MapPart.ofFile("Rheinland-Pfalz.map"))
        assertNull(MapPart.ofFile("Germany-Mid.pmtiles"))
    }
}
