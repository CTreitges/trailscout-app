package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.share.GeoBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import kotlin.math.ceil

/** „Alles laden“, der Platz dafür und der Satz, wenn nichts mehr zu laden ist (data-and-guides.md A.4, A.5). */
class AreaLoadTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()

    private fun tiles(state: DataState, vararg toLoad: String) = TileRow(state, toLoad.toList(), LoadSize.NONE)

    private val here = tiles(DataState.PRESENT)
    private val gone = tiles(DataState.UNAVAILABLE)

    private fun data(case: MapCase, part: MapPart? = null, routing: TileRow = here, elevation: TileRow = here, state: DataState = DataState.MISSING) =
        AreaData(MapRow(case, state, part), routing, elevation)

    // Was „Alles laden“ zählt

    @Test
    fun loadsWhatIsMissingOrBrokenButNeverWhatIsOld() {
        val rows = data(MapCase.SHOWN, MapPart.MID, tiles(DataState.PARTIAL, "E5_N50"), tiles(DataState.BROKEN, "N50E006", "N50E007"), DataState.OLD)
        assertEquals(LoadPlan(listOf("N50E006", "N50E007"), listOf("E5_N50"), map = null), rows.loadAll(canLoadMaps = true))
        val old = data(MapCase.SHOWN, MapPart.MID, tiles(DataState.OLD, "E5_N50"), state = DataState.OLD)
        assertTrue("alles alt: nichts zu tun", old.loadAll(canLoadMaps = true).isEmpty)
        assertEquals(Closing(ClosingSentence.ALL_HERE), old.closing(canLoadMaps = true))
    }

    @Test
    fun theMapBelongsToItOnlyWhenNothingIsToBeSeen() {
        val withMap = MapCase.entries.filter { data(it, MapPart.SOUTH).loadAll(canLoadMaps = true).map != null }
        assertEquals(listOf(MapCase.BROKEN, MapCase.MISSING), withMap)
        assertTrue("bis MAP-DOWNLOAD nie", MapCase.entries.all { data(it, MapPart.SOUTH).loadAll(canLoadMaps = false).isEmpty })
    }

    @Test
    fun theSizeForTheButton() {
        val rows = data(MapCase.MISSING, MapPart.MID, tiles(DataState.MISSING, "E5_N50"), tiles(DataState.MISSING, "N50E006"))
        assertEquals("ohne Karte etwa 190 MB", LoadSize(187_938_623, 192_938_623), rows.loadAll(canLoadMaps = false).size)
        assertEquals("mit Karte", LoadSize(187_938_623 + 1_635_730_571, 192_938_623 + 1_635_730_571), rows.loadAll(canLoadMaps = true).size)
    }

    // Platz

    /** Die Tabelle „Platz“ in A.5: ZIP plus Karte plus 0,2 GB, aufgerundet. */
    @Test
    fun spaceForTheMapAsInTheTable() {
        val gigabytes = MapPart.entries.map { ceil(LoadPlan(emptyList(), emptyList(), it).spaceBytes / 1e8) / 10 }
        assertEquals(listOf(4.7, 4.0, 3.8), gigabytes)
    }

    @Test
    fun spaceCountsUnpackedElevationAndTheLargestRoutingSize() {
        val plan = LoadPlan(listOf("N50E006", "N50E007"), listOf("E5_N50", "W5_N50"), map = null)
        assertEquals(2 * DemTile.HGT_BYTES + 182_938_623 + 450_000_000 + 200_000_000, plan.spaceBytes)
        assertEquals("die Karte kommt dazu", plan.spaceBytes + 1_541_611_892 + 2_023_000_000, plan.copy(map = MapPart.SOUTH).spaceBytes)
    }

    // Schlusssatz

    @Test
    fun noSentenceWhileSomethingIsLeft() {
        assertNull(data(MapCase.SHOWN, routing = tiles(DataState.MISSING, "E5_N50")).closing(canLoadMaps = false))
        assertNull(data(MapCase.SHOWN, elevation = tiles(DataState.PARTIAL, "N50E006")).closing(canLoadMaps = false))
        assertNull(data(MapCase.MISSING, MapPart.MID).closing(canLoadMaps = true))
        assertNull(data(MapCase.BROKEN, MapPart.MID).closing(canLoadMaps = true))
    }

    @Test
    fun everythingIsHereOnlyWithAllThreeRows() {
        for (case in listOf(MapCase.SHOWN, MapCase.NOT_CHOSEN)) {
            assertEquals(Closing(ClosingSentence.ALL_HERE), data(case).closing(canLoadMaps = true))
            assertEquals(Closing(ClosingSentence.NOTHING_MORE), data(case, routing = gone).closing(canLoadMaps = true))
            assertEquals(Closing(ClosingSentence.NOTHING_MORE), data(case, elevation = gone).closing(canLoadMaps = true))
        }
        assertEquals("auf dem Meer", Closing(ClosingSentence.NOTHING_MORE), data(MapCase.NOTHING_HERE).closing(canLoadMaps = true))
    }

    @Test
    fun theSentenceAboutTheMapNamesWhatIsHereFirst() {
        val sentences = mapOf(
            MapCase.BROKEN to ClosingSentence.MAP_BROKEN, MapCase.PARTIAL to ClosingSentence.MAP_PARTIAL,
            MapCase.PARTIAL_ONLY to ClosingSentence.MAP_PARTIAL_ONLY, MapCase.MISSING to ClosingSentence.MAP_MISSING,
            MapCase.GERMAN_EDGE to ClosingSentence.MAP_GERMAN_EDGE, MapCase.ABROAD to ClosingSentence.MAP_ABROAD,
        )
        for ((case, sentence) in sentences) {
            assertEquals(Closing(sentence, routingIsHere = true, elevationIsHere = true), data(case).closing(canLoadMaps = false))
            assertEquals(Closing(sentence, routingIsHere = true), data(case, elevation = gone).closing(canLoadMaps = false))
            assertEquals(Closing(sentence, elevationIsHere = true), data(case, routing = gone).closing(canLoadMaps = false))
            assertEquals("ohne Routen und Höhen nur der Satz zur Karte", Closing(sentence), data(case, routing = gone, elevation = gone).closing(canLoadMaps = false))
        }
    }

    // Mit Dateien auf der Platte

    private val oam by lazy { folder.newFolder("oam") }
    private val routing by lazy { folder.newFolder("routing") }
    private val elevation by lazy { folder.newFolder("elevation") }

    private fun read(lat: Double, lon: Double, edge: Double = 1.0, broken: Set<String> = emptySet(), unavailable: Set<String> = emptySet()) = AreaData.read(
        AreaRegion.visible(GeoBox(lat - edge / 2, lon - edge / 2, lat + edge / 2, lon + edge / 2)),
        PhoneMaps.read(folder.newFolder(), oam, MapFiles.OAM_CHOICE), routing, elevation, broken, unavailable, now,
    )

    private fun loadTiles(names: List<String>) = names.forEach { name ->
        if (DemTile.isValid(name)) RandomAccessFile(DemTile.file(elevation, name), "rw").use { it.setLength(DemTile.HGT_BYTES) }
        else File(routing, "$name.rd5").run { writeText("x"); setLastModified(now) }
    }

    /** Mengentest: Vierer-Ecke. Von leer bis fertig, wie es das Blatt zeigen würde. */
    @Test
    fun atACornerOfFourAreasEverythingIsLoadedOnce() {
        val before = read(50.0, 10.0)!!
        val plan = before.loadAll(canLoadMaps = true)
        assertEquals(LoadPlan(listOf("N50E009", "N50E010", "N49E009", "N49E010"), listOf("E5_N50", "E10_N50", "E5_N45", "E10_N45"), MapPart.MID), plan)
        assertNull(before.closing(canLoadMaps = true))
        loadTiles(plan.elevation + plan.routing)
        assertEquals("bis MAP-DOWNLOAD fehlt nur noch die Karte", Closing(ClosingSentence.MAP_MISSING, true, true), read(50.0, 10.0)!!.closing(canLoadMaps = false))
        AreaMapFixture.openAndroMap(File(oam, "Germany-Mid.map"), MapPart.MID.bounds, now)
        val after = read(50.0, 10.0)!!
        assertTrue(after.loadAll(canLoadMaps = true).isEmpty)
        assertEquals(Closing(ClosingSentence.ALL_HERE), after.closing(canLoadMaps = true))
    }

    /** Auflage AREADATA-KAPUTT: Die kaputte Germany-North lenkt „Alles laden“ nur dort, wo sie hingehört. */
    @Test
    fun aBrokenNorthDoesNotStandInTheWayInMunich() {
        File(oam, "Germany-North.map").writeText("Unsinn")
        assertEquals("München", MapPart.SOUTH, read(48.14, 11.58)!!.loadAll(canLoadMaps = true).map)
        assertEquals("Hamburg", MapPart.NORTH, read(53.55, 10.0)!!.loadAll(canLoadMaps = true).map)
        File(oam, "Germany-North.map").renameTo(File(oam, "Alpen.map"))
        assertEquals("unbekannte Datei in Hamburg", MapPart.NORTH, read(53.55, 10.0)!!.loadAll(canLoadMaps = true).map)
        assertEquals("unbekannte Datei in München", MapPart.SOUTH, read(48.14, 11.58)!!.loadAll(canLoadMaps = true).map)
        assertNull("in Paris", read(48.86, 2.35)!!.loadAll(canLoadMaps = true).map)
    }

    @Test
    fun atTheDateLineAndAtTheBorder() {
        val fiji = read(-17.0, 180.0)!!
        assertEquals(LoadPlan(listOf("S17E179", "S18E179", "S17W180", "S18W180"), listOf("E175_S20", "W180_S20"), map = null), fiji.loadAll(canLoadMaps = true))
        loadTiles(fiji.loadAll(canLoadMaps = true).elevation)
        val names = fiji.routing.toLoad.toSet()
        assertEquals(Closing(ClosingSentence.MAP_ABROAD, elevationIsHere = true), read(-17.0, 180.0, unavailable = names)!!.closing(canLoadMaps = true))
        assertEquals("Straßburg: die Karte gehört nicht zu „Alles laden“", null, read(48.57, 7.6)!!.loadAll(canLoadMaps = true).map)
        assertEquals("Kehl", MapPart.SOUTH, read(48.57, 7.9)!!.loadAll(canLoadMaps = true).map)
    }

    @Test
    fun aViewThatIsTooLargeHasNoStateAtAll() {
        assertNull(read(50.0, 10.0, edge = 1.01))
        assertFalse(read(50.0, 10.0, edge = 1.0) == null)
    }

    /** Der Vermerk aus dem Planer landet in „Alles laden“. */
    @Test
    fun brokenRoutesAreLoadedAgain() {
        loadTiles(listOf("E5_N50", "N50E006"))
        assertTrue(read(50.5, 6.5, edge = 0.5)!!.loadAll(canLoadMaps = false).isEmpty)
        assertEquals(LoadPlan(emptyList(), listOf("E5_N50"), null), read(50.5, 6.5, edge = 0.5, broken = setOf("E5_N50"))!!.loadAll(canLoadMaps = false))
    }
}
