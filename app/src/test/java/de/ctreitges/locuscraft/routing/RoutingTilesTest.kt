package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.routing.files.RoutingTiles
import de.ctreitges.locuscraft.routing.files.TileEntry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Liste „Offline-Routen“: geladene Kacheln finden, Reihenfolge, Reste abgebrochener Downloads, Gebietstext. */
class RoutingTilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun loadedCountsOnlyValidTileFiles() {
        val dir = tmp.newFolder("seg")
        File(dir, "E5_N50.rd5").writeBytes(ByteArray(1234))
        File(dir, "E5_N45.rd5.part").writeBytes(ByteArray(10)) // halber Download
        File(dir, "evil.rd5").writeText("x") // kein Kachelname (R5)
        File(dir, "E10_N50.txt").writeText("x")
        assertEquals(mapOf("E5_N50" to 1234L), RoutingTiles.loaded(dir))
    }

    @Test
    fun entriesListWantedFirstThenOtherLoaded() {
        val loaded = mapOf("E10_N50" to 300L, "E5_N50" to 183L, "E0_N45" to 50L)
        val entries = RoutingTiles.entries(loaded, wanted = listOf("E5_N50", "E5_N45", "../x"))
        assertEquals(
            listOf(
                TileEntry("E5_N50", TileArea(5, 50), 183L),
                TileEntry("E5_N45", TileArea(5, 45), null),
                TileEntry("E0_N45", TileArea(0, 45), 50L),
                TileEntry("E10_N50", TileArea(10, 50), 300L),
            ),
            entries,
        )
        assertEquals(emptyList<TileEntry>(), RoutingTiles.entries(emptyMap(), emptyList()))
    }

    @Test
    fun runningDownloadStaysInList() { // Review PR #14: Kartenwechsel während des Ladens versteckte Abbrechen
        val entries = RoutingTiles.entries(mapOf("E5_N50" to 183L), wanted = listOf("E10_N50"), downloading = "E5_N45")
        assertEquals(listOf("E10_N50", "E5_N45", "E5_N50"), entries.map { it.name })
    }

    @Test
    fun leftoversOfAbortedDownloadsAreRemoved() {
        val dir = tmp.newFolder("seg")
        File(dir, "E5_N50.rd5").writeText("ganz")
        File(dir, "E5_N45.rd5.part").writeText("halb")
        RoutingTiles.removeLeftovers(dir)
        assertEquals(listOf("E5_N50.rd5"), dir.list()!!.toList())
    }

    @Test
    fun spanWithoutSign() {
        assertEquals(50 to 55, RoutingTiles.span(50))
        assertEquals(30 to 35, RoutingTiles.span(-35))
        assertEquals(0 to 5, RoutingTiles.span(-5))
        assertEquals(0 to 5, RoutingTiles.span(0))
    }
}
