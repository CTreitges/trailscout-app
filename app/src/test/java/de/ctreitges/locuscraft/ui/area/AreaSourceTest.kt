package de.ctreitges.locuscraft.ui.area

import de.ctreitges.locuscraft.area.AreaData
import de.ctreitges.locuscraft.area.AreaQueueBench
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.plan
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.queueTest
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.AreaSizes
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.LoadSize
import de.ctreitges.locuscraft.area.MapCase
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.MapRow
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.PartResult
import de.ctreitges.locuscraft.area.QueuePhase
import de.ctreitges.locuscraft.area.TileRow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

/** Woher das Blatt seine Werte nimmt: Öffnen lädt nichts, gelesen wird nebenher, und Dateien und Schlange passen immer zusammen. */
@OptIn(ExperimentalCoroutinesApi::class)
class AreaSourceTest {
    @get:Rule
    val disk = TemporaryFolder()

    /** Bei Gerolstein: Höhengebiet N50E006, Routing-Kachel E5_N50. */
    private val region = AreaRegion.around(50.4, 6.5)
    private val changes = MutableStateFlow(0)
    private val readOn = mutableListOf<String>()

    private fun AreaQueueBench.source(io: CoroutineDispatcher) = AreaSource(
        queue, changes, loads = flowOf(emptyMap()),
        read = { region, unavailable ->
            readOn += Thread.currentThread().name
            fun row(names: List<String>, size: (List<String>) -> LoadSize): TileRow {
                val missing = names.filterNot { File(disk, it).isFile }
                val state = if (missing.isEmpty()) DataState.PRESENT else if (missing.all { it in unavailable }) DataState.UNAVAILABLE else DataState.MISSING
                return (if (state == DataState.MISSING) missing else emptyList()).let { TileRow(state, it, size(it)) }
            }
            AreaData(MapRow(MapCase.MISSING, DataState.MISSING, MapPart.MID), row(region.routing, AreaSizes::routing), row(region.elevation, AreaSizes::elevation))
        },
        io,
    )

    /** Was in der Zeile [kind] nacheinander zu sehen war, ohne Wiederholungen. */
    private fun AreaQueueBench.seen(kind: PartKind, io: CoroutineDispatcher): List<RowStand> {
        val stands = mutableListOf<RowStand>()
        val source = source(io)
        test.backgroundScope.launch(UnconfinedTestDispatcher(test.testScheduler)) {
            source.readings(region).collect { reading ->
                val stand = AreaView.of(reading.region, reading.data, reading.queue, emptyMap(), canLoadMaps = false).rows.single { it.kind == kind }.stand
                if (stands.lastOrNull() != stand) stands += stand
            }
        }
        return stands
    }

    @Test
    fun openingReadsBesideTheMainThreadAndLoadsNothing() = queueTest(disk.root) {
        val io = Executors.newSingleThreadExecutor { Thread(it, "lesen") }.asCoroutineDispatcher()
        val reading = io.use { source(it).readings(region).first() }
        assertEquals(DataState.MISSING, reading.data.routing.state)
        assertTrue("$readOn", readOn.isNotEmpty() && readOn.all { it.startsWith("lesen") })
        assertEquals(emptyList<String>(), started)
        assertEquals(QueuePhase.IDLE, phase)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun aFinishedPartNeverShowsAsMissingInBetween() = queueTest(disk.root) {
        val stands = seen(PartKind.ELEVATION, StandardTestDispatcher(test.testScheduler))
        test.testScheduler.runCurrent()
        queue.start(plan(elevation = listOf("N50E006")))
        test.testScheduler.runCurrent()
        finish()
        test.testScheduler.runCurrent()
        assertEquals(listOf(RowStand.OnPhone(DataState.MISSING), RowStand.Loading(null), RowStand.OnPhone(DataState.PRESENT)), stands)
    }

    @Test
    fun whatTheServerDoesNotHaveShowsWithoutOpeningAgain() = queueTest(disk.root) {
        val stands = seen(PartKind.ROUTING, StandardTestDispatcher(test.testScheduler))
        queue.start(plan(routing = listOf("E5_N50")))
        test.testScheduler.runCurrent()
        finish(PartResult.NotAvailable)
        test.testScheduler.runCurrent()
        assertEquals(RowStand.OnPhone(DataState.UNAVAILABLE), stands.last())
    }

    @Test
    fun aFileLoadedElsewhereShowsAtOnce() = queueTest(disk.root) {
        val stands = seen(PartKind.ROUTING, StandardTestDispatcher(test.testScheduler))
        test.testScheduler.runCurrent()
        File(disk, "E5_N50").writeText("fertig")
        changes.value++
        test.testScheduler.runCurrent()
        assertEquals(listOf(RowStand.OnPhone(DataState.MISSING), RowStand.OnPhone(DataState.PRESENT)), stands)
        assertEquals(emptyList<String>(), started)
    }
}
