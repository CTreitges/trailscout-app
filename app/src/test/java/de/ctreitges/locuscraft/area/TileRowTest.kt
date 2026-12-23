package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.share.GeoBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

/** Stand der Zeilen „Offline-Routen“ und „Höhendaten“ (data-and-guides.md A.3). */
class TileRowTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = ms("2026-12-23T12:00:00Z")
    private val corner = AreaRegion.visible(GeoBox(south = 49.5, west = 9.5, north = 50.5, east = 10.5)) // je vier Gebiete
    private val trier = AreaRegion.visible(GeoBox(south = 49.6, west = 6.4, north = 49.9, east = 6.8)) // N49E006, E5_N45

    private fun ms(time: String) = Instant.parse(time).toEpochMilli()

    private fun hgt(name: String, bytes: Long = DemTile.HGT_BYTES) =
        RandomAccessFile(File(folder.root, "$name.hgt"), "rw").use { it.setLength(bytes) }

    private fun tile(name: String, loadedAt: String = "2026-11-01T08:00:00Z") = File(folder.root, "$name.rd5").run {
        writeBytes(ByteArray(10))
        setLastModified(ms(loadedAt))
    }

    private fun elevation(region: AreaRegion = corner, unavailable: Set<String> = emptySet()) = TileRow.elevation(region, folder.root, unavailable)

    private fun routing(region: AreaRegion = corner, broken: Set<String> = emptySet(), unavailable: Set<String> = emptySet()) =
        TileRow.routing(region, folder.root, broken, unavailable, now)

    @Test
    fun missingUntilSomethingIsLoaded() {
        assertEquals(TileRow(DataState.MISSING, listOf("N49E006"), LoadSize(5_000_000, 10_000_000)), elevation(trier))
        assertEquals(TileRow(DataState.MISSING, listOf("E5_N45"), LoadSize(254_655_971)), routing(trier))
    }

    @Test
    fun hereWhenEveryAreaIsLoaded() {
        listOf("N50E009", "N50E010", "N49E009", "N49E010").forEach { hgt(it) }
        listOf("E5_N50", "E10_N50", "E5_N45", "E10_N45").forEach { tile(it) }
        assertEquals(TileRow(DataState.PRESENT, emptyList(), LoadSize.NONE), elevation())
        assertEquals(TileRow(DataState.PRESENT, emptyList(), LoadSize.NONE), routing())
    }

    @Test
    fun aPartIsMissing() {
        hgt("N50E009")
        hgt("N50E010")
        hgt("N49E010")
        tile("E5_N50")
        assertEquals(TileRow(DataState.PARTIAL, listOf("N49E009"), LoadSize(5_000_000, 10_000_000)), elevation())
        assertEquals(TileRow(DataState.PARTIAL, listOf("E10_N50", "E5_N45", "E10_N45"), LoadSize(125_807_560L + 254_655_971 + 200_137_953)), routing())
    }

    @Test
    fun anElevationFileOfTheWrongSizeIsBrokenNotMissing() {
        hgt("N49E006", bytes = DemTile.HGT_BYTES - 1)
        assertEquals(TileRow(DataState.BROKEN, listOf("N49E006"), LoadSize(5_000_000, 10_000_000)), elevation(trier))
        hgt("N49E006")
        assertEquals(DataState.PRESENT, elevation(trier).state)
    }

    @Test
    fun brokenComesBeforeMissingAndLoadsBoth() {
        hgt("N50E009")
        hgt("N50E010", bytes = 0)
        tile("E5_N50")
        tile("E10_N50")
        assertEquals(TileRow(DataState.BROKEN, listOf("N50E010", "N49E009", "N49E010"), LoadSize(15_000_000, 30_000_000)), elevation())
        val row = routing(broken = setOf("E10_N50", "E10_N45")) // E10_N45 ist inzwischen gelöscht: fehlt nur
        assertEquals(DataState.BROKEN, row.state)
        assertEquals(listOf("E10_N50", "E5_N45", "E10_N45"), row.toLoad)
    }

    @Test
    fun routesAgeAfterTwelveMonthsElevationNever() {
        tile("E5_N45", loadedAt = "2025-12-23T12:00:01Z")
        assertEquals(DataState.PRESENT, routing(trier).state)
        tile("E5_N45", loadedAt = "2025-12-23T12:00:00Z")
        assertEquals(TileRow(DataState.OLD, listOf("E5_N45"), LoadSize(254_655_971), ms("2025-12-23T12:00:00Z")), routing(trier))

        hgt("N49E006")
        File(folder.root, "N49E006.hgt").setLastModified(ms("2020-01-01T00:00:00Z"))
        assertEquals(DataState.PRESENT, elevation(trier).state)
    }

    @Test
    fun theOldestTileGivesTheDateAndOnlyOldTilesAreRenewed() {
        tile("E5_N50", loadedAt = "2025-06-01T00:00:00Z")
        tile("E10_N50", loadedAt = "2025-03-01T00:00:00Z")
        tile("E5_N45")
        tile("E10_N45")
        val old = listOf("E5_N50", "E10_N50")
        assertEquals(TileRow(DataState.OLD, old, LoadSize(182_938_623L + 125_807_560), ms("2025-03-01T00:00:00Z")), routing())
        File(folder.root, "E10_N45.rd5").delete()
        assertEquals("fehlt etwas, geht das vor", DataState.PARTIAL, routing().state)
        assertNull(routing().sinceMs)
    }

    @Test
    fun anUnknownOrFutureDateIsNeverOld() {
        tile("E5_N45", loadedAt = "1970-01-01T00:00:00Z")
        assertEquals(DataState.PRESENT, routing(trier).state)
        tile("E5_N45", loadedAt = "2030-01-01T00:00:00Z")
        assertEquals(DataState.PRESENT, routing(trier).state)
    }

    @Test
    fun whatTheServerDoesNotHaveIsNotMissing() {
        assertEquals(TileRow(DataState.UNAVAILABLE, emptyList(), LoadSize.NONE), routing(trier, unavailable = setOf("E5_N45")))
        assertEquals(TileRow(DataState.UNAVAILABLE, emptyList(), LoadSize.NONE), elevation(trier, unavailable = setOf("N49E006")))
        tile("E5_N50")
        val sea = setOf("E10_N50", "E5_N45", "E10_N45")
        assertEquals("alles, was es gibt, ist da", DataState.PRESENT, routing(unavailable = sea).state)
        val onlyOne = elevation(unavailable = setOf("N50E010", "N49E009", "N49E010"))
        assertEquals(TileRow(DataState.MISSING, listOf("N50E009"), LoadSize(5_000_000, 10_000_000)), onlyOne)
        hgt("N49E006")
        assertEquals("eine geladene Datei zählt trotzdem", DataState.PRESENT, elevation(trier, unavailable = setOf("N49E006")).state)
    }
}
