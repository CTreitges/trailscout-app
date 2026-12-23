package de.ctreitges.locuscraft.ui.area

import de.ctreitges.locuscraft.area.AreaData
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.AreaSizes
import de.ctreitges.locuscraft.area.ClosingSentence
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.LoadFailure
import de.ctreitges.locuscraft.area.LoadPart
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.MapCase
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.MapRow
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.QueuePhase
import de.ctreitges.locuscraft.area.QueueState
import de.ctreitges.locuscraft.area.TileRow
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Was die drei Zeilen und der Knopf darunter in jedem Stand zeigen, und wie Größen gerundet werden. */
class AreaRowsTest {
    /** Bei Gerolstein: genau ein Höhengebiet und eine Routing-Kachel. */
    private val region = AreaRegion.around(50.4, 6.5)
    private val height = LoadPart(PartKind.ELEVATION, "N50E006")
    private val routes = LoadPart(PartKind.ROUTING, "E5_N50")
    private val elsewhere = LoadPart(PartKind.ROUTING, "E10_N45")

    private val noMap = MapRow(MapCase.MISSING, DataState.MISSING, MapPart.MID)
    private val shownMap = MapRow(MapCase.SHOWN, DataState.PRESENT)

    private fun routing(state: DataState) = row(state, "E5_N50").let { it.copy(size = AreaSizes.routing(it.toLoad)) }
    private fun elevation(state: DataState) = row(state, "N50E006").let { it.copy(size = AreaSizes.elevation(it.toLoad)) }
    private fun row(state: DataState, name: String) =
        TileRow(state, if (state == DataState.PRESENT || state == DataState.UNAVAILABLE) emptyList() else listOf(name), AreaSizes.routing(emptyList()))

    private fun view(
        map: MapRow = noMap, routing: DataState = DataState.MISSING, elevation: DataState = DataState.MISSING,
        queue: QueueState = QueueState(), loads: Map<PartKind, RunningLoad> = emptyMap(),
    ) = AreaView.of(region, AreaData(map, routing(routing), elevation(elevation)), queue, loads, canLoadMaps = false)

    private fun AreaView.of(kind: PartKind) = rows.single { it.kind == kind }

    @Test
    fun theRegionOfTheTestNeedsOneTileOfEachKind() {
        assertEquals(listOf(height.name), region.elevation)
        assertEquals(listOf(routes.name), region.routing)
    }

    @Test
    fun everyStateOfTheFilesHasItsButton() {
        val expected = mapOf(
            DataState.PRESENT to null, DataState.UNAVAILABLE to null, DataState.MISSING to RowButton.LOAD, DataState.PARTIAL to RowButton.LOAD,
            DataState.BROKEN to RowButton.RELOAD, DataState.OLD to RowButton.RELOAD,
        )
        assertEquals(DataState.entries.toSet(), expected.keys)
        expected.forEach { (state, button) ->
            val rows = view(routing = state, elevation = state)
            assertEquals("$state", listOf(button, button), listOf(rows.of(PartKind.ROUTING).button, rows.of(PartKind.ELEVATION).button))
        }
    }

    @Test
    fun everyCaseOfTheMapHasItsButtonUntilTheAppLoadsMapsItself() {
        val expected = mapOf(
            shownMap to null,
            MapRow(MapCase.SHOWN, DataState.OLD, MapPart.MID, sinceMs = 1) to RowButton.GET_MAP,
            MapRow(MapCase.SHOWN, DataState.OLD, sinceMs = 1) to null,
            MapRow(MapCase.NOT_CHOSEN, DataState.PRESENT, choice = "eifel.pmtiles") to RowButton.SHOW_MAP,
            MapRow(MapCase.BROKEN, DataState.BROKEN, MapPart.MID) to RowButton.GET_MAP,
            MapRow(MapCase.PARTIAL, DataState.PARTIAL, MapPart.MID) to RowButton.GET_MAP,
            MapRow(MapCase.PARTIAL_ONLY, DataState.PARTIAL) to null,
            noMap to RowButton.GET_MAP,
            MapRow(MapCase.GERMAN_EDGE, DataState.MISSING, MapPart.SOUTH) to RowButton.GET_MAP,
            MapRow(MapCase.ABROAD, DataState.MISSING) to RowButton.BROWSER,
            MapRow(MapCase.NOTHING_HERE, DataState.UNAVAILABLE) to null,
        )
        assertEquals(MapCase.entries.toSet(), expected.keys.map { it.case }.toSet())
        expected.forEach { (map, button) -> assertEquals("$map", button, view(map).of(PartKind.MAP).button) }
    }

    @Test
    fun theQueueShowsWhatLoadsWhatIsNextAndNoButtons() {
        val progress = DownloadProgress("N50E006", 3, 7)
        val view = view(
            queue = QueueState(QueuePhase.LOADING, listOf(height, routes), part = height),
            loads = mapOf(PartKind.ELEVATION to RunningLoad(DownloadOwner.AREA, progress)),
        )
        assertEquals(RowStand.Loading(progress), view.of(PartKind.ELEVATION).stand)
        assertEquals(RowStand.Next, view.of(PartKind.ROUTING).stand)
        assertEquals(listOf(null, null), listOf(view.of(PartKind.ELEVATION).button, view.of(PartKind.ROUTING).button))
        assertEquals(AreaFooter.Cancel(elsewhere = false), view.footer)
    }

