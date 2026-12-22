package de.ctreitges.locuscraft.elevation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/** Höhe lesen: Zahl, die der Nutzer sähe, an bekannten Stellen einer selbst gebauten Datei (Bedrohungsmodell E5, E7). */
class HgtReaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var dir: File
    private val step = 1.0 / 3600

    @Before
    fun folder() {
        dir = tmp.newFolder("dem")
    }

    /** Leere Datei richtiger Größe (überall 0 m) mit einzelnen Werten: (Zeile ab Norden, Spalte ab Westen) → Meter. */
    private fun tile(name: String, vararg values: Pair<Pair<Int, Int>, Int>) {
        RandomAccessFile(File(dir, "$name.hgt"), "rw").use { f ->
            f.setLength(25_934_402)
            for ((at, meters) in values) {
                f.seek((at.first * 3601L + at.second) * 2)
                f.writeShort(meters)
            }
        }
    }

    private fun height(lat: Double, lon: Double) = HgtReader(dir).elevationAt(lat, lon)

    private fun assertHeight(expected: Double, lat: Double, lon: Double) =
        assertEquals(expected, height(lat, lon) ?: error("keine Höhe bei $lat, $lon"), 0.01)

    @Test
    fun readsTheValueAtItsPlace() { // Zeile 0 ist der Nordrand, Spalte 0 der Westrand
        tile("N50E006", (0 to 0) to 100, (0 to 3600) to 200, (3600 to 0) to 300, (3600 to 3600) to 400, (900 to 1800) to 692)
        assertHeight(100.0, 51.0, 6.0)
        assertHeight(300.0, 50.0, 6.0)
        assertHeight(692.0, 50.75, 6.5)
        assertHeight(200.0, 51.0, 7.0)
        assertHeight(400.0, 50.0, 7.0)
    }

    @Test
    fun averagesTheFourNeighboursByDistance() {
        tile("N50E006", (1800 to 1800) to 100, (1800 to 1801) to 200, (1801 to 1800) to 300, (1801 to 1801) to 400)
        assertHeight(250.0, 50.5 - step / 2, 6.5 + step / 2) // Mitte
        assertHeight(125.0, 50.5, 6.5 + step / 4) // ein Viertel nach Osten
        assertHeight(150.0, 50.5 - step / 4, 6.5) // ein Viertel nach Süden
    }

    @Test
    fun southAndWestAreReadFromTheRightCorner() {
        tile("S34W071", (0 to 0) to 10, (1800 to 900) to 6961)
        assertHeight(6961.0, -33.5, -70.75)
        assertHeight(10.0, -33.0, -71.0)
    }

    @Test
    fun negativeHeightsStayNegative() {
        tile("N31E035", (1800 to 1800) to -430)
        assertHeight(-430.0, 31.5, 35.5)
    }

    @Test
    fun onTheBorderOneLoadedAreaIsEnough() {
        tile("N50E006", (0 to 1800) to 321, (1800 to 3600) to 123)
        assertHeight(321.0, 51.0, 6.5) // gehört nach Namen zu N51E006, das fehlt
        assertHeight(123.0, 50.5, 7.0) // gehört nach Namen zu N50E007, das fehlt
        assertNull(height(51.0 + step, 6.5))
        assertNull(height(50.5, 7.0 + step))
    }

    @Test
    fun crossingTheBorderHasNoJump() {
        tile("N50E006", (0 to 1800) to 500, (1 to 1800) to 490)
        tile("N51E006", (3600 to 1800) to 500, (3599 to 1800) to 510)
        assertHeight(495.0, 51.0 - step / 2, 6.5)
        assertHeight(500.0, 51.0, 6.5)
        assertHeight(505.0, 51.0 + step / 2, 6.5)
    }

    @Test
    fun edgesOfTheEarthAreRead() {
        tile("N89E179", (0 to 3600) to 7)
        assertHeight(7.0, 90.0, 180.0)
        tile("S90W180", (3600 to 0) to 2800)
        assertHeight(2800.0, -90.0, -180.0)
    }

    @Test
    fun gapsAreLeftOut() {
        tile("N50E006", (1800 to 1800) to 100, (1800 to 1801) to -32768, (1801 to 1800) to 200, (1801 to 1801) to -32768)
        assertHeight(150.0, 50.5 - step / 2, 6.5 + step / 2) // nur die beiden Messwerte im Westen
    }

    @Test
    fun onlyGapsMeanNoHeight() { // nicht 0 m und nicht −32768 m
        val void = -32768
        tile("N50E006", (1800 to 1800) to void, (1800 to 1801) to void, (1801 to 1800) to void, (1801 to 1801) to void)
        assertNull(height(50.5 - step / 2, 6.5 + step / 2))
        assertNull(height(50.5, 6.5)) // genau auf der Lücke zählen die Nachbarn mit Gewicht 0 nicht
    }

    @Test
    fun gapOnTheBorderIsFilledByTheOtherArea() {
        tile("N51E006", (3600 to 1800) to -32768)
        tile("N50E006", (0 to 1800) to 444)
        assertHeight(444.0, 51.0, 6.5)
    }

    @Test
    fun impossibleValuesCountAsGaps() {
        tile("N50E006", (1800 to 1800) to 9001, (900 to 900) to -501, (2700 to 2700) to 8849)
        assertNull(height(50.5, 6.5))
        assertNull(height(50.75, 6.25))
        assertHeight(8849.0, 50.25, 6.75)
    }

    @Test
    fun missingAreaGivesNoHeight() = assertNull(height(50.5, 6.5))

    @Test
    fun fileOfWrongSizeGivesNoHeight() {
        tile("N50E006", (1800 to 1800) to 500)
        assertHeight(500.0, 50.5, 6.5)
        RandomAccessFile(File(dir, "N50E006.hgt"), "rw").use { it.setLength(25_934_400) }
        assertNull(height(50.5, 6.5))
    }

    @Test
    fun invalidPlaceGivesNoHeight() {
        for ((lat, lon) in listOf(Double.NaN to 6.0, 50.0 to Double.NaN, 90.1 to 6.0, 50.0 to -180.1, 50.0 to Double.POSITIVE_INFINITY)) {
            assertNull("$lat, $lon", height(lat, lon))
        }
    }

    /**
     * Gegenprobe mit der echten Datei (nicht im Repo, 26 MB): `LC_DEM_DIR` = Ordner mit `N50E006.hgt`. Botrange, höchster
     * Punkt Belgiens, 694 m; die Daten sind an schmalen Stellen etwas flacher.
     */
    @Test
    fun realFileMatchesKnownHeight() {
        val real = System.getenv("LC_DEM_DIR")?.let(::File)
        assumeTrue("LC_DEM_DIR nicht gesetzt", real != null && File(real, "N50E006.hgt").isFile)
        assertEquals(694.0, HgtReader(real!!).elevationAt(50.5017, 6.0931)!!, 6.0)
    }
}
