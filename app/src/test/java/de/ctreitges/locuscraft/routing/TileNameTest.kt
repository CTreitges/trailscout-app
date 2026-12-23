package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bedrohungsmodell R5: nur Kachelnamen nach Muster, nie Pfade aus Meldungen. */
class TileNameTest {
    @Test
    fun nearTilesReachSevenKilometresOverTheBorder() {
        fun near(vararg points: GeoPoint) = TileName.tilesNear(points.toList())
        assertEquals("zuerst die der Luftlinie", listOf("E5_N50", "E5_N45"), near(GeoPoint(50.06, 6.95), GeoPoint(50.3, 6.95)))
        assertEquals(listOf("E5_N50"), near(GeoPoint(50.08, 6.95), GeoPoint(50.3, 6.95)))
        assertEquals("Ostgrenze", listOf("E5_N50", "E10_N50"), near(GeoPoint(50.3, 9.94)))
        assertEquals("Ecke", setOf("E5_N50", "E5_N45", "E10_N50", "E10_N45"), near(GeoPoint(50.06, 9.94)).toSet())
        assertEquals("Ende der Welt", listOf("E175_N85"), near(GeoPoint(90.0, 180.0)))
    }

    @Test
    fun validNames() {
        listOf("E5_N50", "E5_N45", "W10_S35", "E175_N85").forEach { assertTrue(it, TileName.isValid(it)) }
    }

    @Test
    fun invalidNamesAreRejected() {
        listOf("", "E5N50", "../E5_N50", "E5_N50/../../x", "E5_N50.rd5", "e5_n50", "E1234_N50", "E5_N50 ").forEach {
            assertFalse(it, TileName.isValid(it))
        }
    }

    @Test
    fun nameFromEngineMessage() {
        assertEquals("E5_N45", TileName.fromMissingMessage("datafile E5_N45.rd5 not found"))
        assertNull(TileName.fromMissingMessage("datafile ../../etc/passwd.rd5 not found"))
        assertNull(TileName.fromMissingMessage("no track found"))
        assertNull(TileName.fromMissingMessage(null))
    }

    @Test
    fun nameFromMessageAboutABrokenTile() {
        assertEquals("E5_N45", TileName.fromBrokenMessage("lookup version mismatch (old rd5?) lookups.dat=11 E5_N45.rd5=10"))
        assertEquals("W5_N50", TileName.fromBrokenMessage("error reading datafile W5_N50.rd5: java.lang.Exception"))
        assertNull("kein Gebiet nach 5°-Raster", TileName.fromBrokenMessage("lookups.dat=11 E7_N51.rd5=10"))
        assertNull(TileName.fromBrokenMessage("lookups.dat=11 ../../geheim.rd5=10"))
        assertNull("nur ein Teil eines anderen Namens", TileName.fromBrokenMessage("lookups.dat=11 WE5_N45.rd5=10"))
        assertNull(TileName.fromBrokenMessage("file of size 32924 too short, should be 65848"))
    }

    // Kachelwahl aus Punkten (B1): Südwest-Ecke auf 5° abgerundet wie BRouter NodesCache.fileForSegment
    @Test
    fun tileForPoint() {
        assertEquals("E5_N50", TileName.forPoint(50.36, 6.95)) // Nürburg, über 50° N
        assertEquals("E5_N45", TileName.forPoint(49.97, 6.52)) // Bitburg, knapp unter 50° N
        assertEquals("E5_N50", TileName.forPoint(50.0, 5.0)) // Ecke gehört zur Kachel nordöstlich davon
        assertEquals("E5_N45", TileName.forPoint(49.999999, 9.999999))
        assertEquals("W5_N50", TileName.forPoint(51.5, -0.12)) // London: westlich von 0°
        assertEquals("E0_N50", TileName.forPoint(51.5, 0.0))
        assertEquals("W75_S35", TileName.forPoint(-33.45, -70.67)) // Santiago: Süden und Westen
        assertEquals("E175_N85", TileName.forPoint(90.0, 180.0)) // Ränder → letzte Kachel
        assertEquals("W180_S90", TileName.forPoint(-90.0, -180.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun tileForInvalidPointIsRejected() {
        TileName.forPoint(Double.NaN, 7.0)
    }

    @Test
    fun tilesForRouteAcrossBorder() {
        val adenau = GeoPoint(50.384, 6.934)
        val bitburg = GeoPoint(49.967, 6.527)
        assertEquals(listOf("E5_N50", "E5_N45"), TileName.tilesFor(listOf(adenau, bitburg)))
        assertEquals(listOf("E5_N50"), TileName.tilesFor(listOf(adenau, GeoPoint(50.36, 6.95))))
        assertEquals(emptyList<String>(), TileName.tilesFor(emptyList()))
    }

    @Test
    fun tilesForCrossesTileBetweenPoints() {
        // Start in E5_N45, Ziel in E10_N50: die Luftlinie kreuzt 10° O bei 49,8° N, also erst E10_N45
        assertEquals(
            listOf("E5_N45", "E10_N45", "E10_N50"),
            TileName.tilesFor(listOf(GeoPoint(49.0, 9.0), GeoPoint(51.0, 11.5))),
        )
        // Zwischenpunkt wird mitgezählt, Doppelte nicht
        assertEquals(
            listOf("E5_N50", "E10_N50"),
            TileName.tilesFor(listOf(GeoPoint(50.5, 7.0), GeoPoint(50.5, 11.0), GeoPoint(50.6, 7.1))),
        )
    }

    @Test
    fun tilesForMapArea() {
        // Eifel-Karte 6,0–7,5° O, 49,8–50,8° N → Nord- und Südkachel
        assertEquals(listOf("E5_N50", "E5_N45"), TileName.tilesForArea(6.0, 49.8, 7.5, 50.8))
        assertEquals(listOf("E5_N50", "E10_N50", "E5_N45", "E10_N45"), TileName.tilesForArea(9.0, 49.0, 11.0, 51.0))
    }

    @Test
    fun tilesForAreaEdgeOnGridLineAddsNoExtraTile() { // Review PR #14: Rand genau auf 5° brachte Nachbarkacheln
        assertEquals(listOf("E5_N45"), TileName.tilesForArea(5.0, 45.0, 10.0, 50.0))
    }

    @Test
    fun tilesForAreaWithBrokenBoundsIsEmptyNotCrash() { // Review PR #14: kaputter Kartenkopf ließ Einstellungen abstürzen
        assertEquals(emptyList<String>(), TileName.tilesForArea(6.0, 49.8, 7.5, 95.0))
        assertEquals(emptyList<String>(), TileName.tilesForArea(-214.0, 49.8, 7.5, 50.8))
        assertEquals(emptyList<String>(), TileName.tilesForArea(Double.NaN, 49.8, 7.5, 50.8))
    }

    @Test
    fun areaFromName() {
        assertEquals(TileArea(5, 50), TileName.area("E5_N50"))
        assertEquals(TileArea(-75, -35), TileName.area("W75_S35"))
        assertNull(TileName.area("E7_N50")) // kein 5°-Raster
        assertNull(TileName.area("E180_N50")) // außerhalb
        assertNull(TileName.area("../E5_N50"))
    }
}