    @Test
    fun loadAnywayStandsOnlyInTheFirstWaitingRow() {
        val wifi = view(queue = QueueState(QueuePhase.WAITS_FOR_WIFI, listOf(height, routes)))
        assertEquals(listOf(RowStand.WaitsForWifi, RowStand.WaitsForWifi), listOf(wifi.of(PartKind.ROUTING).stand, wifi.of(PartKind.ELEVATION).stand))
        assertEquals(listOf(RowButton.ANYWAY, null), listOf(wifi.of(PartKind.ROUTING).button, wifi.of(PartKind.ELEVATION).button))

        val internet = view(queue = QueueState(QueuePhase.WAITS_FOR_INTERNET, listOf(routes), setOf(routes)))
        assertEquals(RowStand.WaitsForInternet, internet.of(PartKind.ROUTING).stand)
        assertNull("„Trotzdem laden“ hilft ohne Internet nicht", internet.of(PartKind.ROUTING).button)
    }

    @Test
    fun aFailureStandsOnlyWhereItsPartIsStillMissing() {
        fun failed(part: LoadPart) = QueueState(QueuePhase.STOPPED, listOf(part), part = part, failure = LoadFailure.ServerSilent)
        val row = view(queue = failed(routes)).of(PartKind.ROUTING)
        assertEquals(RowStand.Failed(LoadFailure.ServerSilent) to RowButton.AGAIN, row.stand to row.button)
        assertEquals("andere Gegend", RowStand.OnPhone(DataState.MISSING), view(queue = failed(elsewhere)).of(PartKind.ROUTING).stand)
        assertEquals("inzwischen da", RowStand.OnPhone(DataState.PRESENT), view(routing = DataState.PRESENT, queue = failed(routes)).of(PartKind.ROUTING).stand)
    }

    @Test
    fun aForeignDownloadShowsItsProgressAndIsNotCountedAgain() {
        val progress = DownloadProgress("E5_N50", 45, 183)
        val view = view(loads = mapOf(PartKind.ROUTING to RunningLoad(DownloadOwner.PLANNER, progress)))
        assertEquals(RowStand.Loading(progress, DownloadOwner.PLANNER) to null, view.of(PartKind.ROUTING).run { stand to button })
        assertEquals(AreaFooter.LoadAll(LoadPlan(listOf("N50E006"), emptyList(), null), AllLabel.ELEVATION), view.footer)
        val rest = view(elevation = DataState.PRESENT, loads = mapOf(PartKind.ROUTING to RunningLoad(DownloadOwner.PLANNER, progress)))
        assertEquals(AreaFooter.None, rest.footer)
    }

    @Test
    fun cancelSaysWhenTheQueueLoadsForAnotherRegion() {
        val view = view(queue = QueueState(QueuePhase.LOADING, listOf(elsewhere), part = elsewhere))
        assertEquals(AreaFooter.Cancel(elsewhere = true), view.footer)
        assertEquals(RowButton.LOAD, view.of(PartKind.ROUTING).button)
    }

    @Test
    fun theButtonBelowNeverPromisesMoreThanItLoads() {
        fun label(map: MapRow, routing: DataState, elevation: DataState) = (view(map, routing, elevation).footer as AreaFooter.LoadAll).label
        assertEquals(AllLabel.ALL, label(shownMap, DataState.MISSING, DataState.PRESENT))
        assertEquals(AllLabel.ROUTES_AND_ELEVATION, label(noMap, DataState.MISSING, DataState.BROKEN))
        assertEquals(AllLabel.ROUTES, label(noMap, DataState.MISSING, DataState.PRESENT))
        assertEquals(AllLabel.ELEVATION, label(noMap, DataState.PRESENT, DataState.PARTIAL))
        val done = view(noMap, DataState.PRESENT, DataState.PRESENT)
        assertEquals(ClosingSentence.MAP_MISSING, (done.footer as AreaFooter.Done).closing.sentence)
        assertFalse(done.offersLoading)
        assertTrue(view().offersLoading)
    }

    @Test
    fun neededSizesRoundUpAndFreeSpaceRoundsDown() {
        assertEquals("4,7 GB", AreaFormat.needed(4_610_000_000))
        assertEquals("183 MB", AreaFormat.needed(182_938_623))
        assertEquals("1 MB", AreaFormat.needed(40_463))
        assertEquals("1,0 GB", AreaFormat.needed(999_200_000))
        assertEquals("999 MB", AreaFormat.free(999_900_000))
        assertEquals("2,1 GB", AreaFormat.free(2_190_000_000))
        assertEquals("0 MB", AreaFormat.free(0))
        assertEquals("45" to "183 MB", AreaFormat.pair(AreaFormat.free(45_900_000), AreaFormat.needed(182_938_623)))
        assertEquals("März 2025", AreaFormat.month(1_741_000_000_000))
        val spaces = MapPart.entries.map { AreaFormat.needed(LoadPlan(emptyList(), emptyList(), it).spaceBytes) }
        assertEquals("wie die Tabelle im Entwurf A.5", listOf("4,7 GB", "4,0 GB", "3,8 GB"), spaces)
    }
}
